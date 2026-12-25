package com.limelight.preferences;

import android.content.Context;
import android.content.res.XmlResourceParser;
import android.text.TextUtils;

import androidx.annotation.Nullable;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceScreen;

import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.utils.AppLanguage;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Finds settings by their name, their description, their options or other words for the same thing. */
final class SettingsSearch {
    static final class Entry {
        final String page;
        /** Null if this is the page itself. */
        @Nullable
        final String key;
        final CharSequence title;
        /** Where the setting is. */
        final String place;
        private final String name;
        private final String words;

        Entry(String page, @Nullable String key, CharSequence title, String place, String words) {
            this.page = page;
            this.key = key;
            this.title = title;
            this.place = place;
            this.name = simplify(title);
            this.words = simplify(words);
        }

        /** The smaller, the better, or -1 if a word is missing. */
        private int rank(String[] wanted) {
            int rank = key == null ? 0 : 1;
            for (String word : wanted) {
                if (name.startsWith(word)) {
                    rank += 0;
                } else if (name.contains(word)) {
                    rank += 2;
                } else if (words.contains(word)) {
                    rank += 10;
                } else {
                    return -1;
                }
            }
            return rank;
        }
    }

    private static final String ANDROID = "http://schemas.android.com/apk/res/android";

    private final List<Entry> entries = new ArrayList<>();

    /** @param pages the list of all pages with their settings */
    SettingsSearch(Context context, PreferenceScreen pages) {
        Map<String, String> otherWords = readKeywords(context);
        addEnglishTitles(context, otherWords);
        addPages(pages, otherWords);
    }

    private static String simplify(CharSequence text) {
        return text == null ? "" : text.toString().toLowerCase(Locale.ROOT).replaceAll("[\\s\\-_.,:;/()（）：，。、*]+", "");
    }

    /** Words that people use for a setting but that are not in its texts. */
    private static Map<String, String> readKeywords(Context context) {
        Map<String, String> keywords = new HashMap<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                context.getAssets().open("settings_keywords.txt"), StandardCharsets.UTF_8))) {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                int separator = line.indexOf('|');
                if (separator > 0 && !line.startsWith("#")) {
                    keywords.put(line.substring(0, separator).trim(), line.substring(separator + 1));
                }
            }
        } catch (IOException e) {
            LimeLog.warning("Unable to read the search words: " + e);
        }
        return keywords;
    }

    /** Guides on the web often use the English names. */
    private static void addEnglishTitles(Context context, Map<String, String> words) {
        Context english = AppLanguage.wrap(context, "en");
        try (XmlResourceParser parser = context.getResources().getXml(R.xml.preferences)) {
            for (int event = parser.next(); event != XmlPullParser.END_DOCUMENT; event = parser.next()) {
                if (event == XmlPullParser.START_TAG) {
                    String key = parser.getAttributeValue(ANDROID, "key");
                    int title = parser.getAttributeResourceValue(ANDROID, "title", 0);
                    if (key != null && title != 0) {
                        String before = words.get(key);
                        words.put(key, (before == null ? "" : before + " ") + english.getString(title));
                    }
                }
            }
        } catch (XmlPullParserException | IOException e) {
            LimeLog.warning("Unable to read the settings: " + e);
        }
    }

    private void addPages(PreferenceGroup group, Map<String, String> otherWords) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference preference = group.getPreference(i);
            if (preference instanceof PreferenceScreen) {
                entries.add(new Entry(preference.getKey(), null, preference.getTitle(), "",
                        preference.getSummary() + " " + otherWords.get(preference.getKey())));
                addSettings(preference.getKey(), String.valueOf(preference.getTitle()), (PreferenceGroup) preference, otherWords);
            } else if (preference instanceof PreferenceGroup) {
                addPages((PreferenceGroup) preference, otherWords);
            } else if (preference.getKey() != null) { // opens a screen of its own
                entries.add(new Entry(preference.getKey(), null, preference.getTitle(), "",
                        preference.getSummary() + " " + otherWords.get(preference.getKey())));
            }
        }
    }

    private void addSettings(String page, String place, PreferenceGroup group, Map<String, String> otherWords) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference preference = group.getPreference(i);
            if (preference instanceof PreferenceGroup) {
                addSettings(page, place + " › " + preference.getTitle(), (PreferenceGroup) preference, otherWords);
            } else if (preference.getKey() != null) {
                StringBuilder words = new StringBuilder(place).append(' ').append(preference.getSummary())
                        .append(' ').append(otherWords.get(preference.getKey()));
                if (preference instanceof ListPreference && ((ListPreference) preference).getEntries() != null) {
                    words.append(' ').append(TextUtils.join(" ", ((ListPreference) preference).getEntries()));
                }
                entries.add(new Entry(page, preference.getKey(), preference.getTitle(), place, words.toString()));
            }
        }
    }

    /** All words have to be somewhere in the texts of a setting. The best matches come first. */
    List<Entry> find(String query) {
        List<String> wanted = new ArrayList<>();
        for (String word : query.trim().split("\\s+")) {
            String simple = simplify(word);
            if (!simple.isEmpty()) {
                wanted.add(simple);
            }
        }
        if (wanted.isEmpty()) {
            return Collections.emptyList();
        }
        String[] words = wanted.toArray(new String[0]);
        Map<Entry, Integer> ranks = new HashMap<>();
        List<Entry> found = new ArrayList<>();
        for (Entry entry : entries) {
            int rank = entry.rank(words);
            if (rank >= 0) {
                ranks.put(entry, rank);
                found.add(entry);
            }
        }
        // Equally good ones stay in the order of the settings
        Collections.sort(found, (a, b) -> Integer.compare(ranks.get(a), ranks.get(b)));
        return found;
    }
}
