package com.limelight.touchlayout;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Finds places for controls, so that whoever describes a layout only has to say what a button is for. The
 * places are the ones that mobile games use: moving on the left, the skills around the right thumb and
 * everything else at the top. Nothing lies on top of something else.
 */
final class LayoutArranger {
    private static final String SKILL_PLACES = "main in1 in2 in3 in4 out2 out3 out4 out5 out1";
    private static final String TOP_PLACES = "top1 top6 top7 top2 top4 top5";
    private static final String LEFT_PLACES = "left1 left2 left3 left4 left5 left6 left7 left8 left9";

    private static final int WHITE = 0xFFFFFFFF;
    private static final int GREEN = 0xFF7BD15A;
    private static final int RED = 0xFFF0625D;
    private static final int BLUE = 0xFF5AA9F0;
    private static final int GOLD = 0xFFE8B866;

    /** What a control is for. */
    enum Role {
        attack(SKILL_PLACES, "sword-cross", 0),
        skill(SKILL_PLACES, null, 0),
        interact("out1 far1", null, GREEN),
        dodge("dodge", "run-fast", RED),
        life("flask1 flask2", "heart", RED),
        mana("flask2 flask1", "water", BLUE),
        inventory("top2 " + TOP_PLACES, "bag-personal", GOLD),
        map(TOP_PLACES, "map", GOLD),
        portal("top6 " + TOP_PLACES, "home", GOLD),
        quest("top7 " + TOP_PLACES, "book-open-variant", GOLD),
        weapons("top4 " + TOP_PLACES, "swap-horizontal-bold", GOLD),
        other(TOP_PLACES, null, 0),
        /** For keys that nobody has asked for. */
        rest("", null, 0),
        move("", null, 0),
        camera("", null, 0);

        private final String[] places;
        private final String glyph;
        /** 0 for the usual colour of the key. */
        private final int color;

        Role(String places, String glyph, int color) {
            this.places = (places + " " + LEFT_PLACES + " " + TOP_PLACES).trim().split(" ");
            this.glyph = glyph;
            this.color = color;
        }

        boolean isSkill() {
            return this == attack || this == skill;
        }
    }

    /** Which keys to add when somebody has only described some of them. */
    enum Fill { path_of_exile_2, gamepad, gamepad_camera }

    private static final class Place {
        final int anchorX, anchorY;
        final float x, y, size;

        Place(int anchorX, int anchorY, double x, double y, double size) {
            this.anchorX = anchorX;
            this.anchorY = anchorY;
            this.x = (float) x;
            this.y = (float) y;
            this.size = (float) size;
        }
    }

    private static final Map<String, Place> PLACES = new HashMap<>();

    static {
        // Two arcs around the large button, measured in short sides of the screen from the lower right corner
        PLACES.put("main", new Place(1, 1, -0.24, -0.23, 0.25));
        for (int i = 0; i < 4; i++) {
            PLACES.put("in" + (i + 1), onArc(0.30, 176 - 37 * i, 0.175));
        }
        for (int i = 0; i < 5; i++) {
            PLACES.put("out" + (i + 1), onArc(0.475, 178 - 22 * i, 0.14));
        }
        PLACES.put("far1", onArc(0.64, 178, 0.14));
        PLACES.put("dodge", new Place(1, 1, -0.47, -0.09, 0.15));
        PLACES.put("flask1", new Place(1, 1, -0.775, -0.08, 0.125));
        PLACES.put("flask2", new Place(1, 1, -0.63, -0.08, 0.125));
        for (int i = 0; i < 7; i++) { // the third one is where the button for the menu page is
            PLACES.put("top" + (i + 1), new Place(1, -1, -0.085 - 0.14 * (i % 5), i < 5 ? 0.085 : 0.235, 0.12));
        }
        double[][] left = {{1, 0}, {2, 0}, {3, 0}, {0, 1}, {1, 1}, {2, 1}, {3, 1}, {4, 0}, {4, 1}};
        for (int i = 0; i < left.length; i++) { // the button for the panel is in the corner
            PLACES.put("left" + (i + 1), new Place(-1, -1, 0.085 + 0.14 * left[i][0], 0.085 + 0.15 * left[i][1], 0.12));
        }
    }

    private static Place onArc(double radius, double degrees, double size) {
        double angle = Math.toRadians(degrees);
        return new Place(1, 1, -0.24 + radius * Math.cos(angle), -0.23 - radius * Math.sin(angle), size);
    }

