package com.limelight.touchlayout;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.SeekBar;
import android.widget.TextView;

import org.robolectric.Robolectric;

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

    /** The clickable view with this text or description that lies on top. */
    static View find(View view, String text) {
        if (view.isClickable() && (text.contentEquals(view.getContentDescription() == null ? "" : view.getContentDescription())
                || (view instanceof TextView && text.contentEquals(((TextView) view).getText())))) {
            return view;
        }
        if (view instanceof ViewGroup) {
            for (int i = ((ViewGroup) view).getChildCount() - 1; i >= 0; i--) {
                View found = find(((ViewGroup) view).getChildAt(i), text);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** Whether this text is somewhere in the view. */
    static boolean shows(View view, String text) {
        if (view instanceof TextView && ((TextView) view).getText().toString().contains(text)) {
            return true;
        }
        if (view instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
                if (shows(((ViewGroup) view).getChildAt(i), text)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The slider with this description, or null. */
    static SeekBar findSlider(View view, String description) {
        if (view instanceof SeekBar && description.contentEquals(String.valueOf(view.getContentDescription()))) {
            return (SeekBar) view;
        }
        SeekBar found = null;
        if (view instanceof ViewGroup) {
            for (int i = 0; found == null && i < ((ViewGroup) view).getChildCount(); i++) {
                found = findSlider(((ViewGroup) view).getChildAt(i), description);
            }
        }
        return found;
    }

    /** The first view of this kind, or null. */
    static <T extends View> T find(View view, Class<T> type) {
        if (type.isInstance(view)) {
            return type.cast(view);
        }
        if (view instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
                T found = find(((ViewGroup) view).getChildAt(i), type);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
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

    /** Puts a view on the screen. Views that are not in a window do not run what is posted to them. */
    static void show(View view, int width, int height) {
        if (view.getParent() == null) {
            Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
            activity.setContentView(view, new ViewGroup.LayoutParams(width, height));
        } else {
            view.getLayoutParams().width = width;
            view.getLayoutParams().height = height;
            view.requestLayout();
        }
        layOut(view, width, height);
        assertTrue("It has to be in a window", view.isAttachedToWindow());
        assertEquals(width, view.getWidth());
        assertEquals(height, view.getHeight());
    }
}
