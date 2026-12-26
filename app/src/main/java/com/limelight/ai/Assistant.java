package com.limelight.ai;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Point;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.Display;
import android.view.WindowManager;

import androidx.annotation.Nullable;

import com.google.gson.JsonObject;
import com.limelight.R;
import com.limelight.profiles.ProfilesManager;
import com.limelight.touchlayout.LayoutChanges;
import com.limelight.touchlayout.LayoutStore;
import com.limelight.touchlayout.SkillCatalog;
import com.limelight.touchlayout.TouchLayout;
import com.limelight.utils.AppLanguage;
import com.limelight.utils.LocalizedException;
import com.limelight.utils.Messages;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The conversation about settings and touch layouts. It goes on while its window is closed and while the user
 * is in another app. Everything here belongs to the main thread, except for waiting for the network.
 */
final class Assistant implements AiService.Job {
    /** A question with its answer. */
    static final class Turn {
        final String question;
        @Nullable
        final byte[] picture;
        /** Everything that the model has said so far. */
        String answer = "";
        /** What went wrong, or null. */
        @Nullable
        String failure;
        boolean running = true;
        /** The icons that are painted after the answer and those of them that are finished. */
        int pictures, finishedPictures;
        @Nullable
        Proposal proposal;

        private Turn(String question, @Nullable byte[] picture) {
            this.question = question;
            this.picture = picture;
        }

        /** What the user sees of the answer. */
        String text() {
            return running ? Answer.preview(answer) : Answer.parse(answer).text;
        }

        /** If the model is writing down the changes, which the user does not see until they are complete. */
        boolean isPreparing() {
            return running && Answer.hasBlock(answer);
        }

        /** What is happening while it is running. */
        String status(Context context) {
            return pictures > 0 ? context.getString(R.string.ai_painting, Math.min(pictures, finishedPictures + 1), pictures)
                    : context.getString(isPreparing() ? R.string.ai_preparing : R.string.ai_thinking);
        }
    }

    private static final int MAX_TURNS = 8;
    private static final int KNOWN_PICTURES = 2 * Painter.MAX_PICTURES;
    private static final long UPDATE_MS = 60;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool();
    @SuppressLint("StaticFieldLeak") // this is the application
    private static Assistant instance;

    private final Context app;
    private final List<Turn> turns = new ArrayList<>();
    /** Painted icons, so that they are not paid for again if the model only corrects something else. */
    private final LruCache<String, Bitmap> knownPictures = new LruCache<>(KNOWN_PICTURES);
    private AiClient client;
    /** Paints the icons of the running answer, or null. */
    private Painter painter;
    private Runnable listener;
    /** Whether the user can see the conversation at the moment. */
    private boolean visible;
    /** The layout that is being talked about, or null. */
    private String layoutId;

    static Assistant get(Context context) {
        if (instance == null) {
            instance = new Assistant(context.getApplicationContext());
        }
        return instance;
    }

    private Assistant(Context app) {
        this.app = app;
    }

    List<Turn> turns() {
        return turns;
    }

    boolean isRunning() {
        return client != null;
    }

    @Override
    public String status(Context context) {
        return turns.get(turns.size() - 1).status(context);
    }

    /** @param listener is called when something has changed, or null if the window is closed */
    void setListener(@Nullable Runnable listener) {
        this.listener = listener;
        setVisible(listener != null);
    }

    /** Whether there is a window for the conversation, even if the user is in another app. */
    boolean isOpen() {
        return listener != null;
    }

    void setVisible(boolean visible) {
        this.visible = visible;
        if (visible) {
            AiService.hideAnswer(app);
        } else {
            AiService.showAgain();
        }
    }

    private void notifyListener() {
        if (isRunning()) {
            AiService.update();
        }
        if (listener != null) {
            listener.run();
        }
    }

