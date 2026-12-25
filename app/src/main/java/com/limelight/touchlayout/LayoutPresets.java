package com.limelight.touchlayout;

import android.content.Context;

import com.limelight.R;
import com.limelight.utils.AppLanguage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** The layouts that a new library starts with and that new layouts can be based on. */
public final class LayoutPresets {
    public enum Template { path_of_exile_2, gamepad, empty }

    interface Names {
        String get(int stringId);

        /** The text in every language that has one. */
        default List<String> translations(int stringId) {
            return Collections.singletonList(get(stringId));
        }

        default Locale locale() {
            return Locale.ENGLISH;
        }
    }

    /** The texts of the app, always in the language that is chosen at the moment. */
    static Names namesOf(Context context) {
        Context app = context.getApplicationContext();
        return new Names() {
            @Override
            public String get(int stringId) {
                return app.getString(stringId);
            }

            @Override
            public List<String> translations(int stringId) {
                List<String> texts = new ArrayList<>();
                for (String language : new String[]{"en", "zh-CN", "zh-TW"}) {
                    texts.add(AppLanguage.wrap(app, language).getString(stringId));
                }
                return texts;
            }

            @Override
            public Locale locale() {
                return app.getResources().getConfiguration().locale;
            }
        };
    }

    private static final int WHITE = 0xFFFFFFFF;
    private static final int GREEN = 0xFF7BD15A;
    private static final int RED = 0xFFF0625D;
    private static final int BLUE = 0xFF5AA9F0;
    private static final int YELLOW = 0xFFF2C94C;
    private static final int GOLD = 0xFFE8B866;
    private static final int VIOLET = 0xFFB08CF0;

    private final Names names;

    LayoutPresets(Names names) {
        this.names = names;
    }

    TouchGame pathOfExile2() {
        TouchGame game = new TouchGame();
        game.name = names.get(R.string.touch_game_poe2);
        game.keywords.addAll(Arrays.asList("Path of Exile 2", "PathOfExile2", "POE2", "POE 2",
                "流放之路2", "流放之路:降临", "流亡黯道2"));
        TouchLayout layout = create(Template.path_of_exile_2);
        layout.name = firstLayoutName();
        game.layouts.add(layout);
        return game;
    }

    Locale locale() {
        return names.locale();
    }

    /** Names that the app has given while it used another language change with the language. */
    void translateNames(TouchLibrary library) {
        for (TouchGame game : library.games) {
            game.name = translate(game.name, R.string.touch_game_poe2, R.string.touch_game_other);
            for (TouchLayout layout : game.layouts) {
                layout.name = translate(layout.name, R.string.touch_first_character, R.string.touch_character,
                        R.string.touch_template_gamepad);
            }
        }
    }

    private String translate(String name, int... stringIds) {
        for (int id : stringIds) {
            for (String text : names.translations(id)) {
                // Names that would be there twice have a number
                if (name.equals(text) || (name.startsWith(text + " ") && name.substring(text.length() + 1).matches("\\d{1,3}"))) {
                    return names.get(id) + name.substring(text.length());
                }
            }
        }
        return name;
    }

    String firstLayoutName() {
        return names.get(R.string.touch_first_character);
    }

    TouchGame standardGames() {
        TouchGame game = new TouchGame();
        game.name = names.get(R.string.touch_game_other);
        game.fallback = true;
        TouchLayout layout = create(Template.gamepad);
        layout.name = names.get(R.string.touch_template_gamepad);
        game.layouts.add(layout);
        return game;
    }

    TouchLayout create(Template template) {
        TouchLayout layout = new TouchLayout();
        switch (template) {
            case path_of_exile_2:
                fillPathOfExile2(layout);
                break;
            case gamepad:
                fillGamepad(layout);
                break;
            default:
                addPanelButton(layout);
                break;
        }
        return layout;
    }

