package com.limelight.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.Preference;
import androidx.preference.PreferenceManager;
import androidx.test.core.app.ApplicationProvider;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.limelight.R;
import com.limelight.preferences.StreamSettings;
import com.limelight.shadows.ShadowGameManager;
import com.limelight.shadows.ShadowMoonBridge;
import com.limelight.touchlayout.LayoutStore;
import com.limelight.touchlayout.TouchLayout;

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
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.mockwebserver.SocketPolicy;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 33, shadows = {ShadowMoonBridge.class, ShadowGameManager.class}, qualifiers = "zh-rCN-w412dp-h915dp-port-420dpi")
public class AssistantScreenTest {
    private final MockWebServer server = new MockWebServer();
    private Context context;
    private SharedPreferences prefs;
    private StreamSettings activity;
    private AiFragment page;

    @Before
    public void setUp() throws IOException {
        server.start();
        try {
            for (Class<?> type : new Class<?>[]{Assistant.class, LayoutStore.class}) { // they belong to the app of another test
                Field instance = type.getDeclaredField("instance");
                instance.setAccessible(true);
                instance.set(null, null);
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        context = ApplicationProvider.getApplicationContext();
        prefs = PreferenceManager.getDefaultSharedPreferences(context);
        for (Provider provider : Providers.all(context)) {
            Providers.delete(context, provider);
        }
        activity = Robolectric.buildActivity(StreamSettings.class).setup().get();
        activity.openPage("page_ai", null);
        idle();
        page = (AiFragment) activity.getSupportFragmentManager().findFragmentById(R.id.stream_settings);
    }

    @After
    public void tearDown() throws IOException {
        Assistant.get(activity).clear();
        server.shutdown();
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS);
    }

    private static void waitUntil(BooleanSupplier condition) {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (!condition.getAsBoolean() && System.nanoTime() < end) {
            idle();
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        }
        assertTrue("Nothing happened", condition.getAsBoolean());
        idle();
    }

    private void click(String key) {
        Preference preference = page.findPreference(key);
        assertNotNull(key, preference);
        preference.performClick();
        idle();
    }

    private static Dialog dialog() {
        return ShadowDialog.getLatestDialog();
    }

    /** The visible text of a window. */
    private static String text(View view) {
        StringBuilder text = new StringBuilder();
        if (view.getVisibility() == View.VISIBLE) {
            if (view instanceof TextView) {
                text.append(((TextView) view).getText()).append('\n');
            } else if (view instanceof ViewGroup) {
                for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
                    text.append(text(((ViewGroup) view).getChildAt(i)));
                }
            }
        }
        return text.toString();
    }

    private static void choose(AlertDialog dialog, int item) {
        dialog.getListView().performItemClick(null, item, item);
    }

    private static String shown() {
        return text(dialog().getWindow().getDecorView());
    }

    private static View find(View view, String text) {
        if (view instanceof TextView && ((TextView) view).getText().toString().equals(text) && view.isShown()) {
            return view;
        }
        View found = null;
        if (view instanceof ViewGroup) {
            for (int i = 0; found == null && i < ((ViewGroup) view).getChildCount(); i++) {
                found = find(((ViewGroup) view).getChildAt(i), text);
            }
        }
        return found;
    }

    private void press(int text) {
        View view = find(dialog().getWindow().getDecorView(), activity.getString(text));
        assertNotNull(activity.getString(text), view);
        view.performClick();
        idle();
    }

    private static EditText input(View view) {
        if (view instanceof EditText) {
            return (EditText) view;
        }
        EditText found = null;
        if (view instanceof ViewGroup) {
            for (int i = 0; found == null && i < ((ViewGroup) view).getChildCount(); i++) {
                found = input(((ViewGroup) view).getChildAt(i));
            }
        }
        return found;
    }

    private void ask(String question) {
        input(dialog().getWindow().getDecorView()).setText(question);
        press(R.string.ai_send);
    }

