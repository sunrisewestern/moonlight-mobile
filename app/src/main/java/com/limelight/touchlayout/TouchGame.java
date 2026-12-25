package com.limelight.touchlayout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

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

    void sanitize() {
        if (id == null || id.isEmpty()) id = TouchElement.newId();
        if (name == null) name = "";
        if (keywords == null) keywords = new ArrayList<>();
        keywords.removeAll(Collections.singleton(null));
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
