package com.limelight.touchlayout;

import android.content.Context;
import android.graphics.Bitmap;
import android.text.TextUtils;

import androidx.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.limelight.LimeLog;
import com.limelight.R;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Changes to a layout that somebody else has written down, such as the AI assistant. Positions are percentages of
 * the screen and keys have readable names there, because that is easier to get right than the stored form.
 */
public final class LayoutChanges {
    /** What the changes do. Nothing happens until {@link #apply}. */
    public static final class Plan {
        /** One line for each change. */
        public final List<String> lines = new ArrayList<>();
        /** What is not possible. */
        public final List<String> problems = new ArrayList<>();
        /** The layout as it was and as it will be. */
        private String before;
        private String after;
        /** Skills whose icons still have to be loaded, by the IDs of their buttons. */
        private final Map<String, SkillCatalog.Skill> skills = new LinkedHashMap<>();
        /** For a new layout. */
        private TouchLayout created;
        private String gameName;
    }

    /** Takes back what {@link #apply} has done. */
    public interface Undo {
        /** Returns the layout that has changed, or null if it is gone. */
        @Nullable
        TouchLayout undo();

        /** Whether the layout was changed in other ways since then. */
        boolean losesOtherChanges();
    }

    private static final int SHORT_ID = 8;
    private static final int MAX_ELEMENTS = 200;
    private static final String KEY = "key:";
    private static final String SKILL = "skill:";

    private final Context context;
    private final LayoutStore store;
    private final LayoutGeometry geometry;

    /** @param width, height the size of the screen while a game is streamed */
    public LayoutChanges(Context context, int width, int height) {
        this.context = context;
        this.store = LayoutStore.get(context);
        this.geometry = new LayoutGeometry(Math.max(width, height), Math.min(width, height));
    }

    // Description

    /** Names of everything that a button can send. */
    public static String describeOutputs() {
        List<String> names = new ArrayList<>();
        for (Output output : Output.ofKind(Output.Kind.values())) {
            names.add(readable(output));
        }
        return TextUtils.join(" ", names);
    }

    public static String describeIcons(Context context) {
        return TextUtils.join(" ", IconLibrary.get(context).glyphNames());
    }

    public static boolean hasSkills(Context context) {
        return !SkillCatalog.get(context).skills().isEmpty();
    }

    /** All games and their layouts, one per line. */
    public static String describeGames(Context context) {
        StringBuilder text = new StringBuilder();
        for (TouchGame game : LayoutStore.get(context).library().games) {
            List<String> names = new ArrayList<>();
            for (TouchLayout layout : game.layouts) {
                names.add(layout.name);
            }
            text.append("- ").append(game.name).append(": ").append(TextUtils.join(", ", names)).append('\n');
        }
        return text.toString();
    }

    private static String readable(Output output) {
        return output.kind == Output.Kind.KEY ? KEY + output.name : output.code;
    }

    /** Understands the stored form as well as the readable one. */
    @Nullable
    private static Output parse(String text) {
        Output output = Output.parse(text.trim());
        if (output == null) {
            for (Output candidate : Output.ofKind(Output.Kind.values())) {
                if (readable(candidate).equalsIgnoreCase(text.trim())) {
                    return candidate;
                }
            }
        }
        return output;
    }

    private static JsonArray readable(List<String> codes) {
        JsonArray result = new JsonArray();
        for (String code : codes) {
            Output output = Output.parse(code);
            result.add(output == null ? code : readable(output));
        }
        return result;
    }

    private static double round(float value) {
        return Math.round(value * 100) / 100.0;
    }

    private static String shortId(TouchElement e) {
        return e.id.length() <= SHORT_ID ? e.id : e.id.substring(0, SHORT_ID);
    }

    /** A complete description. Options that have their usual values are left out. */
    public JsonObject describe(TouchLayout layout) {
        JsonObject json = new JsonObject();
        json.addProperty("name", layout.name);
        TouchGame game = store.library().gameOf(layout.id);
        if (game != null) {
            json.addProperty("game", game.name);
        }
        json.addProperty("opacity", round(layout.opacity));
        json.addProperty("haptics", layout.haptics);
        json.addProperty("blockTouch", layout.blockTouch);
        json.addProperty("showLabels", layout.showLabels);
        json.addProperty("showKeys", layout.showKeys);
        json.addProperty("menuTouch", layout.menuTouch.name());
        JsonArray elements = new JsonArray();
        for (TouchElement e : layout.elements) {
            elements.add(describe(e));
        }
        json.add("elements", elements);
        return json;
    }

