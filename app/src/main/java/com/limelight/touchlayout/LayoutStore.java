package com.limelight.touchlayout;

import android.content.Context;
import android.util.Base64;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.limelight.LimeLog;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Keeps the layout library and the user's icons in the app's private storage. */
public final class LayoutStore {
    public static final String PICTURE_PREFIX = "img:";
    private static final String FILE_FORMAT = "moonlight-mobile-touch-layouts";
    private static final int MAX_IMPORT_SIZE = 32 * 1024 * 1024;
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private static LayoutStore instance;

    private final File directory;
    private final LayoutPresets presets;
    private final GameNames gameNames;
    private final TouchLibrary library;
    /** The language of names that the app has given. */
    private Locale language;

    /** The format of files that users pass on to each other. */
    static class SharedFile {
        String format;
        int version = TouchLibrary.VERSION;
        List<TouchGame> games = new ArrayList<>();
        /** Pictures used by the layouts: icon code to Base64 encoded image. */
        Map<String, String> pictures = new LinkedHashMap<>();
        Map<String, String> pictureNames = new LinkedHashMap<>();
    }

    public static synchronized LayoutStore get(Context context) {
        if (instance == null) {
            instance = new LayoutStore(new File(context.getFilesDir(), "touch_layouts"),
                    new LayoutPresets(LayoutPresets.namesOf(context)), GameNames.get(context));
        } else if (!instance.presets.locale().equals(instance.language)) {
            instance.translateNames();
        }
        return instance;
    }

    LayoutStore(File directory, LayoutPresets presets, GameNames gameNames) {
        this.directory = directory;
        this.presets = presets;
        this.gameNames = gameNames;
        this.library = load();
        translateNames();
    }

    private void translateNames() {
        language = presets.locale();
        presets.translateNames(library);
    }

    public TouchLibrary library() {
        return library;
    }

    private File libraryFile() {
        return new File(directory, "library.json");
    }

    private File pictureDirectory() {
        return new File(directory, "pictures");
    }

    private TouchLibrary load() {
        File file = libraryFile();
        if (file.exists()) {
            try {
                TouchLibrary loaded = fromJson(new String(read(new FileInputStream(file)), StandardCharsets.UTF_8),
                        TouchLibrary.class);
                loaded.sanitize();
                presets.translateNames(loaded); // so that names are the same if they mean the same
                loaded.upgrade(gameNames, presets.locale());
                if (!loaded.games.isEmpty()) {
                    return loaded;
                }
            } catch (IOException e) {
                LimeLog.severe("Unable to read touch layouts: " + e);
                // Keep the damaged file. It may still be possible to rescue something.
                File backup = new File(directory, "library.json.bad");
                if (backup.exists() && !backup.delete() || !file.renameTo(backup)) {
                    LimeLog.warning("Unable to back up the damaged layout file");
                }
            }
        }
        TouchLibrary created = new TouchLibrary();
        created.games.add(presets.pathOfExile2());
        created.games.add(presets.standardGames());
        return created;
    }

    /** Writes the library. Either all of it is saved or the previous file remains. */
    public boolean save() {
        try {
            writeAtomically(libraryFile(), GSON.toJson(library).getBytes(StandardCharsets.UTF_8));
            return true;
        } catch (IOException e) {
            LimeLog.severe("Unable to save touch layouts: " + e);
            return false;
        }
    }

    /** The layout to use for an app of the host. There always is one. */
    public TouchLayout layoutFor(String appKey, String appName) {
        TouchLayout layout = library.resolve(appKey, appName, gameNames);
        if (layout == null) {
            TouchGame game = presets.standardGames(); // the user deleted everything
            library.games.add(game);
            layout = game.layouts.get(0);
        }
        return layout;
    }

    /** Creates a layout from a template: a game's preset or, without one, an empty layout. */
    public TouchLayout createLayout(LayoutPresets.Template template, String name) {
        TouchLayout layout = presets.create(template);
        layout.name = name;
        return layout;
    }

