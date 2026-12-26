package com.limelight.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.preference.PreferenceManager;
import androidx.test.core.app.ApplicationProvider;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.profiles.ProfilesManager;
import com.limelight.profiles.SettingsProfile;
import com.limelight.shadows.ShadowGameManager;
import com.limelight.shadows.ShadowMoonBridge;
import com.limelight.touchlayout.LayoutChanges;
import com.limelight.touchlayout.LayoutPresets;
import com.limelight.touchlayout.LayoutStore;
import com.limelight.touchlayout.TouchElement;
import com.limelight.touchlayout.TouchGame;
import com.limelight.touchlayout.TouchLayout;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

/** What the assistant proposes has to be checked, because models make mistakes. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, shadows = {ShadowMoonBridge.class, ShadowGameManager.class})
public class ChangesTest {
    private Context context;
    private SharedPreferences prefs;
    private LayoutStore store;
    private TouchLayout layout;
    private LayoutChanges changes;
    private final List<String> notified = new ArrayList<>();

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        prefs = PreferenceManager.getDefaultSharedPreferences(context);
        store = LayoutStore.get(context);
        TouchGame game = store.createGame("Test " + UUID.randomUUID(), LayoutPresets.Template.path_of_exile_2);
        layout = game.layouts.get(0);
        changes = new LayoutChanges(context, 1080, 2400);
    }

    private static JsonObject json(String text) {
        return JsonParser.parseString(text.replace('\'', '"')).getAsJsonObject();
    }

    private Proposal proposal(String json) {
        return new Proposal(context, changes, json(json), layout.id);
    }

    private void apply(Proposal proposal) {
        proposal.apply((changed, created) -> notified.add((changed == null ? "gone" : changed.name) + " " + created));
    }

    private void undo(Proposal proposal) {
        proposal.undo((changed, created) -> notified.add((changed == null ? "gone" : changed.name) + " " + created));
    }

    // Answers

    @Test
    public void answersAreSeparatedFromChanges() {
        Answer answer = Answer.parse("Sure.\n\n```json\n{\"settings\": {\"a\": 1}}\n```\nTell me more.");
        assertEquals("Sure.\n\nTell me more.", answer.text);
        assertEquals("{\"settings\":{\"a\":1}}", answer.changes.toString());
        assertNull(Answer.parse("Just text").changes);
        assertNull(Answer.parse("Run ```ping host``` first").changes);
        assertFalse(Answer.parse("Run ```ping host``` first").damaged);
        assertNotNull(Answer.parse("{\"settings\": {}}").changes);
        assertNotNull(Answer.parse("Ok ```\n{\"layout\": {}}").changes); // the end is missing
        assertTrue(Answer.parse("Ok\n```json\n{\"layout\": {\"elem").damaged);
        // While it is arriving
        assertEquals("Sure.", Answer.preview("Sure.\n```js"));
        assertTrue(Answer.hasBlock("Sure.\n```json\n{"));
    }

    // Settings

    @Test
    public void catalogueHasAllSettings() {
        String catalogue = new SettingsCatalog(context).describe();
        assertTrue(catalogue, catalogue.contains("\nlist_fps | "));
        assertTrue(catalogue.contains("\"60\""));
        assertTrue(catalogue.contains("\nseekbar_bitrate_kbps | "));
        assertFalse(catalogue.contains("@"));
        assertFalse(catalogue.contains("list_languages"));
        assertTrue(catalogue.split("\n").length > 90);
    }

    @Test
    public void settingsAreCheckedAppliedAndUndone() {
        prefs.edit().putString("list_fps", "60").putInt("seekbar_bitrate_kbps", 20000).apply();
        Proposal proposal = proposal("{'settings':{'list_fps':'120','seekbar_bitrate_kbps':40000,'checkbox_enable_hdr':'maybe',"
                + "'video_format':'mpeg1','made_up':1,'list_resolution':'2400x1080'}}");
        assertEquals(proposal.lines.toString(), 3, proposal.lines.size());
        assertEquals(proposal.problems.toString(), 3, proposal.problems.size());
        assertTrue(proposal.lines.get(1), proposal.lines.get(1).contains("20") && proposal.lines.get(1).contains("40"));
        assertEquals("60", prefs.getString("list_fps", "")); // nothing happens yet

        apply(proposal);
        assertEquals("120", prefs.getString("list_fps", ""));
        assertEquals(40000, prefs.getInt("seekbar_bitrate_kbps", 0));
        PreferenceConfiguration config = PreferenceConfiguration.readPreferences(context);
        assertEquals(2400, config.width);
        assertEquals(1080, config.height);
        assertEquals("2400x1080", new SettingsCatalog(context).changedValues().get("list_resolution").getAsString());

        undo(proposal);
        assertEquals("60", prefs.getString("list_fps", ""));
        assertEquals(20000, prefs.getInt("seekbar_bitrate_kbps", 0));
        assertFalse(prefs.contains("edit_diy_w_h"));
        assertTrue(notified.isEmpty());
    }

    @Test
    public void activeProfileKeepsItsOwnValues() {
        prefs.edit().putString("list_fps", "30").apply();
        SettingsProfile profile = new SettingsProfile(UUID.randomUUID(), "Wifi", 0, 0,
                new HashMap<>(Collections.singletonMap("list_fps", "60")));
        ProfilesManager.getInstance().add(profile);
        ProfilesManager.getInstance().setActive(profile.getUuid());
        try {
            Proposal proposal = proposal("{'settings':{'list_fps':'75.0','seekbar_bitrate_kbps':12000}}");
            apply(proposal);
            assertEquals("75", ProfilesManager.getInstance().getActive().getOptions().get("list_fps"));
            assertEquals("30", prefs.getString("list_fps", ""));
            assertEquals(12000, prefs.getInt("seekbar_bitrate_kbps", 0));
            undo(proposal);
            assertEquals("60", ProfilesManager.getInstance().getActive().getOptions().get("list_fps"));
        } finally {
            ProfilesManager.getInstance().delete(profile.getUuid());
        }
    }

    // Layouts

    private TouchElement skill() {
        for (TouchElement e : layout.elements) {
            if (e.outputs.equals(Collections.singletonList("pad:x"))) {
                return e;
            }
        }
        throw new AssertionError();
    }

    @Test
    public void descriptionLeadsToTheSameLayout() {
        JsonObject description = changes.describe(layout);
        assertTrue(description.toString().length() < 20000);
        LayoutChanges.Plan plan = changes.plan(layout, description);
        assertEquals("Nothing should change", Collections.emptyList(), plan.lines);
        assertEquals(Collections.emptyList(), plan.problems);
    }

    @Test
    public void layoutIsChangedAndRestored() {
        TouchElement skill = skill();
        String id = skill.id.substring(0, 8);
        String before = changes.describe(layout).toString();
        int count = layout.elements.size();
        Proposal proposal = proposal("{'layout':{'opacity':0.5,'elements':[{'id':'" + id + "','w':20,'x':45,'y':40,'trigger':'aim','drag':'aim_right','icon':'sword'},"
                + "{'type':'button','x':50,'y':90,'w':10,'keys':['key:F1','pad:a'],'label':'Hi','page':'combat'},"
                + "{'id':'nothing','w':3}],'remove':['" + layout.elements.get(0).id + "','unknown']}}");
        assertEquals(proposal.lines.toString(), 4, proposal.lines.size());
        assertTrue(proposal.problems.toString(), proposal.problems.size() >= 2);
        assertEquals(before, changes.describe(layout).toString());

        apply(proposal);
        assertEquals(Collections.singletonList(layout.name + " false"), notified);
        assertEquals(count, layout.elements.size());
        assertEquals(0.5f, layout.opacity, 0.001f);
        JsonObject changed = null;
        JsonObject added = null;
        for (com.google.gson.JsonElement e : changes.describe(layout).getAsJsonArray("elements")) {
            if (e.getAsJsonObject().get("id").getAsString().equals(id)) changed = e.getAsJsonObject();
            if (e.getAsJsonObject().has("label") && e.getAsJsonObject().get("label").getAsString().equals("Hi")) added = e.getAsJsonObject();
        }
        assertEquals(20, changed.get("w").getAsDouble(), 0.1);
        assertEquals(20, changed.get("h").getAsDouble(), 0.1); // it was round
        assertEquals(45, changed.get("x").getAsDouble(), 0.1);
        assertEquals("aim", changed.get("trigger").getAsString());
        assertEquals("[\"key:F1\",\"pad:a\"]", added.get("keys").toString());
        assertEquals(50, added.get("x").getAsDouble(), 0.1);
        assertEquals(90, added.get("y").getAsDouble(), 0.1);

        assertFalse(proposal.undoLosesOtherChanges());
        layout.haptics = !layout.haptics;
        assertTrue(proposal.undoLosesOtherChanges());
        undo(proposal);
        assertEquals(before, changes.describe(layout).toString());
    }

    @Test
    public void valuesOutOfRangeAreLimited() {
        apply(proposal("{'layout':{'elements':[{'id':'" + skill().id + "','w':9999,'opacity':-3,'aimWaitMs':1,'trigger':'aim','sensitivity':'NaN',"
                + "'color':'red','shape':'star','keys':'pad:lt+pad:a','page':null,'label':null}]}}"));
        TouchElement skill = layout.elements.stream().filter(e -> e.outputs.size() == 2 && e.w > 1).findFirst().get();
        assertEquals(TouchElement.MAX_SIZE, skill.w, 0);
        assertEquals(0, skill.opacity, 0);
        assertEquals(TouchElement.MIN_AIM_WAIT_MS, skill.aimWaitMs);
        assertEquals("", skill.label);
    }

    @Test
    public void newLayoutIsAddedToItsGame() {
        String json = "{'new_layout':{'game':'Elden Ring','name':'Mage','elements':[{'type':'stick','x':15,'y':70,'w':40},"
                + "{'type':'button','x':90,'y':80,'w':14,'keys':['pad:a']}]}}";
        Proposal proposal = proposal(json);
        assertEquals(proposal.lines.toString(), 2, proposal.lines.size()); // the layout and what is in it
        assertTrue(proposal.lines.get(0), proposal.lines.get(0).contains("Elden Ring") && proposal.lines.get(0).contains("Mage"));
        assertNull(store.findGame("Elden Ring"));
        apply(proposal);
        TouchGame game = store.findGame("Elden Ring");
        assertEquals("Mage", game.layouts.get(0).name);
        assertEquals(3, game.layouts.get(0).elements.size()); // with the button for the panel
        assertEquals("Mage true", notified.get(0));

        apply(proposal("{'new_layout':{'game':'elden ring','name':'Mage','elements':[{'type':'button','x':9,'y':8,'keys':['pad:a']}]}}"));
        assertEquals(2, game.layouts.size());
        assertFalse(game.layouts.get(1).name.equals("Mage"));

        game.layouts.remove(1);
        undo(proposal);
        assertNull(store.findGame("Elden Ring"));
        assertEquals("gone false", notified.get(notified.size() - 1));
        assertTrue(proposal("{'new_layout':{'game':'X','elements':[]}}").isEmpty());
    }

    // Services

    @Test
    public void keysBelongToTheirServer() {
        Provider provider = Provider.of(Provider.PRESETS[3]);
        Providers.save(context, provider, "secret");
        assertEquals("secret", Providers.key(context, Providers.all(context).get(0)));
        Provider moved = provider.copy();
        moved.url = "https://example.com/v1";
        assertEquals("", Providers.key(context, moved));
        Providers.save(context, moved, "other");
        assertEquals("", Providers.key(context, provider));
        assertEquals("other", Providers.key(context, Providers.current(context)));
        Providers.delete(context, moved);
        assertNull(Providers.current(context));
        assertEquals("", Providers.key(context, moved));
        context.getSharedPreferences("ai", Context.MODE_PRIVATE).edit().putString("providers", "[{\"id\":\"x\",\"protocol\":\"new\"},null]").apply();
        assertEquals(Provider.Protocol.openai, Providers.current(context).protocol);
    }
}
