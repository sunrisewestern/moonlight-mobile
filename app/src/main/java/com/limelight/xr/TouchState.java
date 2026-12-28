package com.limelight.xr;

/**
 * What the headset reports in each frame, as positions in one array. The same numbers are in
 * jni/xr/xr.c. Up and right are positive, buttons are 0 or 1, triggers and grips anything between.
 */
final class TouchState {
    static final int LEFT_X = 0;
    static final int LEFT_Y = 1;
    static final int RIGHT_X = 2;
    static final int RIGHT_Y = 3;
    static final int LEFT_TRIGGER = 4;
    static final int RIGHT_TRIGGER = 5;
    static final int LEFT_GRIP = 6;
    static final int RIGHT_GRIP = 7;
    static final int A = 8;
    static final int B = 9;
    static final int X = 10;
    static final int Y = 11;
    static final int MENU = 12;
    static final int LEFT_STICK = 13;
    static final int RIGHT_STICK = 14;
    /** Whether the position of the head is known. */
    static final int HEAD_KNOWN = 15;
    /** Position in metres and orientation as a quaternion (x, y, z, w). */
    static final int HEAD = 16;
    static final int SIZE = 23;

    private static final float STICK_DEAD_ZONE = 0.1f;

    private TouchState() {
    }

    /** A stick without its dead zone, inside of a circle with radius 1. */
    static float[] stick(float[] state, boolean right) {
        float x = state[right ? RIGHT_X : LEFT_X];
        float y = state[right ? RIGHT_Y : LEFT_Y];
        float length = (float) Math.hypot(x, y);
        if (length <= STICK_DEAD_ZONE) {
            return new float[2];
        }
        float scaled = Math.min(1, (length - STICK_DEAD_ZONE) / (1 - STICK_DEAD_ZONE));
        return new float[]{x / length * scaled, y / length * scaled};
    }
}
