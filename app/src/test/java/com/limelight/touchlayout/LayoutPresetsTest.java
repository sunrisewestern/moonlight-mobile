package com.limelight.touchlayout;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Checks the layouts that the app offers as a start. */
public class LayoutPresetsTest {
    /** Phones, tablets and an unfolded phone. */
    private static final int[][] SCREENS = {{2400, 1080}, {3200, 1440}, {1920, 1080}, {1280, 720}, {2560, 1600},
            {2048, 1536}, {2208, 1768}};

    private final LayoutPresets presets = new LayoutPresets(id -> "Text " + id);

    private List<TouchLayout> layouts() {
        List<TouchLayout> layouts = new ArrayList<>();
        for (LayoutPresets.Template template : LayoutPresets.Template.values()) {
            layouts.add(presets.create(template));
        }
        return layouts;
    }

    private static List<TouchElement> buttonsFor(TouchLayout layout, String code) {
        List<TouchElement> found = new ArrayList<>();
        for (TouchElement element : layout.elements) {
            if (element.outputs.size() == 1 && element.outputs.get(0).equals(code)) {
                found.add(element);
            }
        }
        return found;
    }

    @Test
    public void everyDirectionOfTheDPadIsAButtonOfItsOwn() {
        for (LayoutPresets.Template template : new LayoutPresets.Template[]{
                LayoutPresets.Template.path_of_exile_2, LayoutPresets.Template.gamepad}) {
            TouchLayout layout = presets.create(template);
            for (String direction : new String[]{"pad:up", "pad:down", "pad:left", "pad:right"}) {
                assertEquals(template + " " + direction, 1, buttonsFor(layout, direction).size());
            }
        }
    }

    @Test
    public void theWholeGamepadCanBeUsed() {
        String[] codes = {"pad:a", "pad:b", "pad:x", "pad:y", "pad:lb", "pad:rb", "pad:rt", "pad:l3", "pad:r3",
                "pad:view", "pad:menu"};
        TouchLayout gamepad = presets.create(LayoutPresets.Template.gamepad);
        TouchLayout poe2 = presets.create(LayoutPresets.Template.path_of_exile_2);
        for (String code : codes) {
            assertEquals(code, 1, buttonsFor(gamepad, code).size());
            assertEquals(code, 1, buttonsFor(poe2, code).size());
        }
        assertEquals(1, buttonsFor(gamepad, "pad:lt").size());
    }

    @Test
    public void theSecondSkillSetHoldsTheTriggerFirst() {
        int count = 0;
        for (TouchElement element : presets.create(LayoutPresets.Template.path_of_exile_2).elements) {
            if (element.outputs.contains("pad:lt")) {
                assertEquals("pad:lt", element.chord().get(0).code);
                assertEquals(2, element.chord().size());
                assertTrue("other fingers must not hold a modifier meanwhile", element.solo);
                count++;
            }
        }
        assertEquals(5, count);
    }

    @Test
    public void everySkillWaitsForItsDirection() {
        int count = 0;
        for (TouchElement element : presets.create(LayoutPresets.Template.path_of_exile_2).elements) {
            assertTrue(element.keyNames() + " would be used before it has been aimed",
                    !element.aims() || element.trigger == TouchElement.Trigger.aim);
            count += element.aims() ? 1 : 0;
        }
        assertEquals("the large button and both arcs", 10, count);
    }

    @Test
    public void outputsAndIconsExist() throws IOException {
        Set<String> glyphs = new HashSet<>();
        for (String line : Files.readAllLines(Paths.get("src/main/assets/touch_layout/glyphs.tsv"), StandardCharsets.UTF_8)) {
            String[] columns = line.split("\t");
            if (columns.length == 3) {
                glyphs.add("glyph:" + columns[1]);
            }
        }
        for (TouchLayout layout : layouts()) {
            for (TouchElement element : layout.elements) {
                for (String code : element.outputs) {
                    assertNotNull(code, Output.parse(code));
                }
                for (String code : element.doubleTap) {
                    assertNotNull(code, Output.parse(code));
                }
                String icon = IconLibrary.iconOf(element);
                assertTrue(icon, icon == null || glyphs.contains(icon));
            }
        }
        for (Output output : Output.ofKind(Output.Kind.values())) {
            String icon = IconLibrary.defaultIcon(output.code);
            assertTrue(output.code, icon == null ? output.kind != Output.Kind.APP : glyphs.contains(icon));
        }
    }

    @Test
    public void controlsAreWhereTheyWerePut() {
        for (int[] screen : SCREENS) {
            LayoutGeometry g = new LayoutGeometry(screen[0], screen[1]);
            for (TouchLayout layout : layouts()) {
                for (TouchElement e : layout.elements) {
                    // Otherwise it would have been moved to stay on the screen
                    assertEquals((e.anchorX + 1) * g.width / 2f + e.x * g.unit, g.centerX(e), 0.5f);
                    assertEquals((e.anchorY + 1) * g.height / 2f + e.y * g.unit, g.centerY(e), 0.5f);
                }
            }
        }
    }

    @Test
    public void controlsDoNotOverlap() {
        for (int[] screen : SCREENS) {
            LayoutGeometry g = new LayoutGeometry(screen[0], screen[1]);
            for (TouchLayout layout : layouts()) {
                for (boolean menuPage : new boolean[]{false, true}) {
                    List<TouchElement> visible = layout.visible(menuPage);
                    for (int i = 0; i < visible.size(); i++) {
                        for (int j = i + 1; j < visible.size(); j++) {
                            TouchElement a = visible.get(i), b = visible.get(j);
                            if (!isArea(a) && !isArea(b)) {
                                assertTrue(screen[0] + "x" + screen[1] + ": " + a.keyNames() + " and " + b.keyNames(),
                                        gap(g, a, b) >= 0);
                            }
                        }
                    }
                }
            }
        }
    }

    /** The area of a floating stick may lie below buttons. */
    private static boolean isArea(TouchElement e) {
        return e.isStick() && e.floating;
    }

    private static boolean isRound(TouchElement e) {
        return e.isStick() || e.shape == TouchElement.Shape.circle;
    }

    private static float gap(LayoutGeometry g, TouchElement a, TouchElement b) {
        float dx = Math.abs(g.centerX(a) - g.centerX(b)), dy = Math.abs(g.centerY(a) - g.centerY(b));
        if (isRound(a) && isRound(b)) {
            return (float) Math.hypot(dx, dy) - (g.width(a) + g.width(b)) / 2;
        }
        return Math.max(dx - (g.width(a) + g.width(b)) / 2, dy - (g.height(a) + g.height(b)) / 2);
    }
}
