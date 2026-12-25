package com.limelight.touchlayout;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.LruCache;

import com.google.gson.JsonParseException;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.limelight.LimeLog;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Names and icons of the skills in Path of Exile 2. They belong to Grinding Gear Games and are not
 * part of this app. The user can fetch them from the public data that the game's community extracts
 * from every version of the game.
 */
public final class SkillCatalog {
    static final class Skill {
        final String english;
        final String chinese;
        /** Path of the icon inside the game files. */
        final String image;
        /** Kinds of weapons or magic, as in the game's own skill list. */
        final List<String> groups;
        private String searchText;

        Skill(String english, String chinese, String image, List<String> groups) {
            this.english = english;
            this.chinese = chinese;
            this.image = image;
            this.groups = groups;
        }
    }

    /** Reports how an import is going. All methods are called on the main thread. */
    interface Progress {
        /** The names are there, the icons follow. */
        void onNames();

        void onIcons(int done, int total);

        void onFinished(boolean complete);
    }

    // https://github.com/repoe-fork/poe2, first the published pages and then the repository itself
    private static final String[] DATA_SOURCES = {
            "https://repoe-fork.github.io/poe2/",
            "https://raw.githubusercontent.com/repoe-fork/poe2/master/data/",
    };
    // https://github.com/pobredux/poe-art has some icons that are missing there
    private static final String EXTRA_IMAGES = "https://art.pobredux.com/poe2/";
    private static final int MAX_DOWNLOAD = 16 * 1024 * 1024;
    private static final int RETRY_AFTER_MS = 20000;
    /** An import stops after this many failures in a row. */
    private static final int MAX_FAILURES = 10;

    private static SkillCatalog instance;

    private final String[] dataSources;
    private final String extraImages;
    private final File index;
    private final File imageDirectory;
    private final Map<Character, Character> simplified;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService network = Executors.newFixedThreadPool(4);
    private final LruCache<String, Bitmap> icons = new LruCache<>(400);
    private final Set<String> loading = new HashSet<>();
    private final Map<String, List<Ui.OnValue<Bitmap>>> waiting = new HashMap<>();
    /** When a source last failed. It is not tried again for every single icon. */
    private final Map<String, Long> failures = new ConcurrentHashMap<>();
    private List<Skill> skills = new ArrayList<>();
    private boolean importing;
    /** Whoever asked last hears about the running import. */
    private Progress progress;

    public static synchronized SkillCatalog get(Context context) {
        if (instance == null) {
            // Not part of backups, because everything can be downloaded again
            instance = new SkillCatalog(new File(context.getNoBackupFilesDir(), "poe2_skills"), readTable(context),
                    DATA_SOURCES, EXTRA_IMAGES);
        }
        return instance;
    }

    SkillCatalog(File directory, Map<Character, Character> simplified, String[] dataSources, String extraImages) {
        this.dataSources = dataSources;
        this.extraImages = extraImages;
        this.index = new File(directory, "index.tsv");
        this.imageDirectory = new File(directory, "icons");
        this.simplified = simplified;
        if (index.exists()) {
            try (Reader reader = new InputStreamReader(new FileInputStream(index), StandardCharsets.UTF_8)) {
                skills = readIndex(reader);
            } catch (IOException e) {
                LimeLog.warning("Unable to read the skill index: " + e);
            }
        }
    }

    List<Skill> skills() {
        return skills;
    }

    boolean isImporting() {
        return importing;
    }

    /**
     * Fetches the current names and all icons that are missing. After that no network is needed.
     * While an import is running, this only changes who hears about it.
     */
    void startImport(Progress listener) {
        progress = listener;
        if (importing) {
            return;
        }
        importing = true;
        failures.clear();
        new Thread(() -> {
            boolean complete = false;
            try {
                Reader english = new InputStreamReader(new ByteArrayInputStream(
                        downloadData("skill_gems.json")), StandardCharsets.UTF_8);
                Reader chinese = new InputStreamReader(new ByteArrayInputStream(
                        downloadData("Traditional Chinese/skill_gems.json")), StandardCharsets.UTF_8);
                List<Skill> updated = parse(english, chinese);
                if (updated.isEmpty()) {
                    throw new IOException("No skills found");
                }
                write(index, writeIndex(updated).getBytes(StandardCharsets.UTF_8));
                main.post(() -> {
                    skills = updated;
                    progress.onNames();
                });
                complete = downloadIcons(updated);
            } catch (IOException | InterruptedException | RuntimeException e) {
                LimeLog.warning("Unable to import the skills: " + e);
            }
            final boolean result = complete;
            main.post(() -> {
                importing = false;
                progress.onFinished(result);
            });
        }, "Skill import").start();
    }