    /** What the keys do in Path of Exile 2 unless the player has changed it. */
    private static final Map<String, Role> POE2_KEYS = new LinkedHashMap<>();
    private static final Map<String, Role> GAMEPAD_KEYS = new LinkedHashMap<>();
    private static final List<String> POE2_SECOND_SET = Arrays.asList("pad:a", "pad:x", "pad:y", "pad:rb", "pad:rt");
    private static final String POE2_MODIFIER = "pad:lt";
    /** In the order in which they get their places. */
    private static final String[] KEYS = {"pad:rb", "pad:rt", "pad:x", "pad:y", "pad:a", "pad:b", "pad:left", "pad:right",
            "pad:menu", "pad:down", "pad:lt", "pad:lb", "pad:view", "pad:l3", "pad:r3", "pad:up"};

    static {
        POE2_KEYS.put("pad:rb", Role.attack);
        for (String key : new String[]{"pad:rt", "pad:x", "pad:y"}) {
            POE2_KEYS.put(key, Role.skill);
        }
        POE2_KEYS.put("pad:a", Role.interact);
        POE2_KEYS.put("pad:b", Role.dodge);
        POE2_KEYS.put("pad:left", Role.life);
        POE2_KEYS.put("pad:right", Role.mana);
        POE2_KEYS.put("pad:down", Role.map);
        POE2_KEYS.put("pad:menu", Role.inventory);
        for (String key : new String[]{"pad:rb", "pad:rt", "pad:x", "pad:y", "pad:a", "pad:b", "pad:lt", "pad:lb"}) {
            GAMEPAD_KEYS.put(key, Role.skill);
        }
    }

    /** Buttons may touch each other a little. The user would not notice it. */
    private static final float TOLERANCE = 0.015f;
    private static final float DISTANCE = 0.006f;
    private static final float SEARCH_STEP = 0.02f;
    private static final int PUSHES = 60;

    private final LayoutGeometry geometry;

    LayoutArranger(LayoutGeometry geometry) {
        this.geometry = geometry;
    }

    // Looks

    /** The role of a control that was described without one. */
    static Role guess(TouchElement e) {
        return e.isStick() ? e.rightStick ? Role.camera : Role.move : e.aims() ? Role.skill : Role.other;
    }

    /**
     * Gives a new control the usual look and reaction for its role.
     *
     * @param aiming whether skills are aimed by dragging, as in games that are seen from above
     */
    static void prepare(TouchElement e, Role role, boolean aiming) {
        if (role == Role.move || role == Role.camera) {
            e.type = TouchElement.Type.stick;
            e.rightStick = role == Role.camera;
            e.floating = true;
            e.sensitivity = role == Role.move ? 1.6f : 1;
            return;
        }
        List<Output> chord = e.chord();
        e.color = role.color != 0 ? role.color : chord.isEmpty() ? WHITE : LayoutPresets.colorOf(chord.get(chord.size() - 1));
        e.icon = role.glyph == null ? null : IconLibrary.GLYPH_PREFIX + role.glyph;
        e.solo = chord.size() > 1 || (aiming && (role.isSkill() || role == Role.dodge));
        if (aiming && role.isSkill()) {
            e.setDrag(TouchElement.Drag.aim_right);
        }
    }

    // Places

    /**
     * Puts a control at the first place for its role that is free.
     *
     * @param ownSize whether the size of the control is to stay
     * @param others  all controls that are at their places already
     */
    void place(TouchElement e, Role role, boolean ownSize, Collection<TouchElement> others) {
        if (e.isStick()) {
            boolean right = e.rightStick;
            e.anchorX = right ? 1 : -1;
            e.anchorY = right ? 0 : 1;
            e.x = right ? -0.5f : 0.42f;
            e.y = right ? -0.15f : -0.38f;
            if (!ownSize) {
                e.w = right ? 0.8f : 0.84f;
                e.h = right ? 0.7f : 0.72f;
            }
            if (!e.floating) { // the area is only for sticks that appear below the finger
                e.w = e.h = Math.min(Math.min(e.w, e.h), 0.4f);
            }
            return;
        }
        if (!placeAt(e, role.places, ownSize, others)) {
            put(e, PLACES.get(role.places[0]), ownSize);
            if (!ownSize) {
                e.w = e.h = Math.min(e.w, 0.14f);
            }
            moveToFreePlace(e, others);
        }
    }

    private boolean placeAt(TouchElement e, String[] places, boolean ownSize, Collection<TouchElement> others) {
        for (String name : places) {
            put(e, PLACES.get(name), ownSize);
            if (isFree(e, others, 0)) {
                return true;
            }
        }
        return false;
    }