    private JsonObject describe(TouchElement e) {
        TouchElement usual = new TouchElement();
        JsonObject json = new JsonObject();
        json.addProperty("id", shortId(e));
        json.addProperty("type", e.type.name());
        json.addProperty("page", e.page.name());
        json.addProperty("x", round(100 * geometry.centerX(e) / geometry.width));
        json.addProperty("y", round(100 * geometry.centerY(e) / geometry.height));
        json.addProperty("w", round(100 * e.w));
        json.addProperty("h", round(100 * e.h));
        if (!e.label.isEmpty()) json.addProperty("label", e.label);
        if (e.icon != null) {
            json.addProperty("icon", e.icon);
            String name = e.icon.startsWith(LayoutStore.PICTURE_PREFIX) ? store.pictureName(e.icon) : "";
            if (name != null && !name.isEmpty()) json.addProperty("iconName", name);
        }
        if (e.shape != usual.shape) json.addProperty("shape", e.shape.name());
        if (e.color != usual.color) json.addProperty("color", String.format(Locale.ROOT, "#%06X", e.color & 0xFFFFFF));
        if (e.opacity != usual.opacity) json.addProperty("opacity", round(e.opacity));
        if (e.isStick()) {
            json.addProperty("rightStick", e.rightStick);
            json.addProperty("floating", e.floating);
            if (e.follow != usual.follow) json.addProperty("follow", e.follow);
            json.addProperty("deadzone", round(e.deadzone));
            json.add("doubleTap", readable(e.doubleTap));
        } else {
            json.add("keys", readable(e.outputs));
            json.addProperty("trigger", e.trigger.name());
            json.addProperty("drag", e.drag.name());
            if (e.trigger == TouchElement.Trigger.aim) json.addProperty("aimWaitMs", e.aimWaitMs);
            if (e.solo) json.addProperty("solo", true);
            if (e.chordDelayMs != usual.chordDelayMs) json.addProperty("chordDelayMs", e.chordDelayMs);
        }
        if (e.isStick() || e.aims()) {
            json.addProperty("sensitivity", round(e.sensitivity));
            json.addProperty("travel", round(100 * e.travel));
        }
        return json;
    }

    // Plans

    /** Checks changes to an existing layout. */
    public Plan plan(TouchLayout layout, JsonObject changes) {
        Plan plan = new Plan();
        plan.before = LayoutStore.snapshot(layout);
        TouchLayout changed = LayoutStore.parse(plan.before);
        fill(plan, changed, changes);
        for (JsonElement id : array(changes.get("remove"))) {
            TouchElement element = id.isJsonPrimitive() ? find(changed, id.getAsString()) : null;
            if (element == null) {
                plan.problems.add(context.getString(R.string.ai_problem_element, id.toString()));
            } else {
                changed.elements.remove(element);
            }
        }
        changed.sanitize();
        plan.after = LayoutStore.snapshot(changed);
        compare(plan, layout, changed);
        return plan;
    }

    /** Checks a layout that does not exist yet. */
    public Plan planNew(JsonObject description) {
        Plan plan = new Plan();
        TouchLayout layout = store.createLayout(LayoutPresets.Template.empty, "");
        TouchElement panel = layout.elements.get(0);
        fill(plan, layout, description);
        for (TouchElement element : layout.elements) {
            if (element != panel && element.outputs.contains(Output.APP_PANEL)) {
                layout.elements.remove(panel); // there is another one
                break;
            }
        }
        layout.sanitize();
        plan.gameName = string(description, "game", context.getString(R.string.touch_game_other)).trim();
        TouchGame existing = store.findGame(plan.gameName);
        if (existing != null) {
            plan.gameName = existing.name;
        }
        layout.name = string(description, "name", "").trim();
        if (layout.name.isEmpty()) {
            layout.name = context.getString(R.string.touch_first_character);
        }
        if (layout.elements.size() < 2) {
            plan.problems.add(context.getString(R.string.ai_problem_empty));
        } else {
            plan.created = layout;
            plan.lines.add(context.getString(R.string.ai_change_new_layout, plan.gameName, layout.name, layout.elements.size()));
        }
        return plan;
    }

