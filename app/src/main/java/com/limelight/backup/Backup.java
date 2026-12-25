package com.limelight.backup;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.limelight.BuildConfig;
import com.limelight.AppView;
import com.limelight.GameMenu;
import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.binding.input.virtual_controller.VirtualControllerConfigurationLoader;
import com.limelight.profiles.ProfilesManager;
import com.limelight.touchlayout.LayoutStore;
import com.limelight.touchlayout.TouchGame;
import com.limelight.utils.LocalizedException;
import com.limelight.utils.Secrets;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * A copy of everything the user has configured: settings, profiles, touch layouts with their pictures and AI
 * services. API keys and passwords are only part of files that are encrypted with a password. Computers have to
 * be paired again on another device, because the certificate of this one would let anyone control them.
 */
public final class Backup {
    /** How a backup deals with API keys and passwords. */
    enum SecretMode {
        NONE,
        /** Readable, so the file has to be encrypted. */
        READABLE,
        /** Only this device can read them. */
        SEALED
    }

    private static final String FORMAT = "moonlight-mobile-backup";
    private static final int VERSION = 1;
    private static final String MANIFEST = "manifest.json";
    private static final String CONFIG = "config.json";
    private static final String LAYOUTS = "touch_layouts.json";
    private static final String PICTURES = "pictures/";
    private static final long MAX_SIZE = 512L * 1024 * 1024;
    private static final String[] SECRETS = {"ai:", "webdav:"};
    private static final Gson GSON = new Gson();

    private Backup() {
    }

    /** The settings files of the app, by their names in backups. */
    private static Map<String, String> settingsFiles(Context context) {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("settings", context.getPackageName() + "_preferences");
        files.put("virtual_controller", VirtualControllerConfigurationLoader.OSC_PREFERENCE);
        for (String name : context.getResources().getStringArray(R.array.keyboard_axi_values)) {
            files.put("keyboard_" + name, name);
        }
        files.put("special_keys", GameMenu.PREF_NAME);
        files.put("hidden_apps", AppView.HIDDEN_APPS_PREF_FILENAME);
        files.put("ai", "ai");
        files.put("webdav", WebDav.PREFS);
        return files;
    }

    /** The configuration at one moment. It has to be created on the main thread, where it can change. */
    static final class Snapshot {
        final JsonObject config = new JsonObject();
        final JsonObject manifest = new JsonObject();
        final String layouts;
        final List<File> pictures = new ArrayList<>();

        Snapshot(Context context, SecretMode secrets) {
            JsonObject settings = new JsonObject();
            for (Map.Entry<String, String> file : settingsFiles(context).entrySet()) {
                settings.add(file.getKey(), toJson(context.getSharedPreferences(file.getValue(), Context.MODE_PRIVATE)));
            }
            config.add("settings", settings);
            config.add("profiles", JsonParser.parseString(ProfilesManager.getInstance().toJson()));
            if (secrets != SecretMode.NONE) {
                JsonObject values = new JsonObject();
                for (Map.Entry<String, String> secret : Secrets.sealed(context, SECRETS).entrySet()) {
                    String value = secrets == SecretMode.SEALED ? secret.getValue() : Secrets.get(context, secret.getKey());
                    if (!value.isEmpty()) {
                        values.addProperty(secret.getKey(), value);
                    }
                }
                config.add(secrets == SecretMode.SEALED ? "sealed_secrets" : "secrets", values);
            }

            LayoutStore store = LayoutStore.get(context);
            layouts = store.toJson();
            for (String icon : store.pictures()) {
                pictures.add(store.pictureFile(icon));
            }
            int count = 0;
            for (TouchGame game : store.library().games) {
                count += game.layouts.size();
            }
            manifest.addProperty("format", FORMAT);
            manifest.addProperty("version", VERSION);
            manifest.addProperty("created", System.currentTimeMillis());
            manifest.addProperty("device", Build.MODEL);
            manifest.addProperty("app", BuildConfig.VERSION_NAME);
            manifest.addProperty("games", store.library().games.size());
            manifest.addProperty("layouts", count);
            manifest.addProperty("pictures", pictures.size());
            manifest.addProperty("profiles", ProfilesManager.getInstance().getProfiles().size());
            manifest.addProperty("secrets", secrets != SecretMode.NONE);
        }

        /** The same for the same configuration. */
        String digest() {
            try {
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                digest.update(config.toString().getBytes(StandardCharsets.UTF_8));
                digest.update(layouts.getBytes(StandardCharsets.UTF_8));
                Set<String> names = new java.util.TreeSet<>();
                for (File picture : pictures) {
                    names.add(picture.getName());
                }
                digest.update(names.toString().getBytes(StandardCharsets.UTF_8));
                return new java.math.BigInteger(1, digest.digest()).toString(16);
            } catch (NoSuchAlgorithmException e) {
                throw new AssertionError(e); // present on every device
            }
        }
    }

