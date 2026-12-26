package com.limelight.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.limelight.R;
import com.limelight.utils.LocalizedException;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

import okhttp3.Request;
import okhttp3.Response;

/** Uses the plan of a ChatGPT account, see {@link ChatGptLogin}. */
final class ChatGptClient extends AiClient {
    /** The one that Codex uses. */
    private static final String PICTURES = "gpt-image-2";

    private final ChatGptLogin.OnTokens onNewTokens;

    ChatGptClient(Provider provider, String key, ChatGptLogin.OnTokens onNewTokens) {
        super(provider, key);
        this.onNewTokens = onNewTokens;
    }

    private JsonObject tokens() throws IOException {
        JsonObject tokens = object(parse(key));
        if (tokens == null || string(tokens, "access_token") == null) {
            throw new LocalizedException(R.string.ai_login_needed);
        }
        return tokens;
    }

    private void renew() throws IOException {
        key = new ChatGptLogin(this).refresh(tokens());
        onNewTokens.accept(key);
    }

    /** Sends a request and renews the login if it has expired. */
    private Response sendAuthorized(Request.Builder request) throws IOException {
        if (ChatGptLogin.expiresSoon(tokens())) {
            renew();
        }
        for (boolean first = true; ; first = false) {
            JsonObject tokens = tokens();
            request.header("Authorization", "Bearer " + string(tokens, "access_token")).header("originator", ChatGptLogin.ORIGINATOR);
            String account = string(tokens, "account_id");
            if (account != null) {
                request.header("chatgpt-account-id", account);
            }
            Response response = send(request.build());
            if (response.code() != 401 || !first) {
                return response;
            }
            response.close();
            renew();
        }
    }

    @Override
    void answer(String system, List<Message> messages, Listener listener) throws IOException {
        JsonArray input = new JsonArray();
        for (Message message : messages) {
            JsonArray content = new JsonArray();
            content.add(typed(message.fromUser ? "input_text" : "output_text", "text", message.text));
            if (message.picture != null) {
                content.add(typed("input_image", "image_url", "data:image/jpeg;base64," + message.base64()));
            }
            JsonObject item = typed("message", "role", message.fromUser ? "user" : "assistant");
            item.add("content", content);
            input.add(item);
        }
        JsonObject body = new JsonObject();
        body.addProperty("model", provider.model);
        body.addProperty("instructions", system);
        body.add("input", input);
        body.addProperty("stream", true);
        body.addProperty("store", false);
        String effort = Effort.openAi(provider);
        if (effort != null) {
            JsonObject reasoning = new JsonObject();
            reasoning.addProperty("effort", effort);
            body.add("reasoning", reasoning);
        }
        try (Response response = sendAuthorized(request("/responses").header("Accept", "text/event-stream").post(body(body)))) {
            check(response);
            stream(response, event -> {
                failIfError(event);
                String type = String.valueOf(string(event, "type"));
                if (type.equals("response.output_text.delta") && string(event, "delta") != null) {
                    listener.onText(string(event, "delta"));
                } else if (type.equals("response.failed")) {
                    failIfError(object(event, "response") == null ? event : object(event, "response"));
                    throw new LocalizedException(R.string.ai_error_message, "response.failed");
                } else if (type.equals("response.incomplete")) {
                    throw new LocalizedException(R.string.ai_error_too_long);
                }
                return !type.equals("response.completed");
            });
        }
    }

    /** The list of models only has those that write. */
    @Override
    List<String> pictureModels() {
        return Collections.singletonList(PICTURES);
    }

    @Override
    byte[] paint(String prompt) throws IOException {
        JsonObject body = new JsonObject();
        body.addProperty("model", provider.model);
        body.addProperty("prompt", prompt);
        JsonObject options = new JsonObject();
        options.addProperty("size", "1024x1024");
        options.addProperty("quality", "low");
        options.addProperty("background", "opaque");
        return pictureIn(sendWithOptions(body, options, json -> sendAuthorized(request("/images/generations").post(body(json)))));
    }

    @Override
    List<String> models() throws IOException {
        try (Response response = sendAuthorized(request("/models?client_version=" + ChatGptLogin.CLIENT_VERSION))) {
            return modelNames(response);
        }
    }
}
