package com.limelight.preferences;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.drawable.ColorDrawable;
import android.media.MediaCodecInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;
import android.os.Vibrator;
import android.text.InputFilter;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.DisplayMetrics;
import android.util.Range;
import android.util.TypedValue;
import android.view.Display;
import android.view.DisplayCutout;
import android.view.View;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;
import androidx.fragment.app.DialogFragment;
import androidx.preference.CheckBoxPreference;
import androidx.preference.EditTextPreference;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceManager;
import androidx.preference.PreferenceScreen;
import androidx.recyclerview.widget.RecyclerView;

import com.google.gson.Gson;
import com.limelight.BuildConfig;
import com.limelight.DebugInfoActivity;
import com.limelight.GameMenu;
import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.binding.input.virtual_controller.keyboard.KeyBoardControllerConfigurationLoader;
import com.limelight.binding.video.MediaCodecHelper;
import com.limelight.touchlayout.LayoutsActivity;
import com.limelight.utils.Dialog;
import com.limelight.utils.FileUriUtils;
import com.limelight.utils.PerformanceDataTracker;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** One page of the settings, or the list of all pages if there is no root key. */
public class SettingsFragment extends PreferenceFragmentCompat
        implements SharedPreferences.OnSharedPreferenceChangeListener {
    /** Implemented by the activity. */
    public interface Host {
        /** The settings that are edited, or null for those of the app. */
        @Nullable
        SharedPreferences editedPreferences();

        /** Opens a page and points to one of its settings if there is a key. */
        void openPage(String page, @Nullable String setting);
    }

    private static final String ARG_SETTING = "setting";
    /** These belong to the app or cannot be different in each profile. */
    private static final String[] NOT_IN_PROFILES = {"option_touch_layouts", "option_reset_osc_preference",
            "option_reset_osc", "import_keyboard_file", "export_keyboard_file", "import_special_button_file",
            "option_help_custom_keys", "page_about", "page_ai", "page_backup"};

    // HACK for Android 9
    static DisplayCutout displayCutoutP;

    private final ActivityResultLauncher<String[]> keyboardFile = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), this::importKeyboard);
    private final ActivityResultLauncher<String[]> specialKeysFile = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), this::importSpecialKeys);

    private String page;
    private int nativeResolutionStartIndex;
    private boolean nativeFramerateShown;
    /** The settings when the user has left this screen. */
    private Map<String, ?> settingsBefore;
    private final Map<Preference, CharSequence> titles = new HashMap<>();

    static SettingsFragment page(String page, @Nullable String setting) {
        SettingsFragment fragment = new SettingsFragment();
        Bundle arguments = new Bundle();
        arguments.putString(ARG_PREFERENCE_ROOT, page);
        arguments.putString(ARG_SETTING, setting);
        fragment.setArguments(arguments);
        return fragment;
    }

    Host host() {
        return (Host) requireActivity();
    }

    private boolean isProfile() {
        return host().editedPreferences() != null;
    }

    final SharedPreferences getPrefs() {
        SharedPreferences edited = host().editedPreferences();
        return edited != null ? edited : PreferenceManager.getDefaultSharedPreferences(requireContext());
    }

    @Override
    public void onCreatePreferences(@Nullable Bundle state, @Nullable String rootKey) {
        page = rootKey;
        if (isProfile()) {
            getPreferenceManager().setPreferenceDataStore(new SharedPreferencesDataStore(getPrefs()));
        }
        build();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        super.onViewCreated(view, state);
        String setting = getArguments() == null ? null : getArguments().getString(ARG_SETTING);
        if (setting != null && state == null) {
            pointTo(setting);
        }
    }

    @Override
    public void onStart() {
        super.onStart();
        // Something else can have changed the settings, for example restoring a backup
        if (settingsBefore != null && !settingsBefore.equals(getPrefs().getAll())) {
            build();
        }
        getPrefs().registerOnSharedPreferenceChangeListener(this);
    }

    @Override
    public void onStop() {
        super.onStop();
        getPrefs().unregisterOnSharedPreferenceChangeListener(this);
        settingsBefore = new HashMap<>(getPrefs().getAll());
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences preferences, @Nullable String key) {
        if (isAdded()) {
            showValues();
            markChanges();
        }
    }

    /** Creates the page anew when options of a setting have changed. */
    final void rebuild() {
        View view = getView();
        if (view != null) {
            // The change that is the reason for this has to be saved first
            view.post(() -> {
                if (isAdded()) {
                    RecyclerView.LayoutManager manager = getListView().getLayoutManager();
                    Parcelable position = manager == null ? null : manager.onSaveInstanceState();
                    build();
                    view.post(() -> {
                        if (manager != null && position != null) {
                            manager.onRestoreInstanceState(position);
                        }
                    });
                }
            });
        }
    }

    /** All pages are always created, because they are defined together. Then this one is shown. */
    private void build() {
        setPreferenceScreen(null);
        titles.clear();
        addPreferencesFromResource(R.xml.preferences);
        PreferenceConfiguration config = PreferenceConfiguration.readPreferences(requireContext(), getPrefs());
        removeUnsupported();
        addResolutionsAndFrameRates(config);
        addListeners();
        addValues(getPreferenceScreen());
        if (isProfile()) {
            for (String key : NOT_IN_PROFILES) {
                remove(key);
            }
        }
        rememberTitles(getPreferenceScreen());
        markChanges();
        onAllPagesCreated(getPreferenceScreen());
        Preference root = page == null ? null : findPreference(page);
        if (root instanceof PreferenceScreen) {
            setPreferenceScreen((PreferenceScreen) root);
        }
        showValues();
    }

    /** Called before the other pages are removed. */
    void onAllPagesCreated(PreferenceScreen pages) {
    }

    // Settings that depend on the device

    private void remove(String... keys) {
        for (String key : keys) {
            Preference preference = findPreference(key);
            if (preference != null && preference.getParent() != null) {
                PreferenceGroup group = preference.getParent();
                group.removePreference(preference);
                if (group.getPreferenceCount() == 0 && !(group instanceof PreferenceScreen) && group.getParent() != null) {
                    group.getParent().removePreference(group);
                }
            }
        }
    }

    private void removeUnsupported() {
        PackageManager features = requireContext().getPackageManager();
        if (!features.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)) {
            remove("page_touch");
        }
        // Remote desktop mouse mode needs pointer capture. NVIDIA SHIELD devices support raw mouse input with it.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || features.hasSystemFeature("com.nvidia.feature.shield")) {
            remove("checkbox_absolute_mouse_mode");
        }
        // Support for motion, LED, battery, and other extensions were introduced in S.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            remove("checkbox_gamepad_motion_sensors");
        }
        if (!features.hasSystemFeature(PackageManager.FEATURE_SENSOR_ACCELEROMETER)
                && !features.hasSystemFeature(PackageManager.FEATURE_SENSOR_GYROSCOPE)) {
            remove("checkbox_force_device_motion", "checkbox_gamepad_motion_fallback");
        }
        if (!features.hasSystemFeature(PackageManager.FEATURE_USB_HOST)) {
            remove("checkbox_usb_bind_all", "checkbox_usb_driver");
        }
        // Not available on some low RAM devices, and on Fire OS it violates the Amazon App Store guidelines
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                || !features.hasSystemFeature("android.software.picture_in_picture")
                || features.hasSystemFeature("com.amazon.software.fireos")) {
            remove("checkbox_enable_pip");
        }
        Vibrator vibrator = (Vibrator) requireContext().getSystemService(Context.VIBRATOR_SERVICE);
        if (!vibrator.hasVibrator()) {
            remove("checkbox_vibrate_fallback", "seekbar_vibrate_fallback_strength", "checkbox_vibrate_osc",
                    "checkbox_vibrate_keyboard", "checkbox_enable_device_rumble");
        } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !vibrator.hasAmplitudeControl()) {
            remove("seekbar_vibrate_fallback_strength");
        }

        if (!hasHdr10()) {
            LimeLog.info("Excluding HDR toggle based on display capabilities");
            remove("checkbox_enable_hdr");
        } else if (PreferenceConfiguration.isShieldAtvFirmwareWithBrokenHdr()) {
            LimeLog.info("Disabling HDR toggle on old broken SHIELD TV firmware");
            CheckBoxPreference hdr = Objects.requireNonNull(findPreference("checkbox_enable_hdr"));
            hdr.setEnabled(false);
            hdr.setChecked(false);
            hdr.setSummary(R.string.summary_enable_hdr_shield);
        }
    }

    private Display display() {
        return requireActivity().getWindowManager().getDefaultDisplay();
    }

    private boolean hasHdr10() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            // This is null on Lenovo Mirage Solo (vega), Android 8.0
            Display.HdrCapabilities capabilities = display().getHdrCapabilities();
            if (capabilities != null) {
                for (int type : capabilities.getSupportedHdrTypes()) {
                    if (type == Display.HdrCapabilities.HDR_TYPE_HDR10) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    // Resolutions and frame rates

    private ListPreference list(String key) {
        return Objects.requireNonNull(findPreference(key));
    }

    private static boolean hasValue(ListPreference list, String value) {
        for (CharSequence existing : list.getEntryValues()) {
            if (value.contentEquals(existing)) {
                return true;
            }
        }
        return false;
    }

    private static void append(ListPreference list, String name, String value) {
        CharSequence[] names = Arrays.copyOf(list.getEntries(), list.getEntries().length + 1);
        CharSequence[] values = Arrays.copyOf(list.getEntryValues(), list.getEntryValues().length + 1);
        names[names.length - 1] = name;
        values[values.length - 1] = value;
        list.setEntries(names);
        list.setEntryValues(values);
    }

    private void addResolution(int width, int height, boolean insetsRemoved, boolean custom) {
        if (PreferenceConfiguration.isSquarishScreen(width, height)) {
            addResolution(height, width, insetsRemoved, custom, getString(R.string.resolution_prefix_native_portrait));
            addResolution(width, height, insetsRemoved, custom, getString(R.string.resolution_prefix_native_landscape));
        } else {
            addResolution(width, height, insetsRemoved, custom, "");
        }
    }

    private void addResolution(int width, int height, boolean insetsRemoved, boolean custom, String orientation) {
        ListPreference list = list(PreferenceConfiguration.RESOLUTION_PREF_STRING);
        String value = width + "x" + height;
        if (hasValue(list, value)) {
            return;
        }
        nativeResolutionStartIndex = Math.min(nativeResolutionStartIndex, list.getEntryValues().length);
        String name = getString(insetsRemoved ? R.string.resolution_prefix_native_fullscreen
                : custom ? R.string.resolution_prefix_custom : R.string.resolution_prefix_native);
        append(list, name + (orientation.isEmpty() ? "" : " " + orientation) + " (" + value + ")", value);
    }

    private void addFrameRate(float frameRate, boolean custom) {
        String value = custom ? Float.toString(frameRate) : Integer.toString(Math.round(frameRate));
        ListPreference list = list(PreferenceConfiguration.FPS_PREF_STRING);
        nativeFramerateShown = false;
        if (Math.round(frameRate) == 0 || hasValue(list, value)) {
            return;
        }
        append(list, getString(custom ? R.string.resolution_prefix_custom : R.string.resolution_prefix_native)
                + " (" + value + " " + getString(R.string.fps_suffix_fps) + ")", value);
        nativeFramerateShown = true;
    }

    /** Removes an option that the device does not support. If it was chosen, the next best one is used. */
    private void removeOption(String key, String option, String replacement) {
        ListPreference list = list(key);
        if (!hasValue(list, option)) {
            return;
        }
        int removed = Arrays.asList(list.getEntryValues()).indexOf(option);
        CharSequence[] names = new CharSequence[list.getEntries().length - 1];
        CharSequence[] values = new CharSequence[names.length];
        for (int i = 0; i < names.length; i++) {
            names[i] = list.getEntries()[i < removed ? i : i + 1];
            values[i] = list.getEntryValues()[i < removed ? i : i + 1];
        }
        if (option.equalsIgnoreCase(list.getValue())) {
            list.setValue(replacement);
            resetBitrate(null, null);
        }
        list.setEntries(names);
        list.setEntryValues(values);
    }

    private void addResolutionsAndFrameRates(PreferenceConfiguration config) {
        nativeResolutionStartIndex = Integer.MAX_VALUE;
        String[] resolution = config.customResolution == null ? new String[0] : config.customResolution.split("x");
        if (resolution.length == 2) {
            try {
                addResolution(Integer.parseInt(resolution[0]), Integer.parseInt(resolution[1]), false, true);
            } catch (NumberFormatException e) {
                LimeLog.warning("Ignoring the custom resolution: " + e);
            }
        }
        if (!TextUtils.isEmpty(config.customRefreshRate)) {
            try {
                float refreshRate = Float.parseFloat(config.customRefreshRate);
                if (refreshRate > 0) {
                    addFrameRate(refreshRate, true);
                }
            } catch (NumberFormatException e) {
                getPrefs().edit().remove(PreferenceConfiguration.CUSTOM_REFRESH_RATE_PREF_STRING).apply();
            }
        }

        Display display = display();
        float maxSupportedFps = display.getRefreshRate();
        DisplayMetrics metrics = new DisplayMetrics();
        display.getRealMetrics(metrics);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            // Add a native resolution with any insets included for users that don't want content
            // behind the notch of their display
            boolean hasInsets = false;
            DisplayCutout cutout = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ? display.getCutout()
                    : Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ? displayCutoutP : null;
            if (cutout != null) {
                int widthInsets = cutout.getSafeInsetLeft() + cutout.getSafeInsetRight();
                int heightInsets = cutout.getSafeInsetBottom() + cutout.getSafeInsetTop();
                if (widthInsets != 0 || heightInsets != 0) {
                    int width = metrics.widthPixels - widthInsets;
                    int height = metrics.heightPixels - heightInsets;
                    addResolution(Math.max(width, height), Math.min(width, height), false, false);
                    hasInsets = true;
                }
            }

            // Always allow resolutions that are smaller or equal to the active display resolution,
            // because decoders can report total nonsense to us. For example, a p201 device reports
            // a supported width range of 64 - 384 for AVC and 64 - 544 for HEVC.
            int maxWidth = 0;
            for (Display.Mode mode : display.getSupportedModes()) {
                // Some devices report their dimensions in the portrait orientation
                int width = Math.max(mode.getPhysicalWidth(), mode.getPhysicalHeight());
                int height = Math.min(mode.getPhysicalWidth(), mode.getPhysicalHeight());
                // Some TVs report strange values here, so let's avoid native resolutions on a TV
                // unless they report greater than 4K resolutions.
                if (!requireContext().getPackageManager().hasSystemFeature(PackageManager.FEATURE_TELEVISION)
                        || width > 3840 || height > 2160) {
                    addResolution(width, height, hasInsets, false);
                }
                maxWidth = Math.max(maxWidth, width >= 3840 || height >= 2160 ? 3840
                        : width >= 2560 || height >= 1440 ? 2560
                        : width >= 1920 || height >= 1080 ? 1920 : 0);
                maxSupportedFps = Math.max(maxSupportedFps, mode.getRefreshRate());
            }

            // This must be called to do runtime initialization before calling functions that evaluate
            // decoder lists.
            MediaCodecHelper.initialize(requireContext(), GlPreferences.readPreferences(requireContext()).glRenderer);
            maxWidth = maxDecodedWidth("video/avc", maxWidth);
            maxWidth = maxDecodedWidth("video/hevc", maxWidth);
            LimeLog.info("Maximum resolution slot: " + maxWidth);
            if (maxWidth != 0) { // Never remove 720p
                if (maxWidth < 3840) {
                    removeOption(PreferenceConfiguration.RESOLUTION_PREF_STRING, PreferenceConfiguration.RES_4K, PreferenceConfiguration.RES_1440P);
                }
                if (maxWidth < 2560) {
                    removeOption(PreferenceConfiguration.RESOLUTION_PREF_STRING, PreferenceConfiguration.RES_1440P, PreferenceConfiguration.RES_1080P);
                }
                if (maxWidth < 1920) {
                    removeOption(PreferenceConfiguration.RESOLUTION_PREF_STRING, PreferenceConfiguration.RES_1080P, PreferenceConfiguration.RES_720P);
                }
            }
        } else {
            addResolution(Math.max(metrics.widthPixels, metrics.heightPixels),
                    Math.min(metrics.widthPixels, metrics.heightPixels), false, false);
        }

        if (!config.unlockFps) { // Never remove 30 FPS or 60 FPS
            // We give some extra room in case the FPS is rounded down
            if (maxSupportedFps < 118) {
                removeOption(PreferenceConfiguration.FPS_PREF_STRING, "120", "90");
            }
            if (maxSupportedFps < 88) {
                removeOption(PreferenceConfiguration.FPS_PREF_STRING, "90", "60");
            }
        }
        addFrameRate(maxSupportedFps, false);
    }

    private static int maxDecodedWidth(String type, int maxWidth) {
        MediaCodecInfo decoder = MediaCodecHelper.findProbableSafeDecoder(type, -1);
        if (decoder == null) {
            return maxWidth;
        }
        Range<Integer> widths = decoder.getCapabilitiesForType(type).getVideoCapabilities().getSupportedWidths();
        LimeLog.info(type + " supported width range: " + widths);
        // If 720p is not reported as supported, ignore all results from this API
        return !widths.contains(1280) ? maxWidth
                : Math.max(maxWidth, widths.contains(3840) ? 3840 : widths.contains(1920) ? 1920 : 1280);
    }

    private void resetBitrate(@Nullable String resolution, @Nullable String fps) {
        SharedPreferences prefs = getPrefs();
        if (resolution == null) {
            resolution = prefs.getString(PreferenceConfiguration.RESOLUTION_PREF_STRING, PreferenceConfiguration.DEFAULT_RESOLUTION);
        }
        if (fps == null) {
            fps = prefs.getString(PreferenceConfiguration.FPS_PREF_STRING, PreferenceConfiguration.DEFAULT_FPS);
        }
        prefs.edit().putInt(PreferenceConfiguration.BITRATE_PREF_STRING,
                PreferenceConfiguration.getDefaultBitrate(resolution, fps)).apply();
    }

    // Reactions

    private void onChange(String key, Preference.OnPreferenceChangeListener listener) {
        Preference preference = findPreference(key);
        if (preference != null) {
            preference.setOnPreferenceChangeListener(listener);
        }
    }

    private void onClick(String key, Runnable action) {
        Preference preference = findPreference(key);
        if (preference != null) {
            preference.setOnPreferenceClickListener(p -> {
                action.run();
                return true;
            });
        }
    }

    private void toast(int text) {
        Toast.makeText(requireContext(), text, Toast.LENGTH_SHORT).show();
    }

    private void addListeners() {
        onChange(PreferenceConfiguration.LANGUAGE_PREF_STRING, (preference, value) -> {
            requireView().post(() -> requireActivity().recreate());
            return true;
        });
        onChange(PreferenceConfiguration.UNLOCK_FPS_STRING, (preference, value) -> {
            rebuild();
            return true;
        });
        // The bitrate is adjusted to the resolution and the frame rate
        onChange(PreferenceConfiguration.RESOLUTION_PREF_STRING, (preference, value) -> {
            int index = Arrays.asList(((ListPreference) preference).getEntryValues()).indexOf((String) value);
            if (index < 0 || index >= nativeResolutionStartIndex) {
                Dialog.displayDialog(getActivity(), getString(R.string.title_native_res_dialog),
                        getString(R.string.text_native_res_dialog), false);
            }
            resetBitrate((String) value, null);
            return true;
        });
        onChange(PreferenceConfiguration.FPS_PREF_STRING, (preference, value) -> {
            CharSequence[] values = ((ListPreference) preference).getEntryValues();
            if (nativeFramerateShown && values[values.length - 1].toString().equals(value)) {
                Dialog.displayDialog(getActivity(), getString(R.string.title_native_fps_dialog),
                        getString(R.string.text_native_res_dialog), false);
            }
            resetBitrate(null, (String) value);
            return true;
        });
        onChange("checkbox_enable_perf_logging", (preference, value) -> {
            if (!(Boolean) value) {
                new PerformanceDataTracker().clearLogs(preference.getContext());
            }
            return true;
        });
        for (String page : SettingsActivity.OTHER_PAGES) {
            onClick(page, () -> host().openPage(page, null));
        }
        onClick("option_touch_layouts", () -> startActivity(new Intent(getActivity(), LayoutsActivity.class)));
        onClick("import_keyboard_file", () -> keyboardFile.launch(new String[]{"application/json"}));
        onClick("import_special_button_file", () -> specialKeysFile.launch(new String[]{"application/json"}));
        onClick("export_keyboard_file", this::exportKeyboard);
        onClick("share_performance_logs", this::sharePerformanceLogs);
        onClick("pref_debug_info", () -> startActivity(new Intent(getActivity(), DebugInfoActivity.class)));
        addCustomValues();
    }

    private void addCustomValues() {
        editText(PreferenceConfiguration.CUSTOM_BITRATE_PREF_STRING, InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL, 5, value -> {
            getPrefs().edit().putInt(PreferenceConfiguration.BITRATE_PREF_STRING, (int) (Float.parseFloat(value) * 1000)).apply();
            toast(R.string.pref_set_success);
            return value;
        });
        editText(PreferenceConfiguration.CUSTOM_RESOLUTION_PREF_STRING, InputType.TYPE_CLASS_TEXT, 11, value -> {
            String[] segments = value.toLowerCase(Locale.ROOT).split("[x×*]");
            if (segments.length != 2) {
                throw new NumberFormatException(value);
            }
            int width = Integer.parseInt(segments[0].trim());
            int height = Integer.parseInt(segments[1].trim());
            if (width <= 0 || height <= 0) {
                throw new NumberFormatException(value);
            }
            rebuild();
            return width + "x" + height;
        });
        editText(PreferenceConfiguration.CUSTOM_REFRESH_RATE_PREF_STRING, InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL, 7, value -> {
            float refreshRate = Float.parseFloat(value);
            if (refreshRate <= 0) {
                throw new NumberFormatException(value);
            }
            rebuild();
            return String.format(Locale.ROOT, "%.3f", refreshRate).replaceAll("0+$", "").replaceAll("\\.$", "");
        });
    }

    private interface Parser {
        /** Returns the value in its usual form. */
        String parse(String value) throws NumberFormatException;
    }

    private void editText(String key, int inputType, int maxLength, Parser parser) {
        EditTextPreference preference = findPreference(key);
        if (preference == null) {
            return;
        }
        preference.setOnBindEditTextListener(input -> {
            input.setInputType(inputType);
            input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(maxLength)});
        });
        preference.setOnPreferenceChangeListener((p, value) -> {
            String text = ((String) value).trim();
            if (text.isEmpty()) {
                toast(R.string.pref_enter_value_0_9999);
                return false;
            }
            try {
                preference.setText(parser.parse(text));
            } catch (NumberFormatException e) {
                toast(R.string.pref_error_occurred);
            }
            return false; // the usual form of the value has been saved already
        });
    }

    @Override
    public void onDisplayPreferenceDialog(@NonNull Preference preference) {
        DialogFragment dialog;
        if (preference instanceof ConfirmDeleteOscPreference) {
            dialog = ConfirmDeleteOscPreference.DialogFragmentCompat.newInstance(preference.getKey());
        } else if (preference instanceof ConfirmDeleteKeyboardPreference) {
            dialog = ConfirmDeleteKeyboardPreference.DialogFragmentCompat.newInstance(preference.getKey());
        } else {
            super.onDisplayPreferenceDialog(preference);
            return;
        }
        dialog.setTargetFragment(this, 0);
        dialog.show(getParentFragmentManager(), null);
    }

    // Values and changes

    /** Shows the current value above the description of settings that are not switches. */
    private void addValues(PreferenceGroup group) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference preference = group.getPreference(i);
            if (preference instanceof PreferenceGroup) {
                addValues((PreferenceGroup) preference);
            } else if (preference instanceof ListPreference || preference instanceof EditTextPreference
                    || preference instanceof SeekBarPreference) {
                CharSequence description = preference.getSummary();
                preference.setSummaryProvider(p -> {
                    SpannableStringBuilder text = new SpannableStringBuilder(valueOf(p));
                    text.setSpan(new ForegroundColorSpan(accentColor()), 0, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    return TextUtils.isEmpty(description) ? text : text.append('\n').append(description);
                });
            }
        }
    }

    private String valueOf(Preference preference) {
        CharSequence value = preference instanceof ListPreference ? ((ListPreference) preference).getEntry()
                : preference instanceof EditTextPreference ? ((EditTextPreference) preference).getText()
                : ((SeekBarPreference) preference).getValueText();
        return TextUtils.isEmpty(value) ? getString(R.string.settings_not_set) : value.toString();
    }

    private int accentColor() {
        TypedValue color = new TypedValue();
        requireContext().getTheme().resolveAttribute(androidx.appcompat.R.attr.colorAccent, color, true);
        return color.data;
    }

    /** Updates what depends on other settings. */
    void showValues() {
        SeekBarPreference bitrate = findPreference(PreferenceConfiguration.BITRATE_PREF_STRING);
        if (bitrate != null) {
            bitrate.refresh();
        }
    }

    /** Rows that need less space than those of the library, so that more settings are visible at once. */
    public static void useLayout(Preference preference) {
        preference.setLayoutResource(preference instanceof PreferenceCategory ? R.layout.settings_category : R.layout.settings_row);
        preference.setSingleLineTitle(false);
    }

    private void rememberTitles(PreferenceGroup group) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference preference = group.getPreference(i);
            useLayout(preference);
            titles.put(preference, preference.getTitle());
            if (preference instanceof PreferenceGroup) {
                rememberTitles((PreferenceGroup) preference);
            }
        }
    }

    /** Settings of a profile that are not the same as in the app get a star, and so do their pages. */
    private void markChanges() {
        if (!isProfile()) {
            return;
        }
        Map<String, ?> app = PreferenceManager.getDefaultSharedPreferences(requireContext()).getAll();
        Map<String, ?> profile = getPrefs().getAll();
        for (Map.Entry<Preference, CharSequence> entry : titles.entrySet()) {
            Preference preference = entry.getKey();
            boolean changed = preference instanceof PreferenceScreen ? hasChanges((PreferenceGroup) preference, app, profile)
                    : isChanged(preference, app, profile);
            preference.setTitle(changed ? "*" + entry.getValue() : entry.getValue());
        }
    }

    private static boolean isChanged(Preference preference, Map<String, ?> app, Map<String, ?> profile) {
        String key = preference.getKey();
        return key != null && app.containsKey(key) && !isSame(app.get(key), profile.get(key));
    }

    /** The file with the profiles only knows one type of numbers. */
    private static boolean isSame(Object a, Object b) {
        return a instanceof Number && b instanceof Number ? ((Number) a).doubleValue() == ((Number) b).doubleValue()
                : Objects.equals(a, b);
    }

    private static boolean hasChanges(PreferenceGroup group, Map<String, ?> app, Map<String, ?> profile) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference preference = group.getPreference(i);
            if (preference instanceof PreferenceGroup ? hasChanges((PreferenceGroup) preference, app, profile)
                    : isChanged(preference, app, profile)) {
                return true;
            }
        }
        return false;
    }

    /** Scrolls to a setting and lets it light up. */
    final void pointTo(String setting) {
        scrollToPreference(setting);
        requireView().postDelayed(() -> {
            RecyclerView list = getListView();
            if (list == null || !(list.getAdapter() instanceof PreferenceGroup.PreferencePositionCallback)) {
                return;
            }
            int position = ((PreferenceGroup.PreferencePositionCallback) list.getAdapter()).getPreferenceAdapterPosition(setting);
            RecyclerView.ViewHolder holder = position < 0 ? null : list.findViewHolderForAdapterPosition(position);
            if (holder != null) {
                View row = holder.itemView;
                ColorDrawable light = new ColorDrawable(accentColor());
                light.setBounds(0, 0, row.getWidth(), row.getHeight());
                row.getOverlay().add(light);
                android.animation.ValueAnimator fade = android.animation.ValueAnimator.ofInt(90, 0);
                fade.setDuration(1600);
                fade.addUpdateListener(animation -> light.setAlpha((Integer) animation.getAnimatedValue()));
                fade.addListener(new android.animation.AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(android.animation.Animator animation) {
                        row.getOverlay().remove(light);
                    }
                });
                fade.start();
            }
        }, 250);
    }

    // Files

    private void importKeyboard(Uri file) {
        if (file == null) {
            return;
        }
        try {
            String json = FileUriUtils.openUriForRead(requireContext(), file);
            if (TextUtils.isEmpty(json)) {
                toast(R.string.pref_empty_file);
                return;
            }
            JSONObject keys = new JSONObject(json);
            SharedPreferences.Editor editor = keyboardLayout().edit().clear();
            for (Iterator<String> names = keys.keys(); names.hasNext(); ) {
                String name = names.next();
                editor.putString(name, keys.getString(name));
            }
            editor.apply();
            toast(R.string.pref_import_success);
        } catch (JSONException | RuntimeException e) {
            LimeLog.warning("Unable to import a keyboard: " + e);
            toast(R.string.pref_error_occurred);
        }
    }

    private void importSpecialKeys(Uri file) {
        if (file == null) {
            return;
        }
        try {
            String json = FileUriUtils.openUriForRead(requireContext(), file);
            if (TextUtils.isEmpty(json)) {
                toast(R.string.pref_empty_file);
                return;
            }
            requireActivity().getSharedPreferences(GameMenu.PREF_NAME, Activity.MODE_PRIVATE).edit()
                    .putString(GameMenu.KEY_NAME, json).apply();
            toast(R.string.pref_import_success);
        } catch (RuntimeException e) {
            LimeLog.warning("Unable to import special keys: " + e);
            toast(R.string.pref_error_occurred);
        }
    }

    private String keyboardLayoutName() {
        return getPrefs().getString(KeyBoardControllerConfigurationLoader.OSC_PREFERENCE,
                KeyBoardControllerConfigurationLoader.OSC_PREFERENCE_VALUE);
    }

    private SharedPreferences keyboardLayout() {
        return requireActivity().getSharedPreferences(keyboardLayoutName(), Activity.MODE_PRIVATE);
    }

    private void exportKeyboard() {
        File directory = new File(requireActivity().getExternalCacheDir(), "export_settings");
        File file = new File(directory, keyboardLayoutName() + ".json");
        if ((!directory.exists() && !directory.mkdir())
                || !FileUriUtils.writerFileString(file, new Gson().toJson(keyboardLayout().getAll()))) {
            toast(R.string.pref_error_occurred);
            return;
        }
        Intent intent = new Intent(Intent.ACTION_SEND).setType("application/json")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .putExtra(Intent.EXTRA_STREAM, FileProvider.getUriForFile(requireActivity(),
                        BuildConfig.APPLICATION_ID + ".fileprovider", file));
        startActivity(Intent.createChooser(intent, getString(R.string.pref_save_keyboard_profile)));
    }

    private void sharePerformanceLogs() {
        Context context = requireContext();
        String logs = new PerformanceDataTracker().getLog(context);
        if (logs == null || logs.trim().isEmpty()) {
            toast(R.string.toast_no_logs);
            return;
        }
        try {
            File file = new File(context.getCacheDir(), "artemistics_logs.txt");
            try (FileOutputStream out = new FileOutputStream(file)) {
                out.write(logs.getBytes(StandardCharsets.UTF_8));
            }
            Intent intent = new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_EMAIL, new String[]{getString(R.string.email_recipient)})
                    .putExtra(Intent.EXTRA_SUBJECT, getString(R.string.email_subject))
                    .putExtra(Intent.EXTRA_TEXT, getString(R.string.email_prefix_message))
                    .putExtra(Intent.EXTRA_STREAM, FileProvider.getUriForFile(context,
                            context.getPackageName() + ".fileprovider", file))
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(intent, getString(R.string.email_chooser_title)));
        } catch (IOException e) {
            LimeLog.warning("Unable to write the log file: " + e);
            toast(R.string.pref_error_occurred);
        } catch (android.content.ActivityNotFoundException e) {
            toast(R.string.toast_no_email_clients);
        }
    }
}
