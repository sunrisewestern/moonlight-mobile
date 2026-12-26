package com.limelight.ai;

import android.os.Handler;
import android.os.Looper;

import com.limelight.touchlayout.Ui;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One request to an AI service at a time. It waits in the background and reports to the main thread. */
final class Work {
    interface Job<T> {
        T run(AiClient client) throws IOException;
    }

    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private AiClient client;

    boolean isRunning() {
        return client != null;
    }

    /** Ends the request. Nothing is reported any more. */
    void cancel() {
        if (client != null) {
            AiClient running = client;
            client = null;
            EXECUTOR.execute(running::cancel); // closing a connection counts as using the network
        }
    }

    /** Takes the place of what is still running. */
    <T> void start(AiClient newClient, Job<T> job, Ui.OnValue<T> onResult, Ui.OnValue<Exception> onFailure) {
        cancel();
        client = newClient;
        EXECUTOR.execute(() -> {
            T value = null;
            Exception failure = null;
            try {
                value = job.run(newClient);
            } catch (IOException | RuntimeException e) {
                failure = e;
            }
            T result = value;
            Exception finalFailure = failure;
            report(newClient, () -> {
                client = null;
                if (finalFailure != null) {
                    onFailure.accept(finalFailure);
                } else {
                    onResult.accept(result);
                }
            });
        });
    }

    /** For news from a job. They are dropped if it was cancelled in the meantime. */
    void report(AiClient from, Runnable news) {
        MAIN.post(() -> {
            if (client == from) {
                news.run();
            }
        });
    }
}
