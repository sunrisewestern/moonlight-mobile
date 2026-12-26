package com.limelight.ai;

import android.graphics.Bitmap;
import android.util.Base64;

import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

/** A service that generates pictures: one colour for each description, wider than high. */
public final class PictureServer extends Dispatcher implements AutoCloseable {
    public final MockWebServer server = new MockWebServer();
    /** The prompts of all pictures that it has been asked for. */
    public final List<String> prompts = Collections.synchronizedList(new ArrayList<>());
    /** Descriptions with this text are refused, unless it is null. */
    public volatile String refused;
    /** Requests wait as long as this is set. */
    public volatile boolean slow;

    public PictureServer() throws IOException {
        server.setDispatcher(this);
        server.start();
    }

    public static byte[] picture(int color) {
        Bitmap bitmap = Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(color);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        return out.toByteArray();
    }

    @Override
    public MockResponse dispatch(RecordedRequest request) throws InterruptedException {
        if (request.getPath().endsWith("/models")) {
            return new MockResponse().setBody("{\"data\":[{\"id\":\"gpt-5.5\"},{\"id\":\"gpt-image-2.6-flare\"},{\"id\":\"gpt-image-2.6-sunburst\"},"
                    + "{\"id\":\"some-video\"}]}");
        }
        String prompt = JsonParser.parseString(request.getBody().readUtf8()).getAsJsonObject().get("prompt").getAsString();
        prompts.add(prompt);
        for (int i = 0; slow && i < 2000; i++) {
            Thread.sleep(5);
        }
        if (refused != null && prompt.contains(refused)) {
            return new MockResponse().setResponseCode(429).setBody("{\"error\":{\"message\":\"no credit\"}}");
        }
        int color = prompt.contains("hammer") ? 0xFFD2691E : prompt.contains("shout") ? 0xFF8E44AD : 0xFF2E86C1;
        return new MockResponse().setBody("{\"data\":[{\"b64_json\":\"" + Base64.encodeToString(picture(color), Base64.NO_WRAP) + "\"}]}");
    }

    @Override
    public void close() throws IOException {
        slow = false;
        server.shutdown();
    }
}
