package com.limelight.touchlayout;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;

import com.limelight.LimeLog;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Adds images from the phone to the user's pictures. A ZIP file can contain a whole set of icons. */
final class PictureImporter {
    static final String[] TYPES = {"image/*", "application/zip", "application/x-zip-compressed"};
    private static final int MAX_IMAGE_BYTES = 32 * 1024 * 1024;
    private static final int MAX_IMAGES = 5000;

    private final ContentResolver resolver;
    private final LayoutStore store;
    /** Icon code to name. */
    private final Map<String, String> imported = new LinkedHashMap<>();

    private PictureImporter(Context context) {
        resolver = context.getContentResolver();
        store = LayoutStore.get(context);
    }

    /** Works in the background and then passes the number of pictures to the main thread. */
    static void start(Context context, List<Uri> files, Ui.OnValue<Integer> onFinished) {
        PictureImporter importer = new PictureImporter(context.getApplicationContext());
        new Thread(() -> {
            for (Uri file : files) {
                try {
                    importer.read(file);
                } catch (IOException | RuntimeException e) {
                    LimeLog.warning("Unable to import " + file + ": " + e);
                }
            }
            new Handler(Looper.getMainLooper()).post(() -> {
                importer.store.namePictures(importer.imported);
                importer.store.save();
                onFinished.accept(importer.imported.size());
            });
        }, "Picture import").start();
    }

    private void read(Uri file) throws IOException {
        InputStream stream = resolver.openInputStream(file);
        if (stream == null) {
            throw new IOException("No content");
        }
        try (InputStream in = new BufferedInputStream(stream)) {
            in.mark(4);
            boolean zip = in.read() == 'P' && in.read() == 'K' && in.read() == 3 && in.read() == 4;
            in.reset();
            if (!zip) {
                add(in, displayName(file));
                return;
            }
        }
        try {
            readZip(file, null);
        } catch (IllegalArgumentException e) {
            // Names are not UTF-8. Chinese versions of Windows create such files.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
                throw e;
            }
            readZip(file, Charset.forName("GBK"));
        }
    }

    private void readZip(Uri file, Charset charset) throws IOException {
        InputStream stream = new BufferedInputStream(resolver.openInputStream(file));
        try (ZipInputStream zip = charset == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.N
                ? new ZipInputStream(stream) : new ZipInputStream(stream, charset)) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                String name = entry.getName();
                if (!entry.isDirectory() && name.toLowerCase(Locale.ROOT).matches(".*\\.(png|webp|jpe?g|gif|bmp)")
                        && !name.contains("__MACOSX")) {
                    add(zip, name);
                }
            }
        }
    }

    private void add(InputStream in, String fileName) throws IOException {
        if (imported.size() >= MAX_IMAGES) {
            throw new IOException("Too many images");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[16384];
        for (int count = in.read(buffer); count >= 0; count = in.read(buffer)) {
            out.write(buffer, 0, count);
            if (out.size() > MAX_IMAGE_BYTES) {
                throw new IOException("Image is too large");
            }
        }
        Bitmap bitmap = IconLibrary.decode(out.toByteArray(), 1024);
        if (bitmap == null) {
            LimeLog.info("Not an image: " + fileName);
            return;
        }
        imported.put(store.writePicture(IconLibrary.encode(bitmap)), nameOf(fileName));
    }

    /** The file name without directories and extension. */
    static String nameOf(String fileName) {
        String name = fileName.substring(Math.max(fileName.lastIndexOf('/'), fileName.lastIndexOf('\\')) + 1);
        int dot = name.lastIndexOf('.');
        return (dot > 0 ? name.substring(0, dot) : name).replace('_', ' ').trim();
    }

    private String displayName(Uri file) {
        try (Cursor cursor = resolver.query(file, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                return cursor.getString(0);
            }
        }
        String last = file.getLastPathSegment();
        return last == null ? "" : last;
    }
}
