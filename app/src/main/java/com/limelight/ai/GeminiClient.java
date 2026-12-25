package com.limelight.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.limelight.R;
import com.limelight.utils.LocalizedException;

import java.io.IOException;
import java.util.List;

import okhttp3.Request;
import okhttp3.Response;

/** Google's own interface for Gemini. */
final class GeminiClient extends AiClient {
    GeminiClient(Provider provider, String key) {
        super(provider, key);
    }

    private Request.Builder authorized(String path) throws IOException {
        return request(provider.base().endsWith("/v1beta") ? path.substring(7) : path).header("x-goog-api-key", key);
    }

    private static JsonObject text(String text) {
        JsonObject part = new JsonObject();
        part.addProperty("text", text);
        return part;
    }

    private static JsonObject content(JsonObject... parts) {
        JsonArray list = new JsonArray();
        for (JsonObject part : parts) {
            list.add(part);
        }
        JsonObject content = new JsonObject();
        content.add("parts", list);
        return content;
    }

    @Override
    void answer(String system, List<Message> messages, Listener listener) throws IOException {
        JsonArray contents = new JsonArray();
        for (Message message : messages) {
            JsonObject content = content(text(message.text));
            if (message.picture != null) {
                JsonObject data = new JsonObject();
                data.addProperty("mimeType", "image/jpeg");
                data.addProperty("data", message.base64());
                JsonObject picture = new JsonObject();
                picture.add("inlineData", data);
                content = content(text(message.text), picture);
            }
            content.addProperty("role", message.fromUser ? "user" : "model");
            contents.add(content);
        }
        JsonObject body = new JsonObject();
        body.add("systemInstruction", content(text(system)));
        body.add("contents", contents);
        JsonObject thinking = Effort.gemini(provider);
        if (thinking != null) {
            JsonObject config = new JsonObject();
            config.add("thinkingConfig", thinking);
            body.add("generationConfig", config);
        }
        String model = provider.model.startsWith("models/") ? provider.model.substring(7) : provider.model;
        try (Response response = send(authorized("/v1beta/models/" + model + ":streamGenerateContent?alt=sse").post(body(body)).build())) {
            check(response);
            stream(response, event -> {
                failIfError(event);
                JsonArray candidates = array(event, "candidates");
                JsonObject candidate = candidates.size() == 0 ? null : object(candidates.get(0));
                for (JsonElement element : array(object(candidate, "content"), "parts")) {
                    JsonObject part = object(element);
                    String text = string(part, "text");
                    if (text != null && !"true".equals(string(part, "thought"))) {
                        listener.onText(text);
                    }
                }
                String reason = string(candidate, "finishReason");
                if ("MAX_TOKENS".equals(reason)) {
                    throw new LocalizedException(R.string.ai_error_too_long);
                } else if ("SAFETY".equals(reason) || "PROHIBITED_CONTENT".equals(reason)
                        || string(object(event, "promptFeedback"), "blockReason") != null) {
                    throw new LocalizedException(R.string.ai_error_refused);
                }
                return true;
            });
        }
    }

    @Override
    List<String> models() throws IOException {
        try (Response response = send(authorized("/v1beta/models?pageSize=1000").build())) {
            return modelNames(response);
        }
    }
}
