package com.limelight.xr;

import android.content.Context;

import com.limelight.R;

/**
 * A button of the Touch controllers and what it does unless the user changes it: by itself, and while
 * the left grip is held. The defaults are for Path of Exile 2: the right thumb reaches the flasks and
 * the map, so that the left one can go on moving.
 */
enum TouchControl {
    RIGHT_GRIP("right_grip", TouchState.RIGHT_GRIP, R.string.headset_right_grip, "pad:rb", "pad:lb"),
    RIGHT_TRIGGER("right_trigger", TouchState.RIGHT_TRIGGER, R.string.headset_right_trigger, "pad:rt", "pad:rt"),
    LEFT_TRIGGER("left_trigger", TouchState.LEFT_TRIGGER, R.string.headset_left_trigger, "pad:lt", "pad:lt"),
    A("a", TouchState.A, 0, "pad:a", "pad:left"),
    B("b", TouchState.B, 0, "pad:b", "pad:right"),
    X("x", TouchState.X, 0, "pad:x", "pad:down"),
    Y("y", TouchState.Y, 0, "pad:y", "pad:up"),
    MENU("menu", TouchState.MENU, R.string.headset_menu_button, "pad:menu", "pad:view"),
    LEFT_STICK("left_stick", TouchState.LEFT_STICK, R.string.headset_left_stick, "pad:l3", "pad:l3"),
    RIGHT_STICK("right_stick", TouchState.RIGHT_STICK, R.string.headset_right_stick, "pad:r3", "app:game_menu");

    /** Name in the settings. */
    final String key;
    /** Position in {@link TouchState}. */
    final int index;
    private final int label;
    final String normal;
    final String withGrip;

    TouchControl(String key, int index, int label, String normal, String withGrip) {
        this.key = key;
        this.index = index;
        this.label = label;
        this.normal = normal;
        this.withGrip = withGrip;
    }

    String label(Context context) {
        return label == 0 ? name() : context.getString(label);
    }

    boolean isTrigger() {
        return this == LEFT_TRIGGER || this == RIGHT_TRIGGER;
    }
}
