package com.limelight.touchlayout;

/** Time and delayed tasks on the thread that handles touches. */
public interface Clock {
    long now();

    void post(Runnable task, long delayMs);

    void cancel(Runnable task);
}
