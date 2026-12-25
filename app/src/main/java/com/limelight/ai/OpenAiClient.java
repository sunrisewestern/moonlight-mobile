package com.limelight.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.limelight.R;
import com.limelight.utils.LocalizedException;

import java.io.IOException;
import java.util.List;

import okhttp3.Request;
import okhttp3.Response;

/** OpenAI's Chat Completions, which most other services and programs like Ollama understand as well. */
final class OpenAiClient extends AiClient {
    private static final String OPENROUTER = "openrouter.ai";

    OpenAiClient(Provider provider, String key) {
        super(provider, key);
    }

    private Request.Builder authorized(String path) throws IOException {
        Request.Builder request = request(path);
        return key.isEmpty() ? request : request.header("Authorization", "Bearer " + key);
    }

    @Override
    void answer(String system, List<Message> messages, Listener listener) throws IOException {
        JsonArray list = new JsonArray();
        JsonObject first = new JsonObject();
        first.addProperty("role", "system");
        first.addProperty("content", system);
        list.add(first);
        for (Message message : messages) {
            JsonObject item = new JsonObject();
            item.addProperty("role", message.fromUser ? "user" : "assistant");
            if (message.picture == null) {
                item.addProperty("content", message.text);
            } else {
                JsonObject url = new JsonObject();
                url.addProperty("url", "data:image/jpeg;base64," + message.base64());
                JsonObject picture = new JsonObject();
                picture.addProperty("type", "image_url");
                picture.add("image_url", url);
                JsonArray content = new JsonArray();
                content.add(typed("text", "text", message.text));
                content.add(picture);
                item.add("content", content);
            }
            list.add(item);
        }
        JsonObject body = new JsonObject();
        body.addProperty("model", provider.model);
        body.add("messages", list);
        body.addProperty("stream", true);
        String effort = Effort.openAi(provider);
        if (effort != null) {
            body.addProperty("reasoning_effort", effort);
        }
        try (Response response = send(authorized("/chat/completions").post(body(body)).build())) {
            check(response);
            stream(response, event -> {
                failIfError(event);
                JsonArray choices = array(event, "choices");
                JsonObject choice = choices.size() == 0 ? null : object(choices.get(0));
                String text = string(object(choice, "delta"), "content");
                if (text != null) {
                    listener.onText(text);
                }
                if ("length".equals(string(choice, "finish_reason"))) {
                    throw new LocalizedException(R.string.ai_error_too_long);
                }
                return true;
            });
        }
    }

    @Override
    List<String> models() throws IOException {
        try (Response response = send(authorized("/models").build())) {
            return modelNames(response);
        }
    }

    @Override
    List<String> pictureModels() throws IOException {
        if (!provider.isAt(OPENROUTER)) {
            return super.pictureModels();
        }
        try (Response response = send(authorized("/images/models").build())) {
            return modelNames(response);
        }
    }

    /** What makes a picture square and cheap. The services have different names for that. */
    JsonObject pictureOptions() {
        JsonObject options = new JsonObject();
        if (provider.isAt(OPENROUTER)) {
            options.addProperty("aspect_ratio", "1:1");
            options.addProperty("quality", "low");
        } else if (provider.isAt("x.ai")) {
            options.addProperty("aspect_ratio", "1:1");
        } else if (provider.isAt("siliconflow.cn") || provider.isAt("siliconflow.com")) {
            options.addProperty("image_size", "1024x1024");
        } else {
            options.addProperty("size", "1024x1024");
            if (provider.model.contains("gpt-image")) {
                options.addProperty("quality", "low");
                options.addProperty("output_format", "jpeg");
            }
        }
        return options;
    }

    @Override
    byte[] paint(String prompt) throws IOException {
        JsonObject body = new JsonObject();
        body.addProperty("model", provider.model);
        body.addProperty("prompt", prompt);
        return pictureIn(sendWithOptions(body, pictureOptions(), json -> send(pictureRequest(json))));
    }

    Request pictureRequest(JsonObject json) throws IOException {
        return authorized(provider.isAt(OPENROUTER) ? "/images" : "/images/generations").post(body(json)).build();
    }
}