    private static void save(View view, String name) {
        File folder = new File("build/outputs/screens");
        folder.mkdirs();
        Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(0xFF808080);
        view.draw(canvas);
        try (FileOutputStream out = new FileOutputStream(new File(folder, name + ".png"))) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static void enqueue(MockWebServer server, String answer) {
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < answer.length(); i += 9) {
            JsonObject delta = new JsonObject();
            delta.addProperty("content", answer.substring(i, Math.min(answer.length(), i + 9)));
            JsonObject choice = new JsonObject();
            choice.add("delta", delta);
            JsonArray choices = new JsonArray();
            choices.add(choice);
            JsonObject event = new JsonObject();
            event.add("choices", choices);
            body.append("data: ").append(event).append("\n\n");
        }
        server.enqueue(new MockResponse().setBody(body.append("data: [DONE]\n\n").toString()));
    }

    private Provider addService() {
        Provider provider = new Provider();
        provider.name = "DeepSeek";
        provider.url = server.url("/v1").toString();
        provider.model = "deepseek-chat";
        Providers.save(context, provider, "secret");
        return provider;
    }

    private String lastMessage(RecordedRequest request) {
        JsonArray messages = JsonParser.parseString(request.getBody().readUtf8()).getAsJsonObject().getAsJsonArray("messages");
        return messages.get(messages.size() - 1).getAsJsonObject().get("content").getAsString();
    }

    @Test
    public void setsUpService() throws Exception {
        save(activity.getWindow().getDecorView(), "ai_page_empty");
        click("ai_open"); // asks for a service first
        AlertDialog chooser = (AlertDialog) dialog();
        save(chooser.getWindow().getDecorView(), "ai_services");
        assertEquals(Provider.PRESETS.length + 1, chooser.getListView().getAdapter().getCount());
        choose(chooser, 3); // DeepSeek
        idle();
        Dialog editor = dialog();
        assertTrue(shown(), shown().contains("DeepSeek") && shown().contains("https://api.deepseek.com/v1"));
        assertFalse(shown().contains(activity.getString(R.string.ai_not_encrypted)));
        ((EditText) editor.findViewById(R.id.ai_url)).setText(server.url("/v1").toString());
        ((EditText) editor.findViewById(R.id.ai_key)).setText("secret");
        assertTrue(shown().contains(activity.getString(R.string.ai_not_encrypted)));

        server.enqueue(new MockResponse().setBody("{\"data\":[{\"id\":\"deepseek-chat\"},{\"id\":\"deepseek-reasoner\"}]}"));
        editor.findViewById(R.id.ai_choose_model).performClick();
        waitUntil(() -> dialog() != editor);
        ListView list = findList(dialog().getWindow().getDecorView());
        list.performItemClick(null, 1, 1);
        idle();
        assertEquals("deepseek-reasoner", ((EditText) editor.findViewById(R.id.ai_model)).getText().toString());

        enqueue(server, "OK");
        editor.findViewById(R.id.ai_test).performClick();
        TextView result = editor.findViewById(R.id.ai_result);
        waitUntil(() -> result.getText().toString().equals(activity.getString(R.string.ai_test_passed, "OK")));
        save(editor.getWindow().getDecorView(), "ai_service");
        server.enqueue(new MockResponse().setResponseCode(401).setBody("{\"error\":{\"message\":\"bad key\"}}"));
        editor.findViewById(R.id.ai_test).performClick();
        waitUntil(() -> result.getText().toString().contains("bad key"));

        ((AlertDialog) editor).getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        idle();
        assertFalse(editor.isShowing());
        Provider saved = Providers.current(context);
        assertEquals("deepseek-reasoner", saved.model);
        assertEquals("secret", Providers.key(context, saved));
        assertNotNull(page.findPreference("ai_service_" + saved.id));
        assertNull(page.findPreference("ai_used_service"));

        Providers.save(context, Provider.of(Provider.PRESETS[0]), "");
        page.onResume();
        idle();
        assertNotNull(page.findPreference("ai_used_service"));
        save(activity.getWindow().getDecorView(), "ai_page");
        click("ai_service_" + saved.id);
        ((AlertDialog) dialog()).getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
        idle();
        ((AlertDialog) dialog()).getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        idle();
        assertEquals(1, Providers.all(context).size());
        assertEquals("", Providers.key(context, saved));
    }