    /** Adds the page for menus and the button that leads there. */
    void addMenuPage(TouchLayout layout) {
        presets.addMenuPage(layout);
    }

    /** Adds a game with one layout. */
    public TouchGame createGame(String name, LayoutPresets.Template template) {
        TouchGame game = new TouchGame();
        game.name = name;
        game.layouts.add(createLayout(template, presets.firstLayoutName()));
        library.games.add(game);
        return game;
    }

    /** The game that is already there under this name or under its name in another language, or null. */
    public TouchGame findGame(String name) {
        return library.findByName(name, gameNames);
    }

    /** Adds a layout for a new character to a game that already exists. */
    public TouchLayout addLayout(TouchGame game, LayoutPresets.Template template) {
        TouchLayout layout = createLayout(template, uniqueName(game, presets.firstLayoutName()));
        game.layouts.add(layout);
        return layout;
    }

    /** Joins two games. All layouts are kept. */
    public void merge(TouchGame source, TouchGame target) {
        library.merge(source, target, gameNames, presets.locale());
    }

    /** If two layouts only differ in what the user cannot see. */
    static boolean looksSame(TouchLayout a, TouchLayout b) {
        return content(a).equals(content(b));
    }

    private static String content(TouchLayout layout) {
        TouchLayout copy = GSON.fromJson(GSON.toJson(layout), TouchLayout.class);
        copy.id = "";
        copy.name = "";
        for (TouchElement element : copy.elements) {
            element.id = "";
        }
        return GSON.toJson(copy);
    }

    static String snapshot(TouchLayout layout) {
        return GSON.toJson(layout);
    }

    static TouchLayout parse(String snapshot) {
        return GSON.fromJson(snapshot, TouchLayout.class);
    }

    /** Puts a layout back into an earlier state without replacing the object. */
    static void restore(TouchLayout layout, String snapshot) {
        TouchLayout earlier = GSON.fromJson(snapshot, TouchLayout.class);
        layout.name = earlier.name;
        layout.opacity = earlier.opacity;
        layout.haptics = earlier.haptics;
        layout.blockTouch = earlier.blockTouch;
        layout.showLabels = earlier.showLabels;
        layout.showKeys = earlier.showKeys;
        layout.menuTouch = earlier.menuTouch;
        layout.elements = earlier.elements;
        layout.sanitize();
    }

    /** A copy with its own identity, for example as the start of another character's layout. */
    public static TouchLayout duplicate(TouchLayout layout, String name) {
        TouchLayout copy = GSON.fromJson(GSON.toJson(layout), TouchLayout.class);
        copy.id = TouchElement.newId();
        copy.name = name;
        copy.sanitize();
        return copy;
    }

    // Pictures

    /**
     * Stores an encoded image and returns the value for {@link TouchElement#icon}. Unlike everything
     * else in this class, it can be used on another thread.
     */
    public String writePicture(byte[] image) throws IOException {
        String hash = sha1(image);
        File file = new File(pictureDirectory(), hash);
        if (!file.exists()) {
            writeAtomically(file, image);
        }
        return PICTURE_PREFIX + hash;
    }

    /** Names pictures and lists them together, before the older ones. */
    public void namePictures(Map<String, String> names) {
        long now = System.currentTimeMillis();
        for (Map.Entry<String, String> entry : names.entrySet()) {
            File file = pictureFile(entry.getKey());
            if (file != null) {
                if (!file.setLastModified(now)) {
                    LimeLog.info("Unable to sort picture " + entry.getKey());
                }
                if (entry.getValue() != null && !entry.getValue().isEmpty()) {
                    library.pictureNames.put(entry.getKey(), entry.getValue());
                }
            }
        }
    }

