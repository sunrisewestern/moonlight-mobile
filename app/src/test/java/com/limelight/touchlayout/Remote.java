package com.limelight.touchlayout;

import android.graphics.Rect;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;

import androidx.test.platform.app.InstrumentationRegistry;

/** The remote control of a TV. */
final class Remote {
    private Remote() {
    }

    /** Without this, buttons cannot be selected with the arrow keys. */
    static void pickUp() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
    }

    /** Presses keys. If no view wants an arrow key, it moves the selection as in ViewRootImpl. */
    static void press(View root, int... keys) {
        for (int key : keys) {
            if (!send(root, KeyEvent.ACTION_DOWN, key)) {
                move(root, key);
            }
            send(root, KeyEvent.ACTION_UP, key);
            TestApp.runMainThread(300);
        }
    }

    private static boolean send(View root, int action, int key) {
        long now = SystemClock.uptimeMillis();
        return root.dispatchKeyEvent(new KeyEvent(now, now, action, key, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0,
                InputDevice.SOURCE_DPAD | InputDevice.SOURCE_KEYBOARD));
    }

    private static void move(View root, int key) {
        int direction = key == KeyEvent.KEYCODE_DPAD_UP ? View.FOCUS_UP : key == KeyEvent.KEYCODE_DPAD_DOWN ? View.FOCUS_DOWN
                : key == KeyEvent.KEYCODE_DPAD_LEFT ? View.FOCUS_LEFT : key == KeyEvent.KEYCODE_DPAD_RIGHT ? View.FOCUS_RIGHT : 0;
        View focused = root.findFocus();
        if (direction == 0) {
            return;
        }
        if (focused == null) {
            root.restoreDefaultFocus();
            return;
        }
        View next = focused.focusSearch(direction);
        if (next != null && next != focused) {
            Rect place = new Rect();
            focused.getFocusedRect(place);
            ((ViewGroup) root).offsetDescendantRectToMyCoords(focused, place);
            ((ViewGroup) root).offsetRectIntoDescendantCoords(next, place);
            next.requestFocus(direction, place);
        }
    }
}
