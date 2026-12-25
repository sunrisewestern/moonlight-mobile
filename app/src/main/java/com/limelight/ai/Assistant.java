package com.limelight.ai;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Point;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.WindowManager;

import androidx.annotation.Nullable;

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
 * The conversation about settings and touch layouts. It goes on while its window is closed. Everything here
 * belongs to the main thread, except for waiting for the network.
 */
final class Assistant {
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
    }

    private static final int MAX_TURNS = 8;
    private static final long UPDATE_MS = 60;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool();
    @SuppressLint("StaticFieldLeak") // this is the application
    private static Assistant instance;

    private final Context app;
    private final List<Turn> turns = new ArrayList<>();
    private AiClient client;
    private Runnable listener;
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

    /** @param listener is called when something has changed, or null */
    void setListener(@Nullable Runnable listener) {
        this.listener = listener;
    }

    private void notifyListener() {
        if (listener != null) {
            listener.run();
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
        stop();
        turns.clear();
        notifyListener();
    }

    /** Ends the answer where it is. */
    void stop() {
        if (client != null) {
            AiClient running = client;
            client = null;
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
        stop();
        String layout = layoutId;
        LayoutChanges changes = changes(context);
        changes.setScreen(screen);
        changes.setSelected(selected);
        String system = instructions(context);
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
        AiClient newClient = AiClient.of(provider, Providers.key(app, provider), key -> Providers.saveKey(app, provider, key));
        client = newClient;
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
                if (LayoutChanges.usesSkills(AiClient.object(parsed.changes, "layout"), AiClient.object(parsed.changes, "new_layout"))) {
                    SkillCatalog.get(app).loadNames();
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
                        turn.proposal = new Proposal(AppLanguage.wrap(app), changes, finalAnswer.changes, layout);
                    } else if (finalAnswer.damaged) {
                        turn.failure = context.getString(R.string.ai_error_damaged);
                    }
                }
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
    private static String instructions(Context context) {
        return Instructions.TEXT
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