    private static void put(TouchElement e, Place place, boolean ownSize) {
        e.anchorX = place.anchorX;
        e.anchorY = place.anchorY;
        e.x = place.x;
        e.y = place.y;
        if (!ownSize) {
            e.w = e.h = place.size;
        }
    }

    private boolean isFree(TouchElement e, Collection<TouchElement> others, float distance) {
        for (TouchElement other : others) {
            if (other != e && meet(e, other) && gap(e, other) < distance * geometry.unit - 0.01f) {
                return false;
            }
        }
        return true;
    }

    /** Whether two controls can be seen at the same time. */
    private static boolean meet(TouchElement a, TouchElement b) {
        return a.page == b.page || a.page == TouchElement.Page.both || b.page == TouchElement.Page.both;
    }

    private static boolean isRound(TouchElement e) {
        return e.isStick() || ((e.shape == TouchElement.Shape.circle || e.shape == TouchElement.Shape.none)
                && Math.abs(e.w - e.h) < 0.001f);
    }

    /** Only the ring of a stick counts. Buttons can be on the rest of the area where it appears. */
    private float halfWidth(TouchElement e) {
        return e.isStick() ? ElementRenderer.stickRadius(e, geometry) : geometry.width(e) / 2;
    }

    private float halfHeight(TouchElement e) {
        return e.isStick() ? ElementRenderer.stickRadius(e, geometry) : geometry.height(e) / 2;
    }

    /** The distance between two controls in pixels. It is negative if one lies on the other. */
    private float gap(TouchElement a, TouchElement b) {
        float x = Math.abs(geometry.centerX(a) - geometry.centerX(b));
        float y = Math.abs(geometry.centerY(a) - geometry.centerY(b));
        if (isRound(a) && isRound(b)) {
            return (float) Math.hypot(x, y) - halfWidth(a) - halfWidth(b);
        }
        x -= halfWidth(a) + halfWidth(b);
        y -= halfHeight(a) + halfHeight(b);
        return x > 0 && y > 0 ? (float) Math.hypot(x, y) : Math.max(x, y);
    }

    /** Moves a control to the nearest place where nothing else is. Returns false if there is none. */
    private boolean moveToFreePlace(TouchElement e, Collection<TouchElement> others) {
        float wantedX = geometry.centerX(e), wantedY = geometry.centerY(e);
        float step = SEARCH_STEP * geometry.unit;
        float bestX = 0, bestY = 0, best = Float.MAX_VALUE;
        for (float y = halfHeight(e); y <= geometry.height - halfHeight(e) + 0.5f; y += step) {
            for (float x = halfWidth(e); x <= geometry.width - halfWidth(e) + 0.5f; x += step) {
                float distance = (float) Math.hypot(x - wantedX, y - wantedY);
                if (distance < best) {
                    geometry.place(e, x, y);
                    if (isFree(e, others, DISTANCE)) {
                        best = distance;
                        bestX = x;
                        bestY = y;
                    }
                }
            }
        }
        boolean found = best < Float.MAX_VALUE;
        geometry.place(e, found ? bestX : wantedX, found ? bestY : wantedY);
        return found;
    }

    /**
     * Moves buttons that lie on something else since they were changed. They are pushed apart first, so that a
     * group keeps its order. What was on top of each other before the change stays so, because the user wants it.
     *
     * @param changed the controls that may be moved
     * @param before  the layout before the change, or null
     * @return the controls that still lie on something
     */
    List<TouchElement> separate(TouchLayout layout, Set<TouchElement> changed, @Nullable TouchLayout before) {
        Map<TouchElement, float[]> wanted = new LinkedHashMap<>();
        for (TouchElement e : changed) {
            if (!e.isStick()) {
                wanted.put(e, new float[]{geometry.centerX(e), geometry.centerY(e)});
            }
        }
        boolean moved = true;
        for (int i = 0; moved && i < PUSHES; i++) {
            moved = false;
            for (TouchElement e : wanted.keySet()) {
                for (TouchElement other : layout.elements) {
                    if (collide(e, other, before)) {
                        push(e, other, wanted.containsKey(other));
                        moved = true;
                    }
                }
            }
        }
        List<TouchElement> remaining = new ArrayList<>();
        for (TouchElement e : wanted.keySet()) {
            boolean collides = false;
            for (TouchElement other : layout.elements) {
                collides |= collide(e, other, before);
            }
            if (collides) {
                geometry.place(e, wanted.get(e)[0], wanted.get(e)[1]);
                if (!moveToFreePlace(e, layout.elements)) {
                    remaining.add(e);
                }
            }
        }
        return remaining;
    }

