package com.limelight.ai;

import android.content.Context;
import android.graphics.Bitmap;
import android.util.LruCache;

import com.limelight.R;
import com.limelight.touchlayout.IconDrawing;
import com.limelight.touchlayout.IconLibrary;
import com.limelight.utils.LocalizedException;
import com.limelight.utils.Messages;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** Makes icons from descriptions, usually with a model that generates pictures. */
final class Painter {
    interface Progress {
        void onProgress(int done, int total);
    }

    /** Every picture costs money, and an answer that needs more is probably a mistake. */
    static final int MAX_PICTURES = 12;
    private static final int SIZE = 256;
    private static final int PARALLEL = 3;
    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool();
    private static final String TASK = "An icon for a button of a game on the touch screen of a phone. It shows: {description}\n\n"
            + "If this is the name of a skill, an item or a function of an action role-playing game such as Path of Exile 2, show what it does "
            + "or looks like. Unless something else is described: one bold subject, painted like the skill icons of a dark fantasy game, "
            + "with strong contrast between a bright subject and a simple dark background.\n"
            + "The picture is a square that is filled up to its edges. It is shown very small and cut to a circle, so the subject has to be "
            + "large, centred and easy to recognize, with nothing important in the corners. No text, letters, digits, frame, border, "
            + "rounded corners, button or watermark.";

    private final Context context;
    private final Provider provider;
    private final LruCache<String, Bitmap> known;
    private final List<AiClient> running = new ArrayList<>();
    private boolean cancelled;
    private final Map<String, Bitmap> pictures = new ConcurrentHashMap<>();
    private final Map<String, String> failures = new ConcurrentHashMap<>();

    /** @param known pictures from before, which are not painted again */
    Painter(Context context, Provider provider, LruCache<String, Bitmap> known) {
        this.context = context;
        this.provider = provider;
        this.known = known;
    }

    /** Has one icon painted. */
    static Bitmap paint(AiClient client, String description) throws IOException {
        Bitmap picture = IconLibrary.decode(client.paint(TASK.replace("{description}", description)), 2 * SIZE);
        if (picture == null) {
            throw new LocalizedException(R.string.ai_error_no_picture);
        }
        int size = Math.min(picture.getWidth(), picture.getHeight());
        Bitmap square = Bitmap.createBitmap(picture, (picture.getWidth() - size) / 2, (picture.getHeight() - size) / 2, size, size);
        return size <= SIZE ? square : Bitmap.createScaledBitmap(square, SIZE, SIZE, true);
    }

    /** Has one icon drawn from simple shapes, which every model that writes can do. */
    static Bitmap sketch(AiClient client, String description) throws IOException {
        StringBuilder answer = new StringBuilder();
        client.answer(Instructions.SKETCH, Collections.singletonList(new AiClient.Message(true, description, null)), answer::append);
        Answer parsed = Answer.parse(answer.toString());
        Bitmap picture = parsed.changes == null ? null : IconDrawing.draw(parsed.changes);
        if (picture == null) {
            throw new LocalizedException(R.string.ai_error_no_picture);
        }
        return picture;
    }

    // Several icons for one answer

    /** The finished icons by their descriptions. */
    Map<String, Bitmap> pictures() {
        return pictures;
    }

    /** What the user should know about the missing ones, by their descriptions. */
    Map<String, String> failures() {
        return failures;
    }

    /** Paints a few icons at the same time and returns when all of them are finished. */
    void paint(List<String> descriptions, Progress progress) {
        List<String> missing = new ArrayList<>();
        for (String description : descriptions) {
            Bitmap picture = known.get(nameOf(description));
            if (picture != null) {
                pictures.put(description, picture);
            } else if (missing.size() == MAX_PICTURES) {
                failures.put(description, context.getString(R.string.ai_painting_limit, MAX_PICTURES));
            } else {
                missing.add(description);
            }
        }
        if (missing.isEmpty()) {
            return;
        }
        progress.onProgress(0, missing.size());
        Queue<String> waiting = new ConcurrentLinkedQueue<>(missing);
        AtomicInteger done = new AtomicInteger();
        // The login of an account can only be renewed by one request at a time
        int threads = provider.protocol == Provider.Protocol.chatgpt ? 1 : Math.min(PARALLEL, missing.size());
        CountDownLatch end = new CountDownLatch(threads);
        for (int i = 0; i < threads; i++) {
            EXECUTOR.execute(() -> {
                try {
                    for (String description = waiting.poll(); description != null; description = waiting.poll()) {
                        paint(description);
                        progress.onProgress(done.incrementAndGet(), missing.size());
                    }
                } finally {
                    end.countDown();
                }
            });
        }
        try {
            end.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private String nameOf(String description) {
        return provider.id + " " + provider.model + " " + description;
    }

    private void paint(String description) {
        AiClient client = Providers.connect(context, provider);
        try {
            if (add(client)) {
                Bitmap picture = paint(client, description);
                pictures.put(description, picture);
                known.put(nameOf(description), picture);
                return;
            }
        } catch (IOException | RuntimeException e) {
            if (!isCancelled()) {
                failures.put(description, Messages.of(context, e));
                return;
            }
        } finally {
            remove(client);
        }
        failures.put(description, context.getString(R.string.ai_stopped));
    }

    private synchronized boolean add(AiClient client) {
        running.add(client);
        return !cancelled;
    }

    private synchronized void remove(AiClient client) {
        running.remove(client);
    }

    private synchronized boolean isCancelled() {
        return cancelled;
    }

    /** Gives up what is not finished. */
    synchronized void cancel() {
        cancelled = true;
        for (AiClient client : running) {
            client.cancel();
        }
    }
}
