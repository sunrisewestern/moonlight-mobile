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
import org.robolectric.shadows.ShadowToast;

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
    private static final int ALL_ACTIONS = 0x07000000;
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
        return start(permission, null, apps);
    }

    private Intent start(int permission, String running, NvApp... apps) {
        ShadowDialog.reset();
        ComputerDetails host = new ComputerDetails();
        host.permission = permission;
        host.runningGameUUID = running;
        GamepadMode.start(activity, computer, binder, host, Arrays.asList(apps));
        return shadowOf(activity).getNextStartedActivity();
    }

    /** The dialog that is shown instead of the gamepad. */
    private static AlertDialog dialog() {
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        assertTrue(dialog.isShowing());
        return dialog;
    }

    private static String message() {
        return ((TextView) dialog().findViewById(android.R.id.message)).getText().toString();
    }

    private static void press(int button) {
        dialog().getButton(button).performClick();
        shadowOf(Looper.getMainLooper()).idle();
    }

    private String forbidden(int... names) {
        List<String> texts = new ArrayList<>();
        for (int name : names) {
            texts.add("• " + activity.getString(name));
        }
        return activity.getString(R.string.gamepad_mode_forbidden, String.join("\n", texts));
    }

    @Test
    public void onlyTheInputIsStarted() {
        Intent intent = start(ALL_ACTIONS | ALL_INPUTS, POE, INPUT);
        assertEquals(Game.class.getName(), intent.getComponent().getClassName());
        assertEquals(NvApp.REMOTE_INPUT_UUID, intent.getStringExtra(Game.EXTRA_APP_UUID));
        assertEquals(7, intent.getIntExtra(Game.EXTRA_APP_ID, 0));
        assertTrue(intent.getBooleanExtra(Game.EXTRA_SHOW_CONTROLS, false));
        assertFalse(intent.getBooleanExtra(Game.EXTRA_VDISPLAY, true));
        assertNull(ShadowDialog.getLatestDialog());
    }

    /** This fork of Apollo has its own UUIDs. */
    @Test
    public void vibepolloWorksToo() {
        NvApp input = new NvApp("\u200B\u200C   Remote Input", NvApp.VIBEPOLLO_REMOTE_INPUT_UUID, 2147483516, false);
        NvApp monitor = new NvApp("Remote Monitor", "9a1c5a25-58fe-40e0-b9aa-7d3f00000005", 2147483515, false);
        Intent intent = start(ALL_ACTIONS | ALL_INPUTS, POE, monitor, input);
        assertEquals(Game.class.getName(), intent.getComponent().getClassName());
        assertEquals(NvApp.VIBEPOLLO_REMOTE_INPUT_UUID, intent.getStringExtra(Game.EXTRA_APP_UUID));
        assertEquals(2147483516, intent.getIntExtra(Game.EXTRA_APP_ID, 0));
        assertTrue(NvApp.isRemoteInput(intent.getStringExtra(Game.EXTRA_APP_UUID)));
        assertFalse(NvApp.isRemoteInput(monitor.getAppUUID()));
        assertFalse(NvApp.isRemoteInput(null));
    }

    @Test
    public void otherHostsDoNotTellThePermissions() {
        assertEquals(Game.class.getName(), start(-1, INPUT).getComponent().getClassName());
    }

    @Test
    public void theUserLearnsWhichSettingIsMissing() {
        assertNull(start(ALL_ACTIONS | ALL_INPUTS, POE));
        assertEquals(activity.getString(R.string.gamepad_mode_missing), message());
        press(AlertDialog.BUTTON_NEUTRAL);
        assertEquals("https://192.168.1.2:47990", shadowOf(activity).getNextStartedActivity().getDataString());
    }

    /** What Apollo allows every device but the first one that was paired. */
    @Test
    public void everythingThatIsMissingIsListedAtOnce() {
        assertNull(start(VIEW_AND_LIST, POE));
        String permissions = forbidden(R.string.gamepad_mode_permission_launch, R.string.gamepad_mode_permission_gamepad,
                R.string.gamepad_mode_permission_mouse, R.string.gamepad_mode_permission_keyboard);
        assertEquals("1. " + activity.getString(R.string.gamepad_mode_missing) + "\n\n2. " + permissions, message());

        assertNull(start(VIEW_AND_LIST, POE, INPUT));
        assertEquals("the setting is done", permissions, message());
    }

    @Test
    public void withoutAListNobodyKnowsTheSetting() {
        assertNull(start(ALL_INPUTS, new NvApp("Permission Denied", "", 114514, false)));
        assertEquals(forbidden(R.string.gamepad_mode_permission_list, R.string.gamepad_mode_permission_launch), message());
    }

    @Test
    public void otherHostsDoNotHaveThisMode() {
        assertNull(start(-1, POE));
        assertEquals(activity.getString(R.string.gamepad_mode_other_host), message());
    }

    @Test
    public void aDeviceThatMayOnlyWatchCanJoinARunningGame() {
        assertNull(start(VIEW_AND_LIST | ALL_INPUTS, POE, INPUT));
        assertEquals(forbidden(R.string.gamepad_mode_permission_launch), message());
        assertEquals(Game.class.getName(),
                start(VIEW_AND_LIST | ALL_INPUTS, POE.getAppUUID(), POE, INPUT).getComponent().getClassName());
        assertNull(ShadowDialog.getLatestDialog());
    }

    @Test
    public void aGamepadWithoutATouchpadIsPossible() {
        assertNull(start(ALL_ACTIONS | ComputerDetails.PERMISSION_GAMEPAD, POE, INPUT));
        assertEquals(forbidden(R.string.gamepad_mode_permission_mouse, R.string.gamepad_mode_permission_keyboard), message());
        press(AlertDialog.BUTTON_POSITIVE);
        Intent intent = shadowOf(activity).getNextStartedActivity();
        assertEquals(NvApp.REMOTE_INPUT_UUID, intent.getStringExtra(Game.EXTRA_APP_UUID));
        assertTrue(intent.getBooleanExtra(Game.EXTRA_SHOW_CONTROLS, false));
    }

    @Test
    public void theHostIsAskedAgain() {
        assertNull(start(VIEW_AND_LIST, POE));
        computer.state = ComputerDetails.State.OFFLINE;
        press(AlertDialog.BUTTON_POSITIVE);
        assertEquals(activity.getString(R.string.pair_pc_offline), ShadowToast.getTextOfLatestToast());
    }

    @Test
    @Config(qualifiers = "zh-rCN")
    public void theDetailsShowTheRealPermissions() {
        computer.permission = VIEW_AND_LIST;
        String details = Messages.describe(activity, computer);
        assertTrue(details, details.contains("手柄输入: 否"));
        assertTrue(details, details.contains("查看应用列表: 是"));
        assertTrue(details, details.contains("观看串流: 是"));
        assertTrue(details, details.contains("启动应用: 否"));
        computer.permission = ComputerDetails.PERMISSION_LAUNCH;
        details = Messages.describe(activity, computer);
        assertTrue(details, details.contains("查看应用列表: 否"));
        assertTrue("included in launching", details.contains("观看串流: 是"));
        assertTrue(details, details.contains("启动应用: 是"));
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

    /** Vibepollo does not tell other devices the UUID of the game, but lists the game twice. */
    @Test
    public void theRunningGameIsFoundInTheListOfVibepollo() throws Exception {
        NvApp input = new NvApp("\u200C\u200C   Remote Input", NvApp.VIBEPOLLO_REMOTE_INPUT_UUID, 2147483516, false);
        NvApp desktop = new NvApp("\u200B\u200CDesktop", "6F78D420-F0D7-F005-608F-CA5E81764410", 3, false);
        NvApp poe = new NvApp("\u200C\u200BPath of Exile 2", POE.getAppUUID(), 2, false);
        NvHTTP http = mock(NvHTTP.class);
        when(http.getServerInfo(true)).thenReturn("info");
        when(http.getCurrentGameUUID("info")).thenReturn("");
        List<NvApp> games = new ArrayList<>();
        RunningGameWatcher watcher = new RunningGameWatcher(http, games::add);

        when(http.getAppList()).thenReturn(new LinkedList<>(Arrays.asList(desktop, poe, input)));
        watcher.check();
        for (String running : new String[] {"Path of Exile 2", "Path of Exile 2", "Desktop", "Deleted"}) {
            NvApp copy = new NvApp("\u200B\u200B     " + running, NvApp.VIBEPOLLO_RUNNING_GAME_UUID, 1073741826, false);
            when(http.getAppList()).thenReturn(new LinkedList<>(Arrays.asList(copy, desktop, poe, input)));
            watcher.check();
        }
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("with the UUID that the layout belongs to", Arrays.asList(poe, desktop), games);
        assertEquals("Path of Exile 2", games.get(0).getPlainName());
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