    /** Returns false if it stopped because the network does not work. */
    private boolean downloadIcons(List<Skill> skills) throws InterruptedException {
        Map<String, Skill> missing = new LinkedHashMap<>();
        for (Skill skill : skills) {
            if (!imageFile(skill).exists()) {
                missing.put(skill.image, skill);
            }
        }
        AtomicInteger done = new AtomicInteger();
        AtomicInteger failed = new AtomicInteger();
        ExecutorService workers = Executors.newFixedThreadPool(4);
        for (Skill skill : missing.values()) {
            workers.execute(() -> {
                if (failed.get() >= MAX_FAILURES) {
                    return;
                }
                try {
                    image(skill);
                    failed.set(0);
                } catch (FileNotFoundException e) {
                    LimeLog.info("No icon for " + skill.english);
                } catch (IOException e) {
                    LimeLog.info("Unable to load the icon for " + skill.english + ": " + e);
                    failed.incrementAndGet();
                }
                int count = done.incrementAndGet();
                main.post(() -> progress.onIcons(count, missing.size()));
            });
        }
        workers.shutdown();
        while (!workers.awaitTermination(1, TimeUnit.MINUTES)) {
            LimeLog.info("Still downloading icons");
        }
        return failed.get() == 0;
    }

    // Reading the game data

    private static final class Gem {
        String name;
        String type;
        String image;
        List<String> groups = new ArrayList<>();
    }

    static List<Skill> parse(Reader english, Reader chinese) throws IOException {
        Map<String, Gem> translations = readGems(chinese);
        List<Skill> result = new ArrayList<>();
        Set<String> known = new HashSet<>();
        for (Map.Entry<String, Gem> entry : readGems(english).entrySet()) {
            Gem gem = entry.getValue();
            Gem translation = translations.get(entry.getKey());
            if (gem.name == null || gem.image == null || "support".equals(gem.type)
                    || gem.name.startsWith("[DNT") || gem.image.endsWith("/.webp") || gem.image.equals(".webp")) {
                continue; // supports are not on the skill bar, the others are unfinished
            }
            if (known.add(gem.name + "\n" + gem.image)) {
                result.add(new Skill(gem.name, translation == null || translation.name == null
                        ? gem.name : translation.name, gem.image, gem.groups));
            }
        }
        return result;
    }

    private static Map<String, Gem> readGems(Reader reader) throws IOException {
        Map<String, Gem> gems = new LinkedHashMap<>();
        try (JsonReader json = new JsonReader(reader)) {
            json.beginObject();
            while (json.hasNext()) {
                Gem gem = new Gem();
                gems.put(json.nextName(), gem);
                json.beginObject();
                while (json.hasNext()) {
                    String field = json.nextName();
                    if (json.peek() == JsonToken.NULL) {
                        json.nextNull();
                    } else if (field.equals("base_item")) {
                        json.beginObject();
                        while (json.hasNext()) {
                            if (json.nextName().equals("display_name") && json.peek() == JsonToken.STRING) {
                                gem.name = clean(json.nextString());
                            } else {
                                json.skipValue();
                            }
                        }
                        json.endObject();
                    } else if (field.equals("gem_type")) {
                        gem.type = json.nextString();
                    } else if (field.equals("icon_dds_file")) {
                        gem.image = clean(json.nextString()).replaceAll("\\.dds$", ".webp");
                    } else if (field.equals("crafting_types")) {
                        json.beginArray();
                        while (json.hasNext()) {
                            gem.groups.add(clean(json.nextString()));
                        }
                        json.endArray();
                    } else {
                        json.skipValue();
                    }
                }
                json.endObject();
            }
            json.endObject();
        } catch (IllegalStateException | JsonParseException e) {
            throw new IOException("Unexpected data", e);
        }
        return gems;
    }

    private static String clean(String text) {
        return text.replaceAll("\\s+", " ").trim();
    }

