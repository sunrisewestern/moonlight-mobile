package com.limelight.preferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.XmlResourceParser;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;

import androidx.appcompat.app.ActionBar;
import androidx.preference.EditTextPreference;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceManager;
import androidx.preference.PreferenceScreen;
import androidx.preference.TwoStatePreference;
import androidx.test.core.app.ApplicationProvider;

import com.limelight.EditProfileActivity;
import com.limelight.R;
import com.limelight.profiles.ProfilesManager;
import com.limelight.profiles.SettingsProfile;
import com.limelight.shadows.ShadowGameManager;
import com.limelight.shadows.ShadowMoonBridge;
import com.limelight.xr.Headset;
import com.limelight.xr.TouchBindingsActivity;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.xmlpull.v1.XmlPullParser;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, shadows = {ShadowMoonBridge.class, ShadowGameManager.class}, qualifiers = "zh-rCN-w412dp-h915dp-port")
public class SettingsScreenTest {
    private static final String WIDE = "zh-rCN-w915dp-h412dp-land";
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";

    private Context context;
    private SharedPreferences prefs;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        prefs = PreferenceManager.getDefaultSharedPreferences(context);
        for (String feature : new String[]{PackageManager.FEATURE_TOUCHSCREEN, PackageManager.FEATURE_USB_HOST,
                PackageManager.FEATURE_SENSOR_GYROSCOPE, "android.software.picture_in_picture"}) {
            shadowOf(context.getPackageManager()).setSystemFeature(feature, true);
        }
    }

    @After
    public void forgetProfiles() {
        for (SettingsProfile profile : ProfilesManager.getInstance().getProfiles()) {
            ProfilesManager.getInstance().delete(profile.getUuid());
        }
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idleFor(600, TimeUnit.MILLISECONDS);
    }

    private static ActivityController<StreamSettings> open() {
        ActivityController<StreamSettings> controller = Robolectric.buildActivity(StreamSettings.class).setup();
        idle();
        return controller;
    }

    private static SettingsHubFragment hub(SettingsActivity activity) {
        return (SettingsHubFragment) activity.getSupportFragmentManager().findFragmentById(R.id.settings_hub);
    }

    private static SettingsFragment page(SettingsActivity activity) {
        return (SettingsFragment) activity.getSupportFragmentManager().findFragmentById(R.id.stream_settings);
    }

    private static boolean isShown(SettingsActivity activity, int pane) {
        return activity.findViewById(pane).getVisibility() == View.VISIBLE;
    }

    private static List<Preference> all(PreferenceGroup group, List<Preference> found) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference preference = group.getPreference(i);
            found.add(preference);
            if (preference instanceof PreferenceGroup) {
                all((PreferenceGroup) preference, found);
            }
        }
        return found;
    }

    private static List<String> titles(PreferenceGroup group) {
        List<String> titles = new ArrayList<>();
        for (Preference preference : all(group, new ArrayList<>())) {
            titles.add(String.valueOf(preference.getTitle()));
        }
        return titles;
    }

    private static void search(SettingsActivity activity, String text) {
        ((EditText) activity.findViewById(R.id.settings_search)).setText(text);
        idle();
    }

    @Test
    public void everyPageOpensOnNarrowScreens() {
        StreamSettings activity = open().get();
        assertTrue(isShown(activity, R.id.settings_hub));
        assertFalse(isShown(activity, R.id.stream_settings));
        int count = 0;
        for (Preference preference : all(hub(activity).getPreferenceScreen(), new ArrayList<>())) {
            if (preference instanceof PreferenceScreen) {
                preference.performClick();
                idle();
                assertEquals(preference.getKey(), page(activity).getPreferenceScreen().getKey());
                assertFalse(isShown(activity, R.id.settings_hub));
                assertTrue(isShown(activity, R.id.stream_settings));
                ActionBar bar = activity.getSupportActionBar();
                assertNotNull(bar);
                assertEquals(String.valueOf(preference.getTitle()), String.valueOf(bar.getTitle()));
                activity.getOnBackPressedDispatcher().onBackPressed();
                assertTrue(isShown(activity, R.id.settings_hub));
                assertFalse("only this page is closed", activity.isFinishing());
                count++;
            }
        }
        assertTrue(count >= 10);
        activity.getOnBackPressedDispatcher().onBackPressed();
        assertTrue(activity.isFinishing());
    }

    @Test
    @Config(qualifiers = WIDE)
    public void wideScreensShowBoth() {
        StreamSettings activity = open().get();
        assertTrue(isShown(activity, R.id.settings_hub) && isShown(activity, R.id.stream_settings));
        assertEquals("page_video", page(activity).getPreferenceScreen().getKey());
        hub(activity).findPreference("page_gamepad").performClick();
        idle();
        assertEquals("page_gamepad", page(activity).getPreferenceScreen().getKey());
        assertTrue(isShown(activity, R.id.settings_hub));
        activity.getOnBackPressedDispatcher().onBackPressed();
        assertTrue(activity.isFinishing());
    }

    /** Disabled settings could otherwise never be enabled, or the app would crash. */
    @Test
    public void settingsOnlyDependOnSettingsOfTheSamePage() throws Exception {
        String page = null;
        Map<String, String> pages = new HashMap<>();
        Map<String, String> dependencies = new HashMap<>();
        try (XmlResourceParser parser = context.getResources().getXml(R.xml.preferences)) {
            for (int event = parser.next(); event != XmlPullParser.END_DOCUMENT; event = parser.next()) {
                String key = event == XmlPullParser.START_TAG ? parser.getAttributeValue(ANDROID, "key") : null;
                if (key != null && key.startsWith("page_")) {
                    page = key;
                } else if (key != null && !key.startsWith("group_")) {
                    assertNull("twice: " + key, pages.put(key, page));
                    String dependency = parser.getAttributeValue(ANDROID, "dependency");
                    if (dependency != null) {
                        dependencies.put(key, dependency);
                    }
                }
            }
        }
        assertTrue(pages.size() > 110);
        assertTrue(dependencies.size() > 25);
        for (Map.Entry<String, String> dependency : dependencies.entrySet()) {
            assertEquals(dependency.toString(), pages.get(dependency.getValue()), pages.get(dependency.getKey()));
        }
    }

    @Test
    public void searchingLeadsToTheSetting() {
        StreamSettings activity = open().get();
        String[][] searches = {{"码率", "视频码率"}, {"帧率", "视频帧率"}, {"振动", "启用手柄震动"}, {"bitrate", "视频码率"},
                {"手柄", "手柄"}, {"cursor", "通过手柄模拟鼠标"}, {"  HDR ", "画面"}, {"黑边", "视频缩放模式"}, {"触控 灵敏度", "触控屏幕灵敏度"},
                {"language", "语言"}, {"陀螺仪", "允许使用手柄的运动传感器"}, {"Codec", "视频编码格式"}};
        for (String[] search : searches) {
            search(activity, search[0]);
            List<String> found = titles(hub(activity).getPreferenceScreen());
            assertTrue(search[0] + ": " + found, found.subList(0, Math.min(4, found.size())).contains(search[1]));
        }
        search(activity, "死区");
        Preference deadZone = hub(activity).getPreferenceScreen().getPreference(0);
        if (!"调整摇杆死区".contentEquals(deadZone.getTitle())) {
            deadZone = hub(activity).getPreferenceScreen().getPreference(1);
        }
        assertEquals("调整摇杆死区", deadZone.getTitle());
        assertEquals("手柄 › 基本", deadZone.getSummary());
        deadZone.performClick();
        idle();
        assertEquals("page_gamepad", page(activity).getPreferenceScreen().getKey());
        assertNotNull(page(activity).findPreference("seekbar_deadzone"));

        activity.getOnBackPressedDispatcher().onBackPressed();
        assertTrue("the results are still there", titles(hub(activity).getPreferenceScreen()).contains("调整摇杆死区"));
        search(activity, "没有这种设置");
        assertEquals("没有找到与“没有这种设置”有关的设置", titles(hub(activity).getPreferenceScreen()).get(0));
        activity.findViewById(R.id.settings_search_clear).performClick();
        idle();
        assertNotNull(hub(activity).findPreference("page_gamepad"));
    }

    @Test
    @Config(qualifiers = WIDE)
    public void valuesAreShownAndFollowEachOther() {
        StreamSettings activity = open().get();
        ListPreference resolution = page(activity).findPreference("list_resolution");
        Preference bitrate = page(activity).findPreference("seekbar_bitrate_kbps");
        prefs.edit().putString("list_resolution", "1280x720").putString("list_fps", "60").putInt("seekbar_bitrate_kbps", 10000).commit();
        idle();
        assertTrue(bitrate.getSummary().toString(), bitrate.getSummary().toString().startsWith("10.0 Mbps\n"));
        Preference video = hub(activity).findPreference("page_video");
        assertTrue(video.getSummary().toString(), video.getSummary().toString().startsWith("1280×720 · 60 FPS · 10 Mbps"));

        assertTrue(resolution.callChangeListener("1920x1080"));
        resolution.setValue("1920x1080");
        idle();
        assertTrue(resolution.getSummary().toString(), resolution.getSummary().toString().startsWith(resolution.getEntry().toString()));
        assertEquals(PreferenceConfiguration.getDefaultBitrate("1920x1080", "60"), prefs.getInt("seekbar_bitrate_kbps", 0));
        assertFalse(bitrate.getSummary().toString().startsWith("10.0 Mbps"));
        assertTrue(video.getSummary().toString(), video.getSummary().toString().startsWith("1920×1080 · 60 FPS · "));
    }

    @Test
    @Config(qualifiers = WIDE)
    public void ownResolutionsAndFrameRatesCanBeChosen() {
        StreamSettings activity = open().get();
        EditTextPreference own = page(activity).findPreference("edit_diy_w_h");
        String before = prefs.getString("edit_diy_w_h", null);
        assertFalse(own.callChangeListener("nonsense"));
        assertEquals(before, prefs.getString("edit_diy_w_h", null));
        own.callChangeListener("2000X1000");
        idle();
        assertEquals("2000x1000", prefs.getString("edit_diy_w_h", null));
        ListPreference resolution = page(activity).findPreference("list_resolution");
        assertTrue(resolution.findIndexOfValue("2000x1000") >= 0);
        ((EditTextPreference) page(activity).findPreference("custom_refresh_rate")).callChangeListener("59.940");
        idle();
        assertTrue(((ListPreference) page(activity).findPreference("list_fps")).findIndexOfValue("59.94") >= 0);
        ((EditTextPreference) page(activity).findPreference("edit_diy_bitrate")).callChangeListener("33.5");
        assertEquals(33500, prefs.getInt("seekbar_bitrate_kbps", 0));
    }

    private static int colorOf(OpacityPreview preview, int percent) {
        preview.setPercent(percent);
        Bitmap bitmap = Bitmap.createBitmap(preview.getWidth(), preview.getHeight(), Bitmap.Config.ARGB_8888);
        preview.draw(new Canvas(bitmap));
        return bitmap.getPixel(preview.getWidth() / 8, preview.getHeight() / 2); // in the middle of the first control
    }

    private static int difference(int a, int b) {
        return Math.abs(Color.red(a) - Color.red(b)) + Math.abs(Color.green(a) - Color.green(b)) + Math.abs(Color.blue(a) - Color.blue(b));
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void theOpacityOfControlsCanBeSeenWhileItChanges() {
        assertNull(OpacityPreview.of(context, "seekbar_deadzone"));
        for (String key : new String[]{"seekbar_osc_opacity", "seekbar_osc_free_analog_stick_opacity", "seekbar_keyboard_axi_opacity"}) {
            OpacityPreview preview = OpacityPreview.of(context, key);
            preview.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
            preview.layout(0, 0, 800, preview.getMeasuredHeight());
            int invisible = colorOf(preview, 0), faint = colorOf(preview, 30), opaque = colorOf(preview, 100);
            assertTrue(key, difference(invisible, faint) > 5);
            assertTrue(key, difference(invisible, opaque) > 2 * difference(invisible, faint));
        }
    }

    /** These two were saved under another name than they were read. */
    @Test
    public void switchesThatHadNoEffectWork() {
        assertFalse(PreferenceConfiguration.readPreferences(context).enableJoyConFix);
        assertFalse(PreferenceConfiguration.readPreferences(context).forceTightThresholds);
        StreamSettings activity = open().get();
        activity.openPage("page_gamepad", "checkbox_enable_joyconfix");
        idle();
        page(activity).findPreference("checkbox_enable_joyconfix").performClick();
        activity.openPage("page_video_more", null);
        idle();
        page(activity).findPreference("checkbox_forceTightThresholds").performClick();
        assertTrue(PreferenceConfiguration.readPreferences(context).enableJoyConFix);
        assertTrue(PreferenceConfiguration.readPreferences(context).forceTightThresholds);
    }

    @Test
    public void anotherLanguageIsUsedAtOnce() {
        ActivityController<StreamSettings> controller = open();
        controller.get().openPage("page_about", null);
        idle();
        ListPreference language = page(controller.get()).findPreference("list_languages");
        assertTrue(language.callChangeListener("en"));
        language.setValue("en");
        idle();
        StreamSettings activity = controller.get();
        assertEquals("Language", activity.getString(R.string.title_language_list));
        assertEquals("page_about", page(activity).getPreferenceScreen().getKey());
        assertEquals("Language", String.valueOf(page(activity).findPreference("list_languages").getTitle()));
    }

    @Test
    public void changesFromElsewhereAreShownWhenComingBack() {
        ActivityController<StreamSettings> controller = open();
        controller.get().openPage("page_interface", null);
        idle();
        boolean before = ((TwoStatePreference) page(controller.get()).findPreference("checkbox_disable_warnings")).isChecked();
        controller.pause().stop();
        prefs.edit().putBoolean("checkbox_disable_warnings", !before).commit();
        controller.restart().start().resume();
        idle();
        assertEquals(!before, ((TwoStatePreference) page(controller.get()).findPreference("checkbox_disable_warnings")).isChecked());
    }

    @Test
    public void profilesAreEditedOnTheSamePages() {
        prefs.edit().putBoolean("checkbox_disable_warnings", false).commit();
        ActivityController<EditProfileActivity> controller = Robolectric.buildActivity(EditProfileActivity.class).setup();
        idle();
        EditProfileActivity activity = controller.get();
        assertNull("the language belongs to the app", hub(activity).findPreference("page_about"));
        assertEquals("界面与菜单", String.valueOf(hub(activity).findPreference("page_interface").getTitle()));
        activity.openPage("page_interface", null);
        idle();
        page(activity).findPreference("checkbox_disable_warnings").performClick();
        idle();
        assertFalse(prefs.getBoolean("checkbox_disable_warnings", true));
        assertEquals("*禁用错误提示", String.valueOf(page(activity).findPreference("checkbox_disable_warnings").getTitle()));
        assertEquals("*界面与菜单", String.valueOf(hub(activity).findPreference("page_interface").getTitle()));

        controller.recreate(); // for example because the system language has changed
        idle();
        activity = controller.get();
        assertTrue("nothing is lost", ((TwoStatePreference) page(activity).findPreference("checkbox_disable_warnings")).isChecked());
        shadowOf(activity).clickMenuItem(R.id.action_save);
        assertTrue(activity.isFinishing());
        assertEquals(1, ProfilesManager.getInstance().getProfiles().size());
        SettingsProfile profile = ProfilesManager.getInstance().getProfiles().get(0);
        assertEquals(true, profile.getOptions().get("checkbox_disable_warnings"));

        ProfilesManager.getInstance().load(context); // from the file, where all numbers have the same type
        activity = Robolectric.buildActivity(EditProfileActivity.class, new Intent()
                .putExtra("profileUuid", profile.getUuid().toString())).setup().get();
        idle();
        assertEquals("*界面与菜单", String.valueOf(hub(activity).findPreference("page_interface").getTitle()));
        assertEquals("画面", String.valueOf(hub(activity).findPreference("page_video").getTitle()));
        assertEquals("手柄", String.valueOf(hub(activity).findPreference("page_gamepad").getTitle()));
    }

    @Test
    public void onlyHeadsetsHaveSettingsForThem() {
        StreamSettings phone = open().get();
        phone.openPage("page_gamepad", null);
        idle();
        assertNull(page(phone).findPreference(Headset.IMMERSIVE_PREFERENCE));
        assertFalse(titles(page(phone).getPreferenceScreen()).contains(context.getString(R.string.settings_headset)));

        shadowOf(context.getPackageManager()).setSystemFeature("oculus.hardware.standalone_vr", true);
        StreamSettings headset = open().get();
        headset.openPage("page_gamepad", null);
        idle();
        assertTrue(((TwoStatePreference) page(headset).findPreference(Headset.IMMERSIVE_PREFERENCE)).isChecked());
        page(headset).findPreference("option_headset_buttons").performClick();
        assertEquals(TouchBindingsActivity.class.getName(),
                shadowOf(headset).getNextStartedActivity().getComponent().getClassName());
    }

    @Test
    public void devicesWithoutTouchscreenHaveNoTouchPage() {
        shadowOf(context.getPackageManager()).setSystemFeature(PackageManager.FEATURE_TOUCHSCREEN, false);
        StreamSettings activity = open().get();
        assertNull(hub(activity).findPreference("page_touch"));
        search(activity, "触控布局");
        assertFalse(titles(hub(activity).getPreferenceScreen()).contains("触控布局"));
    }
}
