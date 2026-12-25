package com.limelight.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.limelight.R;
import com.limelight.utils.LocalizedException;

import java.io.IOException;
import java.util.List;

import okhttp3.Request;
import okhttp3.Response;

/** Anthropic's Messages API. */
final class ClaudeClient extends AiClient {
    private static final String VERSION = "2026-10-21";
    /** The one that other services with this interface know. */
    private static final String OLD_VERSION = "2023-06-01";

    private final boolean official;

    ClaudeClient(Provider provider, String key) {
        super(provider, key);
        official = provider.base().contains("://api.anthropic.com");
    }

    private Request.Builder authorized(String path) throws IOException {
        // Others may give addresses that end with the version of the interface
        return request(provider.base().endsWith("/v1") ? path.substring(3) : path)
                .header("x-api-key", key).header("anthropic-version", official ? VERSION : OLD_VERSION);
    }

    Request question(String system, List<Message> messages) throws IOException {
        JsonArray list = new JsonArray();
        for (Message message : messages) {
            JsonArray content = new JsonArray();
            if (message.picture != null) {
                JsonObject source = typed("base64", "media_type", "image/jpeg");
                source.addProperty("data", message.base64());
                JsonObject picture = new JsonObject();
                picture.addProperty("type", "image");
                picture.add("source", source);
                content.add(picture);
            }
            content.add(typed("text", "text", message.text));
            JsonObject item = new JsonObject();
            item.addProperty("role", message.fromUser ? "user" : "assistant");
            item.add("content", content);
            list.add(item);
        }
        // The system prompt stays the same during a conversation
        JsonObject instructions = typed("text", "text", system);
        JsonObject cache = new JsonObject();
        cache.addProperty("type", "ephemeral");
        instructions.add("cache_control", cache);
        JsonArray systemBlocks = new JsonArray();
        systemBlocks.add(instructions);

        JsonObject body = new JsonObject();
        body.addProperty("model", provider.model);
        body.addProperty("max_tokens", Effort.claudeTokens(provider.model));
        body.add("system", systemBlocks);
        body.add("messages", list);
        body.addProperty("stream", true);
        Effort.addToClaude(provider, body);
        Request.Builder request = authorized("/v1/messages");
        if (official && provider.model.matches("claude-(fable-5|opus-5|sonnet-5-).*")) {
            // If the safety checks of a model refuse a harmless question by mistake, another model answers
            request.header("anthropic-beta", "server-side-fallback-2026-07-01");
            body.addProperty("fallbacks", "default");
        }
        return request.post(body(body)).build();
    }

    @Override
    void answer(String system, List<Message> messages, Listener listener) throws IOException {
        try (Response response = send(question(system, messages))) {
            check(response);
            stream(response, event -> {
                failIfError(event);
                String type = string(event, "type");
                JsonObject delta = object(event, "delta");
                if ("content_block_delta".equals(type) && "text_delta".equals(string(delta, "type"))) {
                    listener.onText(string(delta, "text"));
                } else if ("message_delta".equals(type)) {
                    String reason = string(delta, "stop_reason");
                    if ("refusal".equals(reason)) {
                        throw new LocalizedException(R.string.ai_error_refused);
                    } else if ("max_tokens".equals(reason)) {
                        throw new LocalizedException(R.string.ai_error_too_long);
                    }
                }
                return !"message_stop".equals(type);
            });
        }
    }

    @Override
    List<String> models() throws IOException {
        try (Response response = send(authorized("/v1/models?limit=1000").build())) {
            return modelNames(response);
        }
    }
}
