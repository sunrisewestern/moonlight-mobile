package com.limelight.touchlayout;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.app.Application;
import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.utils.AppLanguage;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Checks that nothing the user has configured gets lost or mixed up. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
public class LayoutStoreTest {
    private static final byte[] PICTURE = "not really a picture".getBytes(StandardCharsets.UTF_8);

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private File directory;
    private LayoutStore store;

    @Before
    public void setUp() {
        directory = new File(folder.getRoot(), "layouts");
        store = open();
    }

    private LayoutStore open() {
        return open(directory, id -> "Text " + id);
    }

    private static LayoutStore open(File directory, LayoutPresets.Names texts) {
        return new LayoutStore(directory, new LayoutPresets(texts), GameNames.get(ApplicationProvider.getApplicationContext()));
    }

    /** The texts of the app in one of its languages. */
    private static LayoutPresets.Names language(String language) {
        Context app = ApplicationProvider.getApplicationContext();
        LayoutPresets.Names all = LayoutPresets.namesOf(app);
        return new LayoutPresets.Names() {
            @Override
            public String get(int stringId) {
                return AppLanguage.wrap(app, language).getString(stringId);
            }

            @Override
            public List<String> translations(int stringId) {
                return all.translations(stringId);
            }

            @Override
            public Locale locale() {
                return AppLanguage.wrap(app, language).getResources().getConfiguration().locale;
            }
        };
    }

    private TouchGame poe2(LayoutStore store) {
        return store.library().games.get(0);
    }

