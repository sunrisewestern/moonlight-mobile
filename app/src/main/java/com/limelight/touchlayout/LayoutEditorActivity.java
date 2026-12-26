package com.limelight.touchlayout;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Insets;
import android.graphics.Point;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;

import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.ui.LocalizedActivity;
import com.limelight.utils.UiHelper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/** Edits a layout without a stream. A screenshot of the game can be used as the background. */
public class LayoutEditorActivity extends LocalizedActivity implements LayoutEditorView.Host {
    private static final String EXTRA_LAYOUT = "Layout";
    private static final int MAX_SCREENSHOT_BYTES = 64 * 1024 * 1024;

    /** Whether the user wants the upright editor. Until the user has decided, it depends on how the phone is held. */
    private static final String PREF_UPRIGHT = "upright";

    private LayoutEditorView editor;
    private Runnable onImported;
    private Ui.OnValue<Bitmap> onCaptured;

    private final ActivityResultLauncher<String[]> pictureFiles = registerForActivityResult(
            new ActivityResultContracts.OpenMultipleDocuments(), files -> {
                if (files != null && !files.isEmpty()) {
                    startImport(files);
                }
            });
    private final ActivityResultLauncher<String[]> screenshotFile = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), file -> {
                if (file != null && onCaptured != null) {
                    onCaptured.accept(openScreenshot(file));
                }
            });

    public static Intent intent(Context context, TouchLayout layout) {
        return new Intent(context, LayoutEditorActivity.class).putExtra(EXTRA_LAYOUT, layout.id);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LayoutStore store = LayoutStore.get(this);
        TouchLayout layout = store.library().findLayout(getIntent().getStringExtra(EXTRA_LAYOUT));
        if (layout == null) {
            finish();
            return;
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);

        SharedPreferences preferences = getPreferences(MODE_PRIVATE);
        if (preferences.contains(PREF_UPRIGHT)) {
            setUpright(preferences.getBoolean(PREF_UPRIGHT, false));
        }
        editor = new LayoutEditorView(this, store, layout, false, this);
        setContentView(editor);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                editor.onBackPressed();
            }
        });
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            // The same area that the stream uses
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }

    @Override
    public boolean canCapture() {
        return true;
    }

    @Override
    public void captureScreen(Ui.OnValue<Bitmap> onCaptured) {
        this.onCaptured = onCaptured;
        Toast.makeText(this, R.string.touch_choose_screenshot, Toast.LENGTH_LONG).show();
        screenshotFile.launch(new String[]{"image/*"});
    }

    private Bitmap openScreenshot(Uri file) {
        try (InputStream in = getContentResolver().openInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[16384];
            for (int count = in.read(buffer); count >= 0; count = in.read(buffer)) {
                out.write(buffer, 0, count);
                if (out.size() > MAX_SCREENSHOT_BYTES) {
                    throw new IOException("File is too large");
                }
            }
            Bitmap screenshot = IconLibrary.decode(out.toByteArray(), 4096);
            editor.setBackgroundPicture(screenshot);
            return screenshot;
        } catch (IOException | RuntimeException e) {
            LimeLog.warning("Unable to open the screenshot: " + e);
            return null;
        }
    }

    @Override
    public boolean canImport() {
        return true;
    }

    @Override
    public void importPictures(Runnable onImported) {
        this.onImported = onImported;
        pictureFiles.launch(PictureImporter.TYPES);
    }

    private void startImport(List<Uri> files) {
        PictureImporter.start(this, files, count -> {
            Toast.makeText(this, getString(R.string.touch_imported_pictures, count), Toast.LENGTH_LONG).show();
            if (onImported != null && !isFinishing()) {
                onImported.run();
            }
        });
    }

    @Override
    public void closeEditor() {
        finish();
    }

    @Override
    public Point screenSize() {
        Point size = new Point();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowMetrics screen = getWindowManager().getMaximumWindowMetrics();
            Insets camera = screen.getWindowInsets().getInsets(WindowInsets.Type.displayCutout());
            size.set(screen.getBounds().width() - camera.left - camera.right,
                    screen.getBounds().height() - camera.top - camera.bottom);
        } else {
            getWindowManager().getDefaultDisplay().getRealSize(size);
        }
        return new Point(Math.max(size.x, size.y), Math.min(size.x, size.y));
    }

    @Override
    public void turnScreen() {
        boolean upright = getResources().getConfiguration().orientation != Configuration.ORIENTATION_PORTRAIT;
        getPreferences(MODE_PRIVATE).edit().putBoolean(PREF_UPRIGHT, upright).apply();
        setUpright(upright);
    }

    private void setUpright(boolean upright) {
        setRequestedOrientation(upright ? ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
                : ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE);
    }
}
