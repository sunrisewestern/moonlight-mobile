package com.limelight.touchlayout;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;

import androidx.preference.PreferenceFragmentCompat;
import androidx.test.core.app.ApplicationProvider;

import com.limelight.R;
import com.limelight.preferences.SeekBarPreference;
import com.limelight.preferences.StreamSettings;
import com.limelight.shadows.ShadowGameManager;
import com.limelight.shadows.ShadowMoonBridge;
import com.limelight.ui.GamepadBackdrop;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Random;

/** Draws every screen the way a phone does, into app/build/outputs/screens. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 33, application = Application.class, shadows = {ShadowMoonBridge.class, ShadowGameManager.class},
        qualifiers = "zh-rCN-w915dp-h412dp-land-420dpi")
public class ScreensTest {
    private static final int WIDTH = 2400;
    private static final int HEIGHT = 1080;
    private static final File OUTPUT = new File("build/outputs/screens");

    private Context context;
    private LayoutStore store;
    private FrameLayout root;
    private Fingers fingers;
    private TouchOverlay overlay;
    private TouchLayout layout;

    private static final class QuietHost implements TouchOverlay.Host {
        /** Shown if this phone is only a gamepad. */
        private final GamepadBackdrop backdrop;

        QuietHost(GamepadBackdrop backdrop) {
            this.backdrop = backdrop;
        }

        @Override
        public boolean hasPicture() {
            return backdrop == null;
        }

        @Override
        public void onPictureReachable(boolean reachable) {
            if (backdrop != null) {
                backdrop.setTouchpad(reachable);
            }
        }

        @Override
        public void sendGamepad(int buttons, short leftX, short leftY, short rightX, short rightY,
                                byte leftTrigger, byte rightTrigger) {
        }

        @Override
        public void sendKey(int virtualKey, boolean down, int modifiers) {
        }

        @Override
        public void sendMouseButton(int button, boolean down) {
        }

        @Override
        public void sendWheel(int direction) {
        }

        @Override
        public void setPictureTouch(TouchLayout.MenuTouch mode) {
        }

        @Override
        public void toggleKeyboard() {
        }

        @Override
        public void showGameMenu() {
        }

        @Override
        public void capturePicture(TouchOverlay.PictureCallback callback) {
            Bitmap picture = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
            drawScene(new Canvas(picture));
            callback.onPicture(picture);
        }
    }

    @Before
    public void setUp() {
        TestApp.forgetInstances();
        context = new ContextThemeWrapper(ApplicationProvider.getApplicationContext(), R.style.StreamTheme);
        store = LayoutStore.get(context);
        root = new FrameLayout(context);
        View picture = new View(context) {
            @Override
            protected void onDraw(Canvas canvas) {
                drawScene(canvas);
            }
        };
        root.addView(picture, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        fingers = new Fingers(root);
        overlay = new TouchOverlay(root, new QuietHost(null), "pc/poe2", "Path of Exile 2");
        layout = store.layoutFor("pc/poe2", "Path of Exile 2");
        overlay.show();
        TestApp.show(root, WIDTH, HEIGHT);
    }

    /** Something to put the controls on: a dim cave with a few lights. */
    private static void drawScene(Canvas canvas) {
        int w = canvas.getWidth(), h = canvas.getHeight();
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new LinearGradient(0, 0, 0, h, 0xFF2B3A3C, 0xFF14181C, Shader.TileMode.CLAMP));
        canvas.drawPaint(paint);
        Random random = new Random(7);
        paint.setShader(null);
        for (int i = 0; i < 46; i++) {
            float x = random.nextFloat() * w, y = random.nextFloat() * h, size = (0.05f + 0.14f * random.nextFloat()) * h;
            Path rock = new Path();
            for (int corner = 0; corner < 7; corner++) {
                double angle = corner * Math.PI * 2 / 7;
                float radius = size * (0.6f + 0.4f * random.nextFloat());
                float cornerX = x + (float) Math.cos(angle) * radius, cornerY = y + (float) Math.sin(angle) * radius * 0.6f;
                if (corner == 0) {
                    rock.moveTo(cornerX, cornerY);
                } else {
                    rock.lineTo(cornerX, cornerY);
                }
            }
            rock.close();
            paint.setColor(random.nextBoolean() ? 0x182F4A46 : 0x30070A0C);
            canvas.drawPath(rock, paint);
        }
        float[][] lights = {{0.5f, 0.5f, 0.5f}, {0.28f, 0.2f, 0.25f}, {0.74f, 0.3f, 0.28f}};
        int[] colors = {0x66E0B070, 0x5560C0D0, 0x55E07040};
        for (int i = 0; i < lights.length; i++) {
            float x = lights[i][0] * w, y = lights[i][1] * h, radius = lights[i][2] * h;
            paint.setShader(new RadialGradient(x, y, radius, colors[i], 0, Shader.TileMode.CLAMP));
            canvas.drawCircle(x, y, radius, paint);
        }
    }

    static Bitmap save(View view, String name) throws IOException {
        Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(bitmap));
        assertTrue(OUTPUT.isDirectory() || OUTPUT.mkdirs());
        try (FileOutputStream out = new FileOutputStream(new File(OUTPUT, name + ".png"))) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
        return bitmap;
    }

    private Bitmap saveStream(String name) throws IOException {
        TestApp.show(root, WIDTH, HEIGHT);
        return save(root, name);
    }

    private TouchElement find(String... outputs) {
        for (TouchElement element : layout.elements) {
            if (element.outputs.equals(java.util.Arrays.asList(outputs))) {
                return element;
            }
        }
        throw new AssertionError("No control for " + String.join("+", outputs));
    }

    private void tap(TouchElement element) {
        LayoutGeometry geometry = new LayoutGeometry(WIDTH, HEIGHT);
        fingers.tap(geometry.centerX(element), geometry.centerY(element));
        TestApp.show(root, WIDTH, HEIGHT);
    }

    private void click(int text) {
        View view = TestApp.find(root, context.getString(text));
        assertNotNull(context.getString(text), view);
        view.performClick();
        TestApp.show(root, WIDTH, HEIGHT);
    }

    /** Gives the buttons the icons and names of a character. */
    private void dressUp() {
        String[][] skills = {
                {"pad:rb", "glyph:bow-arrow", "普攻"}, {"pad:a", "glyph:lightning-bolt", "闪电箭"},
                {"pad:x", "glyph:snowflake", "冰霜射击"}, {"pad:y", "glyph:arrow-projectile-multiple", "箭雨"},
                {"pad:rt", "glyph:weather-tornado", "龙卷射击"}, {"pad:b", "glyph:run-fast", "翻滚"},
        };
        for (String[] skill : skills) {
            TouchElement element = find(skill[0]);
            element.icon = skill[1];
            element.label = skill[2];
        }
        find("pad:lt", "pad:a").icon = "glyph:fire";
        find("pad:lt", "pad:x").icon = "glyph:flag-variant";
        find("pad:lt", "pad:y").icon = "glyph:wizard-hat";
        overlay.hide();
        overlay.show();
        TestApp.show(root, WIDTH, HEIGHT);
    }

    @Test
    public void stream() throws IOException {
        saveStream("combat_preset");
        dressUp();
        saveStream("combat");

        LayoutGeometry geometry = new LayoutGeometry(WIDTH, HEIGHT);
        fingers.down(0, 420, 760);
        fingers.move(0, 540, 690);
        TouchElement skill = find("pad:y");
        fingers.down(1, geometry.centerX(skill), geometry.centerY(skill));
        fingers.move(1, geometry.centerX(skill) - 80, geometry.centerY(skill) - 90);
        saveStream("combat_aiming");
        TestApp.runMainThread(TouchEngine.AIM_SETTLE_MS);
        saveStream("combat_in_use");
        fingers.up(1);
        fingers.up(0);
        TestApp.runMainThread(300);

        tap(find(Output.APP_MENU_PAGE));
        saveStream("menu");
    }

    /** Nothing is left of the controls while the button that hides them is held. */
    @Test
    public void peek() throws IOException {
        TouchElement peek = new TouchElement();
        peek.setOutputs(Output.parse(Output.APP_PEEK));
        LayoutGeometry geometry = new LayoutGeometry(WIDTH, HEIGHT);
        geometry.place(peek, geometry.unit * 0.365f, geometry.unit * 0.085f);
        layout.elements.add(peek);
        dressUp();
        saveStream("peek_before");
        Bitmap scene = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
        drawScene(new Canvas(scene));

        fingers.down(0, 420, 760);
        fingers.move(0, 540, 690);
        fingers.down(1, geometry.centerX(peek), geometry.centerY(peek));
        assertTrue(scene.sameAs(saveStream("peek")));
        fingers.up(1);
        assertFalse(scene.sameAs(saveStream("peek_after")));
        fingers.up(0);
    }

    @Test
    public void gamepad() throws IOException {
        for (String game : new String[]{"Desktop", "Path of Exile 2"}) {
            ((ViewGroup) root.getParent()).removeView(root);
            root = new FrameLayout(context);
            fingers = new Fingers(root);
            GamepadBackdrop backdrop = new GamepadBackdrop(context);
            backdrop.setGame(game);
            root.addView(backdrop, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            overlay = new TouchOverlay(root, new QuietHost(backdrop), "pc/" + game, game);
            layout = store.layoutFor("pc/" + game, game);
            overlay.show();
            saveStream(game.equals("Desktop") ? "gamepad_standard" : "gamepad_preset");
        }
        dressUp();
        saveStream("gamepad");
        tap(find(Output.APP_MENU_PAGE));
        saveStream("gamepad_touchpad");
        tap(find(Output.APP_MENU_PAGE));
        overlay.openEditor();
        saveStream("gamepad_editor");
        tap(find("pad:a"));
        click(R.string.touch_choose_icon);
        click(R.string.touch_icons_mine);
        assertNull("there is no picture", shown(R.string.touch_snip));
    }

    @Test
    public void panel() throws IOException {
        TouchGame game = store.library().gameOf(layout.id);
        for (String name : new String[]{"闪电箭 游侠", "召唤 女巫"}) {
            game.layouts.add(LayoutStore.duplicate(layout, name));
        }
        tap(find(Output.APP_PANEL));
        saveStream("panel");
    }

    /** Drags the thumb of the first slider with this label and does not let go. */
    private void dragSlider(int label, float to) {
        SeekBar bar = TestApp.findSlider(root, context.getString(label));
        assertNotNull(bar);
        bar.requestRectangleOnScreen(new Rect(0, 0, bar.getWidth(), bar.getHeight()), true);
        TestApp.show(root, WIDTH, HEIGHT);
        Rect place = new Rect(0, 0, bar.getWidth(), bar.getHeight());
        root.offsetDescendantRectToMyCoords(bar, place);
        float left = place.left + bar.getPaddingLeft(), width = place.width() - bar.getPaddingLeft() - bar.getPaddingRight();
        float from = (float) bar.getProgress() / bar.getMax();
        fingers.down(0, left + from * width, place.exactCenterY());
        fingers.move(0, left + (from + to) / 2 * width, place.exactCenterY());
        fingers.move(0, left + to * width, place.exactCenterY());
        TestApp.show(root, WIDTH, HEIGHT);
    }

    /** The brightness of the controls can be judged while it changes. */
    @Test
    public void opacity() throws IOException {
        dressUp();
        tap(find(Output.APP_PANEL));
        dragSlider(R.string.touch_opacity_all, 0.2f);
        saveStream("opacity_panel");
        assertEquals(0.24f, layout.opacity, 0.03f);
        assertNull("The rest of the panel is out of the way", shown(R.string.touch_edit_layout));
        fingers.up(0);
        TestApp.runMainThread(Peek.LINGER_MS);
        assertNotNull(shown(R.string.touch_edit_layout));
        saveStream("opacity_panel_after");
        overlay.onBackPressed();

        overlay.openEditor();
        TestApp.show(root, WIDTH, HEIGHT);
        click(R.string.touch_layout_settings);
        saveStream("opacity_editor_before");
        dragSlider(R.string.touch_opacity_all, 0.5f);
        saveStream("opacity_editor");
        assertNull(shown(R.string.touch_done));
        fingers.up(0);
        TestApp.runMainThread(Peek.LINGER_MS);
        assertNotNull(shown(R.string.touch_done));
        saveStream("opacity_editor_after");
    }

    private View shown(int text) {
        View view = TestApp.find(root, context.getString(text));
        return view != null && view.isShown() ? view : null;
    }

    @Test
    public void editor() throws IOException {
        dressUp();
        overlay.openEditor();
        saveStream("editor_overview");
        tap(find("pad:a"));
        saveStream("editor");
        View change = TestApp.find(root, context.getString(R.string.touch_mapping) + ": " + context.getString(R.string.touch_change));
        assertNotNull(change);
        change.performClick();
        saveStream("editor_mapping");
        overlay.onBackPressed();
        ScrollView settings = TestApp.find(root, ScrollView.class);
        for (int page = 2; page <= 4; page++) {
            settings.scrollBy(0, settings.getHeight() - 100);
            saveStream("editor_page_" + page);
        }
        click(R.string.touch_choose_icon);
        saveStream("icons_skills_empty");
        click(R.string.touch_icons_mine);
        saveStream("icons_mine_empty");
        for (int i = 0; i < 5; i++) {
            Bitmap picture = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
            picture.eraseColor(0xFF000000 | new Random(i).nextInt(0xFFFFFF));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            picture.compress(Bitmap.CompressFormat.PNG, 100, out);
            assertNotNull(BitmapFactory.decodeByteArray(out.toByteArray(), 0, out.size()));
            IconLibrary.get(context).addPicture(picture, "图片 " + (i + 1));
        }
        click(R.string.touch_icons_mine);
        saveStream("icons_mine");
        click(R.string.touch_icons_element);
        saveStream("icons");
        overlay.onBackPressed();
        overlay.onBackPressed();
        click(R.string.touch_add);
        saveStream("editor_add");
        overlay.onBackPressed();
        click(R.string.touch_layout_settings);
        saveStream("editor_layout_settings");
        click(R.string.touch_close);
        fingers.tap(500, 700);
        saveStream("editor_stick");
    }

    @Test
    public void snip() throws IOException {
        overlay.openEditor();
        TestApp.show(root, WIDTH, HEIGHT);
        tap(find("pad:x"));
        click(R.string.touch_choose_icon);
        click(R.string.touch_icons_mine);
        click(R.string.touch_snip);
        saveStream("snip");
        click(R.string.touch_snip_use);
        assertTrue(find("pad:x").icon.startsWith(LayoutStore.PICTURE_PREFIX));
        saveStream("snip_used");
    }

    @Test
    public void layouts() throws IOException {
        TouchGame game = store.library().gameOf(layout.id);
        game.layouts.add(LayoutStore.duplicate(layout, "闪电箭 游侠"));
        dressUp();
        Activity activity = Robolectric.buildActivity(LayoutsActivity.class).setup().get();
        TestApp.runMainThread(50);
        View content = activity.getWindow().getDecorView();
        assertEquals(2, store.library().games.size());
        save(content, "layouts");
    }

    @Test
    @Config(qualifiers = "zh-rCN-w412dp-h915dp-port-420dpi")
    public void layoutsUpright() throws IOException {
        Activity activity = Robolectric.buildActivity(LayoutsActivity.class).setup().get();
        TestApp.runMainThread(50);
        save(activity.getWindow().getDecorView(), "layouts_upright");
    }

    private StreamSettings openSettings() {
        StreamSettings activity = Robolectric.buildActivity(StreamSettings.class).setup().get();
        TestApp.runMainThread(500);
        return activity;
    }

    @Test
    public void settings() throws IOException {
        StreamSettings activity = openSettings();
        save(activity.getWindow().getDecorView(), "settings");
        activity.openPage("page_touch", "checkbox_hide_osc_when_has_gamepad");
        TestApp.runMainThread(500);
        save(activity.getWindow().getDecorView(), "settings_touch");
    }

    /** The older controls are not visible in the settings, so the dialog shows samples. */
    @Test
    public void opacityOfOlderControls() throws IOException {
        StreamSettings activity = openSettings();
        String[][] sliders = {{"page_touch", "seekbar_osc_opacity"}, {"page_touch", "seekbar_osc_free_analog_stick_opacity"},
                {"page_keyboard", "seekbar_keyboard_axi_opacity"}};
        for (String[] slider : sliders) {
            activity.openPage(slider[0], slider[1]);
            TestApp.runMainThread(500);
            PreferenceFragmentCompat page = (PreferenceFragmentCompat) activity.getSupportFragmentManager().findFragmentById(R.id.stream_settings);
            SeekBarPreference preference = page.findPreference(slider[1]);
            assertNotNull(slider[1], preference);
            preference.showDialog();
            TestApp.runMainThread(100);
            View dialog = ShadowDialog.getLatestDialog().getWindow().getDecorView();
            SeekBar bar = TestApp.find(dialog, SeekBar.class);
            for (int percent : new int[]{100, 40}) {
                bar.setProgress(percent);
                TestApp.layOut(dialog, dialog.getWidth(), dialog.getHeight());
                save(dialog, slider[1] + "_" + percent);
            }
            ShadowDialog.getLatestDialog().dismiss();
        }
    }

    @Test
    @Config(qualifiers = "zh-rCN-w412dp-h915dp-port-420dpi")
    public void settingsUpright() throws IOException {
        StreamSettings activity = openSettings();
        View root = activity.getWindow().getDecorView();
        save(root, "settings_upright");
        ((android.widget.EditText) activity.findViewById(R.id.settings_search)).setText("振动");
        TestApp.runMainThread(100);
        save(root, "settings_search");
        activity.openPage("page_video", null);
        TestApp.runMainThread(500);
        save(root, "settings_video");
    }

    @Test
    public void editorWithoutStream() throws IOException {
        Activity activity = Robolectric.buildActivity(LayoutEditorActivity.class,
                LayoutEditorActivity.intent(context, layout)).setup().get();
        TestApp.runMainThread(50);
        assertTrue(!activity.isFinishing());
        save(activity.getWindow().getDecorView(), "editor_activity");
    }

    private static void clickIn(View view, String text) {
        View found = TestApp.find(view, text);
        assertNotNull(text, found);
        found.performClick();
        TestApp.runMainThread(100);
    }

    @Test
    @Config(qualifiers = "zh-rCN-w412dp-h915dp-port-420dpi")
    public void editorUpright() throws IOException {
        dressUp();
        LayoutEditorActivity activity = Robolectric.buildActivity(LayoutEditorActivity.class,
                LayoutEditorActivity.intent(context, layout)).setup().get();
        TestApp.runMainThread(100);
        View window = activity.getWindow().getDecorView();
        save(window, "editor_upright_overview");
        Bitmap game = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
        drawScene(new Canvas(game));
        LayoutEditorView editor = TestApp.find(window, LayoutEditorView.class);
        editor.setBackgroundPicture(game);
        View board = editor.getChildAt(0);
        LayoutGeometry geometry = new LayoutGeometry(board.getWidth(), board.getHeight());
        TouchElement skill = find("pad:a");
        new Fingers(board).tap(geometry.centerX(skill), geometry.centerY(skill));
        TestApp.runMainThread(100);
        save(window, "editor_upright");
        clickIn(window, context.getString(R.string.touch_mapping) + ": " + context.getString(R.string.touch_change));
        save(window, "editor_upright_mapping");
        editor.onBackPressed();
        clickIn(window, context.getString(R.string.touch_choose_icon));
        clickIn(window, context.getString(R.string.touch_icons_mine));
        save(window, "editor_upright_icons");
        editor.onBackPressed();
        clickIn(window, context.getString(R.string.touch_add));
        clickIn(window, "LT");
        clickIn(window, "X");
        save(window, "editor_upright_add");
        editor.onBackPressed();

        SnipView snip = new SnipView(new Ui(activity), game, () -> {
        }, picture -> {
        });
        editor.addView(snip);
        TestApp.runMainThread(100);
        save(window, "snip_upright");
    }
}
