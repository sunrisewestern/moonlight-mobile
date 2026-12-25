package com.limelight.backup;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;

import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.utils.LocalizedException;
import com.limelight.utils.Messages;
import com.limelight.utils.Secrets;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Creates backups regularly, in a folder of the device and on a WebDAV server. */
public final class AutoBackup extends JobService {
    /** Where backups go. */
    enum Target {
        FOLDER(4101), WEBDAV(4102);

        private final int job;

        Target(int job) {
            this.job = job;
        }

        private String key(String name) {
            return (this == FOLDER ? "folder_" : "webdav_") + name;
        }
    }

    interface Callback {
        /** Called on the main thread. The failure is null after a success. */
        void onFinished(Throwable failure);
    }

    static final String PREFS = "auto_backup"; // not part of backups, since folders only exist on one device
    static final int DEFAULT_HOURS = 24;
    static final int DEFAULT_KEEP = 10;
    private static final String PASSWORD = "auto_backup";
    /** One at a time. */
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private volatile boolean stopped;

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // Settings

    static boolean isEnabled(Context context, Target target) {
        return prefs(context).getBoolean(target.key("enabled"), false);
    }

    /** Whether the target can be used. */
    static boolean isReady(Context context, Target target) {
        return target == Target.FOLDER ? !prefs(context).getString("folder", "").isEmpty() : WebDav.Server.load(context).isSet();
    }

    static void setEnabled(Context context, Target target, boolean enabled) {
        prefs(context).edit().putBoolean(target.key("enabled"), enabled).apply();
        schedule(context, true);
    }

    static void setFolder(Context context, String uri) {
        prefs(context).edit().putString("folder", uri).remove(Target.FOLDER.key("digest")).apply();
        schedule(context, true);
    }

    static int hours(Context context) {
        return prefs(context).getInt("hours", DEFAULT_HOURS);
    }

    static void setHours(Context context, int hours) {
        prefs(context).edit().putInt("hours", hours).apply();
        schedule(context, true);
    }

    static int keep(Context context) {
        return prefs(context).getInt("keep", DEFAULT_KEEP);
    }

    static void setKeep(Context context, int keep) {
        prefs(context).edit().putInt("keep", keep).apply();
    }

    static boolean hasPassword(Context context) {
        return !Secrets.get(context, PASSWORD).isEmpty();
    }

    static void setPassword(Context context, String password) {
        Secrets.put(context, PASSWORD, password);
        // Files with the earlier password are not enough any more
        prefs(context).edit().remove(Target.FOLDER.key("digest")).remove(Target.WEBDAV.key("digest")).apply();
    }

    /** When the last backup was made, or 0. */
    static long lastSuccess(Context context, Target target) {
        return prefs(context).getLong(target.key("time"), 0);
    }

    /** What was wrong the last time, or an empty string. */
    static String lastError(Context context, Target target) {
        return prefs(context).getString(target.key("error"), "");
    }

    // Schedule

    /** Plans the backups. Without a change, those that are already planned stay as they are. */
    public static void schedule(Context context, boolean changed) {
        JobScheduler scheduler = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (scheduler == null) {
            return;
        }
        for (Target target : Target.values()) {
            boolean planned = false;
            for (JobInfo job : scheduler.getAllPendingJobs()) {
                planned |= job.getId() == target.job;
            }
            if (!isEnabled(context, target) || !isReady(context, target)) {
                scheduler.cancel(target.job);
            } else if (!planned || changed) {
                int result = scheduler.schedule(new JobInfo.Builder(target.job, new ComponentName(context, AutoBackup.class))
                        .setPeriodic(TimeUnit.HOURS.toMillis(hours(context)))
                        .setRequiredNetworkType(target == Target.WEBDAV ? JobInfo.NETWORK_TYPE_ANY : JobInfo.NETWORK_TYPE_NONE)
                        .setPersisted(true)
                        .build());
                if (result != JobScheduler.RESULT_SUCCESS) {
                    LimeLog.warning("Unable to plan backups");
                }
            }
        }
    }

