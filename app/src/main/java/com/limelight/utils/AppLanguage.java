package com.limelight.utils;

import android.content.Context;
import android.content.res.Configuration;

import androidx.preference.PreferenceManager;

import com.limelight.preferences.PreferenceConfiguration;

import java.util.Locale;

/**
 * The language chosen in the app's settings. It applies to the whole app, also while a settings
 * profile is active. Without a choice, the app uses the language that Android has for it.
 */
public final class AppLanguage {
    private AppLanguage() {
    }

    /** The value of the language preference, for example "zh-CN". */
    public static String chosen(Context context) {
        String language = PreferenceManager.getDefaultSharedPreferences(context)
                .getString(PreferenceConfiguration.LANGUAGE_PREF_STRING, null);
        return language == null ? PreferenceConfiguration.DEFAULT_LANGUAGE : language;
    }

    /**
     * Returns a context with texts in the chosen language. Because only the language is replaced,
     * the context still follows everything else, for example when the phone is turned.
     */
    public static Context wrap(Context base) {
        String language = chosen(base);
        return language.equals(PreferenceConfiguration.DEFAULT_LANGUAGE) ? base : wrap(base, language);
    }

    public static Context wrap(Context base, String language) {
        Configuration change = new Configuration();
        change.fontScale = 0; // the constructor of old Android versions sets it to 1
        change.setLocale(locale(language));
        return base.createConfigurationContext(change);
    }

    static Locale locale(String language) {
        int separator = language.indexOf('-');
        return separator < 0 ? new Locale(language)
                : new Locale(language.substring(0, separator), language.substring(separator + 1));
    }
}