    private static TouchElement find(TouchLayout layout, String id) {
        for (TouchElement element : layout.elements) {
            if (element.id.equals(id) || (id.length() >= 4 && element.id.startsWith(id))) {
                return element;
            }
        }
        return null;
    }

    private void fill(Plan plan, TouchLayout layout, JsonObject changes) {
        layout.opacity = number(changes, "opacity", layout.opacity);
        layout.haptics = bool(changes, "haptics", layout.haptics);
        layout.blockTouch = bool(changes, "blockTouch", layout.blockTouch);
        layout.showLabels = bool(changes, "showLabels", layout.showLabels);
        layout.showKeys = bool(changes, "showKeys", layout.showKeys);
        layout.menuTouch = option(plan, changes, "menuTouch", TouchLayout.MenuTouch.class, layout.menuTouch);
        for (JsonElement item : array(changes.get("elements"))) {
            if (!item.isJsonObject()) {
                continue;
            }
            JsonObject json = item.getAsJsonObject();
            String id = string(json, "id", "");
            TouchElement element = id.isEmpty() ? null : find(layout, id);
            if (element == null) {
                if (!json.has("x") || !json.has("y") || layout.elements.size() >= MAX_ELEMENTS) {
                    plan.problems.add(context.getString(R.string.ai_problem_element, id));
                    continue;
                }
                element = new TouchElement();
                element.type = option(plan, json, "type", TouchElement.Type.class, element.type);
                layout.elements.add(element);
            }
            fill(plan, element, json);
        }
    }

    private void fill(Plan plan, TouchElement e, JsonObject json) {
        float centerX = geometry.centerX(e);
        float centerY = geometry.centerY(e);
        boolean square = Math.abs(e.w - e.h) < 0.001f;
        e.w = TouchElement.clamp(number(json, "w", e.w * 100) / 100, TouchElement.MIN_SIZE, TouchElement.MAX_SIZE, e.w);
        e.h = TouchElement.clamp(number(json, "h", (square ? e.w : e.h) * 100) / 100, TouchElement.MIN_SIZE, TouchElement.MAX_SIZE, e.h);
        if (json.has("x") || json.has("y")) {
            geometry.place(e, json.has("x") ? number(json, "x", 50) / 100 * geometry.width : centerX,
                    json.has("y") ? number(json, "y", 50) / 100 * geometry.height : centerY);
        }
        e.page = option(plan, json, "page", TouchElement.Page.class, e.page);
        e.label = string(json, "label", e.label);
        e.shape = option(plan, json, "shape", TouchElement.Shape.class, e.shape);
        e.opacity = number(json, "opacity", e.opacity);
        e.color = color(string(json, "color", ""), e.color);
        if (json.has("keys")) e.outputs = codes(plan, json.get("keys"));
        if (json.has("doubleTap")) e.doubleTap = codes(plan, json.get("doubleTap"));
        // The one that is mentioned decides if the two do not fit together
        TouchElement.Drag drag = option(plan, json, "drag", TouchElement.Drag.class, e.drag);
        if (drag != e.drag) e.setDrag(drag);
        TouchElement.Trigger trigger = option(plan, json, "trigger", TouchElement.Trigger.class, e.trigger);
        if (trigger != e.trigger) e.setTrigger(trigger);
        e.aimWaitMs = Math.round(number(json, "aimWaitMs", e.aimWaitMs));
        e.solo = bool(json, "solo", e.solo);
        e.chordDelayMs = Math.round(number(json, "chordDelayMs", e.chordDelayMs));
        e.rightStick = bool(json, "rightStick", e.rightStick);
        e.floating = bool(json, "floating", e.floating);
        e.follow = bool(json, "follow", e.follow);
        e.deadzone = number(json, "deadzone", e.deadzone);
        e.sensitivity = number(json, "sensitivity", e.sensitivity);
        e.travel = number(json, "travel", e.travel * 100) / 100;
        if (json.has("icon")) {
            fillIcon(plan, e, string(json, "icon", "").trim(), json.has("label"));
        }
    }