    /** The name of a picture or an empty string. */
    public String pictureName(String icon) {
        String name = library.pictureNames.get(icon);
        return name == null ? "" : name;
    }

    /** Returns null if the icon is not a picture or does not exist. */
    public File pictureFile(String icon) {
        if (icon == null || !icon.startsWith(PICTURE_PREFIX)) {
            return null;
        }
        String hash = icon.substring(PICTURE_PREFIX.length());
        if (!hash.matches("[0-9a-f]{40}")) {
            return null; // must not lead out of the directory
        }
        File file = new File(pictureDirectory(), hash);
        return file.exists() ? file : null;
    }

    /** All pictures, the newest first. Those that were added together are sorted by name. */
    public List<String> pictures() {
        File[] files = pictureDirectory().listFiles((dir, name) -> name.matches("[0-9a-f]{40}"));
        List<String> icons = new ArrayList<>();
        Map<String, Long> times = new HashMap<>();
        if (files != null) {
            for (File file : files) {
                String icon = PICTURE_PREFIX + file.getName();
                icons.add(icon);
                times.put(icon, file.lastModified());
            }
        }
        Collator collator = Collator.getInstance();
        Collections.sort(icons, (a, b) -> {
            int newer = times.get(b).compareTo(times.get(a));
            return newer != 0 ? newer : collator.compare(pictureName(a), pictureName(b));
        });
        return icons;
    }

    public boolean deletePicture(String icon) {
        library.pictureNames.remove(icon);
        File file = pictureFile(icon);
        return file != null && file.delete();
    }

    // Backups

    /** Everything except for the pictures themselves. */
    public String toJson() {
        return GSON.toJson(library);
    }

    /** Replaces all games and layouts. The user's pictures stay, those of the backup are added. */
    public void replaceAll(String json, File[] pictures) throws IOException {
        TouchLibrary loaded = fromJson(json, TouchLibrary.class);
        loaded.sanitize();
        presets.translateNames(loaded);
        loaded.upgrade(gameNames, presets.locale());
        for (File picture : pictures) {
            writePicture(read(new FileInputStream(picture)));
        }
        Map<String, String> names = new LinkedHashMap<>(library.pictureNames);
        names.putAll(loaded.pictureNames);
        // Others hold on to the library, so it is not replaced itself
        library.games.clear();
        library.games.addAll(loaded.games);
        library.apps.clear();
        library.apps.putAll(loaded.apps);
        library.pictureNames.clear();
        library.pictureNames.putAll(names);
        if (!save()) {
            throw new IOException("Unable to save the layouts");
        }
    }

    // Sharing

    /** Writes a game with all of its layouts, or with only one of them, including the pictures. */
    public String export(TouchGame game, TouchLayout onlyLayout) throws IOException {
        SharedFile shared = new SharedFile();
        shared.format = FILE_FORMAT;
        TouchGame copy = GSON.fromJson(GSON.toJson(game), TouchGame.class);
        copy.sanitize();
        if (onlyLayout != null) {
            List<TouchLayout> selected = new ArrayList<>();
            for (TouchLayout layout : copy.layouts) {
                if (layout.id.equals(onlyLayout.id)) {
                    selected.add(layout);
                }
            }
            copy.layouts = selected;
        }
        shared.games.add(copy);
        for (TouchLayout layout : copy.layouts) {
            for (TouchElement element : layout.elements) {
                File picture = pictureFile(element.icon);
                if (picture != null) {
                    shared.pictures.put(element.icon,
                            Base64.encodeToString(read(new FileInputStream(picture)), Base64.NO_WRAP));
                    shared.pictureNames.put(element.icon, pictureName(element.icon));
                }
            }
        }
        return GSON.toJson(shared);
    }

