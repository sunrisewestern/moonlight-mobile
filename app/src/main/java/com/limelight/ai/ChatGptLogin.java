package com.limelight.ai;

import android.util.Base64;

import androidx.annotation.Nullable;

import com.google.gson.JsonObject;
import com.limelight.R;
import com.limelight.utils.LocalizedException;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;

import okhttp3.FormBody;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * The login with a ChatGPT account as in OpenAI's open source program Codex: the user enters a code on a web page
 * and the requests count towards their plan. OpenAI does not offer this officially for other apps and can change
 * it at any time.
 */
final class ChatGptLogin {
    interface OnTokens {
        void accept(String tokens);
    }

    static final String API = "https://chatgpt.com/backend-api/codex";
    static final String ORIGINATOR = "codex_cli_rs";
    static final String CLIENT_VERSION = "0.167.0";
    private static final String CLIENT = "app_EMoamEEZ73f0CkXaXp7hrann";
    private static final long EXPIRES_AFTER_MS = 15 * 60_000;

    /** The web page of the login. Only tests use another server. */
    static String issuer = "https://auth.openai.com";

    /** What the user has to enter. */
    static final class Code {
        final String text;
        private final String device;
        private final long intervalMs;

        private Code(String text, String device, long intervalMs) {
            this.text = text;
            this.device = device;
            this.intervalMs = intervalMs;
        }

        static String page() {
            return issuer + "/codex/device";
        }
    }

    private final AiClient connection;

    ChatGptLogin(AiClient connection) {
        this.connection = connection;
    }

    private static JsonObject client() {
        JsonObject body = new JsonObject();
        body.addProperty("client_id", CLIENT);
        return body;
    }

    private JsonObject post(String path, RequestBody body) throws IOException {
        try (Response response = connection.send(new Request.Builder().url(issuer + path).post(body).build())) {
            AiClient.check(response);
            JsonObject answer = AiClient.object(AiClient.parse(response.body().string()));
            if (answer == null) {
                throw new LocalizedException(R.string.ai_error_no_api);
            }
            return answer;
        }
    }

    Code start() throws IOException {
        JsonObject answer = post("/api/accounts/deviceauth/usercode", AiClient.body(client()));
        String code = AiClient.string(answer, "user_code");
        String device = AiClient.string(answer, "device_auth_id");
        if (code == null) {
            code = AiClient.string(answer, "usercode");
        }
        if (code == null || device == null) {
            throw new LocalizedException(R.string.ai_error_no_api);
        }
        long interval;
        try {
            interval = Long.parseLong(String.valueOf(AiClient.string(answer, "interval")).trim());
        } catch (NumberFormatException e) {
            interval = 5;
        }
        return new Code(code, device, Math.max(1, Math.min(30, interval)) * 1000);
    }

    /** Waits until the user has entered the code. Returns the key for the provider. */
    String await(Code code) throws IOException {
        JsonObject question = new JsonObject();
        question.addProperty("device_auth_id", code.device);
        question.addProperty("user_code", code.text);
        long end = System.currentTimeMillis() + EXPIRES_AFTER_MS;
        while (System.currentTimeMillis() < end) {
            try {
                JsonObject grant = post("/api/accounts/deviceauth/token", AiClient.body(question));
                return exchange(grant);
            } catch (Pending e) {
                // Not yet
            } catch (LocalizedException e) {
                if (!e.is(R.string.ai_error_key) && !e.is(R.string.ai_error_not_found)) { // 403 and 404 mean not yet
                    throw e;
                }
            } catch (InterruptedIOException e) {
                throw e;
            } catch (IOException e) {
                if (connection.isCancelled()) {
                    throw e;
                }
                // The user is changing between apps, which can interrupt the connection
            }
            try {
                Thread.sleep(code.intervalMs);
            } catch (InterruptedException e) {
                throw new InterruptedIOException();
            }
            if (connection.isCancelled()) {
                throw new InterruptedIOException();
            }
        }
        throw new LocalizedException(R.string.ai_login_expired);
    }

    private static final class Pending extends IOException {
    }

    private String exchange(JsonObject grant) throws IOException {
        String code = AiClient.string(grant, "authorization_code");
        String verifier = AiClient.string(grant, "code_verifier");
        if (code == null || verifier == null) {
            throw new Pending();
        }
        return tokens(post("/oauth/token", new FormBody.Builder().add("grant_type", "authorization_code").add("client_id", CLIENT)
                .add("code", code).add("redirect_uri", issuer + "/deviceauth/callback").add("code_verifier", verifier).build()), null);
    }

    /** Returns a key that is valid for some time again. */
    String refresh(JsonObject tokens) throws IOException {
        JsonObject body = client();
        body.addProperty("grant_type", "refresh_token");
        body.addProperty("refresh_token", AiClient.string(tokens, "refresh_token"));
        try {
            return tokens(post("/oauth/token", AiClient.body(body)), tokens);
        } catch (LocalizedException e) {
            throw new LocalizedException(R.string.ai_login_needed);
        }
    }

    private static String tokens(JsonObject answer, @Nullable JsonObject before) throws IOException {
        JsonObject tokens = before == null ? new JsonObject() : before.deepCopy();
        for (String name : new String[]{"access_token", "refresh_token"}) {
            String value = AiClient.string(answer, name);
            if (value != null) {
                tokens.addProperty(name, value);
            }
        }
        String access = AiClient.string(answer, "access_token");
        if (access == null) {
            throw new LocalizedException(R.string.ai_error_no_api);
        }
        String expires = AiClient.string(claims(access), "exp");
        if (expires != null) {
            tokens.addProperty("expires_at", expires);
        }
        String id = AiClient.string(answer, "id_token");
        if (id != null) {
            String account = AiClient.string(AiClient.object(claims(id), "https://api.openai.com/auth"), "chatgpt_account_id");
            if (account != null) {
                tokens.addProperty("account_id", account);
            }
        }
        return tokens.toString();
    }

    static boolean expiresSoon(JsonObject tokens) {
        String expires = AiClient.string(tokens, "expires_at");
        try {
            return expires != null && (long) Double.parseDouble(expires) - System.currentTimeMillis() / 1000 < 120;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** The content of a token. It comes directly from OpenAI, so its signature does not matter. */
    @Nullable
    private static JsonObject claims(String token) {
        String[] parts = token.split("\\.");
        try {
            return parts.length < 2 ? null : AiClient.object(AiClient.parse(
                    new String(Base64.decode(parts[1], Base64.URL_SAFE), StandardCharsets.UTF_8)));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
