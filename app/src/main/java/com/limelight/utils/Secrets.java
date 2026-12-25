package com.limelight.utils;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import androidx.annotation.RequiresApi;

import com.limelight.LimeLog;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Keeps API keys and passwords. They are encrypted with a key that cannot leave the device. The names contain
 * the server that a secret belongs to, so that it is never sent to another one when an address changes.
 */
public final class Secrets {
    private static final String PREFS = "secrets";
    private static final String KEY = "moonlight_mobile_secrets";
    private static final String CIPHER = "AES/GCM/NoPadding";
    private static final int IV_LENGTH = 12;
    private static final String SEALED = "sealed:";
    /** Only used if the device has no usable key store, which Android 5 never has. */
    private static final String PLAIN = "plain:";

    private Secrets() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Returns an empty string if there is none. */
    public static String get(Context context, String name) {
        String stored = prefs(context).getString(name, "");
        try {
            return stored.startsWith(PLAIN) ? stored.substring(PLAIN.length())
                    : stored.startsWith(SEALED) ? unseal(stored.substring(SEALED.length())) : "";
        } catch (GeneralSecurityException | IOException | IllegalArgumentException e) {
            LimeLog.warning("Unable to read a secret: " + e);
            return "";
        }
    }

    /** Stores a secret, or removes it if it is empty. */
    public static void put(Context context, String name, String secret) {
        if (secret.isEmpty()) {
            prefs(context).edit().remove(name).apply();
            return;
        }
        String stored = PLAIN + secret;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                stored = SEALED + seal(secret);
            } catch (GeneralSecurityException | IOException | RuntimeException e) {
                LimeLog.warning("The key store does not work: " + e);
            }
        }
        prefs(context).edit().putString(name, stored).apply();
    }

    /** All secrets whose names start with one of the prefixes, in the form that only this device can read. */
    public static Map<String, String> sealed(Context context, String... prefixes) {
        Map<String, String> result = new LinkedHashMap<>();
        for (Map.Entry<String, ?> entry : prefs(context).getAll().entrySet()) {
            for (String prefix : prefixes) {
                if (entry.getKey().startsWith(prefix)) {
                    result.put(entry.getKey(), (String) entry.getValue());
                }
            }
        }
        return result;
    }

    /** Puts back what {@link #sealed} has returned. */
    public static void putSealed(Context context, String name, String stored) {
        prefs(context).edit().putString(name, stored).apply();
    }

    private static KeyStore keyStore() throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        return store;
    }

    @RequiresApi(Build.VERSION_CODES.M)
    private static synchronized SecretKey key() throws GeneralSecurityException, IOException {
        SecretKey key = (SecretKey) keyStore().getKey(KEY, null);
        if (key == null) {
            KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build());
            key = generator.generateKey();
        }
        return key;
    }

    @RequiresApi(Build.VERSION_CODES.M)
    private static String seal(String secret) throws GeneralSecurityException, IOException {
        Cipher cipher = Cipher.getInstance(CIPHER);
        cipher.init(Cipher.ENCRYPT_MODE, key()); // the key store insists on choosing the IV
        byte[] iv = cipher.getIV();
        byte[] encrypted = cipher.doFinal(secret.getBytes(StandardCharsets.UTF_8));
        byte[] all = Arrays.copyOf(iv, iv.length + encrypted.length);
        System.arraycopy(encrypted, 0, all, iv.length, encrypted.length);
        return Base64.encodeToString(all, Base64.NO_WRAP);
    }

    private static String unseal(String stored) throws GeneralSecurityException, IOException {
        byte[] all = Base64.decode(stored, Base64.NO_WRAP);
        SecretKey key = (SecretKey) keyStore().getKey(KEY, null);
        if (key == null || all.length <= IV_LENGTH) {
            throw new IOException("There is no key");
        }
        Cipher cipher = Cipher.getInstance(CIPHER);
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, all, 0, IV_LENGTH));
        return new String(cipher.doFinal(all, IV_LENGTH, all.length - IV_LENGTH), StandardCharsets.UTF_8);
    }

    /** The scheme, host and port of an address, for the names of secrets. */
    public static String serverOf(String url) {
        okhttp3.HttpUrl parsed = okhttp3.HttpUrl.parse(url.trim());
        return parsed == null ? url.trim() : parsed.scheme() + "://" + parsed.host() + ":" + parsed.port();
    }
}
