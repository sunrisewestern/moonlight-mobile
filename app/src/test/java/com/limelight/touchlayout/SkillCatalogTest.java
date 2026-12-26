package com.limelight.touchlayout;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Color;

import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Imports skills from a server on this computer. The data is made up but has the real format. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class SkillCatalogTest {
    private static final String ENGLISH = "{"
            + "\"Metadata/Items/Gem/Storm\":{\"base_item\":{\"id\":\"x\",\"display_name\":\"Storm Lance\"},\"gem_type\":\"active\","
            + "\"crafting_types\":[\"Spear\"],\"icon_dds_file\":\"Art/2DArt/SkillIcons/4k/StormLance.dds\",\"other\":{\"a\":[1,{}]}},"
            + "\"Metadata/Items/Gem/Frost\":{\"base_item\":{\"display_name\":\"Frost  Ring\"},\"gem_type\":\"active\","
            + "\"crafting_types\":[\"Elemental\",\"Occult\"],\"icon_dds_file\":\"Art/2DArt/SkillIcons/FrostRing.dds\"},"
            + "\"Metadata/Items/Gem/Aura\":{\"base_item\":{\"display_name\":\"Aura of Calm\"},\"gem_type\":\"spirit\","
            + "\"crafting_types\":[],\"icon_dds_file\":\"Art/2DArt/SkillIcons/Calm.dds\"},"
            + "\"Metadata/Items/Gem/Missing\":{\"base_item\":{\"display_name\":\"Without Picture\"},\"gem_type\":\"active\","
            + "\"crafting_types\":[\"Bow\"],\"icon_dds_file\":\"Art/2DArt/SkillIcons/Nowhere.dds\"},"
            + "\"Metadata/Items/Gem/Support\":{\"base_item\":{\"display_name\":\"More Damage\"},\"gem_type\":\"support\","
            + "\"icon_dds_file\":\"Art/2DArt/SkillIcons/Support.dds\"},"
            + "\"Metadata/Items/Gem/Unfinished\":{\"base_item\":{\"display_name\":\"[DNT] Test\"},\"gem_type\":\"active\","
            + "\"icon_dds_file\":\"Art/2DArt/SkillIcons/Test.dds\"},"
            + "\"Metadata/Items/Gem/Null\":{\"base_item\":null,\"gem_type\":\"active\",\"icon_dds_file\":null}}";
    private static final String CHINESE = "{"
            + "\"Metadata/Items/Gem/Storm\":{\"base_item\":{\"display_name\":\"風暴長矛\"}},"
            + "\"Metadata/Items/Gem/Frost\":{\"base_item\":{\"display_name\":\"冰霜之環\"}},"
            + "\"Metadata/Items/Gem/Aura\":{\"base_item\":{\"display_name\":\"寧靜光環\"}}}";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private MiniServer server, extraServer;
    private SkillCatalog catalog;
    private String log = "";

    @Before
    public void setUp() throws IOException {
        server = new MiniServer();
        extraServer = new MiniServer();
        server.files.put("skill_gems.json", ENGLISH.getBytes(StandardCharsets.UTF_8));
        server.files.put("Traditional Chinese/skill_gems.json", CHINESE.getBytes(StandardCharsets.UTF_8));
        server.files.put("Art/2DArt/SkillIcons/4k/StormLance.webp", webp(Color.BLUE));
        server.files.put("Art/2DArt/SkillIcons/FrostRing.webp", webp(Color.CYAN));
        extraServer.files.put("Art/2DArt/SkillIcons/Calm.webp", webp(Color.GREEN));
        catalog = open(server.url());
    }

    @After
    public void tearDown() throws IOException {
        server.close();
        extraServer.close();
    }

    private SkillCatalog open(String... sources) {
        return new SkillCatalog(new File(folder.getRoot(), "skills"),
                SkillCatalog.readTable(ApplicationProvider.getApplicationContext()), sources, extraServer.url());
    }

    private static byte[] webp(int color) {
        Bitmap bitmap = Bitmap.createBitmap(88, 88, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(color);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 100, out));
        return out.toByteArray();
    }

    private final class Recorder implements SkillCatalog.Progress {
        private final String name;

        Recorder(String name) {
            this.name = name;
        }

        @Override
        public void onNames() {
            log += name + " names " + catalog.skills().size() + "\n";
        }

        @Override
        public void onIcons(int done, int total) {
            if (done == total) {
                log += name + " icons " + total + "\n";
            }
        }

        @Override
        public void onFinished(boolean complete) {
            log += name + " finished " + complete + "\n";
        }
    }

    private void importSkills() {
        catalog.startImport(new Recorder("first"));
        TestApp.waitUntil(() -> !catalog.isImporting());
    }

    private List<String> find(String query, String group, Locale locale) {
        List<String> names = new ArrayList<>();
        for (SkillCatalog.Skill skill : catalog.search(query, group, locale)) {
            names.add(catalog.nameOf(skill, locale));
        }
        return names;
    }

    @Test
    public void skillsAreImportedWithNamesAndIcons() {
        importSkills();
        assertEquals("first names 4\nfirst icons 4\nfirst finished true\n", log);
        assertEquals("[Aura of Calm, Frost Ring, Storm Lance, Without Picture]", find("", null, Locale.ENGLISH).toString());
        assertEquals("[Bow, Elemental, Occult, Spear]", sorted(catalog.groups()).toString());
        assertEquals("[Frost Ring]", find("", "Occult", Locale.ENGLISH).toString());
        assertEquals("skills without a group", "[Aura of Calm]", find("", "", Locale.ENGLISH).toString());

        assertEquals(Color.BLUE, icon("Storm Lance").getPixel(40, 40));
        assertEquals("from the second source", Color.GREEN, icon("Aura of Calm").getPixel(40, 40));
        assertNull(icon("Without Picture"));
    }

    private static List<String> sorted(List<String> list) {
        Collections.sort(list);
        return list;
    }

    private Bitmap icon(String name) {
        Bitmap[] result = new Bitmap[1];
        boolean[] finished = new boolean[1];
        catalog.loadIcon(catalog.search(name, null, Locale.ENGLISH).get(0), bitmap -> {
            result[0] = bitmap;
            finished[0] = true;
        });
        TestApp.waitUntil(() -> finished[0]);
        return result[0];
    }

    @Test
    public void skillsAreFoundInEveryLanguageAndSpelling() {
        importSkills();
        assertEquals("[Storm Lance]", find("storm", null, Locale.ENGLISH).toString());
        assertEquals("[Storm Lance]", find(" STORM-LANCE ", null, Locale.ENGLISH).toString());
        assertEquals("[Storm Lance]", find("风暴", null, Locale.ENGLISH).toString());
        assertEquals("[风暴长矛]", find("風暴", null, Locale.SIMPLIFIED_CHINESE).toString());
        assertEquals("[風暴長矛]", find("风暴", null, Locale.TRADITIONAL_CHINESE).toString());
        assertEquals("[风暴长矛]", find("lance", null, Locale.SIMPLIFIED_CHINESE).toString());
        assertEquals("a name that is not translated", "[Without Picture]", find("without", null, Locale.CHINA).toString());
        assertEquals("[]", find("nothing", null, Locale.ENGLISH).toString());
    }

    @Test
    public void otherNamesAreKnownAndKept() throws IOException {
        try (SkillServer names = new SkillServer(folder.newFolder())) {
            File directory = new File(folder.getRoot(), "names");
            catalog = new SkillCatalog(directory, SkillCatalog.readTable(ApplicationProvider.getApplicationContext()),
                    new String[]{names.server.url()}, names.server.url(), names.server.url());
            assertNull(catalog.find(Arrays.asList("碎骨")));
            catalog.loadNames();
            catalog.loadNames();
            assertEquals("Only the names, and only once", 4, names.server.requests.size());
            for (int run = 0; run < 2; run++) {
                assertEquals("Boneshatter", english("碎骨"));
                assertEquals("Boneshatter", english("七傷破"));
                assertEquals("The first one is not known", "Leap Slam", english("飛躍", "leap slam"));
                assertEquals("What players say", "Hammer of the Gods", english("大锤"));
                assertNull("It can mean two skills", catalog.find(Arrays.asList("冰")));
                assertEquals("Another name decides between two skills", "Ice Fragments", english("寒冰碎片", "Ice Fragments"));
                assertEquals("Ice Shards", english("寒冰碎片"));
                assertNull(catalog.find(Arrays.asList("", "!")));
                assertEquals("[碎骨]", catalog.similar("碎骨头", 1, Locale.SIMPLIFIED_CHINESE).toString());
                assertEquals("[Boneshatter]", catalog.similar("Bonebreaker", 1, Locale.ENGLISH).toString());
                assertEquals("The search knows them as well", "[碎骨]", find("七伤", null, Locale.CHINA).toString());
                assertTrue(catalog.find(Arrays.asList("Leap Slam")).hasDirection());
                assertFalse(catalog.find(Arrays.asList("Intimidate")).hasDirection());
                assertEquals("[Mace]", catalog.groups().toString());
                // The same after the app was started again, without a network
                names.server.errorStatus = 503;
                catalog = new SkillCatalog(directory, SkillCatalog.readTable(ApplicationProvider.getApplicationContext()),
                        new String[]{names.server.url()}, names.server.url(), names.server.url());
                catalog.loadNames();
            }
            assertEquals(4, names.server.requests.size());
        }
    }

    private String english(String... names) {
        return catalog.find(Arrays.asList(names)).english;
    }

    @Test
    public void skillsAreThereEvenIfTheOtherNamesAreNot() throws IOException {
        catalog = new SkillCatalog(new File(folder.getRoot(), "skills"),
                SkillCatalog.readTable(ApplicationProvider.getApplicationContext()), new String[]{server.url()}, extraServer.url(), extraServer.url());
        catalog.loadNames();
        assertEquals("Storm Lance", english("风暴长矛"));
        catalog.loadNames();
        assertEquals("Not tried again and again", 1, Collections.frequency(server.requests, "skill_gems.json"));
        // An index that an earlier version has saved gets the other names later
        extraServer.files.put("zh_localization.json.gz", "{\"entity_aliases\":[[\"skill\",\"Storm Lance\",\"zh-CN\",\"雷矛\"]]}".getBytes(StandardCharsets.UTF_8));
        extraServer.files.put("zh_community_aliases.json", "{}".getBytes(StandardCharsets.UTF_8));
        catalog = new SkillCatalog(new File(folder.getRoot(), "skills"),
                SkillCatalog.readTable(ApplicationProvider.getApplicationContext()), new String[]{server.url()}, extraServer.url(), extraServer.url());
        assertEquals(4, catalog.skills().size());
        catalog.loadNames();
        assertEquals("Storm Lance", english("雷矛"));
    }

    @Test
    public void nothingIsDownloadedTwice() throws IOException {
        importSkills();
        assertEquals(6, server.requests.size());
        server.close();
        extraServer.close();

        catalog = open(server.url());
        assertEquals(4, catalog.skills().size());
        assertEquals("[风暴长矛]", find("storm", null, Locale.CHINA).toString());
        assertEquals(Color.CYAN, icon("Frost Ring").getPixel(40, 40));
    }

    @Test
    public void theSecondAddressIsUsedIfTheFirstFails() throws IOException {
        MiniServer broken = new MiniServer();
        broken.errorStatus = 503;
        catalog = open(broken.url(), server.url());
        importSkills();
        assertEquals("first names 4\nfirst icons 4\nfirst finished true\n", log);
        assertEquals("not asked again for every icon", 1, broken.requests.size());
        broken.close();
    }

    @Test
    public void aFailedImportKeepsWhatIsThere() throws IOException {
        importSkills();
        log = "";
        server.files.put("skill_gems.json", "<html>Please log in</html>".getBytes(StandardCharsets.UTF_8));
        importSkills();
        assertEquals("first finished false\n", log);
        assertEquals(4, catalog.skills().size());
        assertEquals(4, open(server.url()).skills().size());
    }

    @Test
    public void loginPagesAreNotStoredAsIcons() {
        server.files.put("Art/2DArt/SkillIcons/FrostRing.webp", "<html>Please log in</html>".getBytes(StandardCharsets.UTF_8));
        importSkills();
        assertNull(icon("Frost Ring"));
        server.files.put("Art/2DArt/SkillIcons/FrostRing.webp", webp(Color.CYAN));
        assertNotNull(icon("Frost Ring"));
    }

    @Test
    public void whoeverAsksLastHearsAboutARunningImport() {
        catalog.startImport(new Recorder("first"));
        assertTrue(catalog.isImporting());
        catalog.startImport(new Recorder("second"));
        TestApp.waitUntil(() -> !catalog.isImporting());
        assertEquals("second names 4\nsecond icons 4\nsecond finished true\n", log);
        assertEquals("there was only one import", 1, Collections.frequency(server.requests, "skill_gems.json"));
        assertFalse(catalog.isImporting());
    }

    @Test
    public void theIndexCanBeReadAgain() throws IOException {
        List<SkillCatalog.Skill> skills = SkillCatalog.parse(new StringReader(ENGLISH), new StringReader(CHINESE));
        String index = SkillCatalog.writeIndex(skills);
        assertEquals(index, SkillCatalog.writeIndex(SkillCatalog.readIndex(new StringReader(index))));
        assertEquals("Frost Ring\t冰霜之環\tArt/2DArt/SkillIcons/FrostRing.webp\tElemental\tOccult", index.split("\n")[1]);
    }
}