    private void fillIcon(Plan plan, TouchElement e, String icon, boolean hasLabel) {
        if (icon.isEmpty() || icon.equals("none")) {
            e.icon = null;
        } else if (icon.startsWith(SKILL)) {
            SkillCatalog catalog = SkillCatalog.get(context);
            SkillCatalog.Skill skill = catalog.find(icon.substring(SKILL.length()));
            Locale locale = context.getResources().getConfiguration().locale;
            if (skill == null) {
                plan.problems.add(context.getString(catalog.skills().isEmpty() ? R.string.ai_problem_no_skills
                        : R.string.ai_problem_skill, icon.substring(SKILL.length())));
            } else {
                plan.skills.put(e.id, skill);
                if (!hasLabel) {
                    e.label = catalog.nameOf(skill, locale);
                }
            }
        } else if (IconLibrary.get(context).glyph(icon) != null || store.pictureFile(icon) != null) {
            e.icon = icon;
        } else if (IconLibrary.get(context).glyph(IconLibrary.GLYPH_PREFIX + icon) != null) {
            e.icon = IconLibrary.GLYPH_PREFIX + icon;
        } else {
            plan.problems.add(context.getString(R.string.ai_problem_icon, icon));
        }
    }

    private List<String> codes(Plan plan, JsonElement keys) {
        List<Output> outputs = new ArrayList<>();
        for (JsonElement key : keys.isJsonPrimitive() ? array(keys.getAsString()) : array(keys)) {
            Output output = key.isJsonPrimitive() ? parse(key.getAsString()) : null;
            if (output == null) {
                plan.problems.add(context.getString(R.string.ai_problem_key, key.toString()));
            } else if (!outputs.contains(output)) {
                outputs.add(output);
            }
        }
        Output.sortForChord(outputs);
        List<String> codes = new ArrayList<>();
        for (Output output : outputs) {
            codes.add(output.code);
        }
        return codes;
    }

    // Values. Wrong types are ignored.

    private static JsonArray array(JsonElement element) {
        return element != null && element.isJsonArray() ? element.getAsJsonArray() : new JsonArray();
    }

    /** Several keys in one text, such as "pad:lt+pad:a". */
    private static JsonArray array(String keys) {
        JsonArray result = new JsonArray();
        for (String key : keys.split("(?<=[^:])\\+(?=[a-z]+:)")) {
            result.add(key);
        }
        return result;
    }

    private static String string(JsonObject json, String name, String fallback) {
        JsonElement value = json.get(name);
        return value == null ? fallback : value.isJsonNull() ? "" : value.isJsonPrimitive() ? value.getAsString() : fallback;
    }

