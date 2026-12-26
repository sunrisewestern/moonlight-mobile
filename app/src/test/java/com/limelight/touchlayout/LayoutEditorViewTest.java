package com.limelight.touchlayout;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Point;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.widget.ScrollView;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.R;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Edits a layout by touching the screen. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class, qualifiers = "en-w891dp-h400dp-land-420dpi")
public class LayoutEditorViewTest {
    private static final int WIDTH = 2340;
    private static final int HEIGHT = 1050;

    private Context context;
    private LayoutStore store;
    private TouchLayout layout;
    private LayoutEditorView editor;
    private Fingers fingers;
    private boolean closed;
    private final LayoutGeometry geometry = new LayoutGeometry(WIDTH, HEIGHT);

    @Before
    public void setUp() {
        TestApp.forgetInstances();
        context = new ContextThemeWrapper(ApplicationProvider.getApplicationContext(), R.style.StreamTheme);
        store = LayoutStore.get(context);
        layout = store.library().games.get(1).layouts.get(0); // the standard gamepad
        editor = new LayoutEditorView(context, store, layout, false, new LayoutEditorView.Host() {
            @Override
            public boolean canCapture() {
                return true;
            }

            @Override
            public void captureScreen(Ui.OnValue<Bitmap> onCaptured) {
                onCaptured.accept(null);
            }

            @Override
            public boolean canImport() {
                return false;
            }

            @Override
            public void importPictures(Runnable onImported) {
            }

            @Override
            public void closeEditor() {
                closed = true;
            }

            @Override
            public Point screenSize() {
                return null;
            }

            @Override
            public void turnScreen() {
            }
        });
        layOut();
        fingers = new Fingers(editor);
    }

    private void layOut() {
        TestApp.layOut(editor, WIDTH, HEIGHT);
    }

    private TouchElement find(String output) {
        for (TouchElement element : layout.elements) {
            if (element.outputs.size() == 1 && element.outputs.get(0).equals(output)) {
                return element;
            }
        }
        throw new AssertionError("No control for " + output);
    }

    private Map<String, String> positions() {
        Map<String, String> positions = new HashMap<>();
        for (TouchElement e : layout.elements) {
            positions.put(e.id, Math.round(geometry.centerX(e)) + "," + Math.round(geometry.centerY(e)) + " " + e.w + "x" + e.h);
        }
        return positions;
    }

    private void drag(float x, float y, float toX, float toY) {
        fingers.down(0, x, y);
        fingers.move(0, (x + toX) / 2, (y + toY) / 2);
        fingers.move(0, toX, toY);
        fingers.up(0);
        layOut();
    }

    /** Taps the button with this text or description. */
    private void click(String text) {
        View found = TestApp.find(editor, text);
        assertTrue(text, found != null && found.performClick());
        layOut();
    }

    private String text(int id) {
        return context.getString(id);
    }

    @Test
    public void everyKeyIsMovedOnItsOwn() {
        for (String output : new String[]{"pad:up", "pad:down", "pad:left", "pad:right", "pad:a", "pad:lt", "pad:l3"}) {
            TouchElement e = find(output);
            Map<String, String> before = positions();
            float x = geometry.centerX(e), y = geometry.centerY(e);
            drag(x, y, x + 163, y - 97);
            Map<String, String> after = positions();
            assertEquals(output, 163, geometry.centerX(e) - x, 12); // it may snap to a line
            before.remove(e.id);
            after.remove(e.id);
            assertEquals("nothing else moves with " + output, before, after);
            editor.onBackPressed();
            layOut();
            drag(geometry.centerX(e), geometry.centerY(e), x, y);
            editor.onBackPressed();
            layOut();
        }
    }

    @Test
    public void changesAreSavedAndCanBeUndone() {
        TouchElement up = find("pad:up");
        float x = geometry.centerX(up), y = geometry.centerY(up);
        drag(x, y, 1170, 525);
        assertEquals(1170, geometry.centerX(up), 1);
        LayoutStore reopened = new LayoutStore(new java.io.File(context.getFilesDir(), "touch_layouts"),
                new LayoutPresets(id -> ""), GameNames.get(context));
        assertEquals(1170, geometry.centerX(reopened.library().findLayout(layout.id).find(up.id)), 1);

        click(text(R.string.touch_undo));
        assertEquals(x, geometry.centerX(layout.find(up.id)), 1);
        assertEquals(y, geometry.centerY(layout.find(up.id)), 1);
        click(text(R.string.touch_redo));
        assertEquals(1170, geometry.centerX(layout.find(up.id)), 1);
    }

    @Test
    public void twoFingersChangeTheSize() {
        TouchElement a = find("pad:a");
        float size = a.w;
        fingers.tap(geometry.centerX(a), geometry.centerY(a));
        layOut();
        fingers.down(0, 1000, 500);
        fingers.down(1, 1100, 500);
        fingers.move(1, 1200, 500);
        fingers.up(1);
        fingers.up(0);
        assertEquals(size * 2, a.w, 0.001f);
        assertEquals(a.w, a.h, 0);
    }

