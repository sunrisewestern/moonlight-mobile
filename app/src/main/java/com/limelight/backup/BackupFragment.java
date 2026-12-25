package com.limelight.backup;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.text.format.Formatter;
import android.view.View;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceGroup;
import androidx.preference.SwitchPreferenceCompat;

import com.limelight.PcView;
import com.limelight.R;
import com.limelight.preferences.SettingsFragment;
import com.limelight.utils.LocalizedException;
import com.limelight.utils.Messages;
import com.limelight.utils.UiHelper;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The page of the settings for backups. */
public class BackupFragment extends PreferenceFragmentCompat {
    private static final int MIN_PASSWORD = 6;
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private interface Work<T> {
        T run() throws IOException;
    }

    private interface OnResult<T> {
        void accept(T result);
    }

    private final ActivityResultLauncher<String> newFile = registerForActivityResult(
            new ActivityResultContracts.CreateDocument("application/octet-stream"), this::writeFile);
    private final ActivityResultLauncher<String[]> existingFile = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), this::readFile);
    private final ActivityResultLauncher<Uri> folder = registerForActivityResult(
            new ActivityResultContracts.OpenDocumentTree(), this::useFolder);

    /** The password for the file that the user is choosing. */
    private String newPassword;
    private AlertDialog progress;

    @Override
    public void onCreatePreferences(@Nullable Bundle state, @Nullable String rootKey) {
        setPreferencesFromResource(R.xml.backup, rootKey);
        prepare(getPreferenceScreen());

        onClick("backup_to_file", () -> askNewPassword(R.string.backup_to_file, password -> {
            newPassword = password;
            launch(newFile, Backup.fileName(false, !password.isEmpty(), System.currentTimeMillis()));
        }));
        onClick("backup_from_file", () -> launch(existingFile, new String[]{"*/*"}));
        onClick("backup_undo", () -> open(undoFile(requireContext())));
        onClick("webdav_server", this::editServer);
        onClick("backup_to_webdav", () -> askNewPassword(R.string.backup_to_webdav, this::upload));
        onClick("backup_from_webdav", this::chooseRemoteFile);
        onClick("auto_folder_change", () -> launch(folder, null));
        onClick("auto_password", () -> askNewPassword(R.string.backup_auto_password, password -> {
            AutoBackup.setPassword(requireContext(), password);
            showState();
        }));
        onClick("auto_now", this::runAutomatic);

        findPreference("auto_folder").setOnPreferenceChangeListener((preference, enabled) -> {
            if ((Boolean) enabled && !AutoBackup.isReady(requireContext(), AutoBackup.Target.FOLDER)) {
                launch(folder, null); // turns it on
                return false;
            }
            AutoBackup.setEnabled(requireContext(), AutoBackup.Target.FOLDER, (Boolean) enabled);
            MAIN.post(this::showState);
            return true;
        });
        findPreference("auto_webdav").setOnPreferenceChangeListener((preference, enabled) -> {
            AutoBackup.setEnabled(requireContext(), AutoBackup.Target.WEBDAV, (Boolean) enabled);
            MAIN.post(this::showState);
            return true;
        });
        findPreference("auto_interval").setOnPreferenceChangeListener((preference, hours) -> {
            AutoBackup.setHours(requireContext(), Integer.parseInt((String) hours));
            return true;
        });
        findPreference("auto_keep").setOnPreferenceChangeListener((preference, count) -> {
            AutoBackup.setKeep(requireContext(), Integer.parseInt((String) count));
            return true;
        });
        ((ListPreference) findPreference("auto_interval")).setValue(String.valueOf(AutoBackup.hours(requireContext())));
        ((ListPreference) findPreference("auto_keep")).setValue(String.valueOf(AutoBackup.keep(requireContext())));
        describe("auto_interval", R.string.backup_interval_summary);
        describe("auto_keep", R.string.backup_keep_summary);
    }

    @Override
    public void onResume() {
        super.onResume();
        showState();
    }

    @Override
    public void onDestroyView() {
        hideProgress();
        super.onDestroyView();
    }

    private static void prepare(PreferenceGroup group) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference preference = group.getPreference(i);
            SettingsFragment.useLayout(preference);
            preference.setIconSpaceReserved(false);
            if (preference instanceof PreferenceGroup) {
                prepare((PreferenceGroup) preference);
            }
        }
    }

    private void onClick(String key, Runnable action) {
        findPreference(key).setOnPreferenceClickListener(preference -> {
            action.run();
            return true;
        });
    }

    private void describe(String key, int description) {
        ListPreference list = findPreference(key);
        list.setSummaryProvider(preference -> list.getEntry() + "\n" + getString(description));
    }

    /** Shows what is set up and how the last backups went. */
    private void showState() {
        if (!isAdded()) {
            return;
        }
        Context context = requireContext();
        File undo = undoFile(context);
        findPreference("backup_undo").setVisible(undo.exists());
        findPreference("backup_undo").setSummary(getString(R.string.backup_undo_summary, date(undo.lastModified())));

        WebDav.Server server = WebDav.Server.load(context);
        findPreference("webdav_server").setSummary(!server.isSet() ? getString(R.string.webdav_server_summary)
                : server.user.isEmpty() ? server.url : server.url + "\n" + server.user);
        findPreference("backup_to_webdav").setEnabled(server.isSet());
        findPreference("backup_from_webdav").setEnabled(server.isSet());

        boolean hasFolder = AutoBackup.isReady(context, AutoBackup.Target.FOLDER);
        SwitchPreferenceCompat toFolder = findPreference("auto_folder");
        toFolder.setChecked(hasFolder && AutoBackup.isEnabled(context, AutoBackup.Target.FOLDER));
        toFolder.setSummary(hasFolder ? folderName(context) + "\n" + state(AutoBackup.Target.FOLDER) : getString(R.string.backup_folder_summary));
        findPreference("auto_folder_change").setVisible(hasFolder);
        SwitchPreferenceCompat toWebDav = findPreference("auto_webdav");
        toWebDav.setEnabled(server.isSet());
        toWebDav.setChecked(server.isSet() && AutoBackup.isEnabled(context, AutoBackup.Target.WEBDAV));
        toWebDav.setSummary(server.isSet() ? state(AutoBackup.Target.WEBDAV) : getString(R.string.backup_auto_webdav_summary));
        findPreference("auto_password").setSummary(AutoBackup.hasPassword(context) ? R.string.backup_auto_password_set
                : R.string.backup_auto_password_none);
    }

    private String state(AutoBackup.Target target) {
        long time = AutoBackup.lastSuccess(requireContext(), target);
        String last = time == 0 ? getString(R.string.backup_never) : getString(R.string.backup_last, date(time));
        String error = AutoBackup.lastError(requireContext(), target);
        return error.isEmpty() ? last : getString(R.string.backup_failed, error) + "\n" + last;
    }

    private static String folderName(Context context) {
        String id = DocumentsContract.getTreeDocumentId(Uri.parse(AutoBackup.prefs(context).getString("folder", "")));
        String path = id.substring(id.indexOf(':') + 1);
        return path.isEmpty() ? id : path;
    }

    private String date(long time) {
        return DateUtils.formatDateTime(requireContext(), time,
                DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_YEAR | DateUtils.FORMAT_SHOW_TIME | DateUtils.FORMAT_NUMERIC_DATE);
    }

    private <T> void launch(ActivityResultLauncher<T> launcher, T input) {
        try {
            launcher.launch(input);
        } catch (ActivityNotFoundException e) { // some TVs
            toast(R.string.backup_no_files_app);
        }
    }

    private void toast(int text) {
        Toast.makeText(requireContext(), text, Toast.LENGTH_LONG).show();
    }

    // Work on another thread

    private void hideProgress() {
        if (progress != null) {
            progress.dismiss();
            progress = null;
        }
    }

    private <T> void work(Work<T> work, OnResult<T> onResult, OnResult<Exception> onFailure) {
        hideProgress();
        ProgressBar bar = new ProgressBar(requireContext());
        int padding = Math.round(20 * getResources().getDisplayMetrics().density);
        bar.setPadding(padding, padding, padding, padding);
        progress = new AlertDialog.Builder(requireContext()).setTitle(R.string.backup_working).setView(bar).setCancelable(false).show();
        EXECUTOR.execute(() -> {
            T result = null;
            Exception failure = null;
            try {
                result = work.run();
            } catch (IOException | RuntimeException e) { // document providers of other apps can throw anything
                failure = e;
            }
            T finalResult = result;
            Exception finalFailure = failure;
            MAIN.post(() -> {
                if (getView() == null) {
                    return; // the user has left
                }
                hideProgress();
                if (finalFailure == null) {
                    onResult.accept(finalResult);
                } else {
                    onFailure.accept(finalFailure);
                }
                showState();
            });
        });
    }

    private void showFailure(Exception failure) {
        new AlertDialog.Builder(requireContext()).setMessage(Messages.of(requireContext(), failure))
                .setPositiveButton(android.R.string.ok, null).show();
    }

    private static void delete(File file) {
        if (file.exists() && !file.delete()) {
            file.deleteOnExit();
        }
    }

    // Passwords

    /** Asks for a new password. It can be empty. */
    private void askNewPassword(int title, OnResult<String> onPassword) {
        View view = getLayoutInflater().inflate(R.layout.dialog_backup_password, null);
        ((TextView) view.findViewById(R.id.backup_password_note)).setText(R.string.backup_password_new_hint);
        EditText password = view.findViewById(R.id.backup_password);
        EditText repeat = view.findViewById(R.id.backup_password_repeat);
        TextView failure = view.findViewById(R.id.backup_password_failure);
        AlertDialog dialog = new AlertDialog.Builder(requireContext()).setTitle(title).setView(view)
                .setPositiveButton(android.R.string.ok, null).setNegativeButton(android.R.string.cancel, null).show();
        UiHelper.keepInputVisible(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
            String text = password.getText().toString();
            boolean different = !text.equals(repeat.getText().toString());
            if (different || !text.isEmpty() && text.length() < MIN_PASSWORD) {
                failure.setText(different ? getString(R.string.backup_password_different) : getString(R.string.backup_password_short, MIN_PASSWORD));
                failure.setVisibility(View.VISIBLE);
            } else {
                dialog.dismiss();
                onPassword.accept(text);
            }
        });
    }

    private void askPassword(File file, @Nullable Exception earlier) {
        View view = getLayoutInflater().inflate(R.layout.dialog_backup_password, null);
        ((TextView) view.findViewById(R.id.backup_password_note)).setText(R.string.backup_password_needed);
        ((TextView) view.findViewById(R.id.backup_password_label)).setText(R.string.webdav_password);
        view.findViewById(R.id.backup_password_repeat_label).setVisibility(View.GONE);
        view.findViewById(R.id.backup_password_repeat).setVisibility(View.GONE);
        EditText password = view.findViewById(R.id.backup_password);
        if (earlier != null) {
            TextView failure = view.findViewById(R.id.backup_password_failure);
            failure.setText(Messages.of(requireContext(), earlier));
            failure.setVisibility(View.VISIBLE);
        }
        UiHelper.keepInputVisible(new AlertDialog.Builder(requireContext()).setTitle(R.string.backup_password_title).setView(view)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> open(file, password.getText().toString()))
                .setNegativeButton(android.R.string.cancel, (dialog, which) -> delete(file)).setCancelable(false).show());
    }

    // Creating backups

    private static Backup.Snapshot snapshot(Context context, String password) {
        return new Backup.Snapshot(context, password.isEmpty() ? Backup.SecretMode.NONE : Backup.SecretMode.READABLE);
    }

    private void writeFile(Uri target) {
        if (target == null) {
            newPassword = null;
            return;
        }
        if (newPassword == null) { // the app was closed while the user was choosing the file
            askNewPassword(R.string.backup_to_file, password -> {
                newPassword = password;
                writeFile(target);
            });
            return;
        }
        String password = newPassword;
        newPassword = null;
        Context context = requireContext().getApplicationContext();
        Backup.Snapshot snapshot = snapshot(context, password);
        work(() -> {
            File file = new File(context.getCacheDir(), "new_backup");
            try {
                Backup.write(snapshot, file, password);
                try (InputStream in = new FileInputStream(file); OutputStream out = context.getContentResolver().openOutputStream(target)) {
                    if (out == null) {
                        throw new IOException("Unable to write " + target);
                    }
                    Backup.copy(in, out);
                }
            } finally {
                delete(file);
            }
            return null;
        }, result -> toast(R.string.backup_saved), this::showFailure);
    }

    private void upload(String password) {
        Context context = requireContext().getApplicationContext();
        Backup.Snapshot snapshot = snapshot(context, password);
        work(() -> {
            File file = new File(context.getCacheDir(), Backup.fileName(false, !password.isEmpty(), System.currentTimeMillis()));
            try {
                Backup.write(snapshot, file, password);
                WebDav server = new WebDav(WebDav.Server.load(context));
                server.prepare();
                server.upload(file, file.getName());
            } finally {
                delete(file);
            }
            return null;
        }, result -> toast(R.string.backup_saved), this::showFailure);
    }

    private void runAutomatic() {
        List<AutoBackup.Target> targets = new ArrayList<>();
        for (AutoBackup.Target target : AutoBackup.Target.values()) {
            if (AutoBackup.isEnabled(requireContext(), target) && AutoBackup.isReady(requireContext(), target)) {
                targets.add(target);
            }
        }
        if (targets.isEmpty()) {
            toast(R.string.backup_auto_none);
            return;
        }
        toast(R.string.backup_working);
        for (AutoBackup.Target target : targets) {
            AutoBackup.run(requireContext(), target, true, failure -> {
                if (getView() != null) {
                    showState();
                    if (failure == null) {
                        toast(R.string.backup_saved);
                    }
                }
            });
        }
    }

    private void useFolder(Uri tree) {
        if (tree == null) {
            return;
        }
        Context context = requireContext();
        try {
            context.getContentResolver().takePersistableUriPermission(tree,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (SecurityException e) {
            showFailure(new LocalizedException(R.string.backup_folder_lost));
            return;
        }
        AutoBackup.setFolder(context, tree.toString());
        AutoBackup.setEnabled(context, AutoBackup.Target.FOLDER, true);
        showState();
    }

    // Server

    private void editServer() {
        WebDav.Server current = WebDav.Server.load(requireContext());
        View view = getLayoutInflater().inflate(R.layout.dialog_webdav, null);
        EditText url = view.findViewById(R.id.webdav_url);
        EditText user = view.findViewById(R.id.webdav_user);
        EditText password = view.findViewById(R.id.webdav_password);
        TextView failure = view.findViewById(R.id.webdav_failure);
        View warning = view.findViewById(R.id.webdav_not_encrypted);
        url.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence text, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable text) {
                warning.setVisibility(text.toString().trim().toLowerCase(java.util.Locale.ROOT).startsWith("http://") ? View.VISIBLE : View.GONE);
            }
        });
        url.setText(current.url);
        user.setText(current.user);
        password.setText(current.password);
        AlertDialog.Builder builder = new AlertDialog.Builder(requireContext()).setTitle(R.string.webdav_server).setView(view)
                .setPositiveButton(R.string.webdav_test, null).setNegativeButton(android.R.string.cancel, null);
        if (current.isSet()) {
            builder.setNeutralButton(R.string.webdav_remove, (dialog, which) -> {
                new WebDav.Server("", "", "").save(requireContext());
                AutoBackup.schedule(requireContext(), true);
                showState();
            });
        }
        AlertDialog dialog = builder.show();
        UiHelper.keepInputVisible(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
            String address = url.getText().toString().trim();
            if (!address.isEmpty() && !address.contains("://")) {
                address = "https://" + address;
            }
            WebDav.Server server = new WebDav.Server(address, user.getText().toString(), password.getText().toString());
            failure.setVisibility(View.GONE);
            work(() -> {
                new WebDav(server).prepare();
                return null;
            }, result -> {
                server.save(requireContext());
                AutoBackup.schedule(requireContext(), true);
                toast(R.string.webdav_saved);
                dialog.dismiss();
            }, e -> {
                failure.setText(Messages.of(requireContext(), e));
                failure.setVisibility(View.VISIBLE);
                failure.requestRectangleOnScreen(new android.graphics.Rect(0, 0, failure.getWidth(), failure.getHeight()));
            });
        });
    }

    private void chooseRemoteFile() {
        WebDav.Server server = WebDav.Server.load(requireContext());
        work(() -> new WebDav(server).list(), files -> {
            List<String> names = new ArrayList<>();
            List<CharSequence> rows = new ArrayList<>();
            for (WebDav.RemoteFile file : files) {
                if (Backup.isBackupName(file.name)) {
                    names.add(file.name);
                    rows.add(file.name + "\n" + (file.modified == 0 ? "" : date(file.modified) + " · ")
                            + Formatter.formatShortFileSize(requireContext(), file.size));
                }
            }
            if (names.isEmpty()) {
                new AlertDialog.Builder(requireContext()).setMessage(R.string.webdav_empty).setPositiveButton(android.R.string.ok, null).show();
                return;
            }
            new AlertDialog.Builder(requireContext()).setTitle(R.string.backup_from_webdav)
                    .setItems(rows.toArray(new CharSequence[0]), (dialog, which) -> download(server, names.get(which)))
                    .setNegativeButton(android.R.string.cancel, null).show();
        }, this::showFailure);
    }

    private void download(WebDav.Server server, String name) {
        File file = copyOfBackup(requireContext());
        work(() -> {
            new WebDav(server).download(name, file);
            return file;
        }, this::open, this::showFailure);
    }

    // Restoring

    private static File undoFile(Context context) {
        return new File(context.getNoBackupFilesDir(), "before_restore.zip");
    }

    private static File copyOfBackup(Context context) {
        return new File(context.getCacheDir(), "chosen_backup");
    }

    private void readFile(Uri source) {
        if (source == null) {
            return;
        }
        Context context = requireContext().getApplicationContext();
        File file = copyOfBackup(context);
        work(() -> {
            try (InputStream in = context.getContentResolver().openInputStream(source); OutputStream out = new FileOutputStream(file)) {
                if (in == null) {
                    throw new IOException("Unable to read " + source);
                }
                Backup.copy(in, out);
            }
            return file;
        }, this::open, this::showFailure);
    }

    private void open(File file) {
        try {
            if (BackupCrypto.isEncrypted(file)) {
                askPassword(file, null);
            } else {
                open(file, "");
            }
        } catch (IOException e) {
            showFailure(e);
        }
    }

    private void open(File file, String password) {
        Context context = requireContext().getApplicationContext();
        work(() -> Backup.open(context, file, password), this::confirm, e -> {
            if (e instanceof LocalizedException && ((LocalizedException) e).is(R.string.backup_wrong_password)) {
                askPassword(file, e);
            } else {
                showFailure(e);
            }
        });
    }

    private void confirm(Backup.Contents contents) {
        String message = TextUtils.join("\n\n", new String[]{
                getString(R.string.backup_restore_details, date(contents.created()), contents.device(), contents.games(),
                        contents.layouts(), contents.profiles())
                        + "\n" + getString(contents.hasSecrets() ? R.string.backup_restore_secrets : R.string.backup_restore_no_secrets),
                getString(R.string.backup_restore_warning)});
        new AlertDialog.Builder(requireContext()).setTitle(R.string.backup_restore_title).setMessage(message)
                .setPositiveButton(R.string.backup_restore, (dialog, which) -> restore(contents))
                .setNegativeButton(android.R.string.cancel, (dialog, which) -> contents.close())
                .setCancelable(false).show();
    }

    private void restore(Backup.Contents contents) {
        Context context = requireContext().getApplicationContext();
        Backup.Snapshot before = new Backup.Snapshot(context, Backup.SecretMode.SEALED);
        work(() -> {
            File file = new File(undoFile(context).getPath() + ".tmp");
            Backup.write(before, file, "");
            if (!file.renameTo(undoFile(context))) {
                throw new IOException("Unable to keep the current configuration");
            }
            return null;
        }, result -> {
            try (Backup.Contents used = contents) {
                used.restore(context);
            } catch (IOException e) {
                showFailure(e);
                return;
            }
            Toast.makeText(context, R.string.backup_restored, Toast.LENGTH_LONG).show();
            // Everything that is open shows the old configuration
            Activity activity = requireActivity();
            activity.startActivity(new Intent(activity, PcView.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            activity.finish();
        }, e -> {
            contents.close();
            showFailure(e);
        });
    }
}
