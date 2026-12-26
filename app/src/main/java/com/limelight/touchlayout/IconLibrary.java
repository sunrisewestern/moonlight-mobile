package com.limelight.touchlayout;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Path;
import android.util.LruCache;

import com.limelight.LimeLog;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Provides the pictures shown on controls: built-in glyphs and pictures made by the user. */
public final class IconLibrary {
    public static final String GLYPH_PREFIX = "glyph:";
    /** Glyph paths are drawn on a square of this size. */
    static final float GLYPH_SIZE = 24;
    /** Larger pictures are scaled down before they are stored. */
    private static final int MAX_PICTURE_SIZE = 192;

    static final class Glyph {
        final String category;
        final String name;
        private final String data;
        private Path path;

        Glyph(String category, String name, String data) {
            this.category = category;
            this.name = name;
            this.data = data;
        }

        Path path() {
            if (path == null) {
                path = parsePath(data);
            }
            return path;
        }
    }

    private static IconLibrary instance;

    private final LayoutStore store;
    private final Map<String, Glyph> glyphs = new LinkedHashMap<>();
    private final LruCache<String, Bitmap> pictures = new LruCache<String, Bitmap>(12 * 1024 * 1024) {
        @Override
        protected int sizeOf(String icon, Bitmap bitmap) {
            return bitmap.getByteCount();
        }
    };

    public static synchronized IconLibrary get(Context context) {
        if (instance == null) {
            instance = new IconLibrary(context, LayoutStore.get(context));
        }
        return instance;
    }

