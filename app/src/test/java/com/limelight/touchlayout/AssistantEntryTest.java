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
import com.limelight.shadows.ShadowGameManager;
import com.limelight.shadows.ShadowMoonBridge;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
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
        View button = button(view, text);
        assertNotNull(context.getString(text), button);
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
        Bitmap bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(0xFF2B3A3C);
        window().draw(canvas);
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

    @Test
    public void inTheEditor() throws Exception {
        LayoutEditorActivity activity = Robolectric.buildActivity(LayoutEditorActivity.class, LayoutEditorActivity.intent(context, layout)).setup().get();
        View editor = activity.getWindow().getDecorView();
        TestApp.layOut(editor, WIDTH, HEIGHT);
        press(editor, R.string.ai_short);
        Dialog dialog = ShadowDialog.getLatestDialog();
        String before = LayoutStore.snapshot(layout);
        String message = ask("透明一点", "好的。\n```json\n{\"layout\":{\"opacity\":0.35}}\n```");
        assertTrue(message, message.contains("The selected layout:"));
        press(window(), R.string.ai_apply);
        assertEquals(0.35f, layout.opacity, 0.001f);
        dialog.dismiss();
        // It is one of the changes that the editor can take back
        View undo = button(editor, R.string.touch_undo);
        assertTrue(undo.isEnabled());
        undo.performClick();
        assertEquals(before, LayoutStore.snapshot(layout));
    }
}
