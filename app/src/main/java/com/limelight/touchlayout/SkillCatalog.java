package com.limelight.touchlayout;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.LruCache;

import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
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
import java.util.Arrays;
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
import java.util.zip.GZIPInputStream;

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
        /** What the game says about the skill, such as "warcry" or "nova". */
        final List<String> tags = new ArrayList<>();
        /** Other names: the one in the edition for mainland China and what players call it. */
        final List<String> otherNames = new ArrayList<>();
        private String searchText;

        Skill(String english, String chinese, String image, List<String> groups) {
            this.english = english;
            this.chinese = chinese;
            this.image = image;
            this.groups = groups;
        }

        /** Whether it matters where the character looks. If not, a button should use the skill at once. */
        boolean hasDirection() {
            return !Collections.disjoint(tags, PLACED) || Collections.disjoint(tags, AROUND);
        }
    }

    /** Kinds of skills that go to a certain place, even if one of the others below fits as well. */
    private static final List<String> PLACED = Arrays.asList("travel", "totem", "curse", "mark", "grenade", "trap");
    /** Kinds of skills that work around the character. */
    private static final List<String> AROUND = Arrays.asList("warcry", "herald", "aura", "banner", "nova");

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
    // https://github.com/lifan-builds/poe2brain knows the names in mainland China, which are different ones
    private static final String[] NAME_SOURCES = {
            "https://raw.githubusercontent.com/lifan-builds/poe2brain/main/data/",
    };
    /** The columns of the index after the picture are groups, or they start with one of these. */
    private static final char TAG = '#', OTHER_NAME = '=';
    private static final int MAX_DOWNLOAD = 16 * 1024 * 1024;
    private static final int RETRY_AFTER_MS = 20000;
    /** An import stops after this many failures in a row. */
    private static final int MAX_FAILURES = 10;

    private static SkillCatalog instance;

    private final String[] dataSources;
    private final String[] nameSources;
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
    private volatile List<Skill> skills = new ArrayList<>();
    private boolean importing;
    /** The names were fetched since the app was started, as far as that is possible. */
    private volatile boolean upToDate;
    /** Whoever asked last hears about the running import. */
    private Progress progress;

    public static synchronized SkillCatalog get(Context context) {
        if (instance == null) {
            // Not part of backups, because everything can be downloaded again
            instance = new SkillCatalog(new File(context.getNoBackupFilesDir(), "poe2_skills"), readTable(context),
                    DATA_SOURCES, EXTRA_IMAGES, NAME_SOURCES);
        }
        return instance;
    }

    SkillCatalog(File directory, Map<Character, Character> simplified, String[] dataSources, String extraImages,
                 String... nameSources) {
        this.dataSources = dataSources;
        this.nameSources = nameSources;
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
                List<Skill> updated = downloadNames();
                main.post(() -> progress.onNames());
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

    /**
     * Makes sure that skills can be found by their names, also in an index that an earlier version has saved.
     * The icons follow when they are needed. This waits for the network, so it needs a thread of its own.
     */
    public void loadNames() {
        if (upToDate || (!skills.isEmpty() && hasOtherNames(skills))) {
            return;
        }
        try {
            downloadNames();
        } catch (IOException | RuntimeException e) {
            LimeLog.warning("Unable to load the names of the skills: " + e);
        }
    }

    private static boolean hasOtherNames(List<Skill> skills) {
        for (Skill skill : skills) {
            if (!skill.otherNames.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private synchronized List<Skill> downloadNames() throws IOException {
        List<Skill> updated = parse(reader(downloadData("skill_gems.json")),
                reader(downloadData("Traditional Chinese/skill_gems.json")));
        if (updated.isEmpty()) {
            throw new IOException("No skills found");
        }
        for (String source : nameSources) {
            try {
                addNames(updated, reader(download(source, "zh_localization.json.gz")));
                addPlayersNames(updated, reader(download(source, "zh_community_aliases.json")));
                break;
            } catch (IOException e) {
                LimeLog.warning("Unable to load more names from " + source + ": " + e);
            }
        }
        write(index, writeIndex(updated).getBytes(StandardCharsets.UTF_8));
        skills = updated;
        upToDate = true;
        return updated;
    }

    private static Reader reader(byte[] data) throws IOException {
        InputStream in = new ByteArrayInputStream(data);
        boolean compressed = data.length > 2 && data[0] == 0x1F && data[1] == (byte) 0x8B;
        return new InputStreamReader(compressed ? new GZIPInputStream(in) : in, StandardCharsets.UTF_8);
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
        List<String> tags = new ArrayList<>();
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
                Skill skill = new Skill(gem.name, translation == null || translation.name == null
                        ? gem.name : translation.name, gem.image, gem.groups);
                skill.tags.addAll(gem.tags);
                result.add(skill);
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
                    } else if (field.equals("crafting_types") || field.equals("tags")) {
                        List<String> values = field.equals("tags") ? gem.tags : gem.groups;
                        json.beginArray();
                        while (json.hasNext()) {
                            values.add(clean(json.nextString()));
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

    /** Reads the rows [kind, English name, language, name] about skills. The other languages are known already. */
    private void addNames(List<Skill> skills, Reader reader) throws IOException {
        Map<String, List<Skill>> byName = byEnglishName(skills);
        try (JsonReader json = new JsonReader(reader)) {
            json.beginObject();
            while (json.hasNext()) {
                if (!json.nextName().equals("entity_aliases")) {
                    json.skipValue();
                    continue;
                }
                json.beginArray();
                while (json.hasNext()) {
                    List<String> row = new ArrayList<>();
                    json.beginArray();
                    while (json.hasNext()) {
                        row.add(json.nextString());
                    }
                    json.endArray();
                    if (row.size() == 4 && row.get(0).equals("skill") && row.get(2).equals("zh-CN")
                            && byName.containsKey(clean(row.get(1)))) {
                        for (Skill skill : byName.get(clean(row.get(1)))) {
                            addName(skill, row.get(3));
                        }
                    }
                }
                json.endArray();
            }
            json.endObject();
        } catch (IllegalStateException | JsonParseException e) {
            throw new IOException("Unexpected data", e);
        }
    }

    /** Reads what players call a skill. Words that can mean several skills do not help here. */
    private void addPlayersNames(List<Skill> skills, Reader reader) throws IOException {
        Map<String, List<Skill>> byName = byEnglishName(skills);
        try {
            for (Map.Entry<String, JsonElement> entry : JsonParser.parseReader(reader).getAsJsonObject().entrySet()) {
                List<Skill> meant = new ArrayList<>();
                for (JsonElement entity : entry.getValue().getAsJsonObject().getAsJsonArray("entities")) {
                    List<Skill> found = byName.get(entity.getAsJsonArray().get(1).getAsString());
                    if (found != null) {
                        meant.addAll(found);
                    }
                }
                if (meant.size() == 1) {
                    addName(meant.get(0), entry.getKey());
                }
            }
        } catch (RuntimeException e) {
            throw new IOException("Unexpected data", e);
        }
    }

    private static Map<String, List<Skill>> byEnglishName(List<Skill> skills) {
        Map<String, List<Skill>> result = new HashMap<>();
        for (Skill skill : skills) {
            List<Skill> same = result.get(skill.english);
            if (same == null) {
                same = new ArrayList<>();
                result.put(skill.english, same);
            }
            same.add(skill);
        }
        return result;
    }

    private void addName(Skill skill, String name) {
        if (!searchable(name).isEmpty() && !searchable(skill.chinese).equals(searchable(name))) {
            skill.otherNames.add(clean(name));
        }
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
            for (String tag : skill.tags) {
                text.append('\t').append(TAG).append(tag);
            }
            for (String name : skill.otherNames) {
                text.append('\t').append(OTHER_NAME).append(name);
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
                Skill skill = new Skill(columns[0], columns[1], columns[2], new ArrayList<>());
                for (int i = 3; i < columns.length; i++) {
                    String column = columns[i];
                    char kind = column.isEmpty() ? 0 : column.charAt(0);
                    if (kind == TAG || kind == OTHER_NAME) {
                        (kind == TAG ? skill.tags : skill.otherNames).add(column.substring(1));
                    } else {
                        skill.groups.add(column);
                    }
                }
                result.add(skill);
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
                skill.searchText = TextUtils.join("\n", searchableNames(skill));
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

    private List<String> searchableNames(Skill skill) {
        List<String> names = new ArrayList<>();
        names.add(searchable(skill.english));
        names.add(searchable(skill.chinese));
        for (String name : skill.otherNames) {
            names.add(searchable(name));
        }
        return names;
    }

    /** A name for a button. What the user has written stays, unless it is in another language. */
    String labelOf(Skill skill, String written, Locale locale) {
        boolean english = searchable(written).equals(searchable(skill.english));
        return english ? nameOf(skill, locale) : written.trim();
    }

    /**
     * The skill with one of these names in any language, or null. A few names belong to two skills. Then the
     * other names decide.
     */
    Skill find(List<String> names) {
        List<Skill> found = new ArrayList<>();
        for (String name : names) {
            String wanted = searchable(name);
            List<Skill> matches = new ArrayList<>();
            for (Skill skill : found.isEmpty() ? skills : found) {
                if (!wanted.isEmpty() && searchableNames(skill).contains(wanted)) {
                    matches.add(skill);
                }
            }
            if (!matches.isEmpty()) {
                found = matches;
            }
        }
        return found.isEmpty() ? null : found.get(0);
    }

    /** Names that look similar to this one, the best first. */
    List<String> similar(String name, int count, Locale locale) {
        Set<String> wanted = pairs(searchable(name));
        Map<String, Float> scores = new HashMap<>();
        for (Skill skill : skills) {
            float best = 0;
            for (String candidate : searchableNames(skill)) {
                Set<String> common = pairs(candidate);
                int size = common.size() + wanted.size();
                common.retainAll(wanted);
                best = Math.max(best, 2f * common.size() / Math.max(1, size));
            }
            if (best > 0.25f) {
                scores.put(nameOf(skill, locale), best);
            }
        }
        List<String> names = new ArrayList<>(scores.keySet());
        Collections.sort(names, (a, b) -> {
            int better = Float.compare(scores.get(b), scores.get(a));
            return better != 0 ? better : a.compareTo(b);
        });
        return names.subList(0, Math.min(count, names.size()));
    }

    /** All pairs of neighbouring characters. Chinese names are so short that single characters count as well. */
    private static Set<String> pairs(String text) {
        Set<String> result = new HashSet<>();
        for (int i = 0; i < text.length(); i++) {
            if (i + 1 < text.length()) {
                result.add(text.substring(i, i + 2));
            }
            if (text.charAt(i) >= 0x2E80) {
                result.add(text.substring(i, i + 1));
            }
        }
        return result;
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
