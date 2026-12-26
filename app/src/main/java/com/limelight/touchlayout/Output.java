package com.limelight.touchlayout;

import com.limelight.nvstream.input.ControllerPacket;
import com.limelight.nvstream.input.MouseButtonPacket;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One thing a control can send: a gamepad button, a key, a mouse button and so on.
 * Layouts store outputs as short codes such as "pad:lt" or "key:1b".
 */
public final class Output {
    public enum Kind { PAD_BUTTON, PAD_TRIGGER, PAD_STICK, KEY, MOUSE, WHEEL, APP }

    /** Switches between the combat page and the menu page of a layout. */
    public static final String APP_MENU_PAGE = "app:menu_page";
    /** Opens the panel for switching and editing layouts. */
    public static final String APP_PANEL = "app:panel";
    public static final String APP_KEYBOARD = "app:keyboard";
    public static final String APP_GAME_MENU = "app:game_menu";
    public static final String APP_NEXT_LAYOUT = "app:next_layout";
    /** Hides the other buttons until the next tap. */
    public static final String APP_HIDE = "app:hide";
    /** Makes all controls invisible as long as the finger is down. They go on working. */
    public static final String APP_PEEK = "app:peek";

    private static final Map<String, Output> ALL = new LinkedHashMap<>();

    public final String code;
    public final Kind kind;
    /** Short key name, the same in every language. */
    public final String name;
    /** Button flag, virtual key code, mouse button or wheel direction. */
    public final int value;
    /** For sticks and triggers: whether this is the right one. */
    public final boolean right;
    /** Direction of a stick output. Up is positive Y. */
    public final int x, y;

    private Output(String code, Kind kind, String name, int value, boolean right, int x, int y) {
        this.code = code;
        this.kind = kind;
        this.name = name;
        this.value = value;
        this.right = right;
        this.x = x;
        this.y = y;
    }

    private static void add(String code, Kind kind, String name, int value) {
        ALL.put(code, new Output(code, kind, name, value, false, 0, 0));
    }

    private static void stick(String code, String name, boolean right, int x, int y) {
        ALL.put(code, new Output(code, Kind.PAD_STICK, name, 0, right, x, y));
    }

    private static void key(int vk, String name) {
        add("key:" + Integer.toHexString(vk), Kind.KEY, name, vk);
    }

