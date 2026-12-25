package com.limelight.touchlayout;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Everything the user has configured: games, their layouts and which layout each host app used last. */
public class TouchLibrary {
    /**
     * Raised when the meaning of something changes, so that files from earlier versions can be adapted.
     * Since 2, buttons that are aimed by dragging wait for their direction unless the user has turned that off.
     */
    static final int VERSION = 2;

    public int version = VERSION;
    public List<TouchGame> games = new ArrayList<>();
    /** Host app to layout id. */
    public Map<String, String> apps = new LinkedHashMap<>();
    /** Names of the user's pictures, for searching. */
    public Map<String, String> pictureNames = new LinkedHashMap<>();

    /** Identifies an app of a host in {@link #apps}. */
    public static String appKey(String hostUuid, String appUuid, int appId) {
        return hostUuid + "/" + (appUuid == null || appUuid.isEmpty() ? String.valueOf(appId) : appUuid);
    }

    public TouchLayout findLayout(String layoutId) {
        TouchGame game = gameOf(layoutId);
        if (game != null) {
            for (TouchLayout layout : game.layouts) {
                if (layout.id.equals(layoutId)) {
                    return layout;
                }
            }
        }
        return null;
    }

    public TouchGame gameOf(String layoutId) {
        for (TouchGame game : games) {
            for (TouchLayout layout : game.layouts) {
                if (layout.id.equals(layoutId)) {
                    return game;
                }
            }
        }
        return null;
    }

    public TouchGame findGame(String gameId) {
        for (TouchGame game : games) {
            if (game.id.equals(gameId)) {
                return game;
            }
        }
        return null;
    }

    /** The layout to open for a host app: the last one used, else one for a game with that name. */
    public TouchLayout resolve(String appKey, String appName) {
        TouchLayout remembered = findLayout(apps.get(appKey));
        if (remembered != null) {
            return remembered;
        }
        TouchLayout fallback = null;
        for (TouchGame game : games) {
            TouchLayout layout = game.currentLayout();
            if (layout == null) {
                continue;
            }
            if (game.matches(appName)) {
                return layout;
            }
            if (fallback == null || (game.fallback && !gameOf(fallback.id).fallback)) {
                fallback = layout;
            }
        }
        return fallback;
    }

    public void remember(String appKey, TouchLayout layout) {
        TouchGame game = gameOf(layout.id);
        if (game != null) {
            game.lastLayoutId = layout.id;
        }
        if (appKey != null) {
            apps.put(appKey, layout.id);
        }
    }

    /** The layout after this one in the same game. */
    public TouchLayout next(TouchLayout layout) {
        TouchGame game = gameOf(layout.id);
        if (game == null) {
            return layout;
        }
        return game.layouts.get((game.layouts.indexOf(layout) + 1) % game.layouts.size());
    }

    /** Adapts what an earlier version of the app has saved. The library has to be sanitized. */
    void upgrade() {
        if (version < 2) {
            for (TouchGame game : games) {
                for (TouchLayout layout : game.layouts) {
                    for (TouchElement element : layout.elements) {
                        if (element.trigger == TouchElement.Trigger.hold && element.aims()) {
                            element.trigger = TouchElement.Trigger.aim;
                        }
                    }
                }
            }
        }
        version = VERSION;
    }

    void sanitize() {
        if (apps == null) apps = new LinkedHashMap<>();
        if (pictureNames == null) pictureNames = new LinkedHashMap<>();
        List<TouchGame> valid = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        if (games != null) {
            for (TouchGame game : games) {
                if (game == null) continue;
                game.sanitize();
                if (!ids.add(game.id)) game.id = TouchElement.newId();
                for (TouchLayout layout : game.layouts) {
                    if (!ids.add(layout.id)) layout.id = TouchElement.newId();
                }
                valid.add(game);
            }
        }
        games = valid;
    }
}
