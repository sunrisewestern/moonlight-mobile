package com.limelight.ai;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.app.Application;
import android.util.Base64;

import androidx.test.core.app.ApplicationProvider;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.limelight.R;
import com.limelight.utils.LocalizedException;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.Request;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.mockwebserver.SocketPolicy;
import okio.Buffer;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
public class AiClientTest {
    private static final List<AiClient.Message> CONVERSATION = Arrays.asList(new AiClient.Message(true, "Hi", null),
            new AiClient.Message(false, "Hello", null), new AiClient.Message(true, "Look", new byte[]{1, 2, 3}));

    private final MockWebServer server = new MockWebServer();
    private final StringBuilder answer = new StringBuilder();

    @Before
    public void setUp() throws IOException {
        server.start();
    }

    @After
    public void tearDown() throws IOException {
        ChatGptLogin.issuer = "https://auth.openai.com";
        server.shutdown();
    }

    private Provider provider(Provider.Protocol protocol, String path, String model) {
        Provider provider = new Provider();
        provider.protocol = protocol;
        provider.url = "http://" + server.getHostName() + ":" + server.getPort() + path;
        provider.model = model;
        return provider;
    }

    private static AiClient client(Provider provider, String key) {
        return AiClient.of(provider, key, tokens -> fail("No new login expected"));
    }

    private static MockResponse events(String... events) {
        StringBuilder body = new StringBuilder(": comment\n\n");
        for (String event : events) {
            body.append("event: something\ndata: ").append(event).append("\n\n");
        }
        return new MockResponse().setHeader("Content-Type", "text/event-stream").setBody(body.toString());
    }

    private JsonObject body(RecordedRequest request) {
        return JsonParser.parseString(request.getBody().readUtf8()).getAsJsonObject();
    }