    /** Tells the user about the answer if they are not looking. */
    private void announce(Turn turn) {
        if (!visible) {
            String text = turn.failure != null ? turn.failure : turn.text();
            if (text.isEmpty()) {
                text = app.getString(R.string.ai_changes);
            }
            AiService.showAnswer(app, turn.failure != null ? R.string.ai_not_answered : R.string.ai_answered, AssistantDialog.format(text));
        }
    }

    @Nullable
    TouchLayout layout() {
        return LayoutStore.get(app).library().findLayout(layoutId);
    }

    void setLayout(@Nullable TouchLayout layout) {
        layoutId = layout == null ? null : layout.id;
    }

    void clear() {
        cancel();
        AiService.hideAnswer(app);
        turns.clear();
        knownPictures.evictAll();
        notifyListener();
    }

    /** Ends the answer where it is. If only icons are missing, the changes are still proposed. */
    @Override
    public void stop() {
        if (client != null && turns.get(turns.size() - 1).pictures > 0) {
            EXECUTOR.execute(painter::cancel);
        } else {
            cancel();
        }
    }

    private void cancel() {
        if (client != null) {
            if (painter != null) {
                EXECUTOR.execute(painter::cancel);
            }
            AiClient running = client;
            client = null;
            AiService.finish(this);
            EXECUTOR.execute(running::cancel); // closing a connection counts as using the network
            Turn turn = turns.get(turns.size() - 1);
            turn.running = false;
            if (turn.answer.isEmpty()) {
                turn.failure = app.getString(R.string.ai_stopped);
            }
            notifyListener();
        }
    }

    /**
     * @param context  an activity, for the language and the size of the screen
     * @param picture  a JPEG file for the model, or null
     * @param screen   the same picture in full size, which icons can be cut out of, or null
     * @param selected the elements of the layout that the user has selected
     */
    void ask(Context context, Provider provider, String question, @Nullable byte[] picture, @Nullable Bitmap screen, Set<String> selected) {
        cancel();
        String layout = layoutId;
        LayoutChanges changes = changes(context);
        changes.setScreen(screen);
        changes.setSelected(selected);
        Provider painting = Providers.painter(context);
        Painter newPainter = painting == null ? null : new Painter(context, painting, knownPictures);
        String system = instructions(context, painting != null);
        List<AiClient.Message> messages = new ArrayList<>();
        for (Turn turn : turns.subList(Math.max(0, turns.size() - MAX_TURNS), turns.size())) {
            if (!turn.answer.trim().isEmpty()) {
                messages.add(new AiClient.Message(true, turn.question, null));
                messages.add(new AiClient.Message(false, turn.answer.trim(), null));
            }
        }
        messages.add(new AiClient.Message(true, state(context, changes) + question, picture));

        Turn turn = new Turn(question, picture);
        turns.add(turn);
        AiClient newClient = Providers.connect(app, provider);
        client = newClient;
        painter = newPainter;
        AiService.start(app, this);
        notifyListener();
        EXECUTOR.execute(() -> {
            StringBuilder answer = new StringBuilder();
            boolean[] waiting = {false};
            Exception failure = null;
            Answer parsed = null;
            try {
                newClient.answer(system, messages, text -> {
                    synchronized (answer) {
                        answer.append(text);
                        if (waiting[0]) {
                            return;
                        }
                        waiting[0] = true;
                    }
                    MAIN.postDelayed(() -> {
                        synchronized (answer) {
                            waiting[0] = false;
                            if (client != newClient) {
                                return;
                            }
                            turn.answer = answer.toString();
                        }
                        notifyListener();
                    }, UPDATE_MS);
                });
                if (answer.toString().trim().isEmpty()) {
                    throw new LocalizedException(R.string.ai_error_empty);
                }
                parsed = Answer.parse(answer.toString());
                JsonObject changed = AiClient.object(parsed.changes, "layout"), created = AiClient.object(parsed.changes, "new_layout");
                if (LayoutChanges.usesSkills(changed, created)) {
                    SkillCatalog.get(app).loadNames();
                }
                if (newPainter != null) {
                    newPainter.paint(LayoutChanges.pictureDescriptions(changed, created), (done, total) -> MAIN.post(() -> {
                        if (client == newClient) {
                            turn.answer = answer.toString();
                            turn.finishedPictures = Math.max(done, turn.finishedPictures);
                            turn.pictures = total;
                            notifyListener();
                        }
                    }));
                }
            } catch (IOException | RuntimeException e) {
                failure = e;
            }
            Exception finalFailure = failure;
            Answer finalAnswer = parsed;
            MAIN.post(() -> {
                if (client != newClient) {
                    return; // the user has stopped it
                }
                client = null;
                turn.running = false;
                turn.answer = answer.toString();
                if (finalFailure != null) {
                    turn.failure = Messages.of(context, finalFailure);
                } else {
                    if (finalAnswer.changes != null) {
                        if (!finalAnswer.changes.toString().contains("\"crop\"")) {
                            changes.setScreen(null); // it is large
                        }
                        if (newPainter != null) {
                            changes.setPainted(newPainter.pictures(), newPainter.failures());
                        }
                        turn.proposal = new Proposal(AppLanguage.wrap(app), changes, finalAnswer.changes, layout);
                    } else if (finalAnswer.damaged) {
                        turn.failure = context.getString(R.string.ai_error_damaged);
                    }
                }
                announce(turn);
                AiService.finish(this);
                notifyListener();
            });
        });
    }