    @Test
    public void severalKeysCanBeMovedTogether() {
        click(text(R.string.touch_select_several));
        List<TouchElement> pair = new ArrayList<>();
        pair.add(find("pad:up"));
        pair.add(find("pad:right"));
        for (TouchElement e : pair) {
            fingers.tap(geometry.centerX(e), geometry.centerY(e));
            layOut();
        }
        float dx = geometry.centerX(pair.get(1)) - geometry.centerX(pair.get(0));
        float x = geometry.centerX(pair.get(0)), y = geometry.centerY(pair.get(0));
        float down = geometry.centerX(find("pad:down"));
        drag(x, y, x + 300, y - 200);
        assertNotEquals(x, geometry.centerX(pair.get(0)), 100);
        assertEquals("the distance stays the same", dx, geometry.centerX(pair.get(1)) - geometry.centerX(pair.get(0)), 1);
        assertEquals("others stay", down, geometry.centerX(find("pad:down")), 0);
    }

    @Test
    public void aCopyIsAKeyOfItsOwn() {
        TouchElement a = find("pad:a");
        int count = layout.elements.size();
        fingers.tap(geometry.centerX(a), geometry.centerY(a));
        layOut();
        click(text(R.string.touch_duplicate));
        assertEquals(count + 1, layout.elements.size());
        TouchElement copy = layout.elements.get(count);
        assertNotEquals(a.id, copy.id);
        copy.outputs.add("pad:lt");
        assertEquals("[pad:a]", a.outputs.toString());
        click(text(R.string.touch_delete));
        assertEquals(count, layout.elements.size());
        assertTrue(layout.elements.contains(a));
    }

    @Test
    public void theSettingsStayWhereTheyWereScrolledTo() {
        fingers.tap(geometry.centerX(find("pad:a")), geometry.centerY(find("pad:a")));
        layOut();
        ScrollView settings = TestApp.find(editor, ScrollView.class);
        settings.scrollTo(0, 400);
        assertEquals(400, settings.getScrollY());
        click(text(R.string.touch_trigger_release));
        assertEquals(TouchElement.Trigger.release, find("pad:a").trigger);
        assertNotEquals("built again", settings, TestApp.find(editor, ScrollView.class));
        assertEquals(400, TestApp.find(editor, ScrollView.class).getScrollY());

        fingers.tap(geometry.centerX(find("pad:b")), geometry.centerY(find("pad:b")));
        layOut();
        assertEquals("another button starts at the top", 0, TestApp.find(editor, ScrollView.class).getScrollY());
    }

    @Test
    public void aSkillThatWaitsForADirectionCanBeAimed() {
        TouchElement key = find("pad:lt");
        assertEquals(TouchElement.Drag.none, key.drag);
        fingers.tap(geometry.centerX(key), geometry.centerY(key));
        layOut();
        click(text(R.string.touch_trigger_aim));
        assertEquals(TouchElement.Trigger.aim, key.trigger);
        assertEquals(TouchElement.Drag.aim_right, key.drag);
        click(text(R.string.touch_drag_none));
        assertEquals("there is no direction to wait for", TouchElement.Trigger.hold, key.trigger);
        click(text(R.string.touch_drag_aim_left));
        assertEquals("it must not be used before it has been aimed", TouchElement.Trigger.aim, key.trigger);
        click(text(R.string.touch_trigger_hold));
        assertEquals("but the user decides", TouchElement.Trigger.hold, key.trigger);
        assertEquals(TouchElement.Drag.aim_left, key.drag);
        click(text(R.string.touch_drag_aim_right));
        assertEquals(TouchElement.Trigger.hold, key.trigger);
    }

    @Test
    public void severalButtonsBecomeSkillsAtOnce() {
        click(text(R.string.touch_select_several));
        String[] skills = {"pad:a", "pad:x", "pad:rt"};
        for (String output : skills) {
            fingers.tap(geometry.centerX(find(output)), geometry.centerY(find(output)));
            layOut();
        }
        click(text(R.string.touch_trigger_aim));
        for (String output : skills) {
            assertEquals(output, TouchElement.Trigger.aim, find(output).trigger);
            assertEquals(output, TouchElement.Drag.aim_right, find(output).drag);
        }
        assertEquals("not selected", TouchElement.Trigger.hold, find("pad:b").trigger);
    }

    @Test
    public void anotherSetOfASkillIsAimedLikeTheFirstOne() {
        find("pad:x").setTrigger(TouchElement.Trigger.aim);
        find("pad:x").travel = 0.2f;
        for (String keys : new String[]{"LTX", "LTB"}) {
            click(text(R.string.touch_add));
            click(keys.substring(0, 2));
            click(keys.substring(2));
            click(text(R.string.touch_add_combined));
            editor.onBackPressed();
            layOut();
        }
        TouchElement aimed = layout.elements.get(layout.elements.size() - 2);
        assertEquals("[pad:lt, pad:x]", aimed.outputs.toString());
        assertEquals(TouchElement.Trigger.aim, aimed.trigger);
        assertEquals(TouchElement.Drag.aim_right, aimed.drag);
        assertEquals(0.2f, aimed.travel, 0);
        TouchElement other = layout.elements.get(layout.elements.size() - 1);
        assertEquals("[pad:lt, pad:b]", other.outputs.toString());
        assertEquals(TouchElement.Trigger.hold, other.trigger);
    }

    @Test
    public void theEditorClosesStepByStep() {
        fingers.tap(geometry.centerX(find("pad:a")), geometry.centerY(find("pad:a")));
        layOut();
        editor.onBackPressed();
        assertFalse(closed);
        editor.onBackPressed();
        assertTrue(closed);
    }
}