    static String writeIndex(List<Skill> skills) {
        StringBuilder text = new StringBuilder();
        for (Skill skill : skills) {
            text.append(skill.english).append('\t').append(skill.chinese).append('\t').append(skill.image);
            for (String group : skill.groups) {
                text.append('\t').append(group);
            }
            text.append('\n');
        }
        return text.toString();
    }

    static List<Skill> readIndex(Reader reader) throws IOException {
        List<Skill> result = new ArrayList<>();
        BufferedReader lines = new BufferedReader(reader);
        for (String line = lines.readLine(); line != null; line = lines.readLine()) {
            String[] columns = line.split("\t");
            if (columns.length >= 3) {
                List<String> groups = new ArrayList<>();
                Collections.addAll(groups, columns);
                result.add(new Skill(columns[0], columns[1], columns[2], groups.subList(3, groups.size())));
            }
        }
        return result;
    }

    // Names and searching

    static Map<Character, Character> readTable(Context context) {
        Map<Character, Character> table = new HashMap<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                context.getAssets().open("touch_layout/traditional_simplified.txt"), StandardCharsets.UTF_8))) {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                for (int i = 0; !line.startsWith("#") && i + 1 < line.length(); i += 2) {
                    table.put(line.charAt(i), line.charAt(i + 1));
                }
            }
        } catch (IOException e) {
            LimeLog.warning("Unable to read the character table: " + e);
        }
        return table;
    }

    private String simplify(String text) {
        StringBuilder result = new StringBuilder(text);
        for (int i = 0; i < result.length(); i++) {
            Character replacement = simplified.get(result.charAt(i));
            if (replacement != null) {
                result.setCharAt(i, replacement);
            }
        }
        return result.toString();
    }

    /** The name in the user's language if it is known. The game's own data has traditional Chinese. */
    String nameOf(Skill skill, Locale locale) {
        if (!locale.getLanguage().equals("zh")) {
            return skill.english;
        }
        boolean traditional = locale.getScript().equals("Hant")
                || (locale.getScript().isEmpty() && locale.getCountry().matches("TW|HK|MO"));
        return traditional ? skill.chinese : simplify(skill.chinese);
    }

    /** A form of a text in which spelling variants are the same. */
    String searchable(String text) {
        return simplify(text.toLowerCase(Locale.ROOT)).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    /** Skills whose English or Chinese name contains the text, sorted by name. */
    List<Skill> search(String query, String group, Locale locale) {
        String wanted = searchable(query);
        List<Skill> result = new ArrayList<>();
        Map<Skill, String> names = new HashMap<>();
        for (Skill skill : skills) {
            if (skill.searchText == null) {
                skill.searchText = searchable(skill.english) + "\n" + searchable(skill.chinese);
            }
            if (skill.searchText.contains(wanted) && (group == null || skill.groups.contains(group)
                    || (group.isEmpty() && skill.groups.isEmpty()))) {
                result.add(skill);
                names.put(skill, nameOf(skill, locale));
            }
        }
        Collator collator = Collator.getInstance(locale);
        Collections.sort(result, (a, b) -> collator.compare(names.get(a), names.get(b)));
        return result;
    }

    /** The skill with this English or Chinese name, or null. */
    Skill find(String name) {
        String wanted = searchable(name);
        for (Skill skill : skills) {
            if (!wanted.isEmpty() && (searchable(skill.english).equals(wanted) || searchable(skill.chinese).equals(wanted))) {
                return skill;
            }
        }
        return null;
    }

    /** The groups that occur, those with the most skills first. */
    List<String> groups() {
        Map<String, Integer> count = new LinkedHashMap<>();
        for (Skill skill : skills) {
            for (String group : skill.groups) {
                Integer previous = count.get(group);
                count.put(group, previous == null ? 1 : previous + 1);
            }
        }
        List<String> groups = new ArrayList<>(count.keySet());
        Collections.sort(groups, (a, b) -> count.get(b) - count.get(a));
        return groups;
    }

    // Icons

    /** The icon if it is in memory. */
    Bitmap cachedIcon(Skill skill) {
        return icons.get(skill.image);
    }

    /** Loads an icon and returns it on the main thread. It is null if there is none. */
    void loadIcon(Skill skill, Ui.OnValue<Bitmap> onLoaded) {
        Bitmap cached = icons.get(skill.image);
        if (cached != null) {
            onLoaded.accept(cached);
            return;
        }
        List<Ui.OnValue<Bitmap>> callbacks = waiting.get(skill.image);
        if (callbacks == null) {
            callbacks = new ArrayList<>();
            waiting.put(skill.image, callbacks);
        }
        callbacks.add(onLoaded);
        if (!loading.add(skill.image)) {
            return;
        }
        network.execute(() -> {
            Bitmap bitmap = null;
            try {
                byte[] data = image(skill);
                bitmap = BitmapFactory.decodeByteArray(data, 0, data.length);
                if (bitmap == null && imageFile(skill).delete()) {
                    LimeLog.warning("Damaged icon for " + skill.english);
                }
            } catch (IOException e) {
                LimeLog.info("No icon for " + skill.english + ": " + e);
            }
            final Bitmap result = bitmap;
            main.post(() -> {
                loading.remove(skill.image);
                if (result != null) {
                    icons.put(skill.image, result);
                }
                for (Ui.OnValue<Bitmap> callback : waiting.remove(skill.image)) {
                    callback.accept(result);
                }
            });
        });
    }

    private File imageFile(Skill skill) {
        return new File(imageDirectory, skill.image.replaceAll("[^A-Za-z0-9._-]", "_"));
    }

    /** Throws a {@link FileNotFoundException} if the network works but nobody has the icon. */
    private byte[] image(Skill skill) throws IOException {
        File file = imageFile(skill);
        if (file.exists()) {
            return read(new FileInputStream(file));
        }
        byte[] data;
        try {
            data = downloadData(skill.image);
        } catch (IOException e) {
            try {
                data = download(extraImages, skill.image);
            } catch (IOException ignored) {
                throw e;
            }
        }
        if (data.length < 12 || data[0] != 'R' || data[1] != 'I' || data[8] != 'W' || data[9] != 'E') {
            throw new IOException("Not a WebP image"); // for example the login page of a public network
        }
        write(file, data);
        return data;
    }

    // Network and files

    private byte[] downloadData(String path) throws IOException {
        IOException failure = new IOException("No source can be reached");
        for (String source : dataSources) {
            try {
                return download(source, path);
            } catch (FileNotFoundException e) {
                throw e; // the other address serves the same files
            } catch (IOException e) {
                failure = e;
            }
        }
        throw failure;
    }

    private byte[] download(String source, String path) throws IOException {
        Long failure = failures.get(source);
        if (failure != null && SystemClock.elapsedRealtime() - failure < RETRY_AFTER_MS) {
            throw new IOException(source + " is not reachable");
        }
        HttpURLConnection connection = (HttpURLConnection) new URL(source + Uri.encode(path, "/")).openConnection();
        connection.setConnectTimeout(6000);
        connection.setReadTimeout(15000);
        connection.setRequestProperty("User-Agent", "MoonlightMobile (Android)");
        try {
            int status = connection.getResponseCode();
            if (status == HttpURLConnection.HTTP_NOT_FOUND) {
                throw new FileNotFoundException(path);
            }
            if (status != HttpURLConnection.HTTP_OK) {
                throw new IOException("Status " + status + " for " + path);
            }
            return read(connection.getInputStream());
        } catch (FileNotFoundException e) {
            throw e;
        } catch (IOException e) {
            failures.put(source, SystemClock.elapsedRealtime());
            throw e;
        } finally {
            connection.disconnect();
        }
    }

    private static byte[] read(InputStream in) throws IOException {
        try (InputStream input = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[16384];
            for (int count = input.read(buffer); count >= 0; count = input.read(buffer)) {
                out.write(buffer, 0, count);
                if (out.size() > MAX_DOWNLOAD) {
                    throw new IOException("Too much data");
                }
            }
            return out.toByteArray();
        }
    }

    private static void write(File file, byte[] data) throws IOException {
        File directory = file.getParentFile();
        if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory()) {
            throw new IOException("Unable to create " + directory);
        }
        File temporary = File.createTempFile("new", null, directory);
        try (FileOutputStream out = new FileOutputStream(temporary)) {
            out.write(data);
        }
        if (!temporary.renameTo(file)) {
            throw new IOException("Unable to write " + file);
        }
    }
}