    private static ListView findList(View view) {
        if (view instanceof ListView) {
            return (ListView) view;
        }
        ListView found = null;
        if (view instanceof ViewGroup) {
            for (int i = 0; found == null && i < ((ViewGroup) view).getChildCount(); i++) {
                found = findList(((ViewGroup) view).getChildAt(i));
            }
        }
        return found;
    }

    @Test
    public void chatGptAccountIsMarkedAsUnofficial() {
        click("ai_add_service");
        for (int i = 0; i < Provider.PRESETS.length; i++) {
            if (Provider.PRESETS[i].protocol == Provider.Protocol.chatgpt) {
                choose((AlertDialog) dialog(), i);
                break;
            }
        }
        idle();
        assertTrue(shown().contains(activity.getString(R.string.ai_login_note)));
        assertFalse(shown().contains(activity.getString(R.string.ai_key)));
        save(dialog().getWindow().getDecorView(), "ai_chatgpt");
    }

    @Test
    public void proposesChangesThatCanBeUndone() throws Exception {
        addService();
        prefs.edit().putString("list_fps", "60").putString("list_resolution", "1920x1080").putInt("seekbar_bitrate_kbps", 20000).apply();
        TouchLayout layout = LayoutStore.get(context).library().games.get(0).layouts.get(0);
        Assistant.get(activity).setLayout(layout);
        click("ai_open");
        save(dialog().getWindow().getDecorView(), "ai_chat_start");
        String button = layout.elements.stream().filter(e -> !e.isStick()).findFirst().get().id;
        enqueue(server, "你的屏幕支持 120 Hz，提高**帧率**能明显降低延迟：\n- 帧率改成 120\n- 码率相应提高\n\n技能按钮也放大了一点。\n\n```json\n"
                + "{\"settings\":{\"list_fps\":\"120\",\"seekbar_bitrate_kbps\":40000,\"nonsense\":true},"
                + "\"layout\":{\"elements\":[{\"id\":\"" + button.substring(0, 8) + "\",\"w\":19}]}}\n```");
        ask("怎样降低延迟？技能按钮也太小了");
        Assistant assistant = Assistant.get(activity);
        waitUntil(() -> !assistant.isRunning());
        assertNull(assistant.turns().get(0).failure);
        assertFalse(shown(), shown().contains("json"));
        assertTrue(shown(), shown().contains("• 帧率改成 120") && shown().contains("60") && shown().contains("nonsense"));
        save(dialog().getWindow().getDecorView(), "ai_chat");
        RecordedRequest request = server.takeRequest();
        String body = request.getBody().clone().readUtf8();
        assertTrue(body, body.contains("list_fps | ") && body.contains("pad:rt") && !body.contains("{settings}") && !body.contains("secret"));
        assertTrue(body.contains("the user wants an own icon, draw it") && !body.contains("{drawing}") && !body.contains("\\\"prompt\\\""));
        assertTrue(lastMessage(request).endsWith("</state>\n\n怎样降低延迟？技能按钮也太小了"));

        press(R.string.ai_apply);
        assertEquals("120", prefs.getString("list_fps", ""));
        assertEquals(40000, prefs.getInt("seekbar_bitrate_kbps", 0));
        assertTrue(shown().contains(activity.getString(R.string.ai_applied)));

        enqueue(server, "好的");
        ask("再详细说说");
        waitUntil(() -> !assistant.isRunning());
        String second = lastMessage(server.takeRequest());
        assertTrue(second, second.contains("The user has applied your last proposal. The app had to skip parts of it"));
        assertTrue(second.contains("\"list_fps\":\"120\""));

        press(R.string.touch_undo);
        assertEquals("60", prefs.getString("list_fps", ""));
        assertTrue(shown().contains(activity.getString(R.string.ai_undone)));
        press(R.string.ai_new_chat);
        assertTrue(assistant.turns().isEmpty());
        assertTrue(shown().contains(activity.getString(R.string.ai_introduction)));
    }

