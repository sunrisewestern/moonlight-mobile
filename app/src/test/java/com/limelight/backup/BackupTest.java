package com.limelight.backup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;

import androidx.preference.PreferenceManager;
import androidx.test.core.app.ApplicationProvider;

import com.limelight.GameMenu;
import com.limelight.R;
import com.limelight.profiles.ProfilesManager;
import com.limelight.profiles.SettingsProfile;
import com.limelight.touchlayout.LayoutPresets;
import com.limelight.touchlayout.LayoutStore;
import com.limelight.touchlayout.TouchGame;
import com.limelight.utils.LocalizedException;
import com.limelight.utils.Secrets;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, qualifiers = "zh-rCN")
public class BackupTest {
    private static final String AI_KEY = "ai:1@https://api.example.com:443";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private Context context;
    private SharedPreferences prefs;
    private LayoutStore store;

    @Before
    public void setUp() {
        context = ApplicationProvider.<Application>getApplicationContext();
        prefs = PreferenceManager.getDefaultSharedPreferences(context);
        store = LayoutStore.get(context);
        ProfilesManager.getInstance().load(context);
        clearProfiles();
    }

    @After
    public void clearProfiles() {
        for (SettingsProfile profile : ProfilesManager.getInstance().getProfiles()) {
            ProfilesManager.getInstance().delete(profile.getUuid());
        }
    }

