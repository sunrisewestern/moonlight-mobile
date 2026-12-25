package com.limelight.touchlayout;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
public class GameNamesTest {
    private Context context;
    private GameNames names;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        names = GameNames.get(context);
    }

    @Test
    public void translationsAndSpellingsAreTheSameGame() {
        String[][] same = {
                {"Path of Exile 2", "流放之路 2", "流放之路：降临", "流亡黯道2", "PATH OF EXILE™ II", "poe2", "Path of Exile 2 (Steam)"},
                {"The Witcher 3: Wild Hunt - Game of the Year Edition", "巫师3：狂猎 年度版", "巫師 3", "The Witcher III Wild Hunt"},
                {"黑神话：悟空", "黑神話：悟空", "Black Myth: Wukong", "Black Myth Wukong Deluxe Edition"},
                {"Monster Hunter Wilds", "怪物猎人：荒野", "魔物獵人 荒野"},
                {"未收录的游戏", "未收錄的遊戲", "未收录的游戏 豪华版", "未收录的游戏（Steam 版）"},
                {"Unknown Game IV", "unknown game 4", "Unknown Game 4 - Definitive Edition"},
        };
        for (String[] game : same) {
            for (String a : game) {
                for (String b : game) {
                    assertTrue(a + " = " + b, names.same(a, b));
                }
            }
        }
    }

    @Test
    public void otherGamesAreNotTheSame() {
        String[] different = {"Path of Exile", "Path of Exile 2", "Diablo", "Diablo II", "Diablo II: Resurrected", "Diablo III",
                "Dark Souls II", "Dark Souls III", "Hades", "Hades II", "Steam", "Steam Big Picture", "Desktop", "Edition", "新世界", "原神",
                "Epic Games", "桌面", "", null, "!!!"};
        for (int i = 0; i < different.length; i++) {
            for (int j = 0; j < i; j++) {
                assertFalse(different[i] + " = " + different[j], names.same(different[i], different[j]));
            }
        }
    }

    @Test
    public void everyKnownNameBelongsToOneGame() throws IOException {
        Map<String, String> games = new HashMap<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                context.getAssets().open("touch_layout/game_names.txt"), StandardCharsets.UTF_8))) {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                if (line.startsWith("#")) {
                    continue;
                }
                String[] game = line.split("\\|");
                assertTrue(line, game.length > 1);
                for (String name : game) {
                    String before = games.put(names.normalize(name), line);
                    assertTrue(name + ": " + before, before == null || before.equals(line));
                    assertTrue(name, names.same(name, game[0]));
                }
            }
        }
        assertTrue(games.size() > 300);
    }

    @Test
    public void appsAreFoundByPartsOfTheirName() {
        TouchGame game = new TouchGame();
        game.name = "暗黑破坏神 4";
        game.keywords.add("D4 launcher");
        assertEquals(GameNames.SAME, names.match(game, "Diablo IV"));
        assertTrue(names.match(game, "Diablo IV on my deck") > GameNames.NO_MATCH);
        assertTrue(names.match(game, "My D4-Launcher.exe") > GameNames.NO_MATCH);
        for (String other : new String[]{"Diablo III", "Diablo", "Desktop", "", null}) {
            assertEquals(other, GameNames.NO_MATCH, names.match(game, other));
        }
        game.name = "Hollow Knight";
        assertEquals("a sequel with its own name", GameNames.NO_MATCH, names.match(game, "Hollow Knight: Silksong"));
        game.name = "Borderlands 3";
        assertEquals(GameNames.NO_MATCH, names.match(game, "Borderlands 33 mod"));
    }

    @Test
    public void theUserSeesTheNameInTheirLanguage() {
        assertEquals("原神", GameNames.prefer("Genshin Impact", "原神", Locale.CHINA));
        assertEquals("原神", GameNames.prefer("原神", "Genshin Impact", Locale.TAIWAN));
        assertEquals("Genshin Impact", GameNames.prefer("原神", "Genshin Impact", Locale.GERMANY));
        assertEquals("the first one if there is no difference", "A", GameNames.prefer("A", "B", Locale.CHINA));
    }
}