    @Test
    public void failuresCanBeTriedAgain() {
        addService();
        click("ai_open");
        server.enqueue(new MockResponse().setResponseCode(429).setBody("{\"error\":{\"message\":\"quota\"}}"));
        press(R.string.ai_question_latency);
        Assistant assistant = Assistant.get(activity);
        waitUntil(() -> !assistant.isRunning());
        assertTrue(shown(), shown().contains("quota"));
        enqueue(server, "提高帧率。");
        press(R.string.ai_retry);
        waitUntil(() -> !assistant.isRunning());
        assertEquals(1, assistant.turns().size());
        assertTrue(shown(), shown().contains("提高帧率。") && !shown().contains("quota"));

        server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE));
        ask("还有吗？");
        assertTrue(assistant.isRunning());
        press(R.string.ai_stop);
        assertFalse(assistant.isRunning());
        assertTrue(shown().contains(activity.getString(R.string.ai_stopped)));
        dialog().dismiss();
    }

    private Provider addPictureService(PictureServer pictures) {
        Provider provider = new Provider();
        provider.name = "OpenAI";
        provider.url = pictures.server.url("/v1").toString();
        Providers.save(context, provider, "paint");
        return provider;
    }

    @Test
    public void choosesAModelForDrawing() throws Exception {
        assertNull("Nothing to choose from", page.findPreference("ai_painter"));
        Provider claude = Provider.of(Provider.PRESETS[0]);
        Providers.save(context, claude, "");
        page.onResume();
        assertEquals(activity.getString(R.string.ai_painter_follow), page.findPreference("ai_painter").getSummary());
        click("ai_painter");
        assertTrue("Claude does not generate pictures", shown().contains(activity.getString(R.string.ai_painter_no_service)));
        assertNull(find(dialog().getWindow().getDecorView(), claude.name));
        dialog().dismiss();

        try (PictureServer pictures = new PictureServer()) {
            Provider provider = addPictureService(pictures);
            click("ai_painter");
            Dialog editor = dialog();
            find(editor.getWindow().getDecorView(), "OpenAI").performClick();
            waitUntil(() -> dialog() != editor);
            ListView list = findList(dialog().getWindow().getDecorView());
            assertEquals("Only those that paint", 2, list.getAdapter().getCount());
            list.performItemClick(null, 0, 0);
            idle();
            assertEquals("gpt-image-2.6-flare", input(editor.getWindow().getDecorView()).getText().toString());
            View window = editor.getWindow().getDecorView();
            find(window, activity.getString(R.string.ai_painter_try)).performClick();
            find(window, activity.getString(R.string.ai_painter_try)).performClick(); // is not paid for twice
            waitUntil(() -> !text(window).contains(activity.getString(R.string.ai_drawing)));
            assertEquals(1, pictures.prompts.size());
            assertTrue(pictures.prompts.get(0), pictures.prompts.get(0).contains("It shows: a blazing fireball"));
            save(window, "ai_painter");
            pictures.refused = "fireball";
            find(window, activity.getString(R.string.ai_painter_try)).performClick();
            waitUntil(() -> text(window).contains("no credit"));

            ((android.app.AlertDialog) editor).getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
            idle();
            assertFalse(editor.isShowing());
            assertEquals("gpt-image-2.6-flare", Providers.painter(context).model);
            assertEquals("The chat keeps its own", claude.id, Providers.current(context).id);
            assertEquals("OpenAI · gpt-image-2.6-flare", page.findPreference("ai_painter").getSummary());
            save(activity.getWindow().getDecorView(), "ai_page_painter");

            Providers.delete(context, provider);
            page.onResume();
            assertNull(Providers.painter(context));
            assertEquals(activity.getString(R.string.ai_painter_follow), page.findPreference("ai_painter").getSummary());
        }
    }

    private static String icons(String... prompts) {
        StringBuilder elements = new StringBuilder();
        for (String prompt : prompts) {
            elements.append(elements.length() == 0 ? "" : ",").append("{\"keys\":[\"pad:rt\"],\"role\":\"skill\",\"label\":\"").append(prompt)
                    .append("\",\"icon\":{\"name\":\"").append(prompt).append("\",\"prompt\":\"").append(prompt)
                    .append("\",\"background\":\"#101010\",\"paths\":[{\"d\":\"M4 4L20 4L12 20Z\",\"fill\":\"#FFFFFF\"}]}}");
        }
        return "画好了。\n```json\n{\"new_layout\":{\"game\":\"流放之路 2\",\"name\":\"战士\",\"elements\":[" + elements + "]}}\n```";
    }

    @Test
    public void paintsTheIconsOfAnAnswer() throws Exception {
        addService();
        try (PictureServer pictures = new PictureServer()) {
            Provider painter = addPictureService(pictures);
            painter.model = "gpt-image-2.6-flare";
            Providers.setPainter(context, painter);
            click("ai_open");
            assertTrue(shown().contains(activity.getString(R.string.ai_painter_in_use, painter.model)));
            Assistant assistant = Assistant.get(activity);
            pictures.slow = true;
            enqueue(server, icons("a hammer", "a shout", "a leap"));
            ask("给技能画图标");
            waitUntil(() -> shown().contains(activity.getString(R.string.ai_painting, 1, 3)));
            save(dialog().getWindow().getDecorView(), "ai_painting");
            pictures.refused = "a leap";
            pictures.slow = false;
            waitUntil(() -> !assistant.isRunning());
            String instructions = server.takeRequest().getBody().readUtf8();
            assertTrue(instructions, instructions.contains("The user pays for every painted picture") && !instructions.contains("{drawing}"));
            Proposal proposal = assistant.turns().get(0).proposal;
            assertEquals("One reason for all of them", 1, proposal.problems.size());
            assertTrue(proposal.problems.get(0), proposal.problems.get(0).contains("a leap") && proposal.problems.get(0).contains("no credit"));
            assertEquals(3, pictures.prompts.size());
            save(dialog().getWindow().getDecorView(), "ai_painted");

            // Only the missing one is painted when the model corrects its answer
            pictures.refused = null;
            enqueue(server, icons("a hammer", "a shout", "a leap"));
            press(R.string.ai_fix);
            waitUntil(() -> !assistant.isRunning());
            assertTrue(assistant.turns().get(1).proposal.problems.toString(), assistant.turns().get(1).proposal.problems.isEmpty());
            assertEquals(4, pictures.prompts.size());
            assertTrue(lastMessage(server.takeRequest()).contains("no credit"));
            Proposal corrected = assistant.turns().get(1).proposal;
            corrected.apply((layout, isNew) -> {
            });
            TouchLayout created = corrected.created;
            long own = created.elements.stream().filter(e -> e.icon != null && e.icon.startsWith("img:")).map(e -> e.icon).distinct().count();
            assertEquals(3, own);
            corrected.undo((layout, isNew) -> {
            });

            // More than a layout needs
            String[] many = new String[Painter.MAX_PICTURES + 2];
            for (int i = 0; i < many.length; i++) {
                many[i] = "skill " + i;
            }
            enqueue(server, icons(many));
            ask("再多画一些");
            waitUntil(() -> !assistant.isRunning());
            assertEquals(4 + Painter.MAX_PICTURES, pictures.prompts.size());
            String problems = assistant.turns().get(2).proposal.problems.toString();
            assertTrue(problems, problems.contains("skill 13") && problems.contains(activity.getString(R.string.ai_painting_limit, Painter.MAX_PICTURES)));

            // Whoever does not want to wait gets the changes with simple icons
            pictures.slow = true;
            enqueue(server, icons("a shield", "a hammer"));
            ask("换一批");
            waitUntil(() -> shown().contains(activity.getString(R.string.ai_painting, 1, 1)));
            press(R.string.ai_stop);
            waitUntil(() -> !assistant.isRunning());
            Proposal stopped = assistant.turns().get(3).proposal;
            assertFalse(stopped.isEmpty());
            assertTrue(stopped.problems.toString(), stopped.problems.toString().contains(activity.getString(R.string.ai_stopped)));
        }
    }

    @Test
    public void explainsThatAServiceIsNeeded() {
        AssistantDialog dialog = AssistantDialog.show(activity, null, new AssistantDialog.Host());
        idle();
        assertTrue(shown().contains(activity.getString(R.string.ai_no_service)));
        ask("Hi");
        assertTrue(Assistant.get(activity).turns().isEmpty());
        dialog.dismiss();
    }
}