    IconLibrary(Context context, LayoutStore store) {
        this.store = store;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                context.getAssets().open("touch_layout/glyphs.tsv"), StandardCharsets.UTF_8))) {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                String[] columns = line.split("\t");
                if (columns.length == 3) {
                    glyphs.put(columns[1], new Glyph(columns[0], columns[1], columns[2]));
                }
            }
        } catch (IOException e) {
            LimeLog.severe("Unable to load glyphs: " + e);
        }
    }

    /** Icon codes of all glyphs in a category. */
    List<String> glyphs(String category) {
        List<String> result = new ArrayList<>();
        for (Glyph glyph : glyphs.values()) {
            if (glyph.category.equals(category)) {
                result.add(GLYPH_PREFIX + glyph.name);
            }
        }
        return result;
    }

    List<String> glyphNames() {
        return new ArrayList<>(glyphs.keySet());
    }

    /** The outline of a built-in icon, or null if the icon is something else. */
    Path glyph(String icon) {
        if (icon == null || !icon.startsWith(GLYPH_PREFIX)) {
            return null;
        }
        Glyph glyph = glyphs.get(icon.substring(GLYPH_PREFIX.length()));
        return glyph == null ? null : glyph.path();
    }

    /** One of the user's pictures, or null if the icon is something else or missing. */
    Bitmap picture(String icon) {
        if (icon == null) {
            return null;
        }
        Bitmap bitmap = pictures.get(icon);
        if (bitmap == null) {
            File file = store.pictureFile(icon);
            if (file == null) {
                return null;
            }
            bitmap = decode(file);
            if (bitmap == null) {
                LimeLog.warning("Unable to decode picture " + icon);
                return null;
            }
            pictures.put(icon, bitmap);
        }
        return bitmap;
    }

    /** Shared files may contain pictures of any size. */
    private static Bitmap decode(File file) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getPath(), options);
        options.inSampleSize = sampleSize(options, 2 * MAX_PICTURE_SIZE);
        options.inJustDecodeBounds = false;
        return BitmapFactory.decodeFile(file.getPath(), options);
    }

    /** Decodes an image of any size, or returns null if it is none. */
    public static Bitmap decode(byte[] image, int maxSize) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(image, 0, image.length, options);
        options.inSampleSize = sampleSize(options, maxSize);
        options.inJustDecodeBounds = false;
        return BitmapFactory.decodeByteArray(image, 0, image.length, options);
    }

    private static int sampleSize(BitmapFactory.Options bounds, int maxSize) {
        int sampleSize = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / sampleSize > maxSize) {
            sampleSize *= 2;
        }
        return sampleSize;
    }

    /** Stores a picture and returns its icon code. The name may be null. */
    String addPicture(Bitmap bitmap, String name) throws IOException {
        String icon = store.writePicture(encode(bitmap));
        store.namePictures(Collections.singletonMap(icon, name));
        return icon;
    }

    /** Brings a picture into the size and format in which it is stored. */
    static byte[] encode(Bitmap bitmap) {
        int size = Math.max(bitmap.getWidth(), bitmap.getHeight());
        if (size > MAX_PICTURE_SIZE) {
            bitmap = Bitmap.createScaledBitmap(bitmap,
                    Math.max(1, bitmap.getWidth() * MAX_PICTURE_SIZE / size),
                    Math.max(1, bitmap.getHeight() * MAX_PICTURE_SIZE / size), true);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        return out.toByteArray();
    }

    void deletePicture(String icon) {
        store.deletePicture(icon);
        pictures.remove(icon);
    }

    /** What a control shows: the chosen icon or, for app functions, a suitable one. */
    static String iconOf(TouchElement element) {
        if (element.icon == null && element.label.isEmpty() && !element.isStick()) {
            List<Output> chord = element.chord();
            Output last = chord.isEmpty() ? null : chord.get(chord.size() - 1);
            if (last != null && (chord.size() == 1 || last.kind == Output.Kind.APP)) {
                return defaultIcon(last.code);
            }
        }
        return element.icon;
    }

    /** Icons for functions that are not written on a gamepad or keyboard, or null. */
    static String defaultIcon(String code) {
        switch (code) {
            case Output.APP_MENU_PAGE: return GLYPH_PREFIX + "gesture-tap";
            case Output.APP_PANEL: return GLYPH_PREFIX + "cog";
            case Output.APP_KEYBOARD: return GLYPH_PREFIX + "keyboard";
            case Output.APP_GAME_MENU: return GLYPH_PREFIX + "menu";
            case Output.APP_NEXT_LAYOUT: return GLYPH_PREFIX + "swap-horizontal-bold";
            case Output.APP_HIDE: return GLYPH_PREFIX + "eye-off";
            case Output.APP_PEEK: return GLYPH_PREFIX + "eye";
            case "mouse:left": return GLYPH_PREFIX + "mouse-left-click";
            case "mouse:right": return GLYPH_PREFIX + "mouse-right-click";
            case "wheel:up": return GLYPH_PREFIX + "mouse-move-up";
            case "wheel:down": return GLYPH_PREFIX + "mouse-move-down";
            default: return null;
        }
    }

    /** Reads a path that consists of absolute M, L, C and Z commands. */
    static Path parsePath(String data) {
        Path path = new Path();
        float[] v = new float[6];
        int position = 0;
        while (position < data.length()) {
            char command = data.charAt(position++);
            int count = command == 'C' ? 6 : command == 'Z' ? 0 : 2;
            for (int i = 0; i < count; i++) {
                int end = position;
                while (end < data.length() && data.charAt(end) != ' ' && !isCommand(data.charAt(end))) {
                    end++;
                }
                v[i] = Float.parseFloat(data.substring(position, end));
                position = end < data.length() && data.charAt(end) == ' ' ? end + 1 : end;
            }
            switch (command) {
                case 'M': path.moveTo(v[0], v[1]); break;
                case 'L': path.lineTo(v[0], v[1]); break;
                case 'C': path.cubicTo(v[0], v[1], v[2], v[3], v[4], v[5]); break;
                case 'Z': path.close(); break;
                default: throw new IllegalArgumentException("Unexpected path command " + command);
            }
        }
        return path;
    }

    private static boolean isCommand(char c) {
        return c == 'M' || c == 'L' || c == 'C' || c == 'Z';
    }
}
