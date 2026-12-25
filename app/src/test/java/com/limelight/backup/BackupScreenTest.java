package com.limelight.backup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.Preference;
import androidx.preference.PreferenceManager;
import androidx.preference.SwitchPreferenceCompat;
import androidx.test.core.app.ApplicationProvider;

import com.limelight.PcView;
import com.limelight.R;
import com.limelight.preferences.StreamSettings;
import com.limelight.shadows.ShadowGameManager;
import com.limelight.shadows.ShadowMoonBridge;
import com.limelight.utils.Secrets;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowDialog;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 33, shadows = {ShadowMoonBridge.class, ShadowGameManager.class}, qualifiers = "zh-rCN-w412dp-h915dp-port-420dpi")
public class BackupScreenTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private final WebDavServer remote = new WebDavServer();
    private Context context;
    private SharedPreferences prefs;
    private StreamSettings activity;
    private BackupFragment page;

    @Before
    public void setUp() throws IOException {
        remote.server.start();
        context = ApplicationProvider.getApplicationContext();
        prefs = PreferenceManager.getDefaultSharedPreferences(context);
        open();
    }

    @After
    public void tearDown() throws IOException {
        remote.server.shutdown();
    }

    private void open() {
        activity = Robolectric.buildActivity(StreamSettings.class).setup().get();
        activity.openPage("page_backup", null);
        idle();
        page = (BackupFragment) activity.getSupportFragmentManager().findFragmentById(R.id.stream_settings);
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS);
    }

    private static void waitUntil(BooleanSupplier condition) {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (!condition.getAsBoolean() && System.nanoTime() < end) {
            shadowOf(Looper.getMainLooper()).idle();
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        }
        assertTrue("Nothing happened", condition.getAsBoolean());
    }

    private void click(String key) {
        Preference preference = page.findPreference(key);
        assertNotNull(key, preference);
        assertTrue(key, preference.isEnabled() && preference.isVisible());
        preference.performClick();
        idle();
    }

    private String summary(String key) {
        return String.valueOf(page.findPreference(key).getSummary());
    }

    private static AlertDialog dialog() {
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        return dialog != null && dialog.isShowing() ? dialog : null;
    }

    private static void press(int button) {
        dialog().getButton(button).performClick();
        idle();
    }

    private static void type(int field, String text) {
        ((EditText) dialog().findViewById(field)).setText(text);
    }

    private static String message() {
        TextView message = dialog() == null ? null : dialog().findViewById(android.R.id.message);
        return message == null ? "" : message.getText().toString();
    }

    private static void save(View view, String name) throws IOException {
        Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(bitmap));
        File file = new File("build/outputs/screens", name + ".png");
        assertTrue(file.getParentFile().isDirectory() || file.getParentFile().mkdirs());
        try (FileOutputStream out = new FileOutputStream(file)) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    private void connect() {
        click("webdav_server");
        type(R.id.webdav_url, remote.url());
        type(R.id.webdav_user, WebDavServer.USER);
        type(R.id.webdav_password, WebDavServer.PASSWORD);
        AlertDialog form = dialog();
        press(AlertDialog.BUTTON_POSITIVE);
        waitUntil(() -> !form.isShowing());
    }

    @Test
    public void theServerIsTestedBeforeItIsSaved() throws IOException {
        save(activity.getWindow().getDecorView(), "backup");
        assertFalse(page.findPreference("backup_to_webdav").isEnabled());
        assertFalse(page.findPreference("auto_webdav").isEnabled());
        click("webdav_server");
        type(R.id.webdav_url, remote.url());
        type(R.id.webdav_user, WebDavServer.USER);
        type(R.id.webdav_password, "wrong");
        AlertDialog form = dialog();
        View failure = form.findViewById(R.id.webdav_failure);
        assertEquals("the address is not encrypted", View.VISIBLE, form.findViewById(R.id.webdav_not_encrypted).getVisibility());
        press(AlertDialog.BUTTON_POSITIVE);
        waitUntil(() -> failure.getVisibility() == View.VISIBLE);
        assertTrue(((TextView) failure).getText().toString().contains("应用密码"));
        save(form.getWindow().getDecorView(), "backup_webdav");
        assertFalse(WebDav.Server.load(context).isSet());
        ((EditText) form.findViewById(R.id.webdav_password)).setText(WebDavServer.PASSWORD);
        form.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        waitUntil(() -> !form.isShowing());
        assertEquals(WebDavServer.PASSWORD, WebDav.Server.load(context).password);
        assertTrue(summary("webdav_server").contains(remote.url()));
        assertTrue(page.findPreference("backup_to_webdav").isEnabled());
        assertTrue(page.findPreference("auto_webdav").isEnabled());

        click("webdav_server");
        press(AlertDialog.BUTTON_NEUTRAL);
        assertFalse(WebDav.Server.load(context).isSet());
        assertTrue("the password is gone too", Secrets.sealed(context, "webdav:").isEmpty());
    }

    @Test
    public void encryptedBackupsGoToTheServerAndBack() throws IOException {
        connect();
        Secrets.put(context, "ai:x", "sk-123");
        prefs.edit().putString("list_resolution", "2560x1440").commit();
        click("backup_to_webdav");
        type(R.id.backup_password, "123");
        press(AlertDialog.BUTTON_POSITIVE);
        assertEquals(View.VISIBLE, dialog().findViewById(R.id.backup_password_failure).getVisibility());
        type(R.id.backup_password, "123456");
        press(AlertDialog.BUTTON_POSITIVE);
        assertEquals("两次输入的密码不一致。", ((TextView) dialog().findViewById(R.id.backup_password_failure)).getText().toString());
        type(R.id.backup_password_repeat, "123456");
        press(AlertDialog.BUTTON_POSITIVE);
        waitUntil(() -> remote.uploads == 1 && dialog() == null);

        prefs.edit().putString("list_resolution", "1280x720").commit();
        Secrets.put(context, "ai:x", "");
        click("backup_from_webdav");
        waitUntil(() -> dialog() != null && dialog().getListView() != null);
        shadowOf(dialog().getListView()).performItemClick(0);
        waitUntil(() -> dialog() != null && dialog().findViewById(R.id.backup_password) != null);
        assertEquals(View.GONE, dialog().findViewById(R.id.backup_password_repeat).getVisibility());
        type(R.id.backup_password, "654321");
        AlertDialog first = dialog();
        press(AlertDialog.BUTTON_POSITIVE);
        waitUntil(() -> dialog() != null && dialog() != first && dialog().findViewById(R.id.backup_password) != null);
        assertEquals(View.VISIBLE, dialog().findViewById(R.id.backup_password_failure).getVisibility());
        type(R.id.backup_password, "123456");
        press(AlertDialog.BUTTON_POSITIVE);
        waitUntil(() -> message().contains("包含 API 密钥"));
        save(dialog().getWindow().getDecorView(), "backup_restore");
        assertEquals("nothing has changed yet", "1280x720", prefs.getString("list_resolution", ""));
        press(AlertDialog.BUTTON_POSITIVE);
        waitUntil(() -> activity.isFinishing());
        assertEquals("2560x1440", prefs.getString("list_resolution", ""));
        assertEquals("sk-123", Secrets.get(context, "ai:x"));
        Intent next = shadowOf(activity).getNextStartedActivity();
        assertEquals(PcView.class.getName(), next.getComponent().getClassName());
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK, next.getFlags());

        // Back to what was there before
        open();
        click("backup_undo");
        waitUntil(() -> !message().isEmpty());
        press(AlertDialog.BUTTON_POSITIVE);
        waitUntil(() -> activity.isFinishing());
        assertEquals("1280x720", prefs.getString("list_resolution", ""));
    }

    private void answer(Intent expected, Uri file) {
        ShadowActivity.IntentForResult request = shadowOf(activity).getNextStartedActivityForResult();
        assertEquals(expected.getAction(), request.intent.getAction());
        shadowOf(activity).receiveResult(request.intent, Activity.RESULT_OK, new Intent().setData(file));
        idle();
    }

    @Test
    public void backupsCanBeFiles() {
        Uri uri = Uri.parse("content://com.example.files/1");
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        shadowOf(context.getContentResolver()).registerOutputStream(uri, file);
        prefs.edit().putInt("seekbar_bitrate_kbps", 12345).commit();
        click("backup_to_file");
        press(AlertDialog.BUTTON_POSITIVE); // without a password
        Intent create = shadowOf(activity).peekNextStartedActivityForResult().intent;
        assertTrue(create.getStringExtra(Intent.EXTRA_TITLE).matches("MoonlightMobile-\\d{8}-\\d{6}\\.zip"));
        answer(new Intent(Intent.ACTION_CREATE_DOCUMENT), uri);
        waitUntil(() -> file.size() > 0 && dialog() == null);

        prefs.edit().clear().commit();
        shadowOf(context.getContentResolver()).registerInputStream(uri, new ByteArrayInputStream(file.toByteArray()));
        click("backup_from_file");
        answer(new Intent(Intent.ACTION_OPEN_DOCUMENT), uri);
        waitUntil(() -> message().contains("不含 API 密钥"));
        press(AlertDialog.BUTTON_NEGATIVE);
        assertFalse(prefs.contains("seekbar_bitrate_kbps"));
        assertFalse(new File(context.getCacheDir(), "restore").exists());

        shadowOf(context.getContentResolver()).registerInputStream(uri, new ByteArrayInputStream(file.toByteArray()));
        click("backup_from_file");
        answer(new Intent(Intent.ACTION_OPEN_DOCUMENT), uri);
        waitUntil(() -> message().contains("不含 API 密钥"));
        press(AlertDialog.BUTTON_POSITIVE);
        waitUntil(() -> activity.isFinishing());
        assertEquals(12345, prefs.getInt("seekbar_bitrate_kbps", 0));
    }

    private void runAutomatic(AutoBackup.Target target, boolean always) {
        Throwable[] failure = {null};
        boolean[] finished = {false};
        AutoBackup.run(context, target, always, e -> {
            failure[0] = e;
            finished[0] = true;
        });
        waitUntil(() -> finished[0]);
        assertNull(String.valueOf(failure[0]), failure[0]);
    }

    @Test
    public void automaticBackupsGoToTheServer() throws IOException {
        connect();
        for (int i = 10; i < 25; i++) {
            remote.files.put("/dav/MoonlightMobile/MoonlightMobile-auto-202001" + i + "-000000.zip", new byte[1]);
        }
        remote.files.put("/dav/MoonlightMobile/MoonlightMobile-20190101-000000.zip", new byte[1]);
        remote.files.put("/dav/MoonlightMobile/other.txt", new byte[1]);
        click("auto_webdav");
        assertTrue(AutoBackup.isEnabled(context, AutoBackup.Target.WEBDAV));
        JobScheduler scheduler = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        List<JobInfo> jobs = scheduler.getAllPendingJobs();
        assertEquals(1, jobs.size());
        assertEquals(TimeUnit.HOURS.toMillis(24), jobs.get(0).getIntervalMillis());
        assertTrue(jobs.get(0).isPersisted());

        runAutomatic(AutoBackup.Target.WEBDAV, false);
        assertEquals(1, remote.uploads);
        assertEquals("folders, 10 automatic ones, the manual one and the other file", 2 + 10 + 2, remote.files.size());
        assertTrue(remote.files.containsKey("/dav/MoonlightMobile/MoonlightMobile-20190101-000000.zip"));
        assertFalse(remote.files.containsKey("/dav/MoonlightMobile/MoonlightMobile-auto-20200115-000000.zip"));
        assertTrue(remote.files.containsKey("/dav/MoonlightMobile/MoonlightMobile-auto-20200116-000000.zip"));

        runAutomatic(AutoBackup.Target.WEBDAV, false);
        assertEquals("nothing has changed", 1, remote.uploads);
        prefs.edit().putBoolean("changed", true).commit();
        runAutomatic(AutoBackup.Target.WEBDAV, false);
        assertEquals(2, remote.uploads);

        click("auto_password");
        type(R.id.backup_password, "123456");
        type(R.id.backup_password_repeat, "123456");
        press(AlertDialog.BUTTON_POSITIVE);
        runAutomatic(AutoBackup.Target.WEBDAV, false);
        assertEquals(3, remote.uploads);
        assertEquals(1, remote.files.keySet().stream().filter(name -> name.endsWith(".mmbackup")).count());

        remote.server.shutdown();
        AutoBackup.run(context, AutoBackup.Target.WEBDAV, true, failure -> assertNotNull(failure));
        waitUntil(() -> !AutoBackup.lastError(context, AutoBackup.Target.WEBDAV).isEmpty());
        open();
        assertTrue(summary("auto_webdav"), summary("auto_webdav").startsWith("失败："));
        save(activity.getWindow().getDecorView(), "backup_failed");

        click("auto_webdav");
        assertTrue(scheduler.getAllPendingJobs().isEmpty());
    }

    @Test
    public void automaticBackupsGoToAFolder() throws IOException {
        MemoryDocuments.install(folder.getRoot());
        AutoBackup.setFolder(context, MemoryDocuments.TREE.toString());
        AutoBackup.setKeep(context, 3);
        AutoBackup.setEnabled(context, AutoBackup.Target.FOLDER, true);
        for (int i = 1; i < 5; i++) {
            Files.write(folder.newFile("MoonlightMobile-auto-2020010" + i + "-000000.zip").toPath(), new byte[1]);
        }
        folder.newFile("photo.jpg");
        runAutomatic(AutoBackup.Target.FOLDER, false);
        String[] names = folder.getRoot().list();
        assertEquals(Arrays.toString(names), 4, names.length);
        Arrays.sort(names);
        assertEquals("MoonlightMobile-auto-20200103-000000.zip", names[0]);
        assertEquals("photo.jpg", names[3]);
        Backup.open(context, new File(folder.getRoot(), names[2]), "").close();
        open();
        assertTrue(summary("auto_folder"), summary("auto_folder").startsWith("Backups\n上次备份："));
    }

    @Test
    public void onlyOldAutomaticBackupsAreDeleted() {
        assertEquals(Collections.emptyList(), AutoBackup.outdated(Collections.singletonList("MoonlightMobile-auto-20200101-000000.zip"), 0));
        assertEquals(Collections.singletonList("MoonlightMobile-auto-20200101-000000.zip"), AutoBackup.outdated(Arrays.asList(
                "MoonlightMobile-auto-20200101-000000.zip", "MoonlightMobile-auto-20200102-000000.mmbackup",
                "MoonlightMobile-20180101-000000.zip", "MoonlightMobile-auto-holiday.zip"), 1));
    }
}
