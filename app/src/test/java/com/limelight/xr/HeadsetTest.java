package com.limelight.xr;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Looper;

import androidx.preference.PreferenceManager;

import com.limelight.Game;
import com.limelight.PcView;
import com.limelight.computers.ComputerManagerService.ComputerManagerBinder;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvApp;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.shadows.ShadowMoonBridge;
import com.limelight.utils.ServerHelper;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowDisplayManager;

/** Which activity shows a stream, and the way back. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class, shadows = ShadowMoonBridge.class)
public class HeadsetTest {
    private static final NvApp POE = new NvApp("Path of Exile 2", "6D1B2E0C-0000-4000-8000-000000000002", 2, false);

    private Activity activity;
    private SharedPreferences prefs;

    @Before
    public void setUp() {
        ShadowDialog.reset();
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        prefs = PreferenceManager.getDefaultSharedPreferences(activity);
    }

    static void putOnHeadset(Activity activity) {
        shadowOf(activity.getPackageManager()).setSystemFeature("oculus.hardware.standalone_vr", true);
    }

    private Intent start(NvApp app) {
        ComputerDetails computer = new ComputerDetails();
        computer.uuid = "5b0a7f3e-0000-4000-8000-1f2e3d4c5b6a";
        computer.name = "PC";
        computer.activeAddress = new ComputerDetails.AddressTuple("192.168.1.2", 47989);
        ComputerManagerBinder binder = mock(ComputerManagerBinder.class);
        when(binder.getUniqueId()).thenReturn("0123456789ABCDEF");
        return ServerHelper.createStartIntent(activity, app, computer, binder, false);
    }

    @Test
    public void phoneStreamsAsBefore() {
        Intent intent = start(POE);
        assertEquals(Game.class.getName(), intent.getComponent().getClassName());
        assertNull(intent.getAction());
        assertEquals(0, intent.getFlags());
    }

    @Test
    public void headsetStreamsInTheImmersiveView() {
        putOnHeadset(activity);
        ShadowDisplayManager.addDisplay("w1280dp-h720dp"); // Quest has virtual displays for its windows
        prefs.edit().putBoolean("checkbox_enable_fullexdisplay", true).commit();
        Intent intent = start(POE);
        assertEquals(ImmersiveActivity.class.getName(), intent.getComponent().getClassName());
        assertTrue(intent.hasCategory("com.oculus.intent.category.VR"));
        assertTrue((intent.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK) != 0);
        assertEquals("192.168.1.2", intent.getStringExtra(Game.EXTRA_HOST));
        assertEquals(2, intent.getIntExtra(Game.EXTRA_APP_ID, 0));
    }

    @Test
    public void userCanChooseAWindow() {
        putOnHeadset(activity);
        prefs.edit().putBoolean(Headset.IMMERSIVE_PREFERENCE, false).commit();
        assertEquals(Game.class.getName(), start(POE).getComponent().getClassName());
    }

    @Test
    public void gamepadForAnotherScreenStaysInAWindow() {
        putOnHeadset(activity);
        Intent intent = start(new NvApp("Remote Input", NvApp.REMOTE_INPUT_UUID, 7, false));
        assertEquals(Game.class.getName(), intent.getComponent().getClassName());
    }

    @Test
    public void headsetStartsWithAHigherResolution() {
        Headset.applyDefaults(activity);
        assertFalse("Not on a phone", prefs.contains(PreferenceConfiguration.RESOLUTION_PREF_STRING));
        putOnHeadset(activity);
        Headset.applyDefaults(activity);
        assertEquals("1920x1080", prefs.getString(PreferenceConfiguration.RESOLUTION_PREF_STRING, ""));
        prefs.edit().putString(PreferenceConfiguration.RESOLUTION_PREF_STRING, "1280x720").commit();
        Headset.applyDefaults(activity);
        assertEquals("1280x720", prefs.getString(PreferenceConfiguration.RESOLUTION_PREF_STRING, ""));
    }

    @Test
    public void failureIsExplainedOnceInTheWindow() {
        Headset.openWindow(activity, "xrCreateInstance: XR_ERROR_RUNTIME_UNAVAILABLE");
        Intent home = shadowOf(activity).getNextStartedActivity();
        assertTrue(home.hasCategory(Intent.CATEGORY_HOME));
        PendingIntent pending = home.getParcelableExtra("extra_launch_in_home_pending_intent");
        Intent window = shadowOf(pending).getSavedIntent();
        assertEquals(PcView.class.getName(), window.getComponent().getClassName());

        Activity shown = Robolectric.buildActivity(Activity.class, window).setup().get();
        Headset.showFailure(shown);
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        assertTrue(String.valueOf(shadowOf(dialog).getMessage()).contains("XR_ERROR_RUNTIME_UNAVAILABLE"));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        putOnHeadset(activity);
        assertFalse(Headset.isImmersive(activity));
        ShadowDialog.reset();
        Headset.showFailure(shown);
        assertNull(ShadowDialog.getLatestDialog());
    }
}