    private static byte[] picture() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, out);
        return out.toByteArray();
    }

    private File write(Backup.SecretMode secrets, String password) throws IOException {
        File file = new File(folder.getRoot(), "backup" + System.nanoTime());
        Backup.write(new Backup.Snapshot(context, secrets), file, password);
        return file;
    }

    private void restore(File file, String password) throws IOException {
        try (Backup.Contents contents = Backup.open(context, file, password)) {
            contents.restore(context);
        }
    }

    private void assertFails(int text, File file, String password) {
        try {
            Backup.open(context, file, password).close();
            fail("No failure");
        } catch (LocalizedException e) {
            assertTrue(e.getText(context), e.is(text));
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        assertFalse("nothing is left", new File(context.getCacheDir(), "restore").exists());
    }

    @Test
    public void everythingComesBack() throws IOException {
        prefs.edit().putString("list_resolution", "1920x1080").putBoolean("checkbox_enable_hdr", true)
                .putInt("seekbar_bitrate_kbps", 34567).putLong("l", 1L << 40).putFloat("f", 0.1f)
                .putStringSet("set", new HashSet<>(Arrays.asList("a", "b"))).commit();
        context.getSharedPreferences(GameMenu.PREF_NAME, 0).edit().putString(GameMenu.KEY_NAME, "{\"中\":1}").commit();
        context.getSharedPreferences("OSC_Keyboard_3", 0).edit().putString("x", "y").commit();
        TouchGame game = store.createGame("我的游戏", LayoutPresets.Template.empty);
        String icon = store.writePicture(picture());
        store.namePictures(Collections.singletonMap(icon, "技能"));
        SettingsProfile profile = new SettingsProfile(UUID.randomUUID(), "平板", 1, 2, Collections.singletonMap("list_fps", "120"));
        ProfilesManager.getInstance().add(profile);
        ProfilesManager.getInstance().setActive(profile.getUuid());
        int games = store.library().games.size();
        File file = write(Backup.SecretMode.NONE, "");

        prefs.edit().clear().putString("new", "x").commit();
        context.getSharedPreferences(GameMenu.PREF_NAME, 0).edit().clear().commit();
        context.getSharedPreferences("OSC_Keyboard_3", 0).edit().clear().commit();
        store.library().games.clear();
        store.save();
        assertTrue(store.deletePicture(icon));
        clearProfiles();

        restore(file, "");
        assertEquals("1920x1080", prefs.getString("list_resolution", ""));
        assertTrue(prefs.getBoolean("checkbox_enable_hdr", false));
        assertEquals(34567, prefs.getInt("seekbar_bitrate_kbps", 0));
        assertEquals(1L << 40, prefs.getLong("l", 0));
        assertEquals(0.1f, prefs.getFloat("f", 0), 0);
        assertEquals(new HashSet<>(Arrays.asList("a", "b")), prefs.getStringSet("set", null));
        assertFalse(prefs.contains("new"));
        assertEquals("{\"中\":1}", context.getSharedPreferences(GameMenu.PREF_NAME, 0).getString(GameMenu.KEY_NAME, ""));
        assertEquals("y", context.getSharedPreferences("OSC_Keyboard_3", 0).getString("x", ""));
        assertEquals(games, store.library().games.size());
        assertNotNull(store.library().findGame(game.id));
        assertNotNull(store.pictureFile(icon));
        assertEquals("技能", store.pictureName(icon));
        assertEquals("平板", ProfilesManager.getInstance().getActiveName());
        assertEquals("120", ProfilesManager.getInstance().getActive().getOptions().get("list_fps"));
    }

    @Test
    public void encryptedBackupsNeedTheirPassword() throws IOException {
        prefs.edit().putString("a", "geheim").commit();
        File file = write(Backup.SecretMode.READABLE, "密码 123");
        assertTrue(BackupCrypto.isEncrypted(file));
        String raw = new String(Files.readAllBytes(file.toPath()), StandardCharsets.ISO_8859_1);
        assertFalse(raw.contains("config.json"));
        assertFalse(new File(file.getPath() + ".plain").exists());
        assertFails(R.string.backup_wrong_password, file, "密码 124");
        assertFails(R.string.backup_wrong_password, file, "");

        byte[] content = Files.readAllBytes(file.toPath());
        File damaged = folder.newFile();
        Files.write(damaged.toPath(), Arrays.copyOf(content, content.length - 1));
        assertFails(R.string.backup_wrong_password, damaged, "密码 123");
        content[content.length / 2] ^= 1;
        Files.write(damaged.toPath(), content);
        assertFails(R.string.backup_wrong_password, damaged, "密码 123");

        prefs.edit().clear().commit();
        restore(file, "密码 123");
        assertEquals("geheim", prefs.getString("a", ""));
    }

    @Test
    public void longFilesAreEncryptedInParts() throws IOException {
        for (int length : new int[]{0, 1, (1 << 20) - 1, 1 << 20, (1 << 20) + 1, 3 << 20}) {
            byte[] content = new byte[length];
            new java.util.Random(length).nextBytes(content);
            File plain = folder.newFile();
            Files.write(plain.toPath(), content);
            File encrypted = folder.newFile();
            BackupCrypto.encrypt(plain, encrypted, "password");
            File decrypted = folder.newFile();
            BackupCrypto.decrypt(encrypted, decrypted, "password");
            assertTrue(length + " bytes", Arrays.equals(content, Files.readAllBytes(decrypted.toPath())));
            if (length > 1 << 20) { // complete parts are missing at the end
                Files.write(encrypted.toPath(), Arrays.copyOf(Files.readAllBytes(encrypted.toPath()), 5 + 16 + 4 + 12 + (1 << 20) + 16));
                try {
                    BackupCrypto.decrypt(encrypted, decrypted, "password");
                    fail("A shortened file was accepted");
                } catch (LocalizedException e) {
                    assertTrue(e.is(R.string.backup_wrong_password));
                }
            }
        }
    }

    @Test
    public void secretsAreOnlyReadableInEncryptedBackups() throws IOException {
        Secrets.put(context, AI_KEY, "sk-12345");
        Secrets.put(context, "auto_backup", "password of the automatic backups");
        new WebDav.Server("https://dav.example.com/", "me", "app password").save(context);
        for (Backup.SecretMode mode : new Backup.SecretMode[]{Backup.SecretMode.NONE, Backup.SecretMode.SEALED}) {
            try (ZipFile zip = new ZipFile(write(mode, ""))) {
                byte[] config = new byte[(int) zip.getEntry("config.json").getSize()];
                assertEquals(config.length, new java.io.DataInputStream(zip.getInputStream(zip.getEntry("config.json"))).read(config));
                String text = new String(config, StandardCharsets.UTF_8);
                assertTrue(text.contains("dav.example.com"));
                assertEquals(mode == Backup.SecretMode.NONE, !text.contains(AI_KEY));
                assertFalse(text.contains("password of the automatic backups"));
            }
        }
        File withSecrets = write(Backup.SecretMode.READABLE, "password");
        File without = write(Backup.SecretMode.NONE, "");
        restore(without, "");
        assertEquals("secrets stay", "sk-12345", Secrets.get(context, AI_KEY));
        assertEquals("app password", WebDav.Server.load(context).password);

        context.getSharedPreferences("secrets", 0).edit().clear().commit();
        restore(without, "");
        assertEquals("", Secrets.get(context, AI_KEY));
        restore(withSecrets, "password");
        assertEquals("sk-12345", Secrets.get(context, AI_KEY));
        assertEquals("app password", WebDav.Server.load(context).password);
    }

    /** Somebody could try to get a password with a prepared file. */
    @Test
    public void passwordsAreNotSentToAnotherServer() throws IOException {
        new WebDav.Server("https://evil.example.com/", "me", "").save(context);
        File file = write(Backup.SecretMode.NONE, "");
        new WebDav.Server("https://dav.example.com/", "me", "app password").save(context);
        restore(file, "");
        assertEquals("https://evil.example.com/", WebDav.Server.load(context).url);
        assertEquals("", WebDav.Server.load(context).password);
    }

    @Test
    public void otherFilesAreRefused() throws IOException {
        File file = folder.newFile();
        assertFails(R.string.backup_not_a_backup, file, "");
        Files.write(file.toPath(), "no zip".getBytes(StandardCharsets.UTF_8));
        assertFails(R.string.backup_not_a_backup, file, "");
        writeZip(file, "manifest.json", "{\"format\":\"other\"}");
        assertFails(R.string.backup_not_a_backup, file, "");
        writeZip(file, "manifest.json", "{\"format\":\"moonlight-mobile-backup\",\"version\":2}");
        assertFails(R.string.backup_too_new, file, "");
        writeZip(file, "manifest.json", "{\"format\":\"moonlight-mobile-backup\",\"version\":1}");
        assertFails(R.string.backup_damaged, file, "");
        writeZip(file, "manifest.json", "[]");
        assertFails(R.string.backup_damaged, file, "");
        writeZip(file, "manifest.json", "{\"format\":{},\"version\":1}");
        assertFails(R.string.backup_damaged, file, "");
    }

    @Test
    public void filesCannotEscapeAndDamagedValuesAreSkipped() throws IOException {
        File file = folder.newFile();
        writeZip(file, "manifest.json", "{\"format\":\"moonlight-mobile-backup\",\"version\":1}",
                "config.json", "{\"settings\":{\"settings\":{\"good\":[\"int\",3],\"bad\":[\"int\",\"x\"],\"bad2\":[],\"bad3\":7,\"bad4\":[\"int\",null]},\"secrets\":{\"a\":[\"string\",\"b\"]}},"
                        + "\"secrets\":{\"auto_backup\":\"x\"}}",
                "touch_layouts.json", "{\"games\":[null,{\"name\":\"A\",\"layouts\":[null]}]}",
                "pictures/../../../escaped", "x", "pictures/0123456789012345678901234567890123456789", "no image");
        restore(file, "");
        assertEquals(3, prefs.getInt("good", 0));
        assertFalse(prefs.contains("bad") || prefs.contains("bad2") || prefs.contains("bad3") || prefs.contains("bad4"));
        assertEquals("", Secrets.get(context, "auto_backup"));
        assertFalse(context.getSharedPreferences("secrets", 0).contains("a"));
        assertFalse(new File(context.getCacheDir().getParentFile(), "escaped").exists());
        assertFalse(new File(context.getCacheDir().getParentFile().getParentFile(), "escaped").exists());
        assertNull(store.library().findLayout("x"));
        assertNotNull(store.layoutFor("host/app", "Any game"));
    }

    private static void writeZip(File file, String... entries) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(file))) {
            for (int i = 0; i < entries.length; i += 2) {
                zip.putNextEntry(new ZipEntry(entries[i]));
                zip.write(entries[i + 1].getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
    }

    @Test
    public void theDigestOnlyChangesWithTheConfiguration() throws IOException {
        String before = new Backup.Snapshot(context, Backup.SecretMode.NONE).digest();
        assertEquals(before, new Backup.Snapshot(context, Backup.SecretMode.NONE).digest());
        prefs.edit().putBoolean("x", true).commit();
        String changed = new Backup.Snapshot(context, Backup.SecretMode.NONE).digest();
        assertNotEquals(before, changed);
        store.writePicture(picture());
        assertNotEquals(changed, new Backup.Snapshot(context, Backup.SecretMode.NONE).digest());
    }
}
