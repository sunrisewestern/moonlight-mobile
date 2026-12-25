package com.limelight.touchlayout;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** A game and its layouts. */
public class TouchGame {
    public String id = TouchElement.newId();
    public String name = "";
    /** Names under which the game may appear in the host's app list. */
    public List<String> keywords = new ArrayList<>();
    /** Used for apps that no other game matches. */
    public boolean fallback;
    public List<TouchLayout> layouts = new ArrayList<>();
    public String lastLayoutId;

    public TouchLayout currentLayout() {
        for (TouchLayout layout : layouts) {
            if (layout.id.equals(lastLayoutId)) {
                return layout;
            }
        }
        return layouts.isEmpty() ? null : layouts.get(0);
    }

    public boolean matches(String appName) {
        String normalized = normalize(appName);
        if (normalized.isEmpty() || fallback) {
            return false;
        }
        if (normalized.equals(normalize(name))) {
            return true;
        }
        for (String keyword : keywords) {
            String wanted = normalize(keyword);
            if (!wanted.isEmpty() && normalized.contains(wanted)) {
                return true;
            }
        }
        return false;
    }

    private static String normalize(String text) {
        return text == null ? "" : text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    void sanitize() {
        if (id == null || id.isEmpty()) id = TouchElement.newId();
        if (name == null) name = "";
        if (keywords == null) keywords = new ArrayList<>();
        List<TouchLayout> valid = new ArrayList<>();
        if (layouts != null) {
            for (TouchLayout layout : layouts) {
                if (layout == null) continue;
                layout.sanitize();
                valid.add(layout);
            }
        }
        layouts = valid;
    }
}
