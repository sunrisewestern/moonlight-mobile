package com.limelight.touchlayout;

import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.view.View;

import java.lang.reflect.Field;
import java.util.concurrent.TimeUnit;

/** Helpers for tests that use the app's storage and views. */
final class TestApp {
    interface Condition {
        boolean isMet();
    }

    private TestApp() {
    }

    /** Every test has its own files, but the classes and their static fields stay loaded. */
    static void forgetInstances() {
        for (Class<?> type : new Class<?>[]{LayoutStore.class, IconLibrary.class, SkillCatalog.class}) {
            try {
                Field instance = type.getDeclaredField("instance");
                instance.setAccessible(true);
                instance.set(null, null);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }
    }

    static void runMainThread(long milliseconds) {
        shadowOf(Looper.getMainLooper()).idleFor(milliseconds, TimeUnit.MILLISECONDS);
    }

    /** Waits for work on other threads that reports to the main thread. */
    static void waitUntil(Condition condition) {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (!condition.isMet() && System.nanoTime() < end) {
            shadowOf(Looper.getMainLooper()).idle();
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        }
        assertTrue("Nothing happened", condition.isMet());
    }

    /** Lets a view and its children take their places as they would on a screen of this size. */
    static void layOut(View view, int width, int height) {
        for (int pass = 0; pass < 3; pass++) { // the first ones add views
            view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            view.layout(0, 0, width, height);
            shadowOf(Looper.getMainLooper()).idle();
        }
    }
}