    private LocalizedException failure(AiClient client) {
        try {
            client.answer("system", CONVERSATION, answer::append);
        } catch (LocalizedException e) {
            return e;
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        throw new AssertionError("No failure");
    }

    @Test
    public void openAi() throws Exception {
        server.enqueue(events("{\"choices\":[{\"delta\":{\"role\":\"assistant\",\"content\":null}}],\"error\":null}",
                "{\"choices\":[{\"delta\":{\"reasoning_content\":\"hm\"}}]}", "{\"choices\":[{\"delta\":{\"content\":\"One \"}}]}",
                "{\"choices\":[{\"delta\":{\"content\":\"two\"}}]}", "{\"choices\":[],\"usage\":{}}", "[DONE]"));
        Provider provider = provider(Provider.Protocol.openai, "/v1/chat/completions/", "deepseek-chat");
        provider.effort = Effort.high;
        client(provider, "secret").answer("Be nice", CONVERSATION, answer::append);
        assertEquals("One two", answer.toString());

        RecordedRequest request = server.takeRequest();
        assertEquals("/v1/chat/completions", request.getPath());
        assertEquals("Bearer secret", request.getHeader("Authorization"));
        JsonObject body = body(request);
        assertEquals("deepseek-chat", body.get("model").getAsString());
        assertEquals("high", body.get("reasoning_effort").getAsString());
        assertFalse(body.has("max_tokens"));
        assertEquals("[{\"role\":\"system\",\"content\":\"Be nice\"},{\"role\":\"user\",\"content\":\"Hi\"},"
                + "{\"role\":\"assistant\",\"content\":\"Hello\"},{\"role\":\"user\",\"content\":[{\"type\":\"text\",\"text\":\"Look\"},"
                + "{\"type\":\"image_url\",\"image_url\":{\"url\":\"data:image/jpeg;base64,AQID\"}}]}]", body.get("messages").toString());
    }

    @Test
    public void openAiCanStopEarly() {
        server.enqueue(events("{\"choices\":[{\"delta\":{\"content\":\"One\"},\"finish_reason\":\"length\"}]}"));
        assertTrue(failure(client(provider(Provider.Protocol.openai, "/v1", "x"), "")).is(R.string.ai_error_too_long));
        assertEquals("One", answer.toString());
    }

    @Test
    public void localProgramsNeedNoKey() throws Exception {
        server.enqueue(new MockResponse().setBody("{\"object\":\"list\",\"data\":[{\"id\":\"qwen3:8b\"},{\"id\":\"gemma3\"}]}"));
        assertEquals(Arrays.asList("gemma3", "qwen3:8b"), client(provider(Provider.Protocol.openai, "/v1", ""), "").models());
        assertNull(server.takeRequest().getHeader("Authorization"));
    }

    @Test
    public void claude() throws Exception {
        server.enqueue(events("{\"type\":\"message_start\",\"message\":{}}", "{\"type\":\"ping\"}",
                "{\"type\":\"content_block_delta\",\"delta\":{\"type\":\"thinking_delta\",\"thinking\":\"hm\"}}",
                "{\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"Yes\"}}",
                "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}", "{\"type\":\"message_stop\"}"));
        Provider provider = provider(Provider.Protocol.anthropic, "", "claude-opus-5-6");
        provider.effort = Effort.minimal;
        client(provider, "secret").answer("Be nice", CONVERSATION, answer::append);
        assertEquals("Yes", answer.toString());

        RecordedRequest request = server.takeRequest();
        assertEquals("/v1/messages", request.getPath());
        assertEquals("secret", request.getHeader("x-api-key"));
        assertEquals("2023-06-01", request.getHeader("anthropic-version"));
        assertNull(request.getHeader("anthropic-beta"));
        JsonObject body = body(request);
        assertFalse(body.has("fallbacks"));
        assertEquals(32000, body.get("max_tokens").getAsInt());
        assertEquals("{\"type\":\"adaptive\"}", body.get("thinking").toString());
        assertEquals("{\"effort\":\"low\"}", body.get("output_config").toString());
        assertEquals("[{\"type\":\"text\",\"text\":\"Be nice\",\"cache_control\":{\"type\":\"ephemeral\"}}]", body.get("system").toString());
        assertEquals("[{\"type\":\"image\",\"source\":{\"type\":\"base64\",\"media_type\":\"image/jpeg\",\"data\":\"AQID\"}},"
                + "{\"type\":\"text\",\"text\":\"Look\"}]", body.getAsJsonArray("messages").get(2).getAsJsonObject().get("content").toString());
    }

    @Test
    public void officialClaude() throws Exception {
        Provider provider = Provider.of(Provider.PRESETS[0]);
        Request request = new ClaudeClient(provider, "secret").question("Be nice", CONVERSATION);
        assertEquals("https://api.anthropic.com/v1/messages", request.url().toString());
        assertEquals("2026-10-21", request.header("anthropic-version"));
        assertEquals("server-side-fallback-2026-07-01", request.header("anthropic-beta"));
        Buffer buffer = new Buffer();
        request.body().writeTo(buffer);
        JsonObject body = JsonParser.parseString(buffer.readUtf8()).getAsJsonObject();
        assertEquals("default", body.get("fallbacks").getAsString());
        assertFalse(body.has("thinking"));
        for (String name : Arrays.asList("temperature", "top_p", "top_k", "tool_choice")) {
            assertFalse(body.has(name));
        }
        provider.model = "claude-haiku-5-5";
        assertNull(new ClaudeClient(provider, "secret").question("Be nice", CONVERSATION).header("anthropic-beta"));
    }

    @Test
    public void claudeCanStopEarly() {
        Provider provider = provider(Provider.Protocol.anthropic, "/v1", "claude-opus-5-6");
        server.enqueue(events("{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"refusal\"}}"));
        assertTrue(failure(client(provider, "")).is(R.string.ai_error_refused));
        server.enqueue(events("{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"max_tokens\"}}"));
        assertTrue(failure(client(provider, "")).is(R.string.ai_error_too_long));
        server.enqueue(events("{\"type\":\"error\",\"error\":{\"type\":\"overloaded_error\",\"message\":\"Overloaded\"}}"));
        assertEquals("The service reports: Overloaded", failure(client(provider, "")).getText(ApplicationProvider.getApplicationContext()));
    }

    @Test
    public void gemini() throws Exception {
        server.enqueue(events("{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"hm\",\"thought\":true},{\"text\":\"Yes\"}]}}]}",
                "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"!\"}]},\"finishReason\":\"STOP\"}]}"));
        Provider provider = provider(Provider.Protocol.gemini, "/v1beta/", "gemini-2.5-flash");
        provider.effort = Effort.off;
        client(provider, "secret").answer("Be nice", CONVERSATION, answer::append);
        assertEquals("Yes!", answer.toString());

        RecordedRequest request = server.takeRequest();
        assertEquals("/v1beta/models/gemini-2.5-flash:streamGenerateContent?alt=sse", request.getPath());
        assertEquals("secret", request.getHeader("x-goog-api-key"));
        JsonObject body = body(request);
        assertEquals("{\"thinkingConfig\":{\"thinkingBudget\":0}}", body.get("generationConfig").toString());
        assertEquals("{\"parts\":[{\"text\":\"Be nice\"}]}", body.get("systemInstruction").toString());
        assertEquals("[{\"parts\":[{\"text\":\"Hi\"}],\"role\":\"user\"},{\"parts\":[{\"text\":\"Hello\"}],\"role\":\"model\"},"
                + "{\"parts\":[{\"text\":\"Look\"},{\"inlineData\":{\"mimeType\":\"image/jpeg\",\"data\":\"AQID\"}}],\"role\":\"user\"}]",
                body.get("contents").toString());

        server.enqueue(new MockResponse().setBody("{\"models\":[{\"name\":\"models/gemini-3-pro\"},{\"name\":\"models/gemini-2.5-flash\"}]}"));
        assertEquals(Arrays.asList("gemini-2.5-flash", "gemini-3-pro"), client(provider, "secret").models());
    }

    @Test
    public void failuresAreExplained() {
        AiClient client = client(provider(Provider.Protocol.openai, "/v1", "x"), "wrong");
        server.enqueue(new MockResponse().setResponseCode(401).setBody("{\"error\":{\"message\":\"Invalid key\"}}"));
        LocalizedException failure = failure(client);
        assertTrue(failure.is(R.string.ai_error_key));
        assertTrue(failure.getText(ApplicationProvider.getApplicationContext()).endsWith("(401). Check the key and whether your account "
                + "can use this model. Invalid key"));
        server.enqueue(new MockResponse().setResponseCode(404).setBody("{\"detail\":\"No such model\"}"));
        assertTrue(failure(client).is(R.string.ai_error_not_found));
        server.enqueue(new MockResponse().setResponseCode(429).setBody("{\"error\":\"slow down\"}"));
        assertTrue(failure(client).is(R.string.ai_error_limit));
        server.enqueue(new MockResponse().setResponseCode(502).setBody("<html><body>Bad gateway</body></html>"));
        assertFalse(failure(client).getText(ApplicationProvider.getApplicationContext()).contains("html"));
        server.enqueue(events("{\"error\":{\"message\":\"No credit\"}}"));
        assertTrue(failure(client).is(R.string.ai_error_message));

        server.enqueue(new MockResponse().setBody("<html>Welcome</html>"));
        try {
            client.models();
            fail();
        } catch (IOException e) {
            assertTrue(((LocalizedException) e).is(R.string.ai_error_no_api) || ((LocalizedException) e).is(R.string.ai_error_no_models));
        }
        Provider noAddress = new Provider();
        assertTrue(failure(client(noAddress, "")).is(R.string.ai_bad_address));
    }

    @Test
    public void sendsAgainAfterLostConnection() throws Exception {
        server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST));
        server.enqueue(events("{\"choices\":[{\"delta\":{\"content\":\"Yes\"}}]}"));
        client(provider(Provider.Protocol.openai, "", "x"), "").answer("", CONVERSATION, answer::append);
        assertEquals("Yes", answer.toString());
    }

    @Test
    public void canBeCancelled() throws Exception {
        server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE));
        AiClient client = client(provider(Provider.Protocol.openai, "", "x"), "");
        Thread thread = new Thread(() -> {
            try {
                server.takeRequest();
                client.cancel();
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        });
        thread.start();
        long start = System.nanoTime();
        try {
            client.answer("", CONVERSATION, answer::append);
            fail();
        } catch (IOException e) {
            assertTrue(System.nanoTime() - start < TimeUnit.SECONDS.toNanos(10));
        }
        thread.join();
        assertTrue(client.isCancelled());
    }

    // Pictures

    private static final byte[] PICTURE = {9, 8, 7};
    private static final String ENCODED = "CQgH";

    private String painted(AiClient client) throws IOException {
        return Arrays.toString(client.paint("a hammer"));
    }

    private LocalizedException notPainted(AiClient client) throws IOException {
        try {
            client.paint("a hammer");
        } catch (LocalizedException e) {
            return e;
        }
        throw new AssertionError("No failure");
    }

    @Test
    public void openAiPaints() throws Exception {
        AiClient client = client(provider(Provider.Protocol.openai, "/v1/images/generations", "gpt-image-2.6-flare"), "secret");
        server.enqueue(new MockResponse().setBody("{\"created\":1,\"data\":[{\"b64_json\":\"" + ENCODED + "\"}]}"));
        assertEquals(Arrays.toString(PICTURE), painted(client));
        RecordedRequest request = server.takeRequest();
        assertEquals("/v1/images/generations", request.getPath());
        assertEquals("Bearer secret", request.getHeader("Authorization"));
        assertEquals("{\"model\":\"gpt-image-2.6-flare\",\"prompt\":\"a hammer\",\"size\":\"1024x1024\",\"quality\":\"low\",\"output_format\":\"jpeg\"}",
                body(request).toString());

        // Another service does not know the options and only says where the picture is
        client = client(provider(Provider.Protocol.openai, "/v1", "some-image"), "secret");
        server.enqueue(new MockResponse().setResponseCode(400).setBody("{\"error\":{\"message\":\"unknown size\"}}"));
        server.enqueue(new MockResponse().setBody("{\"images\":[{\"url\":\"" + server.url("/files/1.png") + "\"}]}"));
        server.enqueue(new MockResponse().setBody(new Buffer().write(PICTURE)));
        assertEquals(Arrays.toString(PICTURE), painted(client));
        assertEquals("1024x1024", body(server.takeRequest()).get("size").getAsString());
        assertEquals("{\"model\":\"some-image\",\"prompt\":\"a hammer\"}", body(server.takeRequest()).toString());
        RecordedRequest file = server.takeRequest();
        assertEquals("/files/1.png", file.getPath());
        assertNull("The key is not for others", file.getHeader("Authorization"));

        server.enqueue(new MockResponse().setBody("{\"data\":[{\"url\":\"data:image/png;base64," + ENCODED + "\"}]}"));
        assertEquals(Arrays.toString(PICTURE), painted(client));
        server.takeRequest();

        server.enqueue(new MockResponse().setBody("{\"data\":[]}"));
        assertTrue(notPainted(client).is(R.string.ai_error_no_picture));
        server.enqueue(new MockResponse().setResponseCode(401).setBody("{\"error\":{\"message\":\"Invalid key\"}}"));
        assertTrue(notPainted(client).is(R.string.ai_error_key));
        server.enqueue(new MockResponse().setResponseCode(422).setBody("{}"));
        server.enqueue(new MockResponse().setResponseCode(400).setBody("{\"error\":{\"message\":\"moderation\"}}"));
        LocalizedException failure = notPainted(client);
        assertTrue(failure.is(R.string.ai_error_other));
        assertTrue(failure.getText(ApplicationProvider.getApplicationContext()).contains("moderation"));
    }

    @Test
    public void everyServiceGetsItsOwnOptions() throws Exception {
        Provider provider = new Provider();
        provider.model = "some-image";
        String[][] expected = {
                {"https://openrouter.ai/api/v1", "/api/v1/images", "{\"aspect_ratio\":\"1:1\",\"quality\":\"low\"}"},
                {"https://api.x.ai/v1", "/v1/images/generations", "{\"aspect_ratio\":\"1:1\"}"},
                {"https://api.siliconflow.cn/v1", "/v1/images/generations", "{\"image_size\":\"1024x1024\"}"},
                {"https://open.bigmodel.cn/api/paas/v4", "/api/paas/v4/images/generations", "{\"size\":\"1024x1024\"}"},
                {"https://notx.ai/v1", "/v1/images/generations", "{\"size\":\"1024x1024\"}"},
        };
        for (String[] service : expected) {
            provider.url = service[0];
            OpenAiClient client = new OpenAiClient(provider, "secret");
            assertEquals(service[1], client.pictureRequest(new JsonObject()).url().encodedPath());
            assertEquals(service[2], client.pictureOptions().toString());
        }
        provider.protocol = Provider.Protocol.anthropic;
        assertFalse(provider.canPaint());
        assertTrue(notPainted(client(provider, "secret")).is(R.string.ai_error_no_painting));
    }

    @Test
    public void geminiPaints() throws Exception {
        AiClient client = client(provider(Provider.Protocol.gemini, "", "models/gemini-3.1-flash-image"), "secret");
        server.enqueue(new MockResponse().setResponseCode(400).setBody("{\"error\":{\"message\":\"modalities\"}}"));
        server.enqueue(new MockResponse().setBody("{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"Here it is\"},"
                + "{\"inlineData\":{\"mimeType\":\"image/png\",\"data\":\"AAAA\"},\"thought\":true},"
                + "{\"inlineData\":{\"mimeType\":\"image/png\",\"data\":\"" + ENCODED + "\"}}]},\"finishReason\":\"STOP\"}]}"));
        assertEquals(Arrays.toString(PICTURE), painted(client));
        RecordedRequest request = server.takeRequest();
        assertEquals("/v1beta/models/gemini-3.1-flash-image:generateContent", request.getPath());
        assertEquals("secret", request.getHeader("x-goog-api-key"));
        assertEquals("{\"contents\":[{\"parts\":[{\"text\":\"a hammer\"}]}],\"generationConfig\":{\"responseModalities\":[\"IMAGE\"],"
                + "\"imageConfig\":{\"aspectRatio\":\"1:1\"}}}", body(request).toString());
        assertEquals("{\"responseModalities\":[\"TEXT\",\"IMAGE\"]}", body(server.takeRequest()).get("generationConfig").toString());

        server.enqueue(new MockResponse().setBody("{\"candidates\":[{\"finishReason\":\"IMAGE_SAFETY\"}]}"));
        assertTrue(notPainted(client).is(R.string.ai_error_refused));
        server.enqueue(new MockResponse().setBody("{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"No\"}]},\"finishReason\":\"STOP\"}]}"));
        assertTrue(notPainted(client).is(R.string.ai_error_no_picture));
    }

    @Test
    public void chatGptAccountPaints() throws Exception {
        String access = token("{\"exp\":" + (System.currentTimeMillis() / 1000 + 3600) + "}");
        AiClient client = client(provider(Provider.Protocol.chatgpt, "/codex", "gpt-image-2"),
                "{\"access_token\":\"" + access + "\",\"account_id\":\"account\"}");
        assertEquals(Collections.singletonList("gpt-image-2"), client.pictureModels());
        server.enqueue(new MockResponse().setBody("{\"created\":1,\"data\":[{\"b64_json\":\"" + ENCODED + "\"}]}"));
        assertEquals(Arrays.toString(PICTURE), painted(client));
        RecordedRequest request = server.takeRequest();
        assertEquals("/codex/images/generations", request.getPath());
        assertEquals("Bearer " + access, request.getHeader("Authorization"));
        assertEquals("account", request.getHeader("chatgpt-account-id"));
        assertEquals("gpt-image-2", body(request).get("model").getAsString());
    }

    @Test
    public void findsModelsThatPaint() throws Exception {
        AiClient client = client(provider(Provider.Protocol.openai, "/v1", ""), "secret");
        server.enqueue(new MockResponse().setBody("{\"data\":[{\"id\":\"gpt-5.5\"},{\"id\":\"gpt-image-2.6-flare\"},{\"id\":\"Qwen/Qwen-Image\"},"
                + "{\"id\":\"Qwen/Qwen-Image-Edit\"},{\"id\":\"Kwai-Kolors/Kolors\"},{\"id\":\"grok-imagine-video\"},{\"id\":\"gemini-nano-banana-3\"}]}"));
        assertEquals(Arrays.asList("Kwai-Kolors/Kolors", "Qwen/Qwen-Image", "gemini-nano-banana-3", "gpt-image-2.6-flare"), client.pictureModels());
        server.enqueue(new MockResponse().setBody("{\"data\":[{\"id\":\"b\"},{\"id\":\"a\"}]}"));
        assertEquals("The names do not always say it", Arrays.asList("a", "b"), client.pictureModels());
    }

    // ChatGPT account

    private static String token(String claims) {
        return "x." + Base64.encodeToString(claims.getBytes(StandardCharsets.UTF_8), Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING) + ".y";
    }

    @Test
    public void chatGptAccount() throws Exception {
        ChatGptLogin.issuer = "http://" + server.getHostName() + ":" + server.getPort();
        Provider provider = provider(Provider.Protocol.chatgpt, "/codex", "gpt-5.5");
        List<String> saved = new ArrayList<>();
        ChatGptLogin login = new ChatGptLogin(AiClient.of(provider, "", saved::add));
        server.enqueue(new MockResponse().setBody("{\"device_auth_id\":\"device\",\"user_code\":\"ABCD-1234\",\"interval\":\"1\"}"));
        ChatGptLogin.Code code = login.start();
        assertEquals("ABCD-1234", code.text);

        server.enqueue(new MockResponse().setResponseCode(403).setBody("{}")); // not entered yet
        server.enqueue(new MockResponse().setBody("{\"authorization_code\":\"code\",\"code_verifier\":\"verifier\"}"));
        long later = System.currentTimeMillis() / 1000 + 3600;
        server.enqueue(new MockResponse().setBody("{\"access_token\":\"" + token("{\"exp\":" + later + "}") + "\",\"refresh_token\":\"refresh\","
                + "\"id_token\":\"" + token("{\"https://api.openai.com/auth\":{\"chatgpt_account_id\":\"account\"}}") + "\"}"));
        String tokens = login.await(code);
        assertEquals("/api/accounts/deviceauth/usercode", server.takeRequest().getPath());
        assertEquals("/api/accounts/deviceauth/token", server.takeRequest().getPath());
        assertEquals("{\"device_auth_id\":\"device\",\"user_code\":\"ABCD-1234\"}", body(server.takeRequest()).toString());
        RecordedRequest exchange = server.takeRequest();
        assertEquals("/oauth/token", exchange.getPath());
        assertTrue(exchange.getBody().readUtf8().contains("code=code&redirect_uri="));

        // The login is not valid any more, so it is renewed
        server.enqueue(new MockResponse().setResponseCode(401).setBody("{}"));
        String renewed = token("{\"exp\":" + (later + 1) + "}");
        server.enqueue(new MockResponse().setBody("{\"access_token\":\"" + renewed + "\"}"));
        server.enqueue(events("{\"type\":\"response.created\"}", "{\"type\":\"response.output_text.delta\",\"delta\":\"Yes\"}",
                "{\"type\":\"response.completed\"}"));
        AiClient.of(provider, tokens, saved::add).answer("Be nice", CONVERSATION, answer::append);
        assertEquals("Yes", answer.toString());
        assertEquals("/codex/responses", server.takeRequest().getPath());
        assertEquals("refresh", body(server.takeRequest()).get("refresh_token").getAsString());
        RecordedRequest request = server.takeRequest();
        assertEquals("Bearer " + renewed, request.getHeader("Authorization"));
        assertEquals("account", request.getHeader("chatgpt-account-id"));
        JsonObject body = body(request);
        assertEquals("Be nice", body.get("instructions").getAsString());
        assertFalse(body.get("store").getAsBoolean());
        assertEquals("[{\"type\":\"output_text\",\"text\":\"Hello\"}]",
                body.getAsJsonArray("input").get(1).getAsJsonObject().get("content").toString());
        assertEquals(1, saved.size());
        assertTrue(saved.get(0).contains("\"refresh_token\":\"refresh\"") && saved.get(0).contains("account"));

        assertTrue(failure(AiClient.of(provider, "", saved::add)).is(R.string.ai_login_needed));
    }

    @Test
    public void effortFitsTheModel() {
        assertEquals(Arrays.asList(Effort.low, Effort.medium, Effort.high, Effort.xhigh, Effort.max),
                Effort.of(Provider.Protocol.anthropic, "claude-opus-5-6"));
        assertEquals(Effort.low, Effort.off.in(Provider.Protocol.anthropic, "claude-fable-5-2"));
        assertTrue(Effort.of(Provider.Protocol.anthropic, "claude-opus-4-8").contains(Effort.off));
        assertFalse(Effort.of(Provider.Protocol.anthropic, "claude-sonnet-4-6").contains(Effort.xhigh));
        assertEquals(Effort.high, Effort.max.in(Provider.Protocol.anthropic, "claude-3-5-sonnet-20241022"));
        assertEquals(Collections.emptyList(), Effort.of(Provider.Protocol.openai, "gpt-4o"));
        assertEquals(Effort.standard, Effort.high.in(Provider.Protocol.openai, "gpt-4.1"));
        assertEquals(Effort.xhigh, Effort.max.in(Provider.Protocol.openai, "openai/gpt-5.4"));
        assertEquals(Effort.minimal, Effort.off.in(Provider.Protocol.openai, "gpt-5-mini"));
        assertEquals(Effort.high, Effort.xhigh.in(Provider.Protocol.openai, "o3"));
        assertFalse(Effort.of(Provider.Protocol.chatgpt, "gpt-5.5").contains(Effort.off));
        assertEquals(Effort.low, Effort.medium.in(Provider.Protocol.gemini, "gemini-3-pro-preview"));
        assertArrayEquals(new Object[]{Effort.low, Effort.medium, Effort.high},
                Effort.of(Provider.Protocol.gemini, "gemini-3.1-pro").toArray());

        Provider old = new Provider();
        old.protocol = Provider.Protocol.anthropic;
        old.model = "claude-haiku-4-5";
        old.effort = Effort.high;
        JsonObject request = new JsonObject();
        Effort.addToClaude(old, request);
        assertEquals("{\"thinking\":{\"type\":\"enabled\",\"budget_tokens\":16000}}", request.toString());
    }
}
