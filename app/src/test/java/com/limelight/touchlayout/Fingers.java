package com.limelight.touchlayout;

import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;

import java.util.Map;
import java.util.TreeMap;

/** Touches a view with several fingers, the way Android reports them. */
final class Fingers {
    private final View view;
    private final Map<Integer, float[]> positions = new TreeMap<>();
    private long downTime;
    int toolType = MotionEvent.TOOL_TYPE_FINGER;

    Fingers(View view) {
        this.view = view;
    }

    void down(int id, float x, float y) {
        positions.put(id, new float[]{x, y});
        if (positions.size() == 1) {
            downTime = SystemClock.uptimeMillis();
            send(MotionEvent.ACTION_DOWN);
        } else {
            send(MotionEvent.ACTION_POINTER_DOWN | indexOf(id) << MotionEvent.ACTION_POINTER_INDEX_SHIFT);
        }
    }

    void move(int id, float x, float y) {
        positions.put(id, new float[]{x, y});
        send(MotionEvent.ACTION_MOVE);
    }

    void up(int id) {
        send(positions.size() == 1 ? MotionEvent.ACTION_UP
                : MotionEvent.ACTION_POINTER_UP | indexOf(id) << MotionEvent.ACTION_POINTER_INDEX_SHIFT);
        positions.remove(id);
    }

    void tap(float x, float y) {
        down(0, x, y);
        up(0);
    }

    private int indexOf(int id) {
        int index = 0;
        for (int other : positions.keySet()) {
            if (other == id) {
                return index;
            }
            index++;
        }
        throw new IllegalArgumentException("Finger " + id + " is not down");
    }

    private void send(int action) {
        int count = positions.size();
        MotionEvent.PointerProperties[] properties = new MotionEvent.PointerProperties[count];
        MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[count];
        int index = 0;
        for (Map.Entry<Integer, float[]> finger : positions.entrySet()) {
            properties[index] = new MotionEvent.PointerProperties();
            properties[index].id = finger.getKey();
            properties[index].toolType = toolType;
            coords[index] = new MotionEvent.PointerCoords();
            coords[index].x = finger.getValue()[0];
            coords[index].y = finger.getValue()[1];
            coords[index].pressure = 1;
            coords[index].size = 1;
            index++;
        }
        MotionEvent event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, count, properties, coords,
                0, 0, 1, 1, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
        view.dispatchTouchEvent(event);
        event.recycle();
        shadowOf(Looper.getMainLooper()).idle();
    }
}
