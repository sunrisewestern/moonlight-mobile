package com.limelight.touchlayout;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.widget.ScrollView;
import android.widget.SeekBar;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.R;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/** Edits a layout for the lying screen while the phone is held upright. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 33, application = Application.class, qualifiers = UprightEditorTest.UPRIGHT)
public class UprightEditorTest {
    static final String UPRIGHT = "en-w412dp-h915dp-port-420dpi";
    private static final String LYING = "en-w915dp-h412dp-land-420dpi";

    private Context context;
    private TouchLayout layout;
    private ActivityController<LayoutEditorActivity> controller;
    private LayoutEditorView editor;
    private View board;
    /** On the board and on the screen that it stands for. */
    private LayoutGeometry small, large;

    @Before
    public void setUp() {
        TestApp.forgetInstances();
        context = ApplicationProvider.getApplicationContext();
        layout = LayoutStore.get(context).library().games.get(1).layouts.get(0); // the standard gamepad
        open();
    }

    private void open() {
        controller = Robolectric.buildActivity(LayoutEditorActivity.class, LayoutEditorActivity.intent(context, layout)).setup();
        TestApp.runMainThread(100);
        editor = TestApp.find(controller.get().getWindow().getDecorView(), LayoutEditorView.class);
        board = editor.getChildAt(0);
        small = new LayoutGeometry(board.getWidth(), board.getHeight());
        large = new LayoutGeometry(editor.getHeight(), editor.getWidth());
    }

    private void turn(String qualifiers) {
        RuntimeEnvironment.setQualifiers(qualifiers);
        controller.configurationChange();
        TestApp.runMainThread(100);
    }

    private TouchElement find(String output) {
        for (TouchElement element : layout.elements) {
            if (element.outputs.size() == 1 && element.outputs.get(0).equals(output)) {
                return element;
            }
        }
        throw new AssertionError("No control for " + output);
    }

    private void tap(TouchElement e) {
        new Fingers(board).tap(small.centerX(e), small.centerY(e));
        TestApp.runMainThread(100);
    }

    private void click(int text) {
        View found = TestApp.find(editor, context.getString(text));
        assertNotNull(context.getString(text), found);
        found.performClick();
        TestApp.runMainThread(100);
    }

    private static int top(View view, View ancestor) {
        int top = 0;
        for (View v = view; v != ancestor; v = (View) v.getParent()) {
            top += v.getTop();
        }
        return top;
    }

    @Test
    public void theLyingScreenIsAboveItsSettings() {
        assertEquals("as wide as possible", editor.getWidth(), board.getWidth());
        assertEquals("the shape of the lying screen", (float) editor.getHeight() / editor.getWidth(),
                (float) board.getWidth() / board.getHeight(), 0.02f);
        ScrollView settings = TestApp.find(editor, ScrollView.class);
        assertNotNull("something can be set at once", TestApp.find(settings, context.getString(R.string.touch_rename)));
        assertTrue(top(settings, editor) >= board.getBottom());

        tap(find("pad:a"));
        settings = TestApp.find(editor, ScrollView.class);
        assertNotNull(TestApp.find(settings, context.getString(R.string.touch_choose_icon)));
        assertTrue(top(settings, editor) >= board.getBottom());
        assertTrue("enough space", settings.getHeight() > editor.getHeight() / 3);
        for (int button : new int[]{R.string.touch_done, R.string.touch_add, R.string.touch_undo, R.string.touch_layout_settings}) {
            View view = TestApp.find(editor, context.getString(button));
            int right = 0;
            for (View v = view; v != editor; v = (View) v.getParent()) {
                right += v.getLeft();
            }
            assertTrue("does not have to be scrolled to", right + view.getWidth() <= editor.getWidth());
        }
    }

    @Test
    public void controlsAreMovedToTheSamePlaceOfTheLyingScreen() {
        TouchElement a = find("pad:a");
        float w = a.w;
        for (int pass = 0; pass < 2; pass++) { // also if it is selected, where the handle must not get in the way
            float toX = 0.4f + 0.1f * pass, toY = 0.33f + 0.1f * pass;
            Fingers fingers = new Fingers(board);
            fingers.down(0, small.centerX(a), small.centerY(a));
            fingers.move(0, small.width * 0.45f, small.height * 0.4f);
            fingers.move(0, small.width * toX, small.height * toY);
            fingers.up(0);
            TestApp.runMainThread(100);
            assertEquals(toX, large.centerX(a) / large.width, 0.01f); // it may snap to a line
            assertEquals(toY, large.centerY(a) / large.height, 0.015f);
            assertEquals("not resized", w, a.w, 0);
        }
    }

    @Test
    public void aSelectedControlCanBeGrabbedNextToItsCenter() {
        TouchElement a = find("pad:a");
        float w = a.w, x = small.centerX(a), y = small.centerY(a);
        tap(a);
        // Towards the handle, which is on the side of the middle
        float grabbedX = x - small.width(a) * 0.25f, grabbedY = y - small.height(a) * 0.25f;
        Fingers fingers = new Fingers(board);
        fingers.down(0, grabbedX, grabbedY);
        fingers.move(0, grabbedX - small.width * 0.1f, grabbedY);
        fingers.up(0);
        assertEquals("not resized", w, a.w, 0);
        assertEquals(x - small.width * 0.1f, small.centerX(a), small.width * 0.01f);
    }

    /** The panel does not cover the controls here, so it does not have to get out of the way. */
    @Test
    public void theSettingsStayWhileTheOpacityChanges() {
        SeekBar slider = TestApp.findSlider(editor, context.getString(R.string.touch_opacity_all));
        assertNotNull(slider);
        Bitmap before = draw(board);
        int[] place = new int[2], origin = new int[2];
        slider.getLocationInWindow(place);
        editor.getLocationInWindow(origin);
        place[0] -= origin[0];
        place[1] -= origin[1];
        Fingers fingers = new Fingers(editor);
        float y = place[1] + slider.getHeight() / 2f;
        fingers.down(0, place[0] + slider.getWidth() * 0.6f, y);
        fingers.move(0, place[0] + slider.getWidth() * 0.4f, y);
        fingers.move(0, place[0] + slider.getWidth() * 0.2f, y);
        assertTrue("Changed: " + layout.opacity, layout.opacity < 0.35f);
        for (int text : new int[]{R.string.touch_rename, R.string.touch_done, R.string.touch_add}) {
            assertTrue(TestApp.find(editor, context.getString(text)).isShown());
        }
        assertFalse("Shown at once, without the darker picture", before.sameAs(draw(board)));
        fingers.up(0);
        TestApp.runMainThread(Peek.LINGER_MS);
        assertTrue(TestApp.find(editor, context.getString(R.string.touch_rename)).isShown());
    }

    private static Bitmap draw(View view) {
        Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(bitmap));
        return bitmap;
    }

    @Test
    public void backDeselectsAndThenCloses() {
        tap(find("pad:a"));
        assertTrue(editor.onBackPressed());
        assertFalse(controller.get().isFinishing());
        assertFalse(editor.onBackPressed());
        assertTrue(controller.get().isFinishing());
    }

    @Test
    public void theScreenCanBeTurned() {
        tap(find("pad:a"));
        click(R.string.touch_turn_screen);
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE, controller.get().getRequestedOrientation());
        turn(LYING);
        assertTrue(editor.getWidth() > editor.getHeight());
        assertEquals("fills the screen", editor.getWidth(), board.getWidth());
        assertEquals(editor.getHeight(), board.getHeight());
        assertNotNull("still selected", TestApp.find(editor, context.getString(R.string.touch_choose_icon)));
        assertNotNull(TestApp.find(editor, context.getString(R.string.touch_done)));
        assertTrue(editor.onBackPressed());
        assertNull("settings only when they are wanted", TestApp.find(editor, ScrollView.class));

        controller.pause().stop().destroy();
        open(); // the choice is kept
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE, controller.get().getRequestedOrientation());
        click(R.string.touch_turn_screen);
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT, controller.get().getRequestedOrientation());
        turn(UPRIGHT);
        assertTrue(board.getHeight() < editor.getHeight() / 2);
        assertNotNull(TestApp.find(editor, ScrollView.class));
    }

    @Test
    @Config(qualifiers = "en-w673dp-h841dp-port-420dpi")
    public void anUnfoldedPhoneHasSpaceForTheSettings() {
        assertTrue(board.getHeight() <= editor.getHeight() / 2 + 1);
        assertEquals((float) editor.getHeight() / editor.getWidth(), (float) board.getWidth() / board.getHeight(), 0.02f);
        assertTrue(TestApp.find(editor, ScrollView.class).getHeight() > editor.getHeight() / 5);
    }

    @Test
    @Config(qualifiers = LYING)
    public void aLyingPhoneUsesTheWholeScreen() {
        assertEquals(editor.getWidth(), board.getWidth());
        assertEquals(editor.getHeight(), board.getHeight());
    }
}
