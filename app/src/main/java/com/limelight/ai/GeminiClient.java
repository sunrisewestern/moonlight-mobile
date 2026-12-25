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
        try (Response response = send(authorized(modelPath() + ":streamGenerateContent?alt=sse").post(body(body)).build())) {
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
                if ("MAX_TOKENS".equals(string(candidate, "finishReason"))) {
                    throw new LocalizedException(R.string.ai_error_too_long);
                }
                failIfRefused(event, candidate);
                return true;
            });
        }
    }

    private static void failIfRefused(JsonObject answer, JsonObject candidate) throws IOException {
        String reason = String.valueOf(string(candidate, "finishReason"));
        if (reason.endsWith("SAFETY") || reason.endsWith("PROHIBITED_CONTENT")
                || string(object(answer, "promptFeedback"), "blockReason") != null) {
            throw new LocalizedException(R.string.ai_error_refused);
        }
    }

    private String modelPath() {
        return "/v1beta/models/" + (provider.model.startsWith("models/") ? provider.model.substring(7) : provider.model);
    }

    private static JsonObject pictureConfig(String... modalities) {
        JsonArray list = new JsonArray();
        for (String modality : modalities) {
            list.add(modality);
        }
        JsonObject config = new JsonObject();
        config.add("responseModalities", list);
        return config;
    }

    @Override
    byte[] paint(String prompt) throws IOException {
        JsonArray contents = new JsonArray();
        contents.add(content(text(prompt)));
        JsonObject body = new JsonObject();
        body.add("contents", contents);
        body.add("generationConfig", pictureConfig("TEXT", "IMAGE")); // some models insist on both
        JsonObject square = new JsonObject();
        square.addProperty("aspectRatio", "1:1");
        JsonObject config = pictureConfig("IMAGE");
        config.add("imageConfig", square);
        JsonObject options = new JsonObject();
        options.add("generationConfig", config);
        JsonObject answer = sendWithOptions(body, options, json -> send(authorized(modelPath() + ":generateContent").post(body(json)).build()));
        JsonArray candidates = array(answer, "candidates");
        JsonObject candidate = candidates.size() == 0 ? null : object(candidates.get(0));
        for (JsonElement element : array(object(candidate, "content"), "parts")) {
            JsonObject part = object(element);
            String data = string(object(part, "inlineData"), "data");
            if (data != null && !"true".equals(string(part, "thought"))) { // drafts are thoughts
                return decodePicture(data);
            }
        }
        failIfRefused(answer, candidate);
        throw new LocalizedException(R.string.ai_error_no_picture);
    }

    @Override
    List<String> models() throws IOException {
        try (Response response = send(authorized("/v1beta/models?pageSize=1000").build())) {
            return modelNames(response);
        }
    }
}