    /**
     * Adds the layouts of a shared file. Layouts for a game that already exists are added to it,
     * nothing is replaced. Returns the number of layouts, or fails without changing anything.
     */
    public int importFrom(InputStream in) throws IOException {
        SharedFile shared = fromJson(new String(read(in), StandardCharsets.UTF_8), SharedFile.class);
        if (!FILE_FORMAT.equals(shared.format) || shared.games == null) {
            throw new IOException("Not a layout file");
        }
        TouchLibrary imported = new TouchLibrary();
        imported.version = shared.version;
        imported.games = shared.games;
        imported.sanitize();
        presets.translateNames(imported);
        imported.upgrade(gameNames, presets.locale());

        Map<String, String> icons = new HashMap<>();
        Map<String, String> names = new LinkedHashMap<>();
        if (shared.pictures != null) {
            for (Map.Entry<String, String> picture : shared.pictures.entrySet()) {
                try {
                    String icon = writePicture(Base64.decode(picture.getValue(), Base64.DEFAULT));
                    icons.put(picture.getKey(), icon);
                    names.put(icon, shared.pictureNames == null ? null : shared.pictureNames.get(picture.getKey()));
                } catch (IllegalArgumentException | NullPointerException e) {
                    LimeLog.warning("Skipping a damaged picture");
                }
            }
        }
        namePictures(names);

        int count = 0;
        for (TouchGame game : imported.games) {
            if (game.layouts.isEmpty()) {
                continue;
            }
            TouchGame target = null;
            for (TouchGame existing : library.games) {
                if (existing.name.equals(game.name) || (target == null && gameNames.same(existing, game))) {
                    target = existing;
                }
            }
            if (target == null) {
                target = new TouchGame();
                target.name = game.name;
                target.keywords = game.keywords;
                library.games.add(target);
            }
            for (TouchLayout layout : game.layouts) {
                TouchLayout copy = duplicate(layout, uniqueName(target, layout.name));
                for (TouchElement element : copy.elements) {
                    if (icons.containsKey(element.icon)) {
                        element.icon = icons.get(element.icon);
                    }
                }
                target.layouts.add(copy);
                count++;
            }
        }
        save();
        return count;
    }

    /** Appends a number if the game already has a layout with this name, or counts on from "Character 1". */
    public static String uniqueName(TouchGame game, String wanted) {
        String name = wanted;
        int first = 2;
        Matcher numbered = Pattern.compile("(.*\\S) ([1-9]|1\\d)").matcher(wanted);
        if (numbered.matches()) {
            wanted = numbered.group(1);
            first = Integer.parseInt(numbered.group(2)) + 1;
        }
        for (int number = first; ; number++) {
            boolean taken = false;
            for (TouchLayout layout : game.layouts) {
                taken |= layout.name.equals(name);
            }
            if (!taken) {
                return name;
            }
            name = wanted + " " + number;
        }
    }

    // Files

    private static <T> T fromJson(String json, Class<T> type) throws IOException {
        try {
            T value = GSON.fromJson(json, type);
            if (value == null) {
                throw new IOException("Empty file");
            }
            return value;
        } catch (JsonParseException e) {
            throw new IOException(e);
        }
    }

    private static void writeAtomically(File file, byte[] content) throws IOException {
        File directory = file.getParentFile();
        if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory()) {
            throw new IOException("Unable to create " + directory);
        }
        File temporary = new File(directory, file.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(temporary)) {
            out.write(content);
            out.getFD().sync();
        }
        if (!temporary.renameTo(file)) {
            throw new IOException("Unable to replace " + file);
        }
    }

    private static byte[] read(InputStream in) throws IOException {
        try (InputStream input = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[16384];
            for (int count = input.read(buffer); count >= 0; count = input.read(buffer)) {
                out.write(buffer, 0, count);
                if (out.size() > MAX_IMPORT_SIZE) {
                    throw new IOException("File is too large");
                }
            }
            return out.toByteArray();
        }
    }

    private static String sha1(byte[] data) {
        try {
            StringBuilder hex = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-1").digest(data)) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e); // present on every device
        }
    }
}
