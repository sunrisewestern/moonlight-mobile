package com.limelight.preferences;

import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.view.Display;
import android.view.MenuItem;
import android.view.View;
import android.view.WindowInsets;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.widget.Toolbar;
import androidx.fragment.app.Fragment;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceScreen;

import com.limelight.R;
import com.limelight.ai.AiFragment;
import com.limelight.backup.BackupFragment;
import com.limelight.ui.LocalizedActivity;
import com.limelight.utils.ServerHelper;
import com.limelight.utils.UiHelper;

/**
 * Shows the pages of the settings and one of them: next to each other on wide screens, else one after
 * the other.
 */
public abstract class SettingsActivity extends LocalizedActivity
        implements SettingsFragment.Host, PreferenceFragmentCompat.OnPreferenceStartScreenCallback {
    private static final String STATE_PAGE = "page";
    private static final String STATE_OPENED = "opened";
    private static final String FIRST_PAGE = "page_video";
    /** Pages that are not made of the usual settings. */
    static final String[] OTHER_PAGES = {"page_ai", "page_backup"};
    private static final int TWO_PANES_DP = 600;

    /** The page on the right side. */
    private String page = FIRST_PAGE;
    /** If the user has opened the page. On narrow screens it covers the list of pages then. */
    private boolean opened;
    private int displayPixels;
    private final OnBackPressedCallback closePage = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            opened = false;
            showPanes();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        setSupportActionBar((Toolbar) findViewById(R.id.toolbar));
        ActionBar bar = getSupportActionBar();
        if (bar != null) {
            bar.setDisplayHomeAsUpEnabled(true);
        }
        getOnBackPressedDispatcher().addCallback(this, closePage);
        displayPixels = countDisplayPixels();
        UiHelper.notifyNewRootView(this);
        if (savedInstanceState != null) {
            page = savedInstanceState.getString(STATE_PAGE, FIRST_PAGE);
            opened = savedInstanceState.getBoolean(STATE_OPENED);
        }
    }

    /** Has to be called at the end of onCreate, when {@link #editedPreferences()} is known. */
    protected final void showSettings(Bundle savedInstanceState) {
        if (savedInstanceState == null) {
            getSupportFragmentManager().beginTransaction()
                    .replace(R.id.settings_hub, new SettingsHubFragment())
                    .replace(R.id.stream_settings, SettingsFragment.page(page, null))
                    .commitNow();
        }
        showPanes();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle state) {
        super.onSaveInstanceState(state);
        state.putString(STATE_PAGE, page);
        state.putBoolean(STATE_OPENED, opened);
    }

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        // We have to use this hack on Android 9 because we don't have Display.getCutout()
        // which was added in Android 10.
        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.P) {
            // Insets can be null when the activity is recreated on screen rotation
            // https://stackoverflow.com/questions/61241255/windowinsets-getdisplaycutout-is-null-everywhere-except-within-onattachedtowindo
            WindowInsets insets = getWindow().getDecorView().getRootWindowInsets();
            if (insets != null && insets.getDisplayCutout() != null) {
                SettingsFragment.displayCutoutP = insets.getDisplayCutout();
                rebuildPages();
            }
        }
    }

    private int countDisplayPixels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return 0;
        }
        Display.Mode mode = ServerHelper.getActiveDisplay(this, PreferenceConfiguration.readPreferences(this)).getMode();
        return mode.getPhysicalWidth() * mode.getPhysicalHeight();
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        showPanes();
        // If the display's physical pixel count has changed, we consider that it's a new display
        // and we should reload our settings (which include display-dependent values).
        //
        // NB: We aren't using displayId here because that stays the same (DEFAULT_DISPLAY) when
        // switching between screens on a foldable device.
        int pixels = countDisplayPixels();
        if (pixels != displayPixels) {
            displayPixels = pixels;
            rebuildPages();
        }
    }

    private void rebuildPages() {
        for (Fragment fragment : getSupportFragmentManager().getFragments()) {
            if (fragment instanceof SettingsFragment) {
                ((SettingsFragment) fragment).rebuild();
            }
        }
    }

    // Panes

    private boolean hasTwoPanes() {
        return getResources().getConfiguration().screenWidthDp >= TWO_PANES_DP;
    }

    private void showPanes() {
        boolean both = hasTwoPanes();
        findViewById(R.id.settings_hub).setVisibility(both || !opened ? View.VISIBLE : View.GONE);
        findViewById(R.id.settings_divider).setVisibility(both ? View.VISIBLE : View.GONE);
        findViewById(R.id.stream_settings).setVisibility(both || opened ? View.VISIBLE : View.GONE);
        closePage.setEnabled(opened && !both);

        Fragment hub = getSupportFragmentManager().findFragmentById(R.id.settings_hub);
        CharSequence pageTitle = null;
        if (hub instanceof SettingsHubFragment) {
            ((SettingsHubFragment) hub).select(both ? page : null);
            pageTitle = ((SettingsHubFragment) hub).titleOf(page);
        }
        ActionBar bar = getSupportActionBar();
        if (bar != null) {
            bar.setTitle(opened && !both && pageTitle != null ? pageTitle : settingsTitle());
            bar.setSubtitle(opened && !both ? null : settingsSubtitle());
        }
    }

    /** Updates the title of the window. */
    protected final void showTitle() {
        showPanes();
    }

    protected CharSequence settingsTitle() {
        return getString(R.string.title_settings_screen);
    }

    @Nullable
    protected CharSequence settingsSubtitle() {
        return null;
    }

    @Nullable
    @Override
    public SharedPreferences editedPreferences() {
        return null;
    }

    @Override
    public boolean onPreferenceStartScreen(@NonNull PreferenceFragmentCompat caller, @NonNull PreferenceScreen screen) {
        openPage(screen.getKey(), null);
        return true;
    }

    private static Fragment createPage(String page, @Nullable String setting) {
        switch (page) {
            case "page_ai":
                return new AiFragment();
            case "page_backup":
                return new BackupFragment();
            default:
                return SettingsFragment.page(page, setting);
        }
    }

    @Override
    public void openPage(String page, @Nullable String setting) {
        opened = true;
        Fragment current = getSupportFragmentManager().findFragmentById(R.id.stream_settings);
        if (page.equals(this.page) && setting != null && current instanceof SettingsFragment) {
            showPanes();
            ((SettingsFragment) current).pointTo(setting);
            return;
        }
        this.page = page;
        getSupportFragmentManager().beginTransaction()
                .replace(R.id.stream_settings, createPage(page, setting))
                .commit();
        showPanes();
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            if (closePage.isEnabled()) {
                closePage.handleOnBackPressed();
            } else {
                finish();
            }
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}