    @Override
    public boolean onStartJob(JobParameters parameters) {
        for (Target target : Target.values()) {
            if (parameters.getJobId() == target.job && isEnabled(this, target) && isReady(this, target)) {
                // If it fails, the next period is soon enough. The settings show what was wrong.
                run(this, target, false, failure -> {
                    if (!stopped) {
                        jobFinished(parameters, false);
                    }
                });
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean onStopJob(JobParameters parameters) {
        stopped = true;
        return false;
    }

    // Backups

    /** Creates a backup, but only if something has changed since the last one or the user asks for it. */
    static void run(Context activity, Target target, boolean always, Callback callback) {
        Context context = activity.getApplicationContext();
        String password = Secrets.get(context, PASSWORD);
        Backup.Snapshot snapshot = new Backup.Snapshot(context, password.isEmpty() ? Backup.SecretMode.NONE : Backup.SecretMode.READABLE);
        String digest = snapshot.digest();
        long now = System.currentTimeMillis();
        EXECUTOR.execute(() -> {
            Throwable failure = null;
            File file = new File(context.getCacheDir(), Backup.fileName(true, !password.isEmpty(), now));
            try {
                Destination destination = target == Target.FOLDER ? new Folder(context) : new Remote(context);
                SharedPreferences prefs = prefs(context);
                Collection<String> existing = destination.names();
                if (always || !digest.equals(prefs.getString(target.key("digest"), ""))
                        || !existing.contains(prefs.getString(target.key("name"), ""))) {
                    Backup.write(snapshot, file, password);
                    destination.add(file);
                    prefs.edit().putString(target.key("digest"), digest).putString(target.key("name"), file.getName())
                            .putLong(target.key("time"), now).remove(target.key("error")).apply();
                    List<String> names = new ArrayList<>(existing);
                    names.add(file.getName());
                    for (String old : outdated(names, keep(context))) {
                        destination.delete(old);
                    }
                } else {
                    prefs.edit().remove(target.key("error")).apply();
                }
            } catch (IOException | RuntimeException e) { // document providers of other apps can throw anything
                LimeLog.warning("Unable to create a backup: " + e);
                failure = e;
                prefs(context).edit().putString(target.key("error"), Messages.of(context, e)).apply();
            } finally {
                if (file.exists() && !file.delete()) {
                    LimeLog.warning("Unable to delete " + file);
                }
            }
            Throwable result = failure;
            MAIN.post(() -> callback.onFinished(result));
        });
    }

    /** The automatic backups that are not among the newest ones. Others are never deleted. */
    static List<String> outdated(Collection<String> names, int keep) {
        List<String> automatic = new ArrayList<>();
        for (String name : names) {
            if (name.matches("MoonlightMobile-auto-\\d{8}-\\d{6}\\.(mmbackup|zip)") && !automatic.contains(name)) {
                automatic.add(name);
            }
        }
        Collections.sort(automatic, Collections.reverseOrder());
        return automatic.subList(Math.min(Math.max(keep, 1), automatic.size()), automatic.size());
    }

    private interface Destination {
        Collection<String> names() throws IOException;

        void add(File file) throws IOException;

        void delete(String name) throws IOException;
    }

    private static final class Remote implements Destination {
        private final WebDav server;

        Remote(Context context) throws IOException {
            server = new WebDav(WebDav.Server.load(context));
            server.prepare();
        }

        @Override
        public Collection<String> names() throws IOException {
            List<String> names = new ArrayList<>();
            for (WebDav.RemoteFile file : server.list()) {
                names.add(file.name);
            }
            return names;
        }

        @Override
        public void add(File file) throws IOException {
            server.upload(file, file.getName());
        }

        @Override
        public void delete(String name) throws IOException {
            server.delete(name);
        }
    }

    /** A folder that the user has chosen. It can belong to another app. */
    private static final class Folder implements Destination {
        private final ContentResolver resolver;
        private final Uri tree;
        private final String id;
        private final Map<String, String> documents = new HashMap<>();

        Folder(Context context) {
            resolver = context.getContentResolver();
            tree = Uri.parse(prefs(context).getString("folder", ""));
            id = DocumentsContract.getTreeDocumentId(tree);
        }

        @Override
        public Collection<String> names() throws IOException {
            String[] columns = {DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_DOCUMENT_ID};
            try (Cursor cursor = resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), columns, null, null, null)) {
                while (cursor != null && cursor.moveToNext()) {
                    if (cursor.getString(0) != null) {
                        documents.put(cursor.getString(0), cursor.getString(1));
                    }
                }
                if (cursor == null) {
                    throw new LocalizedException(R.string.backup_folder_lost);
                }
            } catch (SecurityException | IllegalArgumentException e) {
                throw new LocalizedException(R.string.backup_folder_lost);
            }
            return documents.keySet();
        }

        @Override
        public void add(File file) throws IOException {
            Uri document = DocumentsContract.createDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, id),
                    "application/octet-stream", file.getName());
            try (OutputStream out = document == null ? null : resolver.openOutputStream(document)) {
                if (out == null) {
                    throw new LocalizedException(R.string.backup_folder_lost);
                }
                try (InputStream in = new FileInputStream(file)) {
                    Backup.copy(in, out);
                }
            }
        }

        @Override
        public void delete(String name) throws IOException {
            DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, documents.get(name)));
        }
    }
}
