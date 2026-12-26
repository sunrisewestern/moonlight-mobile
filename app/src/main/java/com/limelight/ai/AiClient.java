package com.limelight.ai;

import android.util.Base64;

import androidx.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.limelight.R;
import com.limelight.utils.LocalizedException;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import okhttp3.Call;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okio.BufferedSource;

/** Talks to an AI service. All methods wait for the network, except for {@link #cancel}. */
abstract class AiClient {
    interface Listener {
        /** Another piece of the answer has arrived. */
        void onText(String text);
    }

    /** What the user or the model has said. Only the user can send a picture. */
    static final class Message {
        final boolean fromUser;
        final String text;
        /** A JPEG file or null. */
        @Nullable
        final byte[] picture;

        Message(boolean fromUser, String text, @Nullable byte[] picture) {
            this.fromUser = fromUser;
            this.text = text;
            this.picture = picture;
        }

        final String base64() {
            return Base64.encodeToString(picture, Base64.NO_WRAP);
        }
    }

    /** Handles one event of an answer. Returns false when the answer is complete. */
    interface OnEvent {
        boolean accept(JsonObject event) throws IOException;
    }

    private static final int RETRIES = 2;
    private static final long RETRY_AFTER_MS = 1500;
    private static final long MAX_PICTURE_BYTES = 40 << 20;
    private static final Pattern PICTURE_MODEL = Pattern.compile("image|banana|seedream|flux|cogview|kolors|dall-?e|diffusion|sdxl|wanx|t2i"
            + "|recraft|ideogram", Pattern.CASE_INSENSITIVE);
    /** Models that need a picture to begin with or that make something else. */
    private static final Pattern OTHER_MODEL = Pattern.compile("edit|i2i|video|embed", Pattern.CASE_INSENSITIVE);
    private static final MediaType JSON = MediaType.get("application/json");
    static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.MINUTES) // models can think for a long time
            .pingInterval(20, TimeUnit.SECONDS) // notices a lost connection in the meantime
            .build();

    final Provider provider;
    String key;
    private volatile Call call;
    private volatile boolean cancelled;

    AiClient(Provider provider, String key) {
        this.provider = provider;
        this.key = key;
    }

    /** @param onNewKey is called when a login was renewed and has to be saved */
    static AiClient of(Provider provider, String key, ChatGptLogin.OnTokens onNewKey) {
        switch (provider.protocol) {
            case anthropic:
                return new ClaudeClient(provider, key);
            case gemini:
                return new GeminiClient(provider, key);
            case chatgpt:
                return new ChatGptClient(provider, key, onNewKey);
            default:
                return new OpenAiClient(provider, key);
        }
    }

    /** Streams the answer to the last message, which has to be from the user. */
    abstract void answer(String system, List<Message> messages, Listener listener) throws IOException;

    /** The names of the models that the service offers. */
    abstract List<String> models() throws IOException;

    /** Generates a picture, which can cost money, and returns it as a file. */
    byte[] paint(String prompt) throws IOException {
        throw new LocalizedException(R.string.ai_error_no_painting);
    }

    /** The models that generate pictures, or all of them if none has a name that says so. */
    List<String> pictureModels() throws IOException {
        List<String> all = models(), found = new ArrayList<>();
        for (String name : all) {
            if (PICTURE_MODEL.matcher(name).find() && !OTHER_MODEL.matcher(name).find()) {
                found.add(name);
            }
        }
        return found.isEmpty() ? all : found;
    }

    /** Ends the running request, which then fails. */
    final void cancel() {
        cancelled = true;
        Call running = call;
        if (running != null) {
            running.cancel();
        }
    }

    final boolean isCancelled() {
        return cancelled;
    }

    // Requests

    final Request.Builder request(String path) throws IOException {
        HttpUrl url = HttpUrl.parse(provider.base()) == null ? null : HttpUrl.parse(provider.base() + path);
        if (url == null) {
            throw new LocalizedException(R.string.ai_bad_address);
        }
        return new Request.Builder().url(url);
    }

    static RequestBody body(JsonObject json) {
        return RequestBody.create(json.toString(), JSON);
    }

    /**
     * Sends a request. If the connection fails before there is an answer, for example because the phone has just
     * changed the network, it is sent again.
     */
    final Response send(Request request) throws IOException {
        for (int attempt = 0; ; attempt++) {
            Call next = HTTP.newCall(request);
            call = next;
            if (cancelled) {
                throw new InterruptedIOException();
            }
            try {
                return next.execute();
            } catch (InterruptedIOException e) {
                throw e; // a timeout has already taken long enough
            } catch (IOException e) {
                if (cancelled || attempt == RETRIES) {
                    throw e;
                }
                HTTP.connectionPool().evictAll();
                try {
                    Thread.sleep(RETRY_AFTER_MS * (attempt + 1));
                } catch (InterruptedException interrupted) {
                    throw new InterruptedIOException();
                }
            }
        }
    }

    /** Reads an answer that arrives as a stream of events. */
    final void stream(Response response, OnEvent onEvent) throws IOException {
        BufferedSource source = response.body().source();
        for (String line = source.readUtf8Line(); line != null; line = source.readUtf8Line()) {
            if (!line.startsWith("data:")) {
                continue;
            }
            String data = line.substring(5).trim();
            if (data.equals("[DONE]")) {
                return;
            }
            JsonObject event = object(parse(data));
            if (event != null && !onEvent.accept(event)) {
                return;
            }
        }
    }

    /** Fails if the service has refused the request. */
    static void check(Response response) throws IOException {
        if (response.isSuccessful()) {
            return;
        }
        String body = response.body().string();
        JsonObject json = object(parse(body));
        String detail = json == null ? null : errorOf(json);
        if (detail == null) {
            detail = body.trim().startsWith("<") ? "" : body.trim(); // a web page does not help
        }
        detail = detail.length() > 400 ? detail.substring(0, 400) + "…" : detail;
        int code = response.code();
        int text = code == 401 || code == 403 ? R.string.ai_error_key : code == 404 ? R.string.ai_error_not_found
                : code == 429 ? R.string.ai_error_limit : code >= 500 ? R.string.ai_error_server : R.string.ai_error_other;
        throw new LocalizedException(text, code, detail);
    }

    // Pictures

    interface Sender {
        Response send(JsonObject body) throws IOException;
    }

    /**
     * Sends a request with options that are useful but not necessary. Services refuse options that they do not know,
     * which costs nothing, so there is a second request without them.
     */
    static JsonObject sendWithOptions(JsonObject body, JsonObject options, Sender sender) throws IOException {
        JsonObject full = body.deepCopy();
        for (Map.Entry<String, JsonElement> option : options.entrySet()) {
            full.add(option.getKey(), option.getValue());
        }
        try (Response response = sender.send(full)) {
            if (response.code() != 400 && response.code() != 422) {
                return answerWithPicture(response);
            }
        }
        try (Response response = sender.send(body)) {
            return answerWithPicture(response);
        }
    }

    private static JsonObject answerWithPicture(Response response) throws IOException {
        check(response);
        JsonObject answer = object(parse(new String(read(response), StandardCharsets.UTF_8)));
        if (answer == null) {
            throw new LocalizedException(R.string.ai_error_no_api);
        }
        failIfError(answer);
        return answer;
    }

    private static byte[] read(Response response) throws IOException {
        BufferedSource source = response.body().source();
        if (source.request(MAX_PICTURE_BYTES)) {
            throw new LocalizedException(R.string.ai_error_no_picture);
        }
        return source.readByteArray();
    }

    static byte[] decodePicture(String base64) throws IOException {
        try {
            return Base64.decode(base64, Base64.DEFAULT);
        } catch (IllegalArgumentException e) {
            throw new LocalizedException(R.string.ai_error_no_picture);
        }
    }

    /** The first picture of an answer like that of OpenAI. Some services only say where it can be loaded. */
    final byte[] pictureIn(JsonObject answer) throws IOException {
        for (String name : new String[]{"data", "images"}) {
            for (JsonElement element : array(answer, name)) {
                JsonObject picture = object(element);
                String data = string(picture, "b64_json"), url = string(picture, "url");
                if (data != null && !data.isEmpty()) {
                    return decodePicture(data);
                } else if (url != null && url.startsWith("data:")) {
                    return decodePicture(url.substring(url.indexOf(',') + 1));
                } else if (url != null && HttpUrl.parse(url) != null) {
                    // Without the key, because this can be the server of somebody else
                    try (Response response = send(new Request.Builder().url(url).build())) {
                        check(response);
                        return read(response);
                    }
                }
            }
        }
        throw new LocalizedException(R.string.ai_error_no_picture);
    }

    // JSON. Relays often send null where there should be something else.

    @Nullable
    static JsonElement parse(String text) {
        try {
            return JsonParser.parseString(text);
        } catch (JsonParseException e) {
            return null;
        }
    }

    @Nullable
    static JsonObject object(@Nullable JsonElement element) {
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }

    @Nullable
    static JsonObject object(@Nullable JsonObject parent, String name) {
        return parent == null ? null : object(parent.get(name));
    }

    /** An empty array if there is none. */
    static JsonArray array(@Nullable JsonObject parent, String name) {
        JsonElement element = parent == null ? null : parent.get(name);
        return element != null && element.isJsonArray() ? element.getAsJsonArray() : new JsonArray();
    }

    @Nullable
    static String string(@Nullable JsonObject parent, String name) {
        JsonElement element = parent == null ? null : parent.get(name);
        return element != null && element.isJsonPrimitive() ? element.getAsString() : null;
    }

    static JsonObject typed(String type, String name, String value) {
        JsonObject object = new JsonObject();
        object.addProperty("type", type);
        object.addProperty(name, value);
        return object;
    }

    /** The message in an error, or null. */
    @Nullable
    static String errorOf(JsonObject json) {
        JsonObject error = object(json, "error");
        String message = error != null ? string(error, "message") : string(json, "error");
        return message != null ? message : error != null ? error.toString()
                : string(json, "message") != null ? string(json, "message") : string(json, "detail");
    }

    static void failIfError(JsonObject event) throws IOException {
        JsonElement error = event.get("error");
        if (error != null && !error.isJsonNull()) {
            throw new LocalizedException(R.string.ai_error_message, errorOf(event));
        }
    }

    static List<String> modelNames(Response response) throws IOException {
        check(response);
        JsonElement root = parse(response.body().string());
        if (root == null) {
            throw new LocalizedException(R.string.ai_error_no_api);
        }
        JsonObject object = object(root);
        JsonArray list = root.isJsonArray() ? root.getAsJsonArray()
                : array(object, "data").size() > 0 ? array(object, "data") : array(object, "models");
        TreeSet<String> names = new TreeSet<>();
        for (JsonElement element : list) {
            JsonObject model = object(element);
            String name = model == null ? element.isJsonPrimitive() ? element.getAsString() : null
                    : string(model, "id") != null ? string(model, "id")
                    : string(model, "slug") != null ? string(model, "slug") : string(model, "name");
            if (name != null) {
                names.add(name.startsWith("models/") ? name.substring(7) : name);
            }
        }
        if (names.isEmpty()) {
            throw new LocalizedException(R.string.ai_error_no_models);
        }
        return new ArrayList<>(names);
    }
}