    private boolean collide(TouchElement e, TouchElement other, @Nullable TouchLayout before) {
        if (e == other || !meet(e, other) || gap(e, other) >= -TOLERANCE * geometry.unit) {
            return false;
        }
        TouchElement old = before == null ? null : before.find(e.id);
        TouchElement oldOther = before == null ? null : before.find(other.id);
        return old == null || oldOther == null || !meet(old, oldOther)
                || gap(e, other) < Math.min(0, gap(old, oldOther)) - 0.002f * geometry.unit;
    }

    private void push(TouchElement e, TouchElement other, boolean both) {
        float x = geometry.centerX(e) - geometry.centerX(other), y = geometry.centerY(e) - geometry.centerY(other);
        if (!isRound(e) || !isRound(other)) { // along the shorter way
            if (Math.abs(x) - halfWidth(e) - halfWidth(other) > Math.abs(y) - halfHeight(e) - halfHeight(other)) {
                y = 0;
            } else {
                x = 0;
            }
        }
        float length = (float) Math.hypot(x, y);
        if (length < 1) {
            y = -1;
            length = 1;
        }
        float distance = (DISTANCE * geometry.unit - gap(e, other)) * (both ? 0.5f : 1) / length;
        geometry.place(e, geometry.centerX(e) + x * distance, geometry.centerY(e) + y * distance);
        if (both) {
            geometry.place(other, geometry.centerX(other) - x * distance, geometry.centerY(other) - y * distance);
        }
    }

    // Keys that nobody has mentioned

    /** Adds a stick for moving, and one for the camera if the game needs it. */
    void addSticks(TouchLayout layout, Fill fill) {
        boolean move = false, camera = fill != Fill.gamepad_camera;
        for (TouchElement e : layout.elements) {
            move |= e.isStick() && !e.rightStick;
            camera |= e.isStick() && e.rightStick;
        }
        for (Role role : new Role[]{move ? null : Role.move, camera ? null : Role.camera}) {
            if (role != null) {
                TouchElement stick = new TouchElement();
                prepare(stick, role, false);
                place(stick, role, false, layout.elements);
                layout.elements.add(0, stick);
            }
        }
    }

    /**
     * Adds the keys of a gamepad that are missing, with their usual functions.
     *
     * @param described the roles that the layout has already
     * @return the new buttons
     */
    List<TouchElement> addKeys(TouchLayout layout, Fill fill, Collection<Role> described) {
        boolean poe2 = fill == Fill.path_of_exile_2;
        Set<Set<String>> used = new HashSet<>();
        for (TouchElement e : layout.elements) {
            if (e.isOn(false)) {
                used.add(new HashSet<>(e.outputs));
            }
        }
        boolean secondSet = poe2 && !used.contains(new HashSet<>(Arrays.asList(POE2_MODIFIER)));
        List<TouchElement> added = new ArrayList<>();
        List<String> rest = new ArrayList<>();
        for (String key : KEYS) {
            if (used.contains(new HashSet<>(Arrays.asList(key))) || (secondSet && key.equals(POE2_MODIFIER))) {
                continue;
            }
            Role role = (poe2 ? POE2_KEYS : GAMEPAD_KEYS).get(key);
            if (role == Role.attack && described.contains(role)) {
                role = Role.skill;
            }
            if (role == null || (role != Role.skill && described.contains(role))) {
                rest.add(key); // the function is on another key
            } else {
                added.add(add(layout, role, poe2, key));
            }
        }
        for (String key : rest) {
            TouchElement e = add(layout, Role.rest, poe2, key);
            e.icon = key.equals("pad:view") ? "glyph:microsoft-xbox-controller-view"
                    : key.equals("pad:menu") ? "glyph:microsoft-xbox-controller-menu" : null;
            added.add(e);
        }
        for (String key : secondSet ? POE2_SECOND_SET : new ArrayList<String>()) {
            if (!used.contains(new HashSet<>(Arrays.asList(POE2_MODIFIER, key)))) {
                TouchElement e = create(Role.skill, true, POE2_MODIFIER, key);
                if (placeAt(e, SKILL_PLACES.split(" "), false, layout.elements)) { // only if there is space around the thumb
                    layout.elements.add(e);
                    added.add(e);
                }
            }
        }
        return added;
    }

    private static TouchElement create(Role role, boolean aiming, String... keys) {
        TouchElement e = new TouchElement();
        e.outputs.addAll(Arrays.asList(keys));
        prepare(e, role, aiming);
        return e;
    }

    private TouchElement add(TouchLayout layout, Role role, boolean aiming, String key) {
        TouchElement e = create(role, aiming, key);
        place(e, role, false, layout.elements);
        layout.elements.add(e);
        return e;
    }
}
