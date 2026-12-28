package com.limelight.xr;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.view.Surface;

import com.limelight.LimeLog;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Runs the immersive view on a thread of its own: it shows the stream and the panel, and reports what
 * the controllers do. Except for {@link Listener#onStopping()}, everything is reported to the main thread.
 */
final class XrSession {
    interface Listener {
        /** The headset shows the surface from now on. This happens again when it was taken off for a while. */
        void onRunning(Surface stream);

        /**
         * The headset is about to stop showing the surface, and nothing may draw on it when this returns.
         * Called on the thread of the session, which must not wait for the main thread here.
         */
        void onStopping();

        void onFocus(boolean focused);

        /** Called for every frame. Without the focus, only the position of the head is known. */
        void onInput(float[] state);

        void onRecentred();

        /** The view could not be started. Nothing else is reported after this. */
        void onFailed(String reason);

        /** The user has closed the view with the menu of the system, or has started something else. */
        void onClosed();
    }

    interface DriverFactory {
        XrDriver create();
    }

    /** How long the headset may take to end a session that is closed. */
    private static final long EXIT_TIMEOUT_MS = 1500;
    /** A process can only have one session. The next one waits for the end of the last. */
    private static final Object ONE_AT_A_TIME = new Object();

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Activity activity;
    private final DriverFactory drivers;
    private final Listener listener;
    /** The width, height and frame rate of the next stream, if it differs from the one before. */
    private final AtomicReference<float[]> newFormat = new AtomicReference<>();
    private final AtomicReference<Bitmap> panel = new AtomicReference<>();
    private volatile float[] layers = new float[Placement.LAYERS * Placement.LAYER_SIZE];
    private volatile float leftRumble;
    private volatile float rightRumble;
    private volatile boolean closing;
    private volatile boolean running;
    private Thread thread;

    XrSession(Activity activity, DriverFactory drivers, int width, int height, float fps, Listener listener) {
        this.activity = activity;
        this.drivers = drivers;
        this.listener = listener;
        setFormat(width, height, fps);
    }

    /** Replaces the surface: {@link Listener#onStopping()} and {@link Listener#onRunning} follow. */
    void setFormat(int width, int height, float fps) {
        running = false;
        newFormat.set(new float[]{width, height, fps});
    }

    void start() {
        thread = new Thread(this::run, "XR");
        thread.start();
    }

    /** Whether the surface may be used now. This becomes false before {@link Listener#onStopping()}. */
    boolean isRunning() {
        return running;
    }

    /** See {@link Placement#layers}. */
    void setLayers(float[] layers) {
        this.layers = layers;
    }

    void showPanel(Bitmap picture) {
        panel.set(picture);
    }

    /** Vibrates the controllers with strengths from 0 to 1 until the next call. */
    void setRumble(float left, float right) {
        leftRumble = left;
        rightRumble = right;
    }

    /** Ends the session in the background. Nothing is reported to the main thread any more. */
    void close() {
        closing = true;
    }

    /** For tests. */
    void join() throws InterruptedException {
        if (thread != null) {
            thread.join();
        }
    }

    private void post(Runnable task) {
        main.post(() -> {
            if (!closing) {
                task.run();
            }
        });
    }

    private void run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY);
        synchronized (ONE_AT_A_TIME) {
            if (closing) {
                return;
            }
            XrDriver driver;
            try {
                driver = drivers.create();
            } catch (UnsatisfiedLinkError e) {
                LimeLog.severe("XR: " + e);
                post(() -> listener.onFailed(String.valueOf(e.getMessage())));
                return;
            }
            try {
                if (driver.create(activity)) {
                    loop(driver);
                } else {
                    fail(driver);
                }
            } finally {
                driver.destroy();
                LimeLog.info("XR: closed");
            }
        }
    }

    private void fail(XrDriver driver) {
        String reason = driver.error();
        LimeLog.severe("XR: the immersive view is not available: " + reason);
        post(() -> listener.onFailed(reason));
    }

    private static Surface createStream(XrDriver driver, float[] format) {
        float rate = pickRefreshRate(driver.refreshRates(), format[2]);
        if (rate > 0) {
            LimeLog.info("XR: " + format[2] + " fps at " + rate + " Hz");
            driver.setRefreshRate(rate);
        }
        return driver.createStream((int) format[0], (int) format[1]);
    }

    private void loop(XrDriver driver) {
        Surface surface = null;
        boolean hasRun = false;
        float[] state = new float[TouchState.SIZE];
        boolean focused = false;
        long exitDeadline = 0;
        while (true) {
            if (closing) {
                if (!running || exitDeadline != 0 && SystemClock.uptimeMillis() > exitDeadline) {
                    break;
                }
                if (exitDeadline == 0) {
                    exitDeadline = SystemClock.uptimeMillis() + EXIT_TIMEOUT_MS;
                    driver.requestExit();
                }
            }
            float[] format = newFormat.getAndSet(null);
            if (format != null) {
                running = false; // it may have been set in the moment in which the format has changed
                if (surface != null) {
                    listener.onStopping();
                    surface.release();
                }
                surface = createStream(driver, format);
                if (surface == null) {
                    fail(driver);
                    break;
                }
            }
            Bitmap picture = hasRun ? panel.getAndSet(null) : null;
            if (picture != null) {
                driver.showPanel(picture);
            }
            int flags = driver.frame(state, layers, leftRumble, rightRumble);

            if ((flags & XrDriver.STOPPING) != 0) {
                LimeLog.info("XR: stopping");
                if (focused) {
                    post(() -> listener.onFocus(false));
                }
                running = focused = false;
                listener.onStopping();
                driver.endSession();
                continue;
            }
            if ((flags & XrDriver.ENDED) != 0) {
                LimeLog.info("XR: ended by the system");
                if (hasRun) {
                    post(listener::onClosed);
                } else {
                    fail(driver);
                }
                break;
            }
            if (!running && (flags & XrDriver.RUNNING) != 0 && newFormat.get() == null) {
                LimeLog.info("XR: running");
                running = hasRun = true;
                Surface stream = surface;
                post(() -> listener.onRunning(stream));
            }
            if ((flags & XrDriver.RECENTRED) != 0) {
                post(listener::onRecentred);
            }
            boolean nowFocused = (flags & XrDriver.FOCUSED) != 0;
            if (nowFocused != focused) {
                LimeLog.info("XR: focused " + nowFocused);
                focused = nowFocused;
                post(() -> listener.onFocus(nowFocused));
            }
            if (running) {
                float[] copy = state.clone();
                post(() -> listener.onInput(copy));
            }
        }
        // Whatever the reason is, the surface goes away now
        running = false;
        listener.onStopping();
        if (surface != null) {
            surface.release();
        }
    }

    /**
     * The lowest rate that shows every frame of the stream equally long. If there is none, the highest
     * one, where the differences are smallest. 0 if the headset does not offer a choice.
     */
    static float pickRefreshRate(float[] rates, float fps) {
        float best = 0;
        float highest = 0;
        for (float rate : rates) {
            highest = Math.max(highest, rate);
            float times = rate / fps;
            // 59.94 fps also belong to 120 Hz
            if (Math.round(times) >= 1 && Math.abs(times - Math.round(times)) < 0.01f * Math.round(times)
                    && (best == 0 || rate < best)) {
                best = rate;
            }
        }
        return best > 0 ? best : highest;
    }
}
