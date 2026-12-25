package com.limelight.touchlayout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * One control on the screen. Every control is independent, so a D-pad is four separate buttons that
 * can be placed, sized, drawn and mapped on their own.
 */
public class TouchElement implements Cloneable {
    public enum Type { button, stick }

    public enum Shape { circle, round, square, none }

    /**
     * When a button acts: while held, latched on and off, once when the finger lifts, or while held
     * but not before dragging has given it a direction (see {@link #aimWaitMs}).
     */
    public enum Trigger { hold, toggle, release, aim }

    /** What dragging a finger off a button does. */
    public enum Drag { none, aim_right, aim_left, slide }

    /** On which page of the layout the control is shown. */
    public enum Page { combat, menu, both }

    public static final float MIN_SIZE = 0.05f;
    public static final float MAX_SIZE = 1.6f;
    /** Value of {@link #aimWaitMs} for a button that is never used before the finger has chosen or left. */
    public static final int AIM_WAIT_FOREVER = 0;
    public static final int MIN_AIM_WAIT_MS = 200;
    public static final int MAX_AIM_WAIT_MS = 1500;

    public String id = newId();
    public Type type = Type.button;
    public Page page = Page.combat;

    // Position of the centre, relative to an edge or the middle of the screen (-1, 0 or 1 on each
    // axis). Distances and sizes are fractions of LayoutGeometry.unit, usually the screen's short
    // side, so a layout keeps its proportions and stays attached to the edges on other screens.
    public int anchorX;
    public int anchorY;
    public float x;
    public float y;
    public float w = 0.15f;
    public float h = 0.15f;

    public String label = "";
    /** Null, "glyph:name" for a built-in icon or "img:hash" for the user's own picture. */
    public String icon;
    /** Icon size relative to the button, or 0 to choose a suitable size. */
    public float iconScale;
    public Shape shape = Shape.circle;
    public int color = 0xFFFFFFFF;
    public float opacity = 1f;

    // Buttons
    public List<String> outputs = new ArrayList<>();
    public Trigger trigger = Trigger.hold;
    public Drag drag = Drag.none;
    /** Pause between the buttons of a combination, so that games see the modifier first. */
    public int chordDelayMs = 30;
    /** Lets go of combinations held by other fingers while this button is used. */
    public boolean solo;
    /**
     * How long a finger has to rest on a button with {@link Trigger#aim} until the button is used
     * without a direction, so that it can be held as well.
     */
    public int aimWaitMs = 500;

    // Sticks
    public boolean rightStick;
    /** A floating stick is centred wherever the finger lands inside the element's area. */
    public boolean floating;
    /** The centre of a floating stick follows a finger that moves too far away. */
    public boolean follow = true;
    public float deadzone = 0.08f;
    public List<String> doubleTap = new ArrayList<>();

    // Sticks and buttons that aim
    public float sensitivity = 1f;
    /** Finger distance for full deflection when there is no fixed ring, in short sides. */
    public float travel = 0.13f;

    public static String newId() {
        return UUID.randomUUID().toString().substring(0, 13);
    }

    public boolean isStick() {
        return type == Type.stick;
    }

    /** Whether dragging a finger off this button moves a stick of the gamepad. */
    public boolean aims() {
        return drag == Drag.aim_right || drag == Drag.aim_left;
    }

    /** Changes when the button acts. It can only wait for a direction if dragging chooses one. */
    void setTrigger(Trigger trigger) {
        this.trigger = trigger;
        if (trigger == Trigger.aim && !aims()) {
            drag = Drag.aim_right;
        }
    }

    /** Changes what dragging does. A button that is aimed from now on waits for its direction. */
    void setDrag(Drag drag) {
        boolean aimed = aims();
        this.drag = drag;
        if (trigger == Trigger.aim && !aims()) {
            trigger = Trigger.hold;
        } else if (trigger == Trigger.hold && aims() && !aimed) {
            trigger = Trigger.aim;
        }
    }

    public boolean isOn(boolean menuPage) {
        return page == Page.both || (page == Page.menu) == menuPage;
    }

    /** The outputs in the order in which they have to be pressed. Unknown codes are skipped. */
    public List<Output> chord() {
        return parse(outputs);
    }

    static List<Output> parse(List<String> codes) {
        List<Output> result = new ArrayList<>();
        for (String code : codes) {
            Output output = Output.parse(code);
            if (output != null && !result.contains(output)) {
                result.add(output);
            }
        }
        Output.sortForChord(result);
        return result;
    }

    public void setOutputs(Output... chosen) {
        outputs = new ArrayList<>();
        List<Output> sorted = new ArrayList<>();
        Collections.addAll(sorted, chosen);
        Output.sortForChord(sorted);
        for (Output output : sorted) {
            outputs.add(output.code);
        }
    }

    /** Key names for display, such as "LT+X". Empty for app functions. */
    public String keyNames() {
        if (isStick()) {
            return rightStick ? "RS" : "LS";
        }
        StringBuilder names = new StringBuilder();
        for (Output output : chord()) {
            if (!output.name.isEmpty()) {
                names.append(names.length() == 0 ? "" : "+").append(output.name);
            }
        }
        return names.toString();
    }

    public TouchElement copy() {
        try {
            TouchElement copy = (TouchElement) clone();
            copy.outputs = new ArrayList<>(outputs);
            copy.doubleTap = new ArrayList<>(doubleTap);
            return copy;
        } catch (CloneNotSupportedException e) {
            throw new AssertionError(e);
        }
    }

    /** Repairs values that a damaged or hand-written file may contain. */
    void sanitize() {
        if (id == null || id.isEmpty()) id = newId();
        if (type == null) type = Type.button;
        if (page == null) page = Page.combat;
        if (shape == null) shape = Shape.circle;
        if (trigger == null) trigger = Trigger.hold;
        if (drag == null) drag = Drag.none;
        if (trigger == Trigger.aim && !aims()) trigger = Trigger.hold;
        if (label == null) label = "";
        outputs = withoutNulls(outputs);
        doubleTap = withoutNulls(doubleTap);
        anchorX = Integer.signum(anchorX);
        anchorY = Integer.signum(anchorY);
        x = clamp(x, -4, 4, 0);
        y = clamp(y, -4, 4, 0);
        w = clamp(w, MIN_SIZE, MAX_SIZE, 0.15f);
        h = clamp(h, MIN_SIZE, MAX_SIZE, 0.15f);
        iconScale = clamp(iconScale, 0, 1.5f, 0);
        opacity = clamp(opacity, 0, 1, 1);
        deadzone = clamp(deadzone, 0, 0.6f, 0.08f);
        sensitivity = clamp(sensitivity, 0.3f, 4, 1);
        travel = clamp(travel, 0.04f, 0.5f, 0.13f);
        chordDelayMs = Math.max(0, Math.min(200, chordDelayMs));
        if (aimWaitMs != AIM_WAIT_FOREVER) {
            aimWaitMs = Math.max(MIN_AIM_WAIT_MS, Math.min(MAX_AIM_WAIT_MS, aimWaitMs));
        }
    }

    private static List<String> withoutNulls(List<String> list) {
        List<String> result = new ArrayList<>();
        if (list != null) {
            for (String item : list) {
                if (item != null) result.add(item);
            }
        }
        return result;
    }

    static float clamp(float value, float min, float max, float fallback) {
        return Float.isNaN(value) ? fallback : Math.max(min, Math.min(max, value));
    }
}