    // What the model is told

    private static Point screenSize(Context context) {
        Point size = new Point();
        display(context).getRealSize(size);
        return size;
    }

    private static Display display(Context context) {
        return ((WindowManager) context.getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay();
    }

    private static LayoutChanges changes(Context context) {
        Point size = screenSize(context);
        return new LayoutChanges(AppLanguage.wrap(context.getApplicationContext()), size.x, size.y);
    }

    /** What stays the same during a conversation, so that services can keep it in a cache. */
    private static String instructions(Context context, boolean painting) {
        return Instructions.TEXT
                .replace("{drawing}", painting ? Instructions.PAINTING : Instructions.DRAWING)
                .replace("{outputs}", LayoutChanges.describeOutputs())
                .replace("{icons}", LayoutChanges.describeIcons(context))
                .replace("{settings}", new SettingsCatalog(context).describe());
    }

    /** Everything that can change between two questions. */
    private String state(Context context, LayoutChanges changes) {
        Point size = screenSize(context);
        int width = Math.max(size.x, size.y), height = Math.min(size.x, size.y);
        StringBuilder text = new StringBuilder("<state>\n");
        text.append(String.format(Locale.ROOT, "Screen: %dx%d (1%% of the width = %.2f%% of the height), %.0f Hz. Android %s\n",
                width, height, (float) width / height, display(context).getRefreshRate(), Build.VERSION.RELEASE));
        text.append("Language of the app: ").append(context.getResources().getConfiguration().locale.toLanguageTag()).append('\n');
        String profile = ProfilesManager.getInstance().getActive() == null ? null : ProfilesManager.getInstance().getActiveName();
        if (profile != null) {
            text.append("Active settings profile: ").append(profile).append('\n');
        }
        text.append("Settings that are not at their default: ").append(new SettingsCatalog(context).changedValues()).append('\n');
        text.append("Games and their layouts:\n").append(LayoutChanges.describeGames(context));
        TouchLayout layout = layout();
        text.append(layout == null ? "No layout is selected, so \"layout\" is not possible in your answer.\n"
                : "The selected layout: " + changes.describe(layout) + "\n");
        if (!turns.isEmpty() && turns.get(turns.size() - 1).proposal != null) {
            text.append(turns.get(turns.size() - 1).proposal.describe()).append('\n');
        }
        return text.append("</state>\n\n").toString();
    }
}
