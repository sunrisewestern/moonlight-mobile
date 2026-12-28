package com.limelight.xr;

/** Operates the panel with sticks and buttons. A stick that is held repeats its step. */
final class PanelInput {
    private static final float STICK_ON = 0.6f;
    private static final float STICK_OFF = 0.4f;
    private static final long FIRST_REPEAT_MS = 450;
    private static final long REPEAT_MS = 130;

    interface Listener {
        void onMove(int steps);

        void onChange(int steps);

        void onClick();

        void onBack();
    }

    private final Listener listener;
    private int directionX;
    private int directionY;
    private long nextRepeat;
    private boolean clickHeld = true;
    private boolean backHeld = true;
    private boolean stickHeld = true;

    PanelInput(Listener listener) {
        this.listener = listener;
    }

    /** Whatever is held at this moment has to be let go before it counts. */
    void reset() {
        clickHeld = backHeld = stickHeld = true;
        directionX = directionY = 0;
    }

    void update(float x, float y, boolean click, boolean back, long now) {
        float threshold = directionX != 0 || directionY != 0 || stickHeld ? STICK_OFF : STICK_ON;
        int newX = 0;
        int newY = 0;
        if (Math.max(Math.abs(x), Math.abs(y)) >= threshold) {
            if (Math.abs(x) > Math.abs(y)) {
                newX = x > 0 ? 1 : -1;
            } else {
                newY = y > 0 ? 1 : -1;
            }
        } else {
            stickHeld = false;
        }
        if (!stickHeld) {
            boolean isNew = newX != directionX || newY != directionY;
            directionX = newX;
            directionY = newY;
            if ((newX != 0 || newY != 0) && (isNew || now >= nextRepeat)) {
                nextRepeat = now + (isNew ? FIRST_REPEAT_MS : REPEAT_MS);
                if (newX != 0) {
                    listener.onChange(newX);
                } else {
                    listener.onMove(-newY);
                }
            }
        }
        // One button at most, because it can replace the panel
        boolean clicked = click && !clickHeld;
        boolean wentBack = back && !backHeld;
        clickHeld = click;
        backHeld = back;
        if (clicked) {
            listener.onClick();
        } else if (wentBack) {
            listener.onBack();
        }
    }
}
