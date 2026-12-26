package com.limelight.utils;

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
import android.content.Intent;
import android.os.Looper;
import android.widget.TextView;

import androidx.preference.PreferenceManager;

import com.limelight.Game;
import com.limelight.R;
import com.limelight.computers.ComputerManagerService.ComputerManagerBinder;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.shadows.ShadowMoonBridge;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowDisplayManager;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;

/** Starting this phone as a gamepad, and finding out for which game. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class, shadows = ShadowMoonBridge.class)
public class GamepadModeTest {
    private static final NvApp INPUT = new NvApp("Remote Input", NvApp.REMOTE_INPUT_UUID, 7, false);
    private static final NvApp POE = new NvApp("Path of Exile 2", "6D1B2E0C-0000-4000-8000-000000000002", 2, false);
    private static final int VIEW_AND_LIST = 0x03000000;
    private static final int ALL_INPUTS = 0x00001F00;

    private Activity activity;
    private ComputerDetails computer;
    private ComputerManagerBinder binder;

    @Before
    public void setUp() {
        ShadowDialog.reset();
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        computer = new ComputerDetails();
        computer.uuid = "5b0a7f3e-0000-4000-8000-1f2e3d4c5b6a";
        computer.name = "PC";
        computer.state = ComputerDetails.State.ONLINE;
        computer.activeAddress = new ComputerDetails.AddressTuple("192.168.1.2", 47989);
        computer.externalPort = 47989;
        binder = mock(ComputerManagerBinder.class);
        when(binder.getUniqueId()).thenReturn("0123456789ABCDEF");
    }

    private Intent start(int permission, NvApp... apps) {
        GamepadMode.start(activity, computer, binder, permission, Arrays.asList(apps));
        return shadowOf(activity).getNextStartedActivity();
    }

    private void assertExplained(int message) {
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        assertTrue(dialog.isShowing());
        assertEquals(activity.getString(message), ((TextView) dialog.findViewById(android.R.id.message)).getText().toString());
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("https://192.168.1.2:47990", shadowOf(activity).getNextStartedActivity().getDataString());
    }

    @Test
    public void onlyTheInputIsStarted() {
        Intent intent = start(VIEW_AND_LIST | ALL_INPUTS, POE, INPUT);
        assertEquals(Game.class.getName(), intent.getComponent().getClassName());
        assertEquals(NvApp.REMOTE_INPUT_UUID, intent.getStringExtra(Game.EXTRA_APP_UUID));
        assertEquals(7, intent.getIntExtra(Game.EXTRA_APP_ID, 0));
        assertTrue(intent.getBooleanExtra(Game.EXTRA_SHOW_CONTROLS, false));
        assertFalse(intent.getBooleanExtra(Game.EXTRA_VDISPLAY, true));
        assertNull(ShadowDialog.getLatestDialog());
    }

    @Test
    public void otherHostsDoNotTellThePermissions() {
        assertEquals(Game.class.getName(), start(-1, INPUT).getComponent().getClassName());
    }

    @Test
    public void theUserLearnsWhatIsMissing() {
        assertNull(start(VIEW_AND_LIST | ALL_INPUTS, POE));
        assertExplained(R.string.gamepad_mode_missing);
    }

    @Test
    public void theUserLearnsThatInputIsNotAllowed() {
        assertNull(start(VIEW_AND_LIST, POE, INPUT));
        assertExplained(R.string.gamepad_mode_forbidden);
    }

    @Test
    public void theControlsStayOnThePhone() {
        PreferenceManager.getDefaultSharedPreferences(activity).edit()
                .putBoolean("checkbox_enable_fullexdisplay", true).commit();
        ShadowDisplayManager.addDisplay("w1280dp-h720dp");
        Intent game = ServerHelper.createStartIntent(activity, POE, computer, binder, false);
        assertEquals(ExternalDisplayControlActivity.class.getName(), game.getComponent().getClassName());
        Intent intent = start(-1, INPUT);
        assertEquals(Game.class.getName(), intent.getComponent().getClassName());
        assertFalse(intent.hasExtra(Game.EXTRA_DISPLAY_ID));
    }

    @Test
    public void theRunningGameIsReportedOnce() throws Exception {
        NvHTTP http = mock(NvHTTP.class);
        when(http.getServerInfo(true)).thenReturn("info");
        when(http.getAppList()).thenReturn(new LinkedList<>(Arrays.asList(POE, INPUT)));
        List<String> games = new ArrayList<>();
        RunningGameWatcher watcher = new RunningGameWatcher(http, game -> games.add(game.getAppName()));

        String[] running = {null, "", NvApp.REMOTE_INPUT_UUID, POE.getAppUUID(), POE.getAppUUID(), "", POE.getAppUUID(), "unknown"};
        for (String uuid : running) {
            when(http.getCurrentGameUUID("info")).thenReturn(uuid);
            watcher.check();
        }
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("[Path of Exile 2]", games.toString());
        watcher.stop();
    }

    @Test
    public void aHostThatDoesNotAnswerIsAskedAgain() throws Exception {
        NvHTTP http = mock(NvHTTP.class);
        when(http.getServerInfo(true)).thenThrow(new IOException("away")).thenReturn("info");
        when(http.getCurrentGameUUID("info")).thenReturn(POE.getAppUUID());
        when(http.getAppList()).thenReturn(new LinkedList<>(Arrays.asList(POE)));
        List<NvApp> games = new ArrayList<>();
        RunningGameWatcher watcher = new RunningGameWatcher(http, games::add);
        watcher.check();
        watcher.check();
        watcher.stop();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("nobody is interested anymore", 0, games.size());

        RunningGameWatcher next = new RunningGameWatcher(http, games::add);
        next.check();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(1, games.size());
        next.stop();
    }
}
