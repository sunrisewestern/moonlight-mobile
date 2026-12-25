package com.limelight.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Looper;

import androidx.preference.PreferenceManager;
import androidx.test.core.app.ApplicationProvider;

import com.limelight.DebugInfoActivity;
import com.limelight.ProfilesActivity;
import com.limelight.R;
import com.limelight.nvstream.http.HostHttpResponseException;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.profiles.ProfilesManager;
import com.limelight.profiles.SettingsProfile;
import com.limelight.shadows.ShadowGameManager;
import com.limelight.shadows.ShadowMoonBridge;
import com.limelight.ui.LocalizedActivity;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** The phone uses English in these tests. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, shadows = {ShadowMoonBridge.class, ShadowGameManager.class}, qualifiers = "en-rUS-port")
public class AppLanguageTest {
    private static final String CHINESE = "取消";

    private Context context;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
    }

    @After
    public void forgetProfiles() {
        for (SettingsProfile profile : ProfilesManager.getInstance().getProfiles()) {
            ProfilesManager.getInstance().delete(profile.getUuid());
        }
    }

    private void choose(String language) {
        PreferenceManager.getDefaultSharedPreferences(context).edit()
                .putString(PreferenceConfiguration.LANGUAGE_PREF_STRING, language).commit();
    }

    @Test
    public void everyActivityUsesTheLanguage() throws Exception {
        int count = 0;
        for (ActivityInfo info : context.getPackageManager()
                .getPackageInfo(context.getPackageName(), PackageManager.GET_ACTIVITIES).activities) {
            if (info.name.startsWith("com.limelight.")) {
                assertTrue(info.name, LocalizedActivity.class.isAssignableFrom(Class.forName(info.name)));
                count++;
            }
        }
        assertTrue(count > 10);
    }

    @Test
    public void withoutAChoiceThePhoneDecides() {
        assertEquals("Cancel", Robolectric.buildActivity(ProfilesActivity.class).setup().get().getString(R.string.cancel));
        RuntimeEnvironment.setQualifiers("zh-rTW");
        assertEquals("取消", Robolectric.buildActivity(ProfilesActivity.class).setup().get().getString(R.string.cancel));
    }

    @Test
    public void theLanguageDoesNotReplaceAnythingElse() {
        RuntimeEnvironment.setQualifiers("+land-night");
        choose("zh-CN");
        Activity activity = Robolectric.buildActivity(DebugInfoActivity.class).setup().get();
        assertEquals(CHINESE, activity.getString(R.string.cancel));
        Configuration configuration = activity.getResources().getConfiguration();
        assertEquals(Configuration.ORIENTATION_LANDSCAPE, configuration.orientation);
        assertEquals(Configuration.UI_MODE_NIGHT_YES, configuration.uiMode & Configuration.UI_MODE_NIGHT_MASK);
    }

    @Test
    public void onlyTheLanguageChanges() {
        RuntimeEnvironment.setFontScale(1.3f);
        choose("zh-CN");
        Configuration original = context.getResources().getConfiguration();
        Configuration changed = AppLanguage.wrap(context).getResources().getConfiguration();
        assertEquals("zh", changed.locale.getLanguage());
        assertEquals("CN", changed.locale.getCountry());
        assertEquals(1.3f, changed.fontScale, 0);
        assertEquals(original.densityDpi, changed.densityDpi);
        assertEquals(original.uiMode, changed.uiMode);
    }

    /** Services and notifications use the texts of the application. */
    @Test
    public void theApplicationFollowsAtOnce() {
        assertEquals("Cancel", context.getString(R.string.cancel));
        choose("zh-CN");
        assertEquals(CHINESE, context.getString(R.string.cancel));
        choose("de");
        assertEquals("Ja", context.getString(R.string.yes));
        choose(PreferenceConfiguration.DEFAULT_LANGUAGE);
        assertEquals("Cancel", context.getString(R.string.cancel));
    }

    @Test
    public void openActivitiesFollowWhenTheyAreShownAgain() {
        ActivityController<ProfilesActivity> controller = Robolectric.buildActivity(ProfilesActivity.class).setup();
        ProfilesActivity before = controller.get();
        controller.pause().stop();
        choose("zh-CN");
        controller.restart().start();
        shadowOf(Looper.getMainLooper()).idle();
        assertNotSame(before, controller.get());
        assertEquals(CHINESE, controller.get().getString(R.string.cancel));
    }

    /** A profile contains all settings as they were when it was made. */
    @Test
    public void aSettingsProfileDoesNotChangeTheLanguage() {
        Map<String, Object> options = new HashMap<>();
        options.put(PreferenceConfiguration.LANGUAGE_PREF_STRING, PreferenceConfiguration.DEFAULT_LANGUAGE);
        UUID id = UUID.randomUUID();
        ProfilesManager.getInstance().add(new SettingsProfile(id, "Work", 0, 0, options));
        ProfilesManager.getInstance().setActive(id);
        choose("zh-CN");
        assertEquals(CHINESE, Robolectric.buildActivity(ProfilesActivity.class).setup().get().getString(R.string.cancel));
    }

    @Test
    public void errorsAreExplained() {
        choose("zh-CN");
        assertEquals("连接超时", Messages.of(context, new SocketTimeoutException("failed to connect to /192.168.1.2")));
        assertEquals("主机返回错误：Busy（错误代码：503）", Messages.of(context, new HostHttpResponseException(503, "Busy")));
        assertEquals("出错了：IOException", Messages.of(context, new IOException()));
        assertEquals("初始化视频流", Messages.stage(context, "video stream initialization"));
        assertEquals("Desktop", Messages.stage(context, "Desktop"));
    }
}
