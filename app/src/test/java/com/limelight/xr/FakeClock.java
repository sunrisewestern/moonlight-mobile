package com.limelight.xr;

import com.limelight.touchlayout.Clock;

import java.util.ArrayList;
import java.util.List;

/** A clock that only moves when a test says so. */
final class FakeClock implements Clock {
    private static final class Task {
        final long time;
        final Runnable run;

        Task(long time, Runnable run) {
            this.time = time;
            this.run = run;
        }
    }

    private final List<Task> tasks = new ArrayList<>();
    private long now;

    @Override
    public long now() {
        return now;
    }

    @Override
    public void post(Runnable task, long delayMs) {
        tasks.add(new Task(now + delayMs, task));
    }

    @Override
    public void cancel(Runnable task) {
        tasks.removeIf(candidate -> candidate.run == task);
    }

    void advance(long milliseconds) {
        long end = now + milliseconds;
        while (true) {
            Task next = null;
            for (Task task : tasks) {
                if (task.time <= end && (next == null || task.time < next.time)) {
                    next = task;
                }
            }
            if (next == null) {
                break;
            }
            tasks.remove(next);
            now = Math.max(now, next.time);
            next.run.run();
        }
        now = end;
    }
}