    /** Can be used on another thread. With a password the file is encrypted. */
    static void write(Snapshot snapshot, File file, String password) throws IOException {
        File plain = password.isEmpty() ? file : new File(file.getPath() + ".plain");
        try {
            try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(plain))) {
                put(zip, MANIFEST, snapshot.manifest.toString());
                put(zip, CONFIG, snapshot.config.toString());
                put(zip, LAYOUTS, snapshot.layouts);
                for (File picture : snapshot.pictures) {
                    if (picture.exists()) { // else the user has just deleted it
                        zip.putNextEntry(new ZipEntry(PICTURES + picture.getName()));
                        try (InputStream in = new FileInputStream(picture)) {
                            copy(in, zip);
                        }
                        zip.closeEntry();
                    }
                }
            }
            if (!password.isEmpty()) {
                BackupCrypto.encrypt(plain, file, password);
            }
        } finally {
            if (!password.isEmpty() && plain.exists() && !plain.delete()) {
                LimeLog.warning("Unable to delete " + plain);
            }
        }
    }

    private static void put(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[65536];
        for (int count = in.read(buffer); count >= 0; count = in.read(buffer)) {
            out.write(buffer, 0, count);
        }
    }

    /** Names of files that the user can recognise and that are sorted by time. */
    static String fileName(boolean automatic, boolean encrypted, long time) {
        return "MoonlightMobile-" + (automatic ? "auto-" : "")
                + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date(time)) + (encrypted ? ".mmbackup" : ".zip");
    }

    static boolean isBackupName(String name) {
        return name.startsWith("MoonlightMobile-") && (name.endsWith(".mmbackup") || name.endsWith(".zip"));
    }

    /** A backup that was read and checked but not applied. */
    static final class Contents implements Closeable {
        private final File directory;
        private JsonObject manifest;
        private JsonObject config;
        private String layouts;

        private Contents(File directory) {
            this.directory = directory;
        }

        long created() {
            return number("created");
        }

        int layouts() {
            return (int) number("layouts");
        }

        int games() {
            return (int) number("games");
        }

        int profiles() {
            return (int) number("profiles");
        }

        String device() {
            return manifest.has("device") ? manifest.get("device").getAsString() : "?";
        }

        boolean hasSecrets() {
            return config.has("secrets") || config.has("sealed_secrets");
        }

        private long number(String name) {
            JsonElement value = manifest.get(name);
            return value == null ? 0 : value.getAsLong();
        }

        /** Deletes the temporary files. */
        @Override
        public void close() {
            File[] files = directory.listFiles();
            if (files != null) {
                for (File file : files) {
                    if (!file.delete()) {
                        LimeLog.warning("Unable to delete " + file);
                    }
                }
            }
            if (!directory.delete()) {
                LimeLog.warning("Unable to delete " + directory);
            }
        }

        /**
         * Replaces the configuration of the app on the main thread. API keys and passwords stay if the backup has
         * none and they are still used.
         */
        void restore(Context context) throws IOException {
            File[] pictures = directory.listFiles((dir, name) -> name.matches("[0-9a-f]{40}"));
            LayoutStore.get(context).replaceAll(layouts, pictures == null ? new File[0] : pictures);
            ProfilesManager.getInstance().replaceAll(config.has("profiles") ? config.get("profiles").toString() : "{}");
            JsonObject settings = config.getAsJsonObject("settings");
            for (Map.Entry<String, String> file : settingsFiles(context).entrySet()) {
                if (settings.has(file.getKey())) {
                    fromJson(settings.getAsJsonObject(file.getKey()),
                            context.getSharedPreferences(file.getValue(), Context.MODE_PRIVATE));
                }
            }
            boolean sealed = config.has("sealed_secrets");
            JsonObject secrets = config.getAsJsonObject(sealed ? "sealed_secrets" : "secrets");
            if (secrets != null) {
                for (Map.Entry<String, JsonElement> secret : secrets.entrySet()) {
                    if (secret.getKey().startsWith(SECRETS[0]) || secret.getKey().startsWith(SECRETS[1])) {
                        if (sealed) {
                            Secrets.putSealed(context, secret.getKey(), secret.getValue().getAsString());
                        } else {
                            Secrets.put(context, secret.getKey(), secret.getValue().getAsString());
                        }
                    }
                }
            }
        }
    }

    /** Reads a backup. The password is only needed if {@link BackupCrypto#isEncrypted}. */
    static Contents open(Context context, File file, String password) throws IOException {
        File directory = new File(context.getCacheDir(), "restore");
        Contents contents = new Contents(directory);
        if (directory.exists()) {
            contents.close(); // left over
        }
        if (!directory.mkdirs()) {
            throw new IOException("Unable to create " + directory);
        }
        boolean opened = false;
        try {
            File plain = file;
            if (BackupCrypto.isEncrypted(file)) {
                plain = new File(directory, "plain.zip");
                BackupCrypto.decrypt(file, plain, password);
            }
            readZip(plain, contents);
            if (contents.manifest == null || !contents.manifest.has("format")
                    || !FORMAT.equals(contents.manifest.get("format").getAsString())) {
                throw new LocalizedException(R.string.backup_not_a_backup);
            } else if (contents.number("version") > VERSION) {
                throw new LocalizedException(R.string.backup_too_new);
            } else if (contents.config == null || contents.layouts == null || contents.config.getAsJsonObject("settings") == null) {
                throw new LocalizedException(R.string.backup_damaged);
            }
            opened = true;
            return contents;
        } catch (JsonParseException | IllegalStateException | UnsupportedOperationException | ClassCastException
                 | NumberFormatException | ZipException e) {
            LimeLog.warning("Unable to read the backup: " + e);
            throw new LocalizedException(R.string.backup_damaged);
        } finally {
            if (!opened) {
                contents.close();
            }
        }
    }

    private static void readZip(File file, Contents contents) throws IOException {
        long total = 0;
        try (ZipInputStream zip = new ZipInputStream(new FileInputStream(file))) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                String name = entry.getName();
                boolean isPicture = name.startsWith(PICTURES) && name.substring(PICTURES.length()).matches("[0-9a-f]{40}");
                if (!isPicture && !name.equals(MANIFEST) && !name.equals(CONFIG) && !name.equals(LAYOUTS)) {
                    continue;
                }
                ByteArrayOutputStream text = new ByteArrayOutputStream();
                try (OutputStream out = isPicture
                        ? new FileOutputStream(new File(contents.directory, name.substring(PICTURES.length()))) : text) {
                    byte[] buffer = new byte[65536];
                    for (int count = zip.read(buffer); count >= 0; count = zip.read(buffer)) {
                        total += count;
                        if (total > MAX_SIZE) {
                            throw new LocalizedException(R.string.backup_damaged);
                        }
                        out.write(buffer, 0, count);
                    }
                }
                if (!isPicture) {
                    String json = new String(text.toByteArray(), StandardCharsets.UTF_8);
                    switch (name) {
                        case MANIFEST:
                            contents.manifest = JsonParser.parseString(json).getAsJsonObject();
                            break;
                        case CONFIG:
                            contents.config = JsonParser.parseString(json).getAsJsonObject();
                            break;
                        default:
                            contents.layouts = json;
                            break;
                    }
                }
            }
        }
    }

    // Settings keep their types, because reading them as another type would crash the app

    static JsonObject toJson(SharedPreferences prefs) {
        JsonObject result = new JsonObject();
        for (Map.Entry<String, ?> entry : new TreeMap<>(prefs.getAll()).entrySet()) {
            Object value = entry.getValue();
            JsonArray typed = new JsonArray();
            typed.add(value instanceof Boolean ? "boolean" : value instanceof Integer ? "int" : value instanceof Long ? "long"
                    : value instanceof Float ? "float" : value instanceof Set ? "set" : "string");
            typed.add(value instanceof Set ? GSON.toJsonTree(new java.util.TreeSet<>((Set<?>) value)) : GSON.toJsonTree(value));
            result.add(entry.getKey(), typed);
        }
        return result;
    }

    static void fromJson(JsonObject json, SharedPreferences prefs) {
        SharedPreferences.Editor editor = prefs.edit().clear();
        for (Map.Entry<String, JsonElement> entry : json.entrySet()) {
            try {
                JsonArray typed = entry.getValue().getAsJsonArray();
                JsonElement value = typed.get(1);
                switch (typed.get(0).getAsString()) {
                    case "boolean":
                        editor.putBoolean(entry.getKey(), value.getAsBoolean());
                        break;
                    case "int":
                        editor.putInt(entry.getKey(), value.getAsInt());
                        break;
                    case "long":
                        editor.putLong(entry.getKey(), value.getAsLong());
                        break;
                    case "float":
                        editor.putFloat(entry.getKey(), value.getAsFloat());
                        break;
                    case "set":
                        Set<String> set = new HashSet<>();
                        for (JsonElement element : value.getAsJsonArray()) {
                            set.add(element.getAsString());
                        }
                        editor.putStringSet(entry.getKey(), set);
                        break;
                    case "string":
                        editor.putString(entry.getKey(), value.getAsString());
                        break;
                    default:
                        LimeLog.warning("Skipping " + entry.getKey());
                        break;
                }
            } catch (IllegalStateException | UnsupportedOperationException | IndexOutOfBoundsException | NumberFormatException e) {
                LimeLog.warning("Skipping " + entry.getKey() + ": " + e);
            }
        }
        editor.commit(); // the app is restarted next
    }
}