    /**
     * Arranged like an action RPG for phones: movement on the left, and the skills in two arcs
     * around a large attack button on the right. The game's own key bindings can be changed, so
     * the buttons show their keys and are not named after skills.
     */
    private void fillPathOfExile2(TouchLayout layout) {
        layout.blockTouch = true;

        TouchElement move = stick(layout, false, 0.42f, -0.38f, 0.84f, 0.72f);
        move.floating = true;
        move.sensitivity = 1.6f;

        // Sizes and distances are fractions of the screen height, measured from the lower right corner
        float cx = -0.24f, cy = -0.23f;
        TouchElement attack = button(layout, 1, 1, cx, cy, 0.25f, WHITE, "pad:rb");
        attack.icon = "glyph:sword-cross";
        makeSkill(attack);

        String[] inner = {"pad:a", "pad:x", "pad:y", "pad:rt"};
        for (int i = 0; i < inner.length; i++) {
            onArc(layout, cx, cy, 0.275f, 174 - i * 36, 0.15f, inner[i]);
        }
        String[] outer = {"pad:a", "pad:x", "pad:y", "pad:rb", "pad:rt"};
        for (int i = 0; i < outer.length; i++) {
            onArc(layout, cx, cy, 0.455f, 174 - i * 24, 0.14f, "pad:lt", outer[i]);
        }

        TouchElement dodge = button(layout, 1, 1, -0.58f, -0.095f, 0.15f, RED, "pad:b");
        dodge.icon = "glyph:run-fast";
        dodge.solo = true;

        flask(layout, -0.74f, -0.085f, "glyph:heart", RED, "pad:left");
        flask(layout, -0.885f, -0.085f, "glyph:water", BLUE, "pad:right");

        small(layout, 1, -1, -0.085f, 0.085f, "glyph:map", GOLD, "pad:down");
        small(layout, 1, -1, -0.225f, 0.085f, "glyph:bag-personal", GOLD, "pad:menu");
        small(layout, -1, -1, 0.225f, 0.085f, "glyph:microsoft-xbox-controller-view", WHITE, "pad:view");
        small(layout, -1, -1, 0.085f, 0.235f, null, WHITE, "pad:lb");
        small(layout, -1, -1, 0.225f, 0.235f, null, WHITE, "pad:up");
        small(layout, -1, -1, 0.365f, 0.235f, null, WHITE, "pad:l3");
        small(layout, -1, -1, 0.505f, 0.235f, null, WHITE, "pad:r3");
        addPanelButton(layout);
        addMenuPage(layout);
    }

    /** Touching the picture works like a mouse on this page, so it only adds some keys. */
    private void addMenuPage(TouchLayout layout) {
        small(layout, 1, -1, -0.365f, 0.085f, "glyph:gesture-tap", VIOLET, Output.APP_MENU_PAGE)
                .label = names.get(R.string.touch_page_menu);
        TouchElement back = small(layout, 1, -1, -0.365f, 0.085f, "glyph:sword-cross", VIOLET, Output.APP_MENU_PAGE);
        back.label = names.get(R.string.touch_page_combat);
        back.page = TouchElement.Page.menu;
        String[] outputs = {"key:1b", "key:a2", "key:a0", "key:a4", "wheel:up", "wheel:down"};
        for (int i = 0; i < outputs.length; i++) {
            TouchElement key = small(layout, -1, 1, 0.085f, -0.765f + i * 0.135f, null, WHITE, outputs[i]);
            key.page = TouchElement.Page.menu;
        }
    }

    /** The usual controls of a gamepad. Each direction of the D-pad is a button of its own. */
    private void fillGamepad(TouchLayout layout) {
        layout.blockTouch = false;
        stick(layout, false, 0.25f, -0.52f, 0.34f, 0.34f).doubleTap = Collections.singletonList("pad:l3");
        stick(layout, true, -0.60f, -0.21f, 0.30f, 0.30f).doubleTap = Collections.singletonList("pad:r3");

        cross(layout, -1, 0.60f, -0.21f, 0.125f, TouchElement.Shape.round, 0.12f,
                "pad:up", "pad:down", "pad:left", "pad:right");
        cross(layout, 1, -0.25f, -0.50f, 0.125f, TouchElement.Shape.circle, 0.15f,
                "pad:y", "pad:a", "pad:x", "pad:b");

        for (int side = -1; side <= 1; side += 2) {
            String letter = side < 0 ? "l" : "r";
            bar(button(layout, side, -1, -side * 0.15f, 0.08f, 0.24f, WHITE, "pad:" + letter + "t"));
            bar(button(layout, side, -1, -side * 0.15f, 0.21f, 0.24f, WHITE, "pad:" + letter + "b"));
            small(layout, side, 1, -side * (side < 0 ? 0.085f : 0.075f), -0.09f, null, WHITE, "pad:" + letter + "3");
        }
        small(layout, 0, -1, -0.16f, 0.08f, "glyph:microsoft-xbox-controller-view", WHITE, "pad:view");
        small(layout, 0, -1, 0.16f, 0.08f, "glyph:microsoft-xbox-controller-menu", WHITE, "pad:menu");
        addPanelButton(layout).x = 0.40f;
    }

