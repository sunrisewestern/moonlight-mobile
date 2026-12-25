package com.limelight.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;

/** Compares the string files. The build does not complain about missing translations. */
public class TranslationsTest {
    private static final File RESOURCES = new File("src/main/res");
    private static final String[] COMPLETE = {"values-zh-rCN", "values-zh-rTW"};
    private static final Pattern PLACEHOLDER = Pattern.compile("%(\\d+\\$)?[-+0,#]*\\d*(\\.\\d+)?[a-zA-Z%]");
    private static final Pattern WORDS = Pattern.compile("[A-Za-z]{2,}[ -]+[A-Za-z]{2,}");
    /** Names of keys and products and formats that are the same in Chinese. */
    private static final Set<String> SAME_IN_CHINESE = new HashSet<>(Arrays.asList(
            "game_menu_send_keys_shift_tab", "game_menu_send_keys_win_g", "render_mode_3d_sbs"));

    private static Map<String, String> strings(String directory) throws Exception {
        Map<String, String> strings = new TreeMap<>();
        for (File file : new File(RESOURCES, directory).listFiles((dir, name) -> name.endsWith(".xml"))) {
            NodeList nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
                    .getElementsByTagName("string");
            for (int i = 0; i < nodes.getLength(); i++) {
                Element element = (Element) nodes.item(i);
                if (!"false".equals(element.getAttribute("translatable"))) {
                    String earlier = strings.put(element.getAttribute("name"), element.getTextContent().trim());
                    assertTrue(directory + " has it twice: " + element.getAttribute("name"), earlier == null);
                }
            }
        }
        return strings;
    }

    private static List<String> placeholders(String text) {
        List<String> found = new ArrayList<>();
        Matcher matcher = PLACEHOLDER.matcher(text);
        while (matcher.find()) {
            found.add(matcher.group());
        }
        Collections.sort(found);
        return found;
    }

    @Test
    public void nothingIsMissingInChinese() throws Exception {
        Map<String, String> english = strings("values");
        for (String directory : COMPLETE) {
            Map<String, String> translated = strings(directory);
            Set<String> missing = new HashSet<>(english.keySet());
            missing.removeAll(translated.keySet());
            assertEquals(directory + " has no " + missing, 0, missing.size());
        }
    }

    @Test
    public void nothingIsStillEnglishInChinese() throws Exception {
        Map<String, String> english = strings("values");
        for (String directory : COMPLETE) {
            for (Map.Entry<String, String> entry : strings(directory).entrySet()) {
                String text = entry.getValue();
                if (text.equals(english.get(entry.getKey())) && WORDS.matcher(text).find()) {
                    assertTrue(directory + ": " + entry, SAME_IN_CHINESE.contains(entry.getKey()));
                }
            }
        }
    }

    /** A text with other placeholders crashes the app. */
    @Test
    public void placeholdersAreTheSameInEveryLanguage() throws Exception {
        Map<String, String> english = strings("values");
        List<String> wrong = new ArrayList<>();
        for (File directory : RESOURCES.listFiles((dir, name) -> name.startsWith("values-"))) {
            for (Map.Entry<String, String> entry : strings(directory.getName()).entrySet()) {
                String original = english.get(entry.getKey());
                if (original != null && !placeholders(original).equals(placeholders(entry.getValue()))) {
                    wrong.add(directory.getName() + ": " + entry);
                }
            }
        }
        assertTrue(wrong.toString(), wrong.isEmpty());
    }
}
