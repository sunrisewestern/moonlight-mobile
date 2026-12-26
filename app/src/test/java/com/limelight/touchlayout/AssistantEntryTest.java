package com.limelight.touchlayout;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.test.core.app.ApplicationProvider;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonParser;
import com.limelight.R;
import com.limelight.ai.PictureServer;
import com.limelight.shadows.ShadowGameManager;
import com.limelight.shadows.ShadowMoonBridge;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;

/** Uses the assistant where layouts are used: on top of a stream and in the editor. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 33, shadows = {ShadowMoonBridge.class, ShadowGameManager.class}, qualifiers = "zh-rCN-w915dp-h412dp-land-420dpi")
public class AssistantEntryTest {
    private static final int WIDTH = 2400;
    private static final int HEIGHT = 1080;

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private final MockWebServer server = new MockWebServer();
    private Context context;
    private LayoutStore store;
    private TouchLayout layout;

    @Before
    public void setUp() throws Exception {
        TestApp.forgetInstances();
        Field assistant = Class.forName("com.limelight.ai.Assistant").getDeclaredField("instance");
        assistant.setAccessible(true);
        assistant.set(null, null);
        server.start();
        context = ApplicationProvider.getApplicationContext();
        context.getSharedPreferences("ai", Context.MODE_PRIVATE).edit().putString("providers", "[{\"id\":\"x\",\"name\":\"Ollama\","
                + "\"protocol\":\"openai\",\"url\":\"" + server.url("/v1") + "\",\"model\":\"qwen3\",\"effort\":\"standard\"}]").commit();
        store = LayoutStore.get(context);
        layout = store.layoutFor("pc/poe2", "Path of Exile 2");
    }

    @After
    public void tearDown() throws IOException {
        server.shutdown();
    }

    private static View window() {
        return ShadowDialog.getLatestDialog().getWindow().getDecorView();
    }

    private View button(View view, int text) {
        return TestApp.find(view, context.getString(text));
    }

    private void press(View view, int text) {
        press(view, context.getString(text));
    }

    private void press(View view, String text) {
        View button = TestApp.find(view, text);
        assertNotNull(text, button);
        button.performClick();
        TestApp.runMainThread(300);
    }

    private String ask(String question, String answer) throws InterruptedException {
        server.enqueue(new MockResponse().setBody("data: {\"choices\":[{\"delta\":{\"content\":" + new JsonPrimitive(answer) + "}}]}\n\n"));
        TestApp.find(window(), EditText.class).setText(question);
        press(window(), R.string.ai_send);
        TestApp.waitUntil(() -> {
            TestApp.runMainThread(100);
            return button(window(), R.string.ai_apply) != null;
        });
        JsonObject request = JsonParser.parseString(server.takeRequest().getBody().readUtf8()).getAsJsonObject();
        return request.getAsJsonArray("messages").get(request.getAsJsonArray("messages").size() - 1).toString();
    }

    private static void save(String name) throws IOException {
        save(window(), name);
    }

    private static void save(View view, String name) throws IOException {
        Bitmap bitmap = Bitmap.createBitmap(Math.max(1, view.getWidth()), Math.max(1, view.getHeight()), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(0xFF2B3A3C);
        view.draw(canvas);
        File file = new File("build/outputs/screens", name + ".png");
        assertTrue(file.getParentFile().isDirectory() || file.getParentFile().mkdirs());
        try (FileOutputStream out = new FileOutputStream(file)) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    @Test
    public void duringAStream() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        TouchOverlay overlay = new TouchOverlay(root, new TouchOverlay.Host() {
            @Override
            public void sendGamepad(int buttons, short leftX, short leftY, short rightX, short rightY, byte leftTrigger, byte rightTrigger) {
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
            public boolean hasPicture() {
                return true;
            }

            @Override
            public void onPictureReachable(boolean reachable) {
            }

            @Override
            public void capturePicture(TouchOverlay.PictureCallback callback) {
                callback.onPicture(Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888));
            }
        }, "pc/poe2", "Path of Exile 2");
        overlay.show();
        TestApp.layOut(root, WIDTH, HEIGHT);

        overlay.openPanel();
        TestApp.layOut(root, WIDTH, HEIGHT);
        press(root, R.string.ai_assistant);
        assertNull("The panel is closed", button(root, R.string.touch_edit_layout));
        press(window(), R.string.ai_attach);
        String message = ask("给我做一个新角色的布局", "好的。\n```json\n{\"settings\":{\"checkbox_enable_hdr\":true},\"new_layout\":{\"game\":\"流放之路2\",\"name\":\"法师\","
                + "\"elements\":[{\"type\":\"button\",\"x\":90,\"y\":80,\"w\":15,\"keys\":[\"pad:a\"]}]}}\n```");
        assertTrue(message, message.contains("data:image/jpeg;base64,"));
        assertTrue("Settings wait until the next stream", shows(window(), context.getString(R.string.ai_next_stream)));
        save("ai_stream");

        press(window(), R.string.ai_apply);
        TouchGame game = store.library().gameOf(layout.id);
        TouchLayout created = game.layouts.get(game.layouts.size() - 1);
        assertEquals("法师", created.name);
        assertEquals("It is used at once", created, store.layoutFor("pc/poe2", "Path of Exile 2"));
        press(window(), R.string.touch_undo);
        assertFalse(game.layouts.contains(created));
        assertEquals(layout, store.layoutFor("pc/poe2", "Path of Exile 2"));
        press(window(), R.string.touch_close);
        assertFalse(ShadowDialog.getLatestDialog().isShowing());
    }

    private static boolean shows(View view, String text) {
        if (view instanceof TextView && ((TextView) view).getText().toString().equals(text)) {
            return true;
        }
        if (view instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
                if (shows(((ViewGroup) view).getChildAt(i), text)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The whole way from the list of layouts to a finished character. */
    @Test
    @Config(qualifiers = "zh-rCN-w412dp-h915dp-port-420dpi")
    public void buildsACharacterFromSkillsAndKeys() throws Exception {
        try (SkillServer skills = new SkillServer(folder.getRoot())) {
            LayoutsActivity activity = Robolectric.buildActivity(LayoutsActivity.class).setup().get();
            TestApp.runMainThread(100);
            press(activity.getWindow().getDecorView(), R.string.ai_build);
            EditText input = TestApp.find(window(), EditText.class);
            assertTrue(input.getText().toString(), input.getText().toString().contains("流放之路 2") && input.getText().toString().endsWith("\n"));
            save("ai_build_start");

            String question = input.getText() + "碎骨 RT / 大地震擊 LT / 躍擊 Y / 威嚇 RB / 一般攻击 X 红药 ← 蓝药→ / 回城 LB+↑ 其他都是默认";
            String message = ask(question, "好的，碎骨放在右手拇指下的大键上，其余技能围在旁边。\n```json\n{\"new_layout\":{\"game\":\"流放之路 2\","
                    + "\"name\":\"碎骨\",\"fill\":\"path_of_exile_2\",\"elements\":[{\"keys\":[\"pad:rt\"],\"skill\":[\"碎骨\",\"Boneshatter\"]},"
                    + "{\"keys\":[\"pad:lt\"],\"skill\":[\"大地震擊\"]},{\"keys\":[\"pad:y\"],\"skill\":[\"躍擊\",\"Leap Slam\"]},"
                    + "{\"keys\":[\"pad:rb\"],\"skill\":[\"威嚇头\"]},{\"keys\":[\"pad:x\"],\"role\":\"attack\",\"label\":\"一般攻击\"},"
                    + "{\"keys\":[\"pad:left\"],\"role\":\"life\",\"label\":\"红药\"},{\"keys\":[\"pad:right\"],\"role\":\"mana\",\"label\":\"蓝药\"},"
                    + "{\"keys\":[\"pad:lb\",\"pad:up\"],\"role\":\"portal\",\"label\":\"回城\"}]}}\n```");
            assertTrue(message, message.contains("碎骨 RT"));
            assertTrue("The names were loaded for this", skills.server.requests.contains("skill_gems.json"));
            LayoutPreview preview = TestApp.find(window(), LayoutPreview.class);
            assertNotNull(preview);
            assertTrue(preview.getWidth() > 0 && preview.getHeight() > 0);
            assertFalse(shows(window(), context.getString(R.string.ai_next_stream)));
            TestApp.waitUntil(() -> skills.server.requests.contains("Art/LeapSlam.webp"));
            TestApp.runMainThread(300);

            // One name was wrong. The model hears about it and about similar ones
            int count = store.library().gameOf(layout.id).layouts.size();
            server.enqueue(new MockResponse().setBody("data: {\"choices\":[{\"delta\":{\"content\":" + new JsonPrimitive("改好了。\n```json\n"
                    + "{\"new_layout\":{\"game\":\"流放之路 2\",\"name\":\"碎骨\",\"fill\":\"path_of_exile_2\",\"elements\":["
                    + "{\"keys\":[\"pad:rt\"],\"skill\":\"碎骨\"},{\"keys\":[\"pad:lt\"],\"skill\":\"大地震擊\"},{\"keys\":[\"pad:y\"],\"skill\":\"躍擊\"},"
                    + "{\"keys\":[\"pad:rb\"],\"skill\":\"威嚇\"},{\"keys\":[\"pad:x\"],\"role\":\"attack\",\"label\":\"一般攻击\"},"
                    + "{\"keys\":[\"pad:left\"],\"role\":\"life\",\"label\":\"红药\"},{\"keys\":[\"pad:right\"],\"role\":\"mana\",\"label\":\"蓝药\"},"
                    + "{\"keys\":[\"pad:lb\",\"pad:up\"],\"role\":\"portal\",\"label\":\"回城\"}]}}\n```") + "}}]}\n\n"));
            press(window(), R.string.ai_fix);
            String second = server.takeRequest().getBody().readUtf8();
            assertTrue(second, second.contains("威嚇头") && second.contains("未知技能 威嚇头，相近的有：威吓"));
            TestApp.waitUntil(() -> {
                TestApp.runMainThread(100);
                return button(window(), R.string.ai_stop) == null && button(window(), R.string.ai_fix) == null;
            });
            TestApp.waitUntil(() -> skills.server.requests.contains("Art/Intimidate.webp"));
            TestApp.runMainThread(300);
            save("ai_build");

            press(window(), R.string.ai_apply);
            TouchGame game = store.library().gameOf(layout.id);
            assertEquals(count + 1, game.layouts.size());
            TouchLayout created = game.layouts.get(count);
            assertEquals("碎骨", created.name);
            assertTrue(created.elements.stream().anyMatch(e -> e.label.equals("威嚇") && e.outputs.contains("pad:rb")));
            TestApp.waitUntil(() -> created.elements.stream().filter(e -> e.icon != null && e.icon.startsWith("img:")).count() == 4);
            save("ai_build_applied");
            press(window(), R.string.ai_open_layout);
            assertEquals(created.id, org.robolectric.Shadows.shadowOf(activity).getNextStartedActivity().getStringExtra("Layout"));
            press(window(), R.string.touch_undo);
            assertFalse(game.layouts.contains(created));
            assertNull(button(window(), R.string.ai_open_layout));
        }
    }

    @Test
    public void inTheEditor() throws Exception {
        LayoutEditorActivity activity = Robolectric.buildActivity(LayoutEditorActivity.class, LayoutEditorActivity.intent(context, layout)).setup().get();
        View editor = activity.getWindow().getDecorView();
        TestApp.layOut(editor, WIDTH, HEIGHT);
        // The selected button is the one that "this" means
        LayoutGeometry geometry = new LayoutGeometry(WIDTH, HEIGHT);
        TouchElement attack = layout.elements.get(1);
        new Fingers(editor).tap(geometry.centerX(attack), geometry.centerY(attack));
        TestApp.runMainThread(300);
        press(editor, R.string.ai_short);
        Dialog dialog = ShadowDialog.getLatestDialog();
        String before = LayoutStore.snapshot(layout);
        String message = ask("透明一点", "好的。\n```json\n{\"layout\":{\"opacity\":0.35}}\n```");
        assertTrue(message, message.contains("The selected layout:"));
        assertTrue(message, message.contains("{\\\"id\\\":\\\"" + attack.id.substring(0, 8) + "\\\",\\\"selected\\\":true"));
        press(window(), R.string.ai_apply);
        assertEquals(0.35f, layout.opacity, 0.001f);
        dialog.dismiss();
        // It is one of the changes that the editor can take back
        View undo = button(editor, R.string.touch_undo);
        assertTrue(undo.isEnabled());
        undo.performClick();
        assertEquals(before, LayoutStore.snapshot(layout));
    }

    /** Drawing a single icon by hand, without the chat. */
    @Test
    public void drawsOneIcon() throws Exception {
        TouchElement button = layout.elements.get(1);
        button.label = "大地震击";
        LayoutEditorActivity activity = Robolectric.buildActivity(LayoutEditorActivity.class, LayoutEditorActivity.intent(context, layout)).setup().get();
        layout = store.library().findLayout(layout.id);
        TouchElement element = layout.find(button.id);
        View editor = activity.getWindow().getDecorView();
        TestApp.layOut(editor, WIDTH, HEIGHT);
        LayoutGeometry geometry = new LayoutGeometry(WIDTH, HEIGHT);
        new Fingers(editor).tap(geometry.centerX(element), geometry.centerY(element));
        TestApp.runMainThread(300);
        press(editor, R.string.touch_choose_icon);
        press(editor, R.string.ai_draw_icon);
        TestApp.layOut(editor, WIDTH, HEIGHT);
        assertTrue("The label is a good start", shows(editor, "大地震击"));
        assertTrue(shows(editor, context.getString(R.string.ai_painter_in_use, context.getString(R.string.ai_painter_simple, "Ollama · qwen3"))));

        // Without another model, the one of the chat draws shapes
        server.enqueue(new MockResponse().setBody("data: {\"choices\":[{\"delta\":{\"content\":" + new JsonPrimitive("```json\n{\"background\":\"#2B1408\","
                + "\"paths\":[{\"d\":\"M5 4L19 4L19 11L14 11L14 20L10 20L10 11L5 11Z\",\"fill\":\"#F2994A\"}]}\n```") + "}}]}\n\n"));
        press(editor, R.string.ai_draw);
        TestApp.waitUntil(() -> button(editor, R.string.ai_use_icon) != null);
        String request = server.takeRequest().getBody().readUtf8();
        assertTrue(request, request.contains("大地震击") && request.contains("Answer only with JSON"));
        TestApp.layOut(editor, WIDTH, HEIGHT);
        save(editor, "icon_drawn");

        try (PictureServer pictures = new PictureServer()) {
            context.getSharedPreferences("ai", Context.MODE_PRIVATE).edit().putString("providers", "[{\"id\":\"p\",\"name\":\"OpenAI\",\"url\":\""
                    + pictures.server.url("/v1") + "\",\"model\":\"\"}]").putString("painter", "p").putString("painter_model", "gpt-image-2.6-flare").commit();
            press(editor, "大地震击");
            TestApp.find(window(), EditText.class).setText("a burning hammer");
            save("icon_description");
            press(window(), android.R.string.ok);
            TestApp.runMainThread(100);
            pictures.slow = true;
            press(editor, R.string.ai_draw_again);
            assertNotNull(button(editor, R.string.ai_stop));
            // It goes on while the chooser is closed
            press(editor, R.string.touch_close);
            pictures.slow = false;
            press(editor, R.string.touch_choose_icon);
            TestApp.layOut(editor, WIDTH, HEIGHT);
            TestApp.waitUntil(() -> button(editor, R.string.ai_use_icon) != null);
            assertEquals(1, pictures.prompts.size());
            assertTrue(pictures.prompts.get(0).contains("a burning hammer"));
            TestApp.layOut(editor, WIDTH, HEIGHT);
            save(editor, "icon_painted");

            pictures.refused = "hammer";
            press(editor, R.string.ai_draw_again);
            TestApp.waitUntil(() -> button(editor, R.string.ai_stop) == null);
            assertNotNull("The last picture is still there", button(editor, R.string.ai_use_icon));
            press(editor, R.string.ai_use_icon);
        }
        assertNull("The chooser is closed", button(editor, R.string.ai_draw_icon));
        assertTrue(element.icon, element.icon.startsWith("img:"));
        assertEquals("a burning hammer", store.pictureName(element.icon));
        assertEquals(0xFFD2691E, IconLibrary.get(context).picture(element.icon).getPixel(5, 5));
    }
}