    private static void bar(TouchElement e) {
        e.h = 0.115f;
        e.shape = TouchElement.Shape.round;
    }

    /** Four separate buttons for up, down, left and right or for Y, A, X and B. */
    private static void cross(TouchLayout layout, int anchorX, float x, float y, float distance,
                              TouchElement.Shape shape, float size, String... outputs) {
        int[][] offsets = {{0, -1}, {0, 1}, {-1, 0}, {1, 0}};
        for (int i = 0; i < 4; i++) {
            TouchElement e = button(layout, anchorX, 1, x + offsets[i][0] * distance, y + offsets[i][1] * distance,
                    size, colorOf(Output.parse(outputs[i])), outputs[i]);
            e.shape = shape;
            e.drag = TouchElement.Drag.slide;
        }
    }

    /** The colours that gamepads use for their buttons. */
    static int colorOf(Output output) {
        switch (output.code) {
            case "pad:a": return GREEN;
            case "pad:b": return RED;
            case "pad:x": return BLUE;
            case "pad:y": return YELLOW;
            default: return WHITE;
        }
    }

    /** Opens the panel in which layouts are switched and edited. */
    private TouchElement addPanelButton(TouchLayout layout) {
        TouchElement panel = small(layout, -1, -1, 0.085f, 0.085f, "glyph:cog", WHITE, Output.APP_PANEL);
        panel.opacity = 0.6f;
        panel.page = TouchElement.Page.both;
        return panel;
    }

    private static void onArc(TouchLayout layout, float cx, float cy, float radius, float degrees,
                              float size, String... outputs) {
        double angle = Math.toRadians(degrees);
        makeSkill(button(layout, 1, 1, cx + radius * (float) Math.cos(angle),
                cy - radius * (float) Math.sin(angle), size, colorOf(Output.parse(outputs[outputs.length - 1])), outputs));
    }

    /** Dragging the button chooses the direction, and it is not used before that is done. */
    private static void makeSkill(TouchElement e) {
        e.solo = true;
        e.trigger = TouchElement.Trigger.aim;
        e.drag = TouchElement.Drag.aim_right;
    }

    private static void flask(TouchLayout layout, float x, float y, String icon, int color, String output) {
        button(layout, 1, 1, x, y, 0.125f, color, output).icon = icon;
    }

    private static TouchElement small(TouchLayout layout, int anchorX, int anchorY, float x, float y,
                                      String icon, int color, String output) {
        TouchElement e = button(layout, anchorX, anchorY, x, y, 0.12f, color, output);
        e.icon = icon;
        return e;
    }

    private static TouchElement button(TouchLayout layout, int anchorX, int anchorY, float x, float y,
                                       float size, int color, String... outputs) {
        TouchElement e = new TouchElement();
        e.anchorX = anchorX;
        e.anchorY = anchorY;
        e.x = x;
        e.y = y;
        e.w = e.h = size;
        e.color = color;
        e.outputs.addAll(Arrays.asList(outputs));
        layout.elements.add(e);
        return e;
    }

    private static TouchElement stick(TouchLayout layout, boolean right, float x, float y, float w, float h) {
        TouchElement e = new TouchElement();
        e.type = TouchElement.Type.stick;
        e.rightStick = right;
        e.anchorX = right ? 1 : -1;
        e.anchorY = 1;
        e.x = x;
        e.y = y;
        e.w = w;
        e.h = h;
        layout.elements.add(e);
        return e;
    }
}