    private static float number(JsonObject json, String name, float fallback) {
        try {
            float value = Float.parseFloat(string(json, name, ""));
            return Float.isNaN(value) || Float.isInfinite(value) ? fallback : value;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static boolean bool(JsonObject json, String name, boolean fallback) {
        String value = string(json, name, "");
        return value.equals("true") || (!value.equals("false") && fallback);
    }

    private static int color(String text, int fallback) {
        return text.matches("#[0-9a-fA-F]{6}") ? 0xFF000000 | Integer.parseInt(text.substring(1), 16) : fallback;
    }

    private <T extends Enum<T>> T option(Plan plan, JsonObject json, String name, Class<T> type, T fallback) {
        String value = string(json, name, "");
        if (value.isEmpty()) {
            return fallback;
        }
        for (T option : type.getEnumConstants()) {
            if (option.name().equals(value)) {
                return option;
            }
        }
        plan.problems.add(context.getString(R.string.ai_problem_value, name, value));
        return fallback;
    }

    // Differences for the user

    private String nameOf(TouchElement e) {
        String keys = e.isStick() ? context.getString(e.rightStick ? R.string.touch_right_stick : R.string.touch_left_stick)
                : OutputPicker.describe(context, e.chord());
        return e.label.isEmpty() ? keys.isEmpty() ? context.getString(R.string.touch_button) : keys
                : keys.isEmpty() ? e.label : e.label + " (" + keys + ")";
    }

    private void compare(Plan plan, TouchLayout before, TouchLayout after) {
        List<String> general = new ArrayList<>();
        addIf(general, before.opacity != after.opacity, R.string.touch_opacity_all, percent(after.opacity));
        addIf(general, before.haptics != after.haptics, R.string.touch_haptics, onOff(after.haptics));
        addIf(general, before.blockTouch != after.blockTouch, R.string.touch_block, onOff(after.blockTouch));
        addIf(general, before.showLabels != after.showLabels, R.string.touch_show_labels, onOff(after.showLabels));
        addIf(general, before.showKeys != after.showKeys, R.string.touch_show_keys, onOff(after.showKeys));
        addIf(general, before.menuTouch != after.menuTouch, R.string.touch_menu_touch, context.getString(new int[]{
                R.string.touch_menu_touch_tap, R.string.touch_menu_touch_trackpad, R.string.touch_menu_touch_keep}[after.menuTouch.ordinal()]));
        plan.lines.addAll(general);
        for (TouchElement e : after.elements) {
            TouchElement old = before.find(e.id);
            if (old == null) {
                plan.lines.add(context.getString(R.string.ai_change_added, nameOf(e)));
            } else {
                List<String> differences = differences(old, e, plan.skills.containsKey(e.id));
                if (!differences.isEmpty()) {
                    plan.lines.add(context.getString(R.string.ai_change_element, nameOf(old),
                            TextUtils.join(context.getString(R.string.ai_change_separator), differences)));
                }
            }
        }
        for (TouchElement e : before.elements) {
            if (after.find(e.id) == null) {
                plan.lines.add(context.getString(R.string.ai_change_removed, nameOf(e)));
            }
        }
    }

    private List<String> differences(TouchElement a, TouchElement b, boolean newSkill) {
        List<String> result = new ArrayList<>();
        addIf(result, Math.abs(geometry.centerX(a) - geometry.centerX(b)) > 1 || Math.abs(geometry.centerY(a) - geometry.centerY(b)) > 1,
                R.string.ai_change_position, null);
        addIf(result, Math.abs(a.w - b.w) > 0.001f || Math.abs(a.h - b.h) > 0.001f, R.string.touch_size,
                percent(a.w) + " → " + percent(b.w));
        addIf(result, !a.outputs.equals(b.outputs), R.string.touch_mapping, OutputPicker.describe(context, b.chord()));
        addIf(result, a.trigger != b.trigger, R.string.touch_trigger, context.getString(new int[]{R.string.touch_trigger_hold,
                R.string.touch_trigger_toggle, R.string.touch_trigger_release, R.string.touch_trigger_aim}[b.trigger.ordinal()]));
        addIf(result, a.drag != b.drag, R.string.touch_drag, context.getString(new int[]{R.string.touch_drag_none,
                R.string.touch_drag_aim_right, R.string.touch_drag_aim_left, R.string.touch_drag_slide}[b.drag.ordinal()]));
        addIf(result, !a.label.equals(b.label), R.string.touch_label, b.label.isEmpty() ? context.getString(R.string.touch_nothing) : b.label);
        addIf(result, newSkill || !Objects.equals(a.icon, b.icon), R.string.touch_icon, null);
        addIf(result, a.color != b.color, R.string.touch_color, null);
        addIf(result, a.shape != b.shape, R.string.touch_shape, null);
        addIf(result, a.opacity != b.opacity, R.string.touch_opacity, percent(b.opacity));
        addIf(result, a.page != b.page, R.string.touch_page, context.getString(new int[]{R.string.touch_page_combat,
                R.string.touch_page_menu, R.string.touch_page_both}[b.page.ordinal()]));
        addIf(result, a.sensitivity != b.sensitivity, R.string.touch_sensitivity, percent(b.sensitivity));
        addIf(result, a.travel != b.travel, R.string.touch_drag_distance, percent(b.travel));
        addIf(result, a.deadzone != b.deadzone, R.string.touch_deadzone, percent(b.deadzone));
        addIf(result, a.solo != b.solo, R.string.touch_solo, onOff(b.solo));
        addIf(result, a.aimWaitMs != b.aimWaitMs, R.string.touch_aim_wait, b.aimWaitMs == TouchElement.AIM_WAIT_FOREVER
                ? context.getString(R.string.touch_aim_wait_forever) : b.aimWaitMs + " ms");
        addIf(result, a.chordDelayMs != b.chordDelayMs, R.string.touch_chord_delay, b.chordDelayMs + " ms");
        addIf(result, a.floating != b.floating, R.string.touch_stick_mode,
                context.getString(b.floating ? R.string.touch_stick_floating : R.string.touch_stick_fixed));
        addIf(result, a.follow != b.follow, R.string.touch_stick_follow, onOff(b.follow));
        addIf(result, a.rightStick != b.rightStick, R.string.touch_stick_mode,
                context.getString(b.rightStick ? R.string.touch_right_stick : R.string.touch_left_stick));
        addIf(result, !a.doubleTap.equals(b.doubleTap), R.string.touch_double_tap, OutputPicker.describe(context, TouchElement.parse(b.doubleTap)));
        return result;
    }

    private void addIf(List<String> list, boolean condition, int what, @Nullable String value) {
        if (condition) {
            list.add(value == null || value.isEmpty() ? context.getString(what) : context.getString(what) + " " + value);
        }
    }

    private static String percent(float value) {
        return Math.round(value * 100) + "%";
    }

    private String onOff(boolean value) {
        return context.getString(value ? R.string.ai_on : R.string.ai_off);
    }

    // Changes

    /** Carries out a plan. Icons can follow later. */
    public Undo apply(Plan plan, @Nullable TouchLayout layout, Runnable onIcons) {
        if (plan.created != null) {
            return add(plan, onIcons);
        }
        LayoutStore.restore(Objects.requireNonNull(layout), plan.after);
        store.save();
        loadIcons(plan, layout, onIcons);
        String id = layout.id;
        return new Undo() {
            @Override
            public TouchLayout undo() {
                TouchLayout current = store.library().findLayout(id);
                if (current != null) {
                    LayoutStore.restore(current, plan.before);
                    store.save();
                }
                return current;
            }

            @Override
            public boolean losesOtherChanges() {
                TouchLayout current = store.library().findLayout(id);
                return current != null && !LayoutStore.snapshot(current).equals(plan.after);
            }
        };
    }

    /** The layout that a plan creates, or null if it changes one. */
    @Nullable
    public static TouchLayout createdBy(Plan plan) {
        return plan.created;
    }

    private Undo add(Plan plan, Runnable onIcons) {
        TouchGame existing = store.findGame(plan.gameName);
        TouchGame game = existing;
        if (game == null) {
            game = new TouchGame();
            game.name = plan.gameName;
            store.library().games.add(game);
        }
        TouchLayout created = plan.created;
        created.name = LayoutStore.uniqueName(game, created.name);
        game.layouts.add(created);
        store.save();
        plan.after = LayoutStore.snapshot(created);
        loadIcons(plan, created, onIcons);
        TouchGame owner = game;
        return new Undo() {
            @Override
            public TouchLayout undo() {
                owner.layouts.remove(created);
                if (existing == null && owner.layouts.isEmpty()) {
                    store.library().games.remove(owner);
                }
                store.save();
                return null;
            }

            @Override
            public boolean losesOtherChanges() {
                return owner.layouts.contains(created) && !LayoutStore.snapshot(created).equals(plan.after);
            }
        };
    }

    private void loadIcons(Plan plan, TouchLayout layout, Runnable onIcons) {
        SkillCatalog catalog = SkillCatalog.get(context);
        for (Map.Entry<String, SkillCatalog.Skill> entry : plan.skills.entrySet()) {
            catalog.loadIcon(entry.getValue(), (Bitmap bitmap) -> {
                TouchElement element = layout.find(entry.getKey());
                if (bitmap == null || element == null) {
                    return;
                }
                boolean unchanged = LayoutStore.snapshot(layout).equals(plan.after);
                try {
                    element.icon = IconLibrary.get(context).addPicture(bitmap,
                            catalog.nameOf(entry.getValue(), context.getResources().getConfiguration().locale));
                    store.save();
                    if (unchanged) {
                        plan.after = LayoutStore.snapshot(layout);
                    }
                    onIcons.run();
                } catch (IOException e) {
                    LimeLog.warning("Unable to save an icon: " + e);
                }
            });
        }
    }
}
