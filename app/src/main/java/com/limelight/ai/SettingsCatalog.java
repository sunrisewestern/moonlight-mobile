package com.limelight.ai;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.XmlResourceParser;

import androidx.annotation.Nullable;
import androidx.preference.PreferenceManager;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.profiles.ProfilesManager;
import com.limelight.profiles.SettingsProfile;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * All settings that the assistant can explain and change, read from the definition of the settings screen. It
 * does not know settings that are not there.
 */
final class SettingsCatalog {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";
    private static final String SEEKBAR = "http://schemas.moonlight-stream.com/apk/res/seekbar";
    private static final int MAX_SUMMARY = 110;
    /** The language is changed together with the screen that shows it. */
    private static final Set<String> LEFT_OUT = new HashSet<>(Arrays.asList("list_languages"));

    private enum Kind { SWITCH, CHOICE, NUMBER, TEXT }

    private static final class Setting {
        String key;
        String title;
        String summary;
        String dependency;
        Kind kind;
        Object usual;
        /** Values with their names. */
        final Map<String, String> options = new LinkedHashMap<>();
        int min, max, divisor;
        String unit;

        private String show(Context context, Object value) {
            switch (kind) {
                case SWITCH:
                    return context.getString((Boolean) value ? R.string.ai_on : R.string.ai_off);
                case CHOICE:
                    String name = options.get(String.valueOf(value));
                    return name == null ? String.valueOf(value) : name;
                case NUMBER:
                    int number = (Integer) value;
                    return (divisor == 1 ? String.valueOf(number) : String.valueOf(number / (float) divisor)) + " " + unit;
                default:
                    return String.valueOf(value);
            }
        }
    }

    /** What changes do. Nothing happens until {@link #apply}. */
    static final class Plan {
        final List<String> lines = new ArrayList<>();
        final List<String> problems = new ArrayList<>();
        private final Map<Setting, Object> values = new LinkedHashMap<>();
        private final Map<String, String> custom = new HashMap<>();
    }

    interface Undo {
        void undo();
    }

    private final Context context;
    private final List<Object> entries = new ArrayList<>(); // the names of pages and their settings
    private final Map<String, Setting> settings = new HashMap<>();

    SettingsCatalog(Context context) {
        this.context = context;
        try (XmlResourceParser parser = context.getResources().getXml(R.xml.preferences)) {
            for (int event = parser.next(); event != XmlPullParser.END_DOCUMENT; event = parser.next()) {
                if (event == XmlPullParser.START_TAG) {
                    add(parser);
                }
            }
        } catch (XmlPullParserException | IOException e) {
            LimeLog.warning("Unable to read the settings: " + e);
        }
    }

    private String text(XmlResourceParser parser, String name) {
        int resource = parser.getAttributeResourceValue(ANDROID, name, 0);
        String value = resource != 0 ? context.getString(resource) : parser.getAttributeValue(ANDROID, name);
        return value == null ? "" : value.replaceAll("\\s+", " ").trim();
    }

    private void add(XmlResourceParser parser) {
        String tag = parser.getName();
        tag = tag.substring(tag.lastIndexOf('.') + 1);
        if (tag.equals("PreferenceScreen") && parser.getAttributeValue(ANDROID, "key") != null) {
            entries.add(text(parser, "title"));
            return;
        }
        Kind kind = tag.endsWith("CheckBoxPreference") || tag.endsWith("CheckboxPreference") || tag.startsWith("SwitchPreference") ? Kind.SWITCH
                : tag.equals("ListPreference") ? Kind.CHOICE : tag.equals("SeekBarPreference") ? Kind.NUMBER
                : tag.equals("EditTextPreference") ? Kind.TEXT : null;
        Setting setting = new Setting();
        setting.key = parser.getAttributeValue(ANDROID, "key");
        if (kind == null || setting.key == null || LEFT_OUT.contains(setting.key)) {
            return;
        }
        setting.kind = kind;
        setting.title = text(parser, "title");
        setting.summary = text(parser, "summary");
        setting.dependency = parser.getAttributeValue(ANDROID, "dependency");
        switch (kind) {
            case SWITCH:
                setting.usual = parser.getAttributeBooleanValue(ANDROID, "defaultValue", false);
                break;
            case NUMBER:
                setting.min = parser.getAttributeIntValue(SEEKBAR, "min", 1);
                setting.max = parser.getAttributeIntValue(ANDROID, "max", 100);
                setting.divisor = parser.getAttributeIntValue(SEEKBAR, "divisor", 1);
                setting.unit = text(parser, "text");
                setting.usual = parser.getAttributeIntValue(ANDROID, "defaultValue", PreferenceConfiguration.getDefaultBitrate(context));
                break;
            case CHOICE:
                String[] names = context.getResources().getStringArray(parser.getAttributeResourceValue(ANDROID, "entries", 0));
                String[] values = context.getResources().getStringArray(parser.getAttributeResourceValue(ANDROID, "entryValues", 0));
                for (int i = 0; i < Math.min(names.length, values.length); i++) {
                    setting.options.put(values[i], names[i]);
                }
                setting.usual = text(parser, "defaultValue");
                break;
            default:
                setting.usual = "";
                break;
        }
        entries.add(setting);
        settings.put(setting.key, setting);
    }

