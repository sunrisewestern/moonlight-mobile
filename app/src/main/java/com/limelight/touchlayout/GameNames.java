package com.limelight.touchlayout;

import android.content.Context;

import com.limelight.LimeLog;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Recognizes a game under its names in different languages and spellings. */
final class GameNames {
    /** How well a name fits. Between these two, it is the number of characters that are the same. */
    static final int NO_MATCH = 0;
    static final int SAME = Integer.MAX_VALUE;

    /** Letters of one kind or a number. Chinese names are often written without spaces around these. */
    private static final Pattern WORD = Pattern.compile("[a-z]+|\\p{N}+|[\\p{L}&&[^a-z]]+");
    /** Editions of a game and the shops it comes from. All of them are played with the same buttons. */
    private static final Pattern EDITION = Pattern.compile("( (game of the year|goty|complete|definitive|ultimate|deluxe"
            + "|gold|standard|enhanced|legendary|premium)( edition)?| edition| director s cut| early access| steam( 版)?"
            + "| epic( games)?( 版)?| gog| wegame( 版)?| battle net| pc( 版)?| dx (11|12)| ?年度(最佳)?版| ?完全版| ?终极版"
            + "| ?豪华版| ?标准版| ?黄金版| ?决定版| ?增强版| ?传奇版| ?导演剪辑版| ?抢先体验(版)?| ?国服| ?国际服| ?台服)+$");
    private static final Map<String, String> ROMAN = new HashMap<>();

    static {
        String[] numbers = {"ii", "2", "iii", "3", "iv", "4", "v", "5", "vi", "6", "vii", "7", "viii", "8", "ix", "9",
                "xi", "11", "xii", "12", "xiii", "13", "xiv", "14", "xv", "15", "xvi", "16"};
        for (int i = 0; i < numbers.length; i += 2) {
            ROMAN.put(numbers[i], numbers[i + 1]);
        }
    }

    private static GameNames instance;

    private final Map<Character, Character> simplified;
    /** A normalized name to all normalized names of the same game. */
    private final Map<String, List<String>> known = new HashMap<>();

    static synchronized GameNames get(Context context) {
        if (instance == null) {
            instance = new GameNames(readNames(context), SkillCatalog.readTable(context));
        }
        return instance;
    }

    /** @param games the names of each game */
    GameNames(List<List<String>> games, Map<Character, Character> simplified) {
        this.simplified = simplified;
        for (List<String> names : games) {
            List<String> normalized = new ArrayList<>();
            for (String name : names) {
                normalized.add(normalize(name));
            }
            for (String name : normalized) {
                known.put(name, normalized);
            }
        }
    }

    private static List<List<String>> readNames(Context context) {
        List<List<String>> games = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                context.getAssets().open("touch_layout/game_names.txt"), StandardCharsets.UTF_8))) {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                if (!line.startsWith("#") && !line.trim().isEmpty()) {
                    games.add(Arrays.asList(line.split("\\|")));
                }
            }
        } catch (IOException e) {
            LimeLog.warning("Unable to read the names of games: " + e);
        }
        return games;
    }

    /** The name without anything that is written differently from place to place. */
    String normalize(String name) {
        if (name == null) {
            return "";
        }
        StringBuilder text = new StringBuilder(Normalizer.normalize(name.replaceAll("[™®©]", " "), Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT));
        for (int i = 0; i < text.length(); i++) {
            Character replacement = simplified.get(text.charAt(i));
            if (replacement != null) {
                text.setCharAt(i, replacement);
            }
        }
        StringBuilder words = new StringBuilder();
        Matcher word = WORD.matcher(text);
        while (word.find()) {
            String number = ROMAN.get(word.group());
            words.append(' ').append(number == null ? word.group() : number);
        }
        Matcher edition = EDITION.matcher(words);
        String game = edition.find() && edition.start() > 0 ? words.substring(0, edition.start()) : words.toString();
        return game.replace(" ", "");
    }

    /** All normalized names of the game that has this name, including the name itself. */
    private List<String> namesOf(String normalized) {
        List<String> names = known.get(normalized);
        return names == null ? Collections.singletonList(normalized) : names;
    }

    /** If both names belong to the same game, for example because one is a translation of the other. */
    boolean same(String a, String b) {
        String first = normalize(a);
        return !first.isEmpty() && namesOf(first).contains(normalize(b));
    }

    /** If these are the same game. The one for all other games is never the same as another one. */
    boolean same(TouchGame a, TouchGame b) {
        return !a.fallback && !b.fallback && (hasName(a, b.name) || hasName(b, a.name));
    }

    boolean hasName(TouchGame game, String name) {
        if (same(game.name, name)) {
            return true;
        }
        for (String keyword : game.keywords) {
            if (same(keyword, name)) {
                return true;
            }
        }
        return false;
    }

    /**
     * How well the name of an app fits to a game. Launchers and the user like to add something to the
     * names, so that it can also contain the game's name or one of its keywords.
     */
    int match(TouchGame game, String appName) {
        String app = normalize(appName);
        if (app.isEmpty() || game.fallback) {
            return NO_MATCH;
        }
        if (hasName(game, appName)) {
            return SAME;
        }
        int best = NO_MATCH;
        for (String keyword : game.keywords) {
            String wanted = normalize(keyword);
            if (!wanted.isEmpty() && app.contains(wanted)) {
                best = Math.max(best, wanted.length());
            }
        }
        if (!known.containsKey(app)) { // otherwise it is certainly another game
            for (String name : namesOf(normalize(game.name))) {
                if (containsName(app, name)) {
                    best = Math.max(best, name.length());
                }
            }
        }
        return best;
    }

    /** Short names appear in other words by chance, and a number behind the name makes it another game. */
    private static boolean containsName(String app, String name) {
        boolean latin = !name.isEmpty() && name.charAt(0) < 0x250;
        int start = app.indexOf(name);
        int end = start + name.length();
        return name.length() >= (latin ? 6 : 3) && start >= 0
                && (end == app.length() || !Character.isDigit(app.charAt(end)));
    }

    /** Which of two names of a game to show to a user of this language. */
    static String prefer(String first, String second, Locale locale) {
        boolean chinese = locale.getLanguage().equals("zh");
        return isChinese(first) != chinese && isChinese(second) == chinese ? second : first;
    }

    private static boolean isChinese(String name) {
        for (int i = 0; i < name.length(); i++) {
            if (Character.UnicodeBlock.of(name.charAt(i)) == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS) {
                return true;
            }
        }
        return false;
    }
}
