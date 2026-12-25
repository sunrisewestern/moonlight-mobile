package com.limelight.ai;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.limelight.LimeLog;
import com.limelight.utils.Secrets;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The AI services that the user has set up. */
final class Providers {
    private static final String PREFS = "ai"; // part of backups
    private static final Gson GSON = new Gson();

    private Providers() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static List<Provider> all(Context context) {
        List<Provider> providers = new ArrayList<>();
        try {
            Provider[] saved = GSON.fromJson(prefs(context).getString("providers", "[]"), Provider[].class);
            for (Provider provider : saved == null ? new Provider[0] : saved) {
                if (provider != null) {
                    providers.add(provider.sanitized());
                }
            }
        } catch (JsonParseException e) {
            LimeLog.warning("Unable to read the AI services: " + e);
        }
        return providers;
    }

    /** The one that answers, or null if there is none. */
    @Nullable
    static Provider current(Context context) {
        List<Provider> providers = all(context);
        String id = prefs(context).getString("current", "");
        for (Provider provider : providers) {
            if (provider.id.equals(id)) {
                return provider;
            }
        }
        return providers.isEmpty() ? null : providers.get(0);
    }

    static void select(Context context, Provider provider) {
        prefs(context).edit().putString("current", provider.id).apply();
    }

    /** The service and the model that paint icons, or null if the one that answers has to draw them. */
    @Nullable
    static Provider painter(Context context) {
        String id = prefs(context).getString("painter", ""), model = prefs(context).getString("painter_model", "");
        for (Provider provider : all(context)) {
            if (provider.id.equals(id) && provider.canPaint() && !model.isEmpty()) {
                provider.model = model;
                return provider;
            }
        }
        return null;
    }

    static void setPainter(Context context, @Nullable Provider painter) {
        prefs(context).edit().putString("painter", painter == null ? "" : painter.id)
                .putString("painter_model", painter == null ? "" : painter.model).apply();
    }

    /** For one request after the other. */
    static AiClient connect(Context context, Provider provider) {
        return AiClient.of(provider, key(context, provider), key -> saveKey(context, provider, key));
    }

    /** For the user. */
    static String describe(Provider provider) {
        return provider.model.isEmpty() ? provider.name : provider.name + " · " + provider.model;
    }

    private static void write(Context context, List<Provider> providers) {
        prefs(context).edit().putString("providers", GSON.toJson(providers.toArray(new Provider[0]))).apply();
    }

    /** A key only belongs to the server that it was entered for. */
    private static String secretName(Provider provider) {
        return "ai:" + provider.id + "@" + Secrets.serverOf(provider.url);
    }

    static String key(Context context, Provider provider) {
        return Secrets.get(context, secretName(provider));
    }

    static void saveKey(Context context, Provider provider, String key) {
        Secrets.put(context, secretName(provider), key);
    }

    static void save(Context context, Provider provider, String key) {
        List<Provider> providers = all(context);
        int index = 0;
        while (index < providers.size() && !providers.get(index).id.equals(provider.id)) {
            index++;
        }
        if (index < providers.size()) {
            Secrets.put(context, secretName(providers.get(index)), "");
            providers.set(index, provider);
        } else {
            providers.add(provider);
        }
        write(context, providers);
        saveKey(context, provider, key);
    }

    static void delete(Context context, Provider provider) {
        List<Provider> providers = all(context);
        for (Provider existing : new ArrayList<>(providers)) {
            if (existing.id.equals(provider.id)) {
                Secrets.put(context, secretName(existing), "");
                providers.remove(existing);
            }
        }
        write(context, providers);
    }

    static List<Effort> effortsOf(Provider provider) {
        List<Effort> efforts = new ArrayList<>(Arrays.asList(Effort.standard));
        efforts.addAll(Effort.of(provider.protocol, provider.model));
        return efforts;
    }
}
