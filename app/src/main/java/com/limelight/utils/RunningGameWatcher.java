package com.limelight.utils;

import android.os.Handler;
import android.os.Looper;

import com.limelight.LimeLog;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.NvHTTP;

import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Finds out which game the host is running, even if it was not started from here. */
public final class RunningGameWatcher {
    public interface Listener {
        /** Another game is running now. This is called on the main thread. */
        void onGame(NvApp game);
    }

    private static final int INTERVAL_SECONDS = 5;

    private final NvHTTP http;
    private final Listener listener;
    private final Handler mainThread = new Handler(Looper.getMainLooper());
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();
    private String lastGame;
    private volatile boolean stopped;

    public RunningGameWatcher(NvHTTP http, Listener listener) {
        this.http = http;
        this.listener = listener;
    }

    public void start() {
        executor.scheduleWithFixedDelay(this::check, 0, INTERVAL_SECONDS, TimeUnit.SECONDS);
    }

    public void stop() {
        stopped = true;
        executor.shutdownNow();
    }

    void check() {
        try {
            String running = http.getCurrentGameUUID(http.getServerInfo(true));
            if (running != null && !running.isEmpty() && running.equals(lastGame)) {
                return;
            }
            NvApp game = findGame(http.getAppList(), running);
            if (game == null || game.getAppUUID().equals(lastGame)) {
                return;
            }
            lastGame = game.getAppUUID();
            if (!game.isRemoteInput()) { // it counts as running if there is no game
                mainThread.post(() -> {
                    if (!stopped) {
                        listener.onGame(game);
                    }
                });
            }
        } catch (IOException | XmlPullParserException e) {
            if (!stopped) {
                LimeLog.warning("Unable to find out which game is running: " + e);
            }
        }
    }

    private static NvApp findGame(List<NvApp> apps, String running) {
        if (running == null || running.isEmpty()) {
            return findCopiedGame(apps);
        }
        for (NvApp app : apps) {
            if (running.equals(app.getAppUUID())) {
                return app;
            }
        }
        return null;
    }

    /** Vibepollo only tells the device that started the game about it. The others get a copy of it in their list. */
    private static NvApp findCopiedGame(List<NvApp> apps) {
        for (NvApp copy : apps) {
            if (copy.isRunningGame()) {
                for (NvApp app : apps) {
                    if (app != copy && app.getPlainName().equals(copy.getPlainName())) {
                        return app;
                    }
                }
            }
        }
        return null;
    }
}