    // Description

    /** One line for each setting. It does not depend on the current values. */
    String describe() {
        StringBuilder text = new StringBuilder();
        for (Object entry : entries) {
            if (!(entry instanceof Setting)) {
                text.append("\n[").append(entry).append("]\n");
                continue;
            }
            Setting setting = (Setting) entry;
            text.append(setting.key).append(" | ").append(setting.title).append(" | ");
            switch (setting.kind) {
                case SWITCH:
                    text.append("bool");
                    break;
                case NUMBER:
                    text.append("int ").append(setting.min).append("..").append(setting.max);
                    if (setting.divisor != 1) {
                        text.append(" (").append(setting.divisor).append(" = 1 ").append(setting.unit).append(')');
                    } else if (!setting.unit.isEmpty()) {
                        text.append(' ').append(setting.unit);
                    }
                    break;
                case CHOICE:
                    String separator = "";
                    for (Map.Entry<String, String> option : setting.options.entrySet()) {
                        text.append(separator).append('"').append(option.getKey()).append('"');
                        if (!option.getKey().equals(option.getValue())) {
                            text.append('=').append(option.getValue());
                        }
                        separator = ", ";
                    }
                    break;
                default:
                    text.append("text");
                    break;
            }
            if (setting.kind != Kind.TEXT) {
                text.append(" | default ").append(setting.usual);
            }
            if (setting.dependency != null) {
                text.append(" | needs ").append(setting.dependency);
            }
            if (!setting.summary.isEmpty() && !setting.summary.contains("%")) {
                text.append(" | ").append(setting.summary.length() > MAX_SUMMARY ? setting.summary.substring(0, MAX_SUMMARY) + "…" : setting.summary);
            }
            text.append('\n');
        }
        return text.toString();
    }

    /** The settings that are not at their default. */
    JsonObject changedValues() {
        JsonObject values = new JsonObject();
        for (Object entry : entries) {
            if (entry instanceof Setting) {
                Setting setting = (Setting) entry;
                Object value = valueOf(setting);
                if (setting.kind == Kind.NUMBER) {
                    if (!value.equals(setting.usual) || setting.divisor != 1) values.addProperty(setting.key, (Integer) value);
                } else if (!value.equals(setting.usual)) {
                    if (setting.kind == Kind.SWITCH) {
                        values.addProperty(setting.key, (Boolean) value);
                    } else {
                        values.addProperty(setting.key, (String) value);
                    }
                }
            }
        }
        return values;
    }

    /** What is in effect, including the active profile. */
    private Object valueOf(Setting setting) {
        SharedPreferences prefs = ProfilesManager.getInstance().getOverlayingSharedPreferences(context);
        try {
            switch (setting.kind) {
                case SWITCH:
                    return prefs.getBoolean(setting.key, (Boolean) setting.usual);
                case NUMBER:
                    return prefs.getInt(setting.key, (Integer) setting.usual);
                default:
                    return String.valueOf(prefs.getString(setting.key, (String) setting.usual));
            }
        } catch (ClassCastException e) {
            return setting.usual;
        }
    }

    // Changes