    private static ByteArrayInputStream stream(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void everyPropertyOfAButtonIsSaved() throws IOException {
        TouchLayout layout = poe2(store).layouts.get(0);
        TouchElement e = new TouchElement();
        e.page = TouchElement.Page.both;
        e.anchorX = 1;
        e.anchorY = -1;
        e.x = -0.123f;
        e.y = 0.456f;
        e.w = 0.21f;
        e.h = 0.17f;
        e.label = "闪电箭 \"test\" <b>";
        e.icon = store.writePicture(PICTURE);
        e.iconScale = 0.7f;
        e.shape = TouchElement.Shape.round;
        e.color = 0xFF123456;
        e.opacity = 0.35f;
        e.setOutputs(Output.parse("pad:x"), Output.parse("pad:lt"));
        e.trigger = TouchElement.Trigger.release;
        e.drag = TouchElement.Drag.aim_left;
        e.chordDelayMs = 45;
        e.solo = true;
        e.sensitivity = 2.5f;
        e.travel = 0.2f;
        e.aimWaitMs = TouchElement.AIM_WAIT_FOREVER;
        layout.elements.add(e);
        layout.opacity = 0.55f;
        layout.menuTouch = TouchLayout.MenuTouch.trackpad;
        assertTrue(store.save());

        TouchLayout loaded = open().library().findLayout(layout.id);
        assertEquals(LayoutStore.snapshot(layout), LayoutStore.snapshot(loaded));
        TouchElement same = loaded.find(e.id);
        assertEquals("[pad:lt, pad:x]", same.outputs.toString());
        assertEquals(e.label, same.label);
        assertEquals(e.icon, same.icon);
        assertEquals(TouchElement.Drag.aim_left, same.drag);
        assertEquals(TouchElement.AIM_WAIT_FOREVER, same.aimWaitMs);
    }

    /** What the first version of the app has saved for a skill that was used as soon as it was touched. */
    private static final String OLD_GAMES = "\"games\":[{\"id\":\"g\",\"name\":\"Old\",\"keywords\":[],\"layouts\":[{\"id\":\"l\","
            + "\"name\":\"Witch\",\"elements\":["
            + "{\"id\":\"skill\",\"outputs\":[\"pad:rb\"],\"trigger\":\"hold\",\"drag\":\"aim_right\"},"
            + "{\"id\":\"dodge\",\"outputs\":[\"pad:b\"],\"trigger\":\"hold\",\"drag\":\"none\"},"
            + "{\"id\":\"run\",\"outputs\":[\"pad:l3\"],\"trigger\":\"toggle\",\"drag\":\"aim_right\"}]}]}]";

    @Test
    public void skillsOfTheFirstVersionLearnToWaitForTheirDirection() throws IOException {
        assertTrue(directory.mkdirs());
        File file = new File(directory, "library.json");
        Files.write(file.toPath(), ("{\"version\":1," + OLD_GAMES + "}").getBytes(StandardCharsets.UTF_8));
        LayoutStore updated = open();
        TouchLayout layout = updated.library().findLayout("l");
        assertEquals(TouchElement.Trigger.aim, layout.find("skill").trigger);
        assertEquals(500, layout.find("skill").aimWaitMs);
        assertEquals("nothing to aim", TouchElement.Trigger.hold, layout.find("dodge").trigger);
        assertEquals(TouchElement.Trigger.toggle, layout.find("run").trigger);

        // Whoever wants the old behaviour can have it back, and it stays that way
        layout.find("skill").setTrigger(TouchElement.Trigger.hold);
        assertTrue(updated.save());
        assertEquals(TouchElement.Trigger.hold, open().library().findLayout("l").find("skill").trigger);

        String shared = "{\"format\":\"moonlight-mobile-touch-layouts\",\"version\":1," + OLD_GAMES + "}";
        assertEquals(1, store.importFrom(stream(shared)));
        TouchLayout imported = store.library().games.get(2).layouts.get(0);
        assertEquals(TouchElement.Trigger.aim, imported.find("skill").trigger);
    }

    @Test
    public void aDamagedFileIsKeptAndReplacedByThePresets() throws IOException {
        assertTrue(store.save());
        File file = new File(directory, "library.json");
        Files.write(file.toPath(), "{\"games\": [{\"name\":".getBytes(StandardCharsets.UTF_8));
        assertEquals(2, open().library().games.size());
        assertTrue(new File(directory, "library.json.bad").exists());
    }

    @Test
    public void nonsenseInAFileIsRepaired() throws IOException {
        assertTrue(directory.mkdirs());
        Files.write(new File(directory, "library.json").toPath(), ("{\"games\":[null,{\"layouts\":[null,{\"id\":\"a\",\"opacity\":9,"
                + "\"elements\":[null,{\"id\":\"b\",\"w\":-3,\"x\":1e9,\"anchorX\":7,\"shape\":\"star\",\"outputs\":[null,\"pad:a\",\"pad:new\"]},"
                + "{\"id\":\"b\"}]},{\"id\":\"a\"}]}]}").getBytes(StandardCharsets.UTF_8));
        TouchLibrary library = open().library();
        assertEquals(1, library.games.size());
        assertEquals(2, library.games.get(0).layouts.size());
        assertNotEquals(library.games.get(0).layouts.get(0).id, library.games.get(0).layouts.get(1).id);
        TouchLayout layout = library.games.get(0).layouts.get(0);
        assertEquals(1, layout.opacity, 0);
        assertEquals(2, layout.elements.size());
        assertNotEquals(layout.elements.get(0).id, layout.elements.get(1).id);
        TouchElement e = layout.elements.get(0);
        assertEquals(TouchElement.MIN_SIZE, e.w, 0);
        assertEquals(1, e.anchorX);
        assertEquals(TouchElement.Shape.circle, e.shape);
        assertEquals("[pad:a]", e.chord().toString());
        assertEquals("a newer version may know it", "[pad:a, pad:new]", e.outputs.toString());
    }

    @Test
    public void everyAppGetsTheLayoutOfItsGame() {
        String poe2 = poe2(store).layouts.get(0).id;
        String other = store.library().games.get(1).layouts.get(0).id;
        for (String name : new String[]{"Path of Exile 2", "PathOfExile 2", "path of exile® 2 (Steam)", "流放之路2",
                "流放之路：降临", "POE2"}) {
            assertEquals(name, poe2, store.layoutFor("host/1", name).id);
        }
        for (String name : new String[]{"Desktop", "Steam Big Picture", "Path of Exile", "", null}) {
            assertEquals(String.valueOf(name), other, store.layoutFor("host/2", name).id);
        }
    }

    @Test
    public void everyAppRemembersItsCharacter() {
        TouchGame game = poe2(store);
        TouchLayout witch = LayoutStore.duplicate(game.layouts.get(0), "Witch");
        TouchLayout monk = LayoutStore.duplicate(game.layouts.get(0), "Monk");
        game.layouts.add(witch);
        game.layouts.add(monk);
        store.library().remember("pc/poe2", witch);
        store.library().remember("deck/poe2", monk);
        assertTrue(store.save());

        LayoutStore reopened = open();
        assertEquals("Witch", reopened.layoutFor("pc/poe2", "Path of Exile 2").name);
        assertEquals("Monk", reopened.layoutFor("deck/poe2", "Path of Exile 2").name);
        assertEquals("the last one is used for a new host", "Monk", reopened.layoutFor("new/poe2", "Path of Exile 2").name);
        assertSame(poe2(reopened).layouts.get(0), reopened.library().next(reopened.library().findLayout(monk.id)));

        poe2(reopened).layouts.remove(reopened.library().findLayout(witch.id));
        assertEquals("Monk", reopened.layoutFor("pc/poe2", "Path of Exile 2").name);
    }

    @Test
    public void thereIsAlwaysALayout() {
        store.library().games.clear();
        assertFalse(store.layoutFor("pc/1", "Anything").elements.isEmpty());
    }

    @Test
    public void copiesAreIndependent() {
        TouchLayout original = poe2(store).layouts.get(0);
        TouchLayout copy = LayoutStore.duplicate(original, "Copy");
        copy.elements.get(1).x = 0.5f;
        copy.elements.get(1).outputs.add("pad:b");
        assertNotEquals(0.5f, original.elements.get(1).x, 0.001f);
        assertEquals(1, original.elements.get(1).outputs.size());
        assertNotEquals(original.id, copy.id);
    }

    @Test
    public void aLayoutCanBePassedOnWithItsPictures() throws IOException {
        TouchGame game = poe2(store);
        TouchLayout layout = game.layouts.get(0);
        String icon = store.writePicture(PICTURE);
        store.namePictures(Collections.singletonMap(icon, "Lightning Arrow"));
        layout.elements.get(1).icon = icon;
        String file = store.export(game, layout);

        LayoutStore other = open(new File(folder.getRoot(), "other"), id -> "Text " + id);
        assertEquals(1, other.importFrom(stream(file)));
        assertEquals("added to the game that is already there", 2, poe2(other).layouts.size());
        TouchLayout imported = poe2(other).layouts.get(1);
        assertEquals(layout.name + " 2", imported.name);
        assertEquals(layout.elements.size(), imported.elements.size());
        assertEquals("Lightning Arrow", other.pictureName(imported.elements.get(1).icon));
        assertArrayEquals(PICTURE, Files.readAllBytes(other.pictureFile(imported.elements.get(1).icon).toPath()));

        assertEquals("nothing is replaced", 1, other.importFrom(stream(file)));
        assertEquals(3, poe2(other).layouts.size());
    }

    @Test
    public void otherFilesAreRejected() {
        String before = LayoutStore.snapshot(poe2(store).layouts.get(0));
        for (String file : new String[]{"", "hello", "{}", "[1]", "{\"format\":\"something\",\"games\":[]}", "\u0000\u0001"}) {
            try {
                store.importFrom(stream(file));
                fail(file);
            } catch (IOException expected) {
                assertEquals(2, store.library().games.size());
            }
        }
        assertEquals(before, LayoutStore.snapshot(poe2(store).layouts.get(0)));
    }

    @Test
    public void iconCodesCannotLeaveTheDirectory() throws IOException {
        String icon = store.writePicture(PICTURE);
        assertNotNull(store.pictureFile(icon));
        assertNull(store.pictureFile("img:../library.json"));
        assertNull(store.pictureFile("img:" + icon.substring(4) + "/../../library.json"));
        assertNull(store.pictureFile("glyph:heart"));
        assertNull(store.pictureFile(null));
        assertTrue(store.deletePicture(icon));
        assertNull(store.pictureFile(icon));
    }

    private static TouchGame game(LayoutStore store, String name, String... layouts) {
        TouchGame game = store.createGame(name, LayoutPresets.Template.gamepad);
        game.layouts.clear();
        for (String layout : layouts) {
            TouchLayout added = store.createLayout(LayoutPresets.Template.gamepad, layout);
            added.elements.get(0).label = name + layout; // makes it different from the others
            game.layouts.add(added);
        }
        return game;
    }

    private static String names(TouchGame game) {
        StringBuilder names = new StringBuilder(game.name).append(':');
        for (TouchLayout layout : game.layouts) {
            names.append(' ').append(layout.name).append(',');
        }
        return names.toString();
    }

    /** Files of the first version have the same game under the name of the app and under the host's name. */
    @Test
    public void aGameWithTwoNamesIsJoinedOnce() throws IOException {
        LayoutStore old = open(directory, language("zh-CN"));
        old.library().games.get(0).layouts.get(0).elements.get(0).label = "mine";
        TouchGame english = game(old, "Path of Exile 2", "角色 1", "Witch");
        TouchGame other = game(old, "Elden Ring", "角色 1");
        TouchGame same = game(old, "艾尔登法环", "Mage");
        TouchLayout witch = english.layouts.get(1);
        english.lastLayoutId = witch.id;
        old.library().remember("pc/poe2", witch);
        old.library().version = 1;
        assertTrue(old.save());

        LayoutStore updated = open(directory, language("zh-CN"));
        assertEquals(3, updated.library().games.size());
        assertEquals("流放之路 2: 角色 1, 角色 2, Witch,", names(updated.library().games.get(0)));
        assertEquals("其他游戏: 标准手柄,", names(updated.library().games.get(1)));
        assertEquals("the name in the user's language", "艾尔登法环: 角色 1, Mage,", names(updated.library().games.get(2)));
        assertEquals("apps keep their layout", witch.id, updated.layoutFor("pc/poe2", "Path of Exile 2").id);
        assertEquals(other.layouts.get(0).id, updated.layoutFor("pc/new", "ELDEN RING™").id);
        assertEquals(other.layouts.get(0).id, updated.layoutFor("pc/new", "艾爾登法環").id);
        assertNotNull(updated.library().findLayout(same.layouts.get(0).id));

        // Whoever wants two of them can have them
        updated.createGame("Elden Ring", LayoutPresets.Template.gamepad);
        assertTrue(updated.save());
        assertEquals(4, open(directory, language("zh-CN")).library().games.size());
    }

    @Test
    public void copiesThatWereNeverChangedAreNotKept() {
        TouchGame game = poe2(store);
        TouchGame copy = store.createGame("Path of Exile II", LayoutPresets.Template.path_of_exile_2);
        copy.layouts.get(0).name = game.layouts.get(0).name;
        store.library().remember("pc/1", copy.layouts.get(0));
        store.merge(copy, game);
        assertEquals(1, game.layouts.size());
        assertEquals(2, store.library().games.size());
        assertSame(game.layouts.get(0), store.layoutFor("pc/1", "Something else"));
    }

    @Test
    public void joiningByHandWorksForEveryName() {
        TouchGame first = game(store, "My Game", "A", "B");
        TouchGame second = game(store, "Mein Spiel", "B", "C");
        second.keywords.add("MG");
        store.merge(second, first);
        assertEquals("My Game: A, B, B 2, C,", names(first));
        assertEquals("[Mein Spiel, MG]", first.keywords.toString());
        assertEquals(first.layouts.get(0).id, store.layoutFor("pc/2", "Mein Spiel (Steam)").id);
        assertSame(first, store.findGame("mein spiel"));
        assertFalse(store.library().games.contains(second));
    }

    @Test
    public void sharedLayoutsFindTheirGameInAnyLanguage() throws IOException {
        LayoutStore english = open(new File(folder.getRoot(), "en"), language("en"));
        TouchGame game = english.library().games.get(0);
        assertEquals("Path of Exile 2: Character 1,", names(game));
        String file = english.export(game, null);

        LayoutStore chinese = open(directory, language("zh-TW"));
        assertEquals(1, chinese.importFrom(stream(file)));
        assertEquals("流亡黯道 2: 角色 1, 角色 2,", names(chinese.library().games.get(0)));
        assertEquals(2, chinese.library().games.size());
    }

    /** These names are saved, so that they would stay in the language in which the app was started first. */
    @Test
    public void namesGivenByTheAppFollowTheLanguage() throws IOException {
        LayoutStore english = open(directory, language("en"));
        TouchGame game = english.library().games.get(0);
        game.layouts.add(LayoutStore.duplicate(game.layouts.get(0), LayoutStore.uniqueName(game, "Character 1")));
        game.layouts.add(LayoutStore.duplicate(game.layouts.get(0), "Character of mine"));
        assertEquals("Path of Exile 2: Character 1, Character 2, Character of mine,", names(game));
        assertTrue(english.save());

        LayoutStore chinese = open(directory, language("zh-CN"));
        assertEquals("流放之路 2: 角色 1, 角色 2, Character of mine,", names(chinese.library().games.get(0)));
        assertEquals("其他游戏: 标准手柄,", names(chinese.library().games.get(1)));
        assertTrue(chinese.save());
        assertEquals("Path of Exile 2: Character 1, Character 2, Character of mine,",
                names(open(directory, language("en")).library().games.get(0)));
    }

    @Test
    public void theBestNameWins() {
        TouchGame exile = game(store, "Path of Exile", "A");
        exile.keywords.add("Path of Exile");
        store.library().games.add(0, store.library().games.remove(store.library().games.size() - 1));
        assertEquals(store.library().games.get(1).layouts.get(0).id, store.layoutFor("pc/1", "Path of Exile 2 - Steam").id);
        assertEquals(exile.layouts.get(0).id, store.layoutFor("pc/2", "流亡黯道").id);
    }

    @Test
    public void newLayoutsCountOn() {
        TouchGame game = game(store, "Game", "角色 1", "Lv 90", "Witch");
        assertEquals("角色 2", LayoutStore.uniqueName(game, "角色 1"));
        assertEquals("Lv 90 2", LayoutStore.uniqueName(game, "Lv 90"));
        assertEquals("Witch 2", LayoutStore.uniqueName(game, "Witch"));
        assertEquals("Monk 1", LayoutStore.uniqueName(game, "Monk 1"));
    }
}
