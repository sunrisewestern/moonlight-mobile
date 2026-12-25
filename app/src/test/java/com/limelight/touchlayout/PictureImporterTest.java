package com.limelight.touchlayout;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Imports pictures the way the file picker hands them over. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PictureImporterTest {
    private Context context;
    private LayoutStore store;

    @Before
    public void setUp() {
        TestApp.forgetInstances();
        context = ApplicationProvider.getApplicationContext();
        store = LayoutStore.get(context);
    }

    private static byte[] png(int color, int width, int height) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(color);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
        return out.toByteArray();
    }

    private Uri file(String name, byte[] content) {
        Uri uri = Uri.parse("content://files/" + Uri.encode(name));
        shadowOf(context.getContentResolver()).registerInputStreamSupplier(uri, () -> new ByteArrayInputStream(content));
        return uri;
    }

    private int importFiles(Uri... files) {
        int[] count = {-1};
        PictureImporter.start(context, Arrays.asList(files), value -> count[0] = value);
        TestApp.waitUntil(() -> count[0] >= 0);
        return count[0];
    }

    private List<String> names() {
        List<String> names = new ArrayList<>();
        for (String icon : store.pictures()) {
            names.add(store.pictureName(icon));
        }
        Collections.sort(names);
        return names;
    }

    private static byte[] zip(Charset charset, String... entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out, charset)) {
            for (int i = 0; i < entries.length; i++) {
                zip.putNextEntry(new ZipEntry(entries[i]));
                if (entries[i].endsWith(".png")) {
                    zip.write(png(0xFF000000 + 40 * i, 30, 30));
                } else {
                    zip.write("text".getBytes(StandardCharsets.UTF_8));
                }
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }

    @Test
    public void severalPicturesCanBeImportedAtOnce() {
        assertEquals(2, importFiles(file("Spark.png", png(Color.RED, 64, 64)), file("notes.png", new byte[]{1, 2, 3}),
                file("Ice_Nova.png", png(Color.BLUE, 64, 64))));
        assertEquals("[Ice Nova, Spark]", names().toString());
        LayoutStore reopened = new LayoutStore(new java.io.File(context.getFilesDir(), "touch_layouts"),
                new LayoutPresets(id -> ""), GameNames.get(context));
        assertEquals("the names are saved", 2, reopened.library().pictureNames.size());
    }

    @Test
    public void aZipFileCanContainAWholeSet() throws IOException {
        byte[] content = zip(StandardCharsets.UTF_8, "icons/bow/Lightning_Arrow.png", "icons/闪电箭.png", "readme.txt",
                "__MACOSX/icons/._闪电箭.png", "../../escape.png");
        assertEquals(3, importFiles(file("icons.zip", content)));
        assertEquals("[Lightning Arrow, escape, 闪电箭]", names().toString());
    }

    @Test
    public void chineseWindowsNamesAreReadCorrectly() throws IOException {
        assertEquals(2, importFiles(file("图标.zip", zip(Charset.forName("GBK"), "图标/冰霜新星.png", "图标/火球术.png"))));
        assertEquals("[冰霜新星, 火球术]", names().toString());
    }

    @Test
    public void largePicturesAreScaledDown() {
        assertEquals(1, importFiles(file("Wide.png", png(Color.GREEN, 3000, 1500))));
        Bitmap stored = IconLibrary.get(context).picture(store.pictures().get(0));
        assertEquals(192, stored.getWidth());
        assertEquals(96, stored.getHeight());
        assertEquals(Color.GREEN, stored.getPixel(90, 40));
    }

    @Test
    public void namesLoseDirectoriesAndExtensions() {
        assertEquals("Lightning Arrow", PictureImporter.nameOf("a/b\\Lightning_Arrow.webp"));
        assertEquals("v1.2 icon", PictureImporter.nameOf("v1.2_icon.png"));
        assertEquals(".hidden", PictureImporter.nameOf(".hidden"));
        assertEquals("plain", PictureImporter.nameOf("plain"));
    }
}