    Plan plan(JsonObject changes) {
        Plan plan = new Plan();
        for (Map.Entry<String, JsonElement> change : changes.entrySet()) {
            Setting setting = settings.get(change.getKey());
            Object value = setting == null || !change.getValue().isJsonPrimitive() ? null
                    : parse(plan, setting, change.getValue().getAsString().trim());
            if (setting == null) {
                plan.problems.add(context.getString(R.string.ai_problem_setting, change.getKey()));
            } else if (value == null) {
                plan.problems.add(context.getString(R.string.ai_problem_value, setting.title, change.getValue().toString()));
            } else {
                Object before = valueOf(setting);
                if (!value.equals(before)) {
                    plan.values.put(setting, value);
                    plan.lines.add(context.getString(R.string.ai_change_setting, setting.title,
                            setting.show(context, before), setting.show(context, value)));
                }
            }
        }
        return plan;
    }

    @Nullable
    private Object parse(Plan plan, Setting setting, String text) {
        switch (setting.kind) {
            case SWITCH:
                return text.equals("true") ? Boolean.TRUE : text.equals("false") ? Boolean.FALSE : null;
            case NUMBER:
                try {
                    long number = Math.round(Double.parseDouble(text));
                    return number < setting.min || number > setting.max ? null : (Object) (int) number;
                } catch (NumberFormatException e) {
                    return null;
                }
            case CHOICE:
                if (setting.options.containsKey(text)) {
                    return text;
                }
                // The settings screen offers these because of the custom value
                if (setting.key.equals(PreferenceConfiguration.RESOLUTION_PREF_STRING) && text.matches("[1-9]\\d{2,3}x[1-9]\\d{2,3}")) {
                    plan.custom.put(PreferenceConfiguration.CUSTOM_RESOLUTION_PREF_STRING, text);
                    return text;
                } else if (setting.key.equals(PreferenceConfiguration.FPS_PREF_STRING) && text.matches("[1-9]\\d{1,2}(\\.\\d{1,3})?")) {
                    String rate = text.contains(".") ? text.replaceAll("\\.?0+$", "") : text;
                    plan.custom.put(PreferenceConfiguration.CUSTOM_REFRESH_RATE_PREF_STRING, rate);
                    return rate;
                }
                return null;
            default:
                return text.length() > 40 ? null : text;
        }
    }

    /** Changes the settings of the app, or of the active profile where it has its own. */
    Undo apply(Plan plan) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        SettingsProfile profile = ProfilesManager.getInstance().getActive();
        Map<String, Object> newValues = new LinkedHashMap<>(plan.custom);
        for (Map.Entry<Setting, Object> entry : plan.values.entrySet()) {
            newValues.put(entry.getKey().key, entry.getValue());
        }
        Map<String, Object> oldValues = new LinkedHashMap<>();
        Map<String, ?> all = prefs.getAll();
        for (String key : newValues.keySet()) {
            boolean own = isIn(profile, key);
            oldValues.put(key, own ? profile.getOptions().get(key) : all.get(key));
        }
        write(prefs, profile, newValues);
        return () -> write(prefs, profile, oldValues);
    }

    private static boolean isIn(@Nullable SettingsProfile profile, String key) {
        return profile != null && profile.getOptions() != null && profile.getOptions().containsKey(key);
    }

    private void write(SharedPreferences prefs, @Nullable SettingsProfile profile, Map<String, Object> values) {
        SharedPreferences.Editor editor = prefs.edit();
        Map<String, Object> options = null;
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            Object value = entry.getValue();
            if (isIn(profile, entry.getKey())) {
                options = options == null ? new LinkedHashMap<>(profile.getOptions()) : options;
                options.put(entry.getKey(), value);
            } else if (value == null) {
                editor.remove(entry.getKey());
            } else if (value instanceof Boolean) {
                editor.putBoolean(entry.getKey(), (Boolean) value);
            } else if (value instanceof Integer) {
                editor.putInt(entry.getKey(), (Integer) value);
            } else {
                editor.putString(entry.getKey(), String.valueOf(value));
            }
        }
        editor.apply();
        if (options != null) {
            profile.setOptions(options);
            ProfilesManager.getInstance().update(profile);
        }
    }
}