    static {
        add("pad:a", Kind.PAD_BUTTON, "A", ControllerPacket.A_FLAG);
        add("pad:b", Kind.PAD_BUTTON, "B", ControllerPacket.B_FLAG);
        add("pad:x", Kind.PAD_BUTTON, "X", ControllerPacket.X_FLAG);
        add("pad:y", Kind.PAD_BUTTON, "Y", ControllerPacket.Y_FLAG);
        add("pad:lb", Kind.PAD_BUTTON, "LB", ControllerPacket.LB_FLAG);
        add("pad:rb", Kind.PAD_BUTTON, "RB", ControllerPacket.RB_FLAG);
        ALL.put("pad:lt", new Output("pad:lt", Kind.PAD_TRIGGER, "LT", 0, false, 0, 0));
        ALL.put("pad:rt", new Output("pad:rt", Kind.PAD_TRIGGER, "RT", 0, true, 0, 0));
        add("pad:up", Kind.PAD_BUTTON, "↑", ControllerPacket.UP_FLAG);
        add("pad:down", Kind.PAD_BUTTON, "↓", ControllerPacket.DOWN_FLAG);
        add("pad:left", Kind.PAD_BUTTON, "←", ControllerPacket.LEFT_FLAG);
        add("pad:right", Kind.PAD_BUTTON, "→", ControllerPacket.RIGHT_FLAG);
        add("pad:l3", Kind.PAD_BUTTON, "L3", ControllerPacket.LS_CLK_FLAG);
        add("pad:r3", Kind.PAD_BUTTON, "R3", ControllerPacket.RS_CLK_FLAG);
        add("pad:view", Kind.PAD_BUTTON, "View", ControllerPacket.BACK_FLAG);
        add("pad:menu", Kind.PAD_BUTTON, "Menu", ControllerPacket.PLAY_FLAG);
        add("pad:guide", Kind.PAD_BUTTON, "Guide", ControllerPacket.SPECIAL_BUTTON_FLAG);
        add("pad:touchpad", Kind.PAD_BUTTON, "Touchpad", ControllerPacket.TOUCHPAD_FLAG);
        add("pad:share", Kind.PAD_BUTTON, "Share", ControllerPacket.MISC_FLAG);
        add("pad:p1", Kind.PAD_BUTTON, "P1", ControllerPacket.PADDLE1_FLAG);
        add("pad:p2", Kind.PAD_BUTTON, "P2", ControllerPacket.PADDLE2_FLAG);
        add("pad:p3", Kind.PAD_BUTTON, "P3", ControllerPacket.PADDLE3_FLAG);
        add("pad:p4", Kind.PAD_BUTTON, "P4", ControllerPacket.PADDLE4_FLAG);
        stick("pad:ls_up", "LS↑", false, 0, 1);
        stick("pad:ls_down", "LS↓", false, 0, -1);
        stick("pad:ls_left", "LS←", false, -1, 0);
        stick("pad:ls_right", "LS→", false, 1, 0);
        stick("pad:rs_up", "RS↑", true, 0, 1);
        stick("pad:rs_down", "RS↓", true, 0, -1);
        stick("pad:rs_left", "RS←", true, -1, 0);
        stick("pad:rs_right", "RS→", true, 1, 0);

        // Windows virtual key codes, in keyboard order
        key(0x1B, "Esc");
        for (int i = 1; i <= 12; i++) {
            key(0x6F + i, "F" + i);
        }
        key(0xC0, "`");
        for (char c = '1'; c <= '9'; c++) {
            key(c, String.valueOf(c));
        }
        key('0', "0");
        key(0xBD, "-");
        key(0xBB, "=");
        key(0x08, "Backspace");
        key(0x09, "Tab");
        for (char c : "QWERTYUIOP".toCharArray()) {
            key(c, String.valueOf(c));
        }
        key(0xDB, "[");
        key(0xDD, "]");
        key(0xDC, "\\");
        key(0x14, "Caps");
        for (char c : "ASDFGHJKL".toCharArray()) {
            key(c, String.valueOf(c));
        }
        key(0xBA, ";");
        key(0xDE, "'");
        key(0x0D, "Enter");
        key(0xA0, "Shift");
        for (char c : "ZXCVBNM".toCharArray()) {
            key(c, String.valueOf(c));
        }
        key(0xBC, ",");
        key(0xBE, ".");
        key(0xBF, "/");
        key(0xA2, "Ctrl");
        key(0x5B, "Win");
        key(0xA4, "Alt");
        key(0x20, "Space");
        key(0x26, "Up");
        key(0x28, "Down");
        key(0x25, "Left");
        key(0x27, "Right");
        key(0x2D, "Ins");
        key(0x2E, "Del");
        key(0x24, "Home");
        key(0x23, "End");
        key(0x21, "PgUp");
        key(0x22, "PgDn");
        key(0x2C, "PrtSc");
        for (int i = 0; i <= 9; i++) {
            key(0x60 + i, "Num" + i);
        }
        key(0x6A, "Num*");
        key(0x6B, "Num+");
        key(0x6D, "Num-");
        key(0x6E, "Num.");
        key(0x6F, "Num/");

        add("mouse:left", Kind.MOUSE, "LMB", MouseButtonPacket.BUTTON_LEFT);
        add("mouse:right", Kind.MOUSE, "RMB", MouseButtonPacket.BUTTON_RIGHT);
        add("mouse:middle", Kind.MOUSE, "MMB", MouseButtonPacket.BUTTON_MIDDLE);
        add("mouse:x1", Kind.MOUSE, "MB4", MouseButtonPacket.BUTTON_X1);
        add("mouse:x2", Kind.MOUSE, "MB5", MouseButtonPacket.BUTTON_X2);
        add("wheel:up", Kind.WHEEL, "Wheel↑", 1);
        add("wheel:down", Kind.WHEEL, "Wheel↓", -1);

        add(APP_MENU_PAGE, Kind.APP, "", 0);
        add(APP_PANEL, Kind.APP, "", 0);
        add(APP_KEYBOARD, Kind.APP, "", 0);
        add(APP_GAME_MENU, Kind.APP, "", 0);
        add(APP_NEXT_LAYOUT, Kind.APP, "", 0);
        add(APP_HIDE, Kind.APP, "", 0);
        add(APP_PEEK, Kind.APP, "", 0);
    }

    /** Returns the output for a code, or null if this version does not know it. */
    public static Output parse(String code) {
        return code == null ? null : ALL.get(code);
    }

    public static List<Output> ofKind(Kind... kinds) {
        List<Output> result = new ArrayList<>();
        for (Output output : ALL.values()) {
            for (Kind kind : kinds) {
                if (output.kind == kind) {
                    result.add(output);
                }
            }
        }
        return result;
    }

    /**
     * Where this output belongs in a combination. Modifiers have to be down before the button
     * they change, whatever order the user picked them in.
     */
    private int rank() {
        if (code.equals("pad:lt") || code.equals("pad:lb")) {
            return 0;
        }
        if (kind == Kind.KEY && modifierFlag() != 0) {
            return 0;
        }
        if (code.equals("pad:rt") || code.equals("pad:rb")) {
            return 1;
        }
        return 2;
    }

    /** Whether this normally changes the meaning of other buttons instead of acting by itself. */
    public boolean isModifier() {
        return rank() == 0;
    }

    public static void sortForChord(List<Output> outputs) {
        Collections.sort(outputs, (a, b) -> a.rank() - b.rank());
    }

    /** The modifier bit this key contributes to other keys, or 0. */
    public int modifierFlag() {
        if (kind != Kind.KEY) {
            return 0;
        }
        switch (value) {
            case 0xA0: return 1; // Shift
            case 0xA2: return 2; // Ctrl
            case 0xA4: return 4; // Alt
            case 0x5B: return 8; // Win
            default: return 0;
        }
    }

    @Override
    public String toString() {
        return code;
    }
}
