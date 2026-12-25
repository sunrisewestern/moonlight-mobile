package com.limelight.touchlayout;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;

import androidx.test.core.app.ApplicationProvider;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/** Builds and changes layouts from descriptions that only say what the buttons are for. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class, qualifiers = "zh-rCN")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class LayoutArrangerTest {
    /** Phones, a tablet and an unfolded phone, all in landscape as during a stream. */
    private static final int[][] SCREENS = {{2400, 1080}, {1920, 1080}, {3200, 1440}, {1280, 720}, {2560, 1600}, {2208, 1768}};

    /** What a player has written: "Boneshatter RT, Sunder LT, Leap Slam Y, Intimidate RB, basic attack X, ..." */
    private static final String CHARACTER = "{'game':'Path of Exile 2','name':'碎骨','fill':'path_of_exile_2','elements':["
            + "{'keys':['pad:rt'],'skill':['碎骨','Boneshatter']},{'keys':['pad:lt'],'skill':'大地震擊'},"
            + "{'keys':['pad:y'],'skill':['躍擊','Leap Slam']},{'keys':['pad:rb'],'skill':['威嚇']},"
            + "{'keys':['pad:x'],'role':'attack','label':'一般攻击'},"
            + "{'keys':['pad:left'],'role':'life','label':'红药'},{'keys':['pad:right'],'role':'mana','label':'蓝药'},"
            + "{'keys':['pad:lb','pad:up'],'role':'portal','label':'回城'},{'keys':['pad:lb','pad:down'],'role':'map','label':'切换地图'},"
            + "{'keys':['pad:lb','pad:right'],'role':'quest','label':'切换任务'}]}";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private Context context;
    private LayoutStore store;
    private SkillServer skills;
    private LayoutChanges changes;

    @Before
    public void setUp() throws IOException {
        TestApp.forgetInstances();
        context = ApplicationProvider.getApplicationContext();
        store = LayoutStore.get(context);
        skills = new SkillServer(folder.getRoot());
        SkillCatalog.get(context).loadNames();
        changes = new LayoutChanges(context, 2400, 1080);
    }

    @After
    public void tearDown() throws IOException {
        skills.close();
        TestApp.forgetInstances();
    }

    private static JsonObject json(String text) {
        return JsonParser.parseString(text.replace('\'', '"')).getAsJsonObject();
    }

    private TouchLayout create(String description) {
        LayoutChanges.Plan plan = changes.planNew(json(description));
        assertEquals(Collections.emptyList(), plan.problems);
        changes.apply(plan, null, () -> {
        });
        return LayoutChanges.createdBy(plan);
    }

    private LayoutChanges.Plan change(TouchLayout layout, String description) {
        LayoutChanges.Plan plan = changes.plan(layout, json(description));
        assertEquals(Collections.emptyList(), plan.problems);
        changes.apply(plan, layout, () -> {
        });
        return plan;
    }

    private static TouchElement find(TouchLayout layout, String... keys) {
        for (TouchElement e : layout.elements) {
            if (e.page != TouchElement.Page.menu && e.outputs.equals(Arrays.asList(keys))) {
                return e;
            }
        }
        return null;
    }

    private static void assertNoOverlap(TouchLayout layout) {
        for (int[] size : SCREENS) {
            LayoutGeometry g = new LayoutGeometry(size[0], size[1]);
            for (boolean menu : new boolean[]{false, true}) {
                List<TouchElement> elements = layout.visible(menu);
                for (TouchElement a : elements) {
                    for (TouchElement b : elements) {
                        if (a == b || (a.isStick() && a.floating) || (b.isStick() && b.floating)) {
                            continue;
                        }
                        double distance = Math.hypot(g.centerX(a) - g.centerX(b), g.centerY(a) - g.centerY(b));
                        assertTrue(a.keyNames() + " and " + b.keyNames() + " on " + Arrays.toString(size),
                                distance >= (g.width(a) + g.width(b)) / 2 - 0.016f * g.unit);
                    }
                }
            }
        }
    }

    private static List<String> keys(TouchLayout layout) {
        return layout.visible(false).stream().filter(e -> !e.isStick()).map(e -> String.join("+", e.outputs)).sorted().collect(Collectors.toList());
    }

    @Test
    public void aCharacterIsBuiltFromSkillsAndKeys() {
        LayoutChanges.Plan plan = changes.planNew(json(CHARACTER));
        assertEquals(Collections.emptyList(), plan.problems);
        assertTrue(plan.lines.toString(), plan.lines.contains("碎骨 (RT) · Boneshatter"));
        assertTrue(plan.lines.toString(), plan.lines.contains("大地震擊 (LT) · Sunder"));
        assertTrue(plan.lines.toString(), plan.lines.get(plan.lines.size() - 1).contains("L3"));
        TouchLayout layout = create(CHARACTER);
        assertEquals("碎骨", layout.name);
        assertEquals(store.findGame("流放之路 2"), store.library().gameOf(layout.id));

        // Every key of the gamepad is there once, and the combinations are the ones that were asked for
        assertEquals(Arrays.asList("app:menu_page", "app:panel", "pad:a", "pad:b", "pad:down", "pad:l3", "pad:lb", "pad:lb+pad:down",
                "pad:lb+pad:right", "pad:lb+pad:up", "pad:left", "pad:lt", "pad:menu", "pad:r3", "pad:rb", "pad:right", "pad:rt", "pad:up",
                "pad:view", "pad:x", "pad:y"), keys(layout));
        assertNoOverlap(layout);

        TouchElement main = find(layout, "pad:rt");
        assertEquals("碎骨", main.label);
        assertEquals(0.25f, main.w, 0.001f);
        assertEquals("It waits for its direction", TouchElement.Trigger.aim, main.trigger);
        assertEquals(TouchElement.Drag.aim_right, main.drag);
        assertTrue(main.solo);
        TouchElement cry = find(layout, "pad:rb");
        assertEquals("威嚇", cry.label);
        assertEquals("A cry has no direction", TouchElement.Trigger.hold, cry.trigger);
        assertEquals(TouchElement.Drag.none, cry.drag);
        assertEquals("一般攻击", find(layout, "pad:x").label);
        assertEquals("glyph:sword-cross", find(layout, "pad:x").icon);
        assertEquals("glyph:heart", find(layout, "pad:left").icon);
        assertEquals("glyph:run-fast", find(layout, "pad:b").icon);
        assertEquals("The map is on another key", null, find(layout, "pad:down").icon);
        assertEquals("回城", find(layout, "pad:lb", "pad:up").label);
        assertTrue(layout.elements.stream().anyMatch(e -> e.isStick() && !e.rightStick && e.floating));
        assertTrue(layout.hasMenuPage());

        // The icons follow
        TestApp.waitUntil(() -> main.icon != null && find(layout, "pad:y").icon != null);
        assertEquals("碎骨", store.pictureName(main.icon));
        assertEquals(Color.RED, IconLibrary.get(context).picture(main.icon).getPixel(40, 40));
    }

    @Test
    public void theSecondSetOfSkillsIsThereUnlessItsKeyIsTaken() {
        TouchLayout layout = create("{'game':'POE2','name':'A','fill':'path_of_exile_2','elements':[{'keys':['pad:rt'],'skill':'Leap Slam'},"
                + "{'keys':['pad:lt','pad:x'],'skill':'Boneshatter'}]}");
        assertNoOverlap(layout);
        for (String key : new String[]{"pad:a", "pad:x", "pad:y", "pad:rb", "pad:rt"}) {
            assertNotNull(key, find(layout, "pad:lt", key));
        }
        assertNull(find(layout, "pad:lt"));
        assertEquals("跃击", find(layout, "pad:rt").label);
        assertEquals("碎骨", find(layout, "pad:lt", "pad:x").label);
        assertEquals(TouchElement.Trigger.aim, find(layout, "pad:rb").trigger);
    }

    @Test
    public void manyButtonsStillFindPlaces() {
        StringBuilder elements = new StringBuilder();
        for (String modifier : new String[]{"pad:lt", "pad:lb", "pad:rb"}) {
            for (String key : new String[]{"pad:a", "pad:b", "pad:x", "pad:y", "pad:up", "pad:down"}) {
                elements.append("{'keys':['").append(modifier).append("','").append(key).append("'],'role':'skill','label':'S'},");
            }
        }
        TouchLayout layout = create("{'game':'Diablo IV','name':'Many','fill':'gamepad','elements':[" + elements + "{'keys':['pad:a'],'role':'interact'}]}");
        assertEquals("16 keys, 18 combinations, menu page and panel", 36, keys(layout).size());
        assertNoOverlap(layout);
        assertEquals("Only skills that aim wait", TouchElement.Trigger.hold, find(layout, "pad:lt", "pad:a").trigger);
    }

    @Test
    public void gamesWithACameraGetASecondStick() {
        TouchLayout layout = create("{'game':'Elden Ring','name':'Mage','fill':'gamepad_camera','elements':["
                + "{'keys':['pad:rb'],'role':'attack'},{'keys':['pad:b'],'role':'dodge'},{'keys':['pad:x'],'role':'life'}]}");
        assertNoOverlap(layout);
        assertEquals(2, layout.elements.stream().filter(TouchElement::isStick).count());
        assertTrue(layout.elements.stream().anyMatch(e -> e.isStick() && e.rightStick));
        TouchElement attack = find(layout, "pad:rb");
        assertEquals(TouchElement.Drag.none, attack.drag);
        assertFalse("Others can be held at the same time", attack.solo);
    }

    @Test
    public void newButtonsFindAFreePlaceInALayout() {
        TouchLayout layout = store.layoutFor("x", "Path of Exile 2");
        String before = LayoutStore.snapshot(layout);
        int count = layout.elements.size();
        LayoutChanges.Plan plan = change(layout, "{'elements':[{'keys':['pad:lb','pad:up'],'role':'portal','label':'回城'},"
                + "{'keys':['pad:lb','pad:x'],'skill':'七伤破'},{'keys':['key:F1'],'label':'F1'}]}");
        assertEquals(3, plan.lines.size());
        assertEquals(count + 3, layout.elements.size());
        assertNoOverlap(layout);
        assertEquals("The name in the edition for mainland China", "七伤破", find(layout, "pad:lb", "pad:x").label);
        assertEquals(TouchElement.Trigger.aim, find(layout, "pad:lb", "pad:x").trigger);
        // Nothing else has moved
        for (TouchElement e : LayoutStore.parse(before).elements) {
            TouchElement now = layout.find(e.id);
            assertEquals(e.x, now.x, 0);
            assertEquals(e.y, now.y, 0);
        }
    }

    @Test
    public void skillsAreAssignedToExistingButtons() {
        TouchLayout layout = store.layoutFor("x", "Path of Exile 2");
        TouchElement button = find(layout, "pad:y");
        float x = button.x;
        LayoutChanges.Plan plan = changes.plan(layout, json("{'elements':[{'id':'" + button.id.substring(0, 8) + "','skill':['威吓','Intimidate']}]}"));
        assertEquals(1, plan.lines.size());
        assertTrue(plan.lines.get(0), plan.lines.get(0).contains("Intimidate") && plan.lines.get(0).contains("威吓"));
        changes.apply(plan, layout, () -> {
        });
        TouchElement changed = find(layout, "pad:y");
        assertEquals(button.id, changed.id);
        assertEquals(x, changed.x, 0);
        assertEquals("威吓", changed.label);
        assertEquals("It has no direction", TouchElement.Drag.none, changed.drag);

        // A reaction that the user has chosen stays
        changed.trigger = TouchElement.Trigger.toggle;
        change(layout, "{'elements':[{'id':'" + button.id + "','skill':'Leap Slam'}]}");
        assertEquals(TouchElement.Trigger.toggle, find(layout, "pad:y").trigger);
    }

    @Test
    public void aLayoutIsArrangedAnew() {
        TouchLayout layout = store.layoutFor("x", "Path of Exile 2");
        StringBuilder elements = new StringBuilder();
        for (TouchElement e : layout.visible(false)) {
            if (!e.isStick() && !e.outputs.contains(Output.APP_PANEL) && !e.outputs.contains(Output.APP_MENU_PAGE)) {
                e.x = 0.5f; // a heap
                e.y = 0;
                e.anchorX = e.anchorY = 0;
                elements.append(elements.length() == 0 ? "" : ",").append("{'id':'").append(e.id).append("','role':'")
                        .append(e.aims() ? "skill" : "other").append("'}");
            }
        }
        TouchElement first = layout.visible(false).get(1);
        change(layout, "{'elements':[" + elements + "]}");
        assertNoOverlap(layout);
        assertEquals("The first one is the large one", 0.25f, layout.find(first.id).w, 0.001f);
    }

    @Test
    public void largerButtonsMakeRoomForEachOther() {
        TouchLayout layout = store.layoutFor("x", "Path of Exile 2");
        TouchLayout before = LayoutStore.parse(LayoutStore.snapshot(layout));
        StringBuilder elements = new StringBuilder();
        for (TouchElement e : layout.elements) {
            if (e.aims()) {
                elements.append(elements.length() == 0 ? "" : ",").append("{'id':'").append(e.id).append("','w':").append(120 * e.w).append("}");
            }
        }
        change(layout, "{'elements':[" + elements + "]}");
        assertNoOverlap(layout);
        for (TouchElement e : layout.elements) {
            TouchElement old = before.find(e.id);
            assertTrue("They stay close to their places", Math.hypot(e.x - old.x, e.y - old.y) < 0.13);
        }
    }

    @Test
    public void whatTheUserHasPutOnTopOfEachOtherStaysThere() {
        TouchLayout layout = store.layoutFor("x", "Path of Exile 2");
        TouchElement a = find(layout, "pad:x"), b = find(layout, "pad:y");
        b.x = a.x + 0.05f;
        b.y = a.y;
        change(layout, "{'elements':[{'id':'" + b.id + "','w':" + 100 * b.w + ",'label':'Same size'}]}");
        assertEquals(a.x + 0.05f, find(layout, "pad:y").x, 0.001f);
        // But not if the change is what brings them together
        TouchElement c = find(layout, "pad:b");
        LayoutGeometry g = new LayoutGeometry(2400, 1080);
        change(layout, "{'elements':[{'id':'" + c.id + "','x':" + 100 * g.centerX(a) / g.width + ",'y':" + 100 * g.centerY(a) / g.height + "}]}");
        c = find(layout, "pad:b");
        assertTrue(Math.hypot(c.x - a.x, c.y - a.y) > (a.w + c.w) / 2 - 0.016);
    }

    @Test
    public void unknownSkillsAreReportedWithSimilarOnes() {
        LayoutChanges.Plan plan = changes.planNew(json("{'game':'POE2','name':'A','elements':[{'keys':['pad:x'],'skill':'碎骨头'}]}"));
        assertEquals(1, plan.problems.size());
        assertTrue(plan.problems.get(0), plan.problems.get(0).contains("碎骨头") && plan.problems.get(0).contains("碎骨"));
        assertEquals("碎骨头", find(LayoutChanges.createdBy(plan), "pad:x").label);
        assertTrue(LayoutChanges.usesSkills(null, json("{'elements':[{'skill':'x'}]}")));
        assertTrue(LayoutChanges.usesSkills(json("{'elements':[{'icon':'skill:x'}]}")));
        assertFalse(LayoutChanges.usesSkills(null, json("{'elements':[{'icon':'sword'},3]}")));
    }

    @Test
    public void aLayoutIsBuiltEvenIfTheNamesOfSkillsAreNotThere() throws IOException {
        skills.close();
        skills = new SkillServer(folder.newFolder());
        skills.server.files.clear();
        SkillCatalog.get(context).loadNames();
        LayoutChanges.Plan plan = changes.planNew(json(CHARACTER));
        assertEquals("One for each skill", 4, plan.problems.size());
        assertTrue(plan.problems.get(0), plan.problems.get(0).startsWith("碎骨：无法获取技能名称"));
        TouchLayout layout = LayoutChanges.createdBy(plan);
        assertEquals(21, keys(layout).size());
        assertEquals("碎骨", find(layout, "pad:rt").label);
        assertEquals(TouchElement.Trigger.aim, find(layout, "pad:rt").trigger);
        assertNoOverlap(layout);
    }

    // Icons

    @Test
    public void iconsAreDrawn() {
        TouchLayout layout = store.layoutFor("x", "Path of Exile 2");
        String id = find(layout, "pad:y").id;
        change(layout, "{'elements':[{'id':'" + id + "','icon':{'name':'Hammer','background':'#102030','paths':["
                + "{'d':'M4 4h16v6H4z','fill':'#F2C94C'},{'d':'M12 10v10','stroke':'#FFFFFF','width':3},{'d':'nonsense'},"
                + "'m4,14 a2 2 0 1 0 4 0 a2 2 0 1 0 -4 0z']}}]}");
        TouchElement button = layout.find(id);
        assertEquals("Hammer", store.pictureName(button.icon));
        Bitmap icon = IconLibrary.get(context).picture(button.icon);
        assertEquals(192, icon.getWidth());
        assertEquals(0xFF102030, icon.getPixel(8, 8));
        assertEquals(0xFFF2C94C, icon.getPixel(12 * 8, 7 * 8));
        assertEquals(Color.WHITE, icon.getPixel(12 * 8, 15 * 8));
        assertEquals("Relative commands and arcs", Color.WHITE, icon.getPixel(6 * 8, 14 * 8));

        LayoutChanges.Plan plan = changes.plan(layout, json("{'elements':[{'id':'" + id + "','icon':{'paths':[{'d':'nonsense'}]}}]}"));
        assertEquals(1, plan.problems.size());
        assertEquals(Collections.emptyList(), plan.lines);
    }

    @Test
    public void iconsAreCutOutOfThePictureOfTheGame() {
        TouchLayout layout = store.layoutFor("x", "Path of Exile 2");
        String id = find(layout, "pad:y").id;
        String change = "{'elements':[{'id':'" + id + "','icon':{'name':'Cut','crop':[50,50,60,70]}}]}";
        assertEquals("There is no picture", 1, changes.plan(layout, json(change)).problems.size());
        Bitmap screen = Bitmap.createBitmap(1000, 500, Bitmap.Config.ARGB_8888);
        for (int x = 500; x < 600; x++) {
            for (int y = 250; y < 350; y++) {
                screen.setPixel(x, y, Color.GREEN);
            }
        }
        changes.setScreen(screen);
        change(layout, change);
        Bitmap icon = IconLibrary.get(context).picture(layout.find(id).icon);
        assertEquals(100, icon.getWidth());
        assertEquals(100, icon.getHeight());
        assertEquals(Color.GREEN, icon.getPixel(0, 0));
        assertEquals(Color.GREEN, icon.getPixel(99, 99));
        for (String area : new String[]{"[]", "[60,50,50,70]", "['a',0,1,1]", "[0,0,0.5,0.5]"}) {
            assertEquals(area, 1, changes.plan(layout, json(change.replace("[50,50,60,70]", area))).problems.size());
        }
    }

    // Selection

    @Test
    public void selectedButtonsAreMarked() {
        TouchLayout layout = store.layoutFor("x", "Path of Exile 2");
        assertFalse(changes.describe(layout).toString().contains("selected"));
        changes.setSelected(Collections.singleton(layout.elements.get(2).id));
        List<Integer> marked = new ArrayList<>();
        for (int i = 0; i < layout.elements.size(); i++) {
            if (changes.describe(layout).getAsJsonArray("elements").get(i).getAsJsonObject().has("selected")) {
                marked.add(i);
            }
        }
        assertEquals(Collections.singletonList(2), marked);
    }
}
