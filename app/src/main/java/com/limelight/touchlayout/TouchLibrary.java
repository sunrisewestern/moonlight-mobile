package com.limelight.touchlayout;

import com.limelight.nvstream.http.NvApp;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Everything the user has configured: games, their layouts and which layout each host app used last. */
public class TouchLibrary {
    /**
     * Raised when the meaning of something changes, so that files from earlier versions can be adapted.
     * Since 2, buttons that are aimed by dragging wait for their direction unless the user has turned that off,
     * and a game that is in the list under two names stays so only if the user wants it.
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

    /** The same for an app in the list of a host. A copy of the running game counts as the game itself. */
    public static String appKey(String hostUuid, NvApp app) {
        NvApp game = app.getOriginal();
        // All copies have the same UUID, but not the same ID
        return appKey(hostUuid, game.isRunningGame() ? null : game.getAppUUID(), game.getAppId());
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
    TouchLayout resolve(String appKey, String appName, GameNames names) {
        TouchLayout remembered = findLayout(apps.get(appKey));
        if (remembered != null) {
            return remembered;
        }
        TouchLayout best = null;
        int bestMatch = GameNames.NO_MATCH;
        TouchLayout fallback = null;
        for (TouchGame game : games) {
            TouchLayout layout = game.currentLayout();
            if (layout == null) {
                continue;
            }
            int match = names.match(game, appName);
            if (match > bestMatch) {
                best = layout;
                bestMatch = match;
            }
            if (fallback == null || (game.fallback && !gameOf(fallback.id).fallback)) {
                fallback = layout;
            }
        }
        return best == null ? fallback : best;
    }

    /** The game with this name in any language, or null. */
    TouchGame findByName(String name, GameNames names) {
        for (TouchGame game : games) {
            if (!game.fallback && names.hasName(game, name)) {
                return game;
            }
        }
        return null;
    }

    /** Moves a layout to another place, which can be in another game. */
    void move(TouchLayout layout, TouchGame target, int index) {
        TouchGame source = gameOf(layout.id);
        source.layouts.remove(layout);
        target.layouts.add(Math.max(0, Math.min(index, target.layouts.size())), layout);
    }

    /** Adds the layouts of a game to another one, which is then found under the names of both. */
    void merge(TouchGame source, TouchGame target, GameNames names, Locale locale) {
        for (TouchLayout layout : source.layouts) {
            TouchLayout same = null;
            for (TouchLayout existing : target.layouts) {
                if (existing.name.equals(layout.name) && LayoutStore.looksSame(existing, layout)) {
                    same = existing;
                }
            }
            if (same == null) {
                layout.name = LayoutStore.uniqueName(target, layout.name);
                target.layouts.add(layout);
            } else {
                for (Map.Entry<String, String> app : apps.entrySet()) {
                    if (layout.id.equals(app.getValue())) {
                        app.setValue(same.id);
                    }
                }
            }
        }
        if (target.lastLayoutId == null) {
            target.lastLayoutId = source.lastLayoutId;
        }
        List<String> keywords = new ArrayList<>(Arrays.asList(source.name, target.name));
        keywords.addAll(source.keywords);
        String name = GameNames.prefer(target.name, source.name, locale);
        for (String keyword : keywords) {
            boolean known = names.normalize(keyword).equals(names.normalize(name));
            for (String existing : target.keywords) {
                known |= names.normalize(keyword).equals(names.normalize(existing));
            }
            if (!known) {
                target.keywords.add(keyword);
            }
        }
        target.name = name;
        games.remove(source);
    }

    /** Joins games that are in the list more than once, for example in English and in Chinese. */
    void mergeSameGames(GameNames names, Locale locale) {
        for (int i = 0; i < games.size(); i++) {
            for (int j = games.size() - 1; j > i; j--) {
                if (names.same(games.get(i), games.get(j))) {
                    merge(games.get(j), games.get(i), names, locale);
                }
            }
        }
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
    void upgrade(GameNames names, Locale locale) {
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
            mergeSameGames(names, locale);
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
