package com.limelight.xr;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.view.InputDevice;
import android.view.KeyEvent;

import androidx.preference.PreferenceManager;
import androidx.test.core.app.ApplicationProvider;

import com.limelight.Game;
import com.limelight.R;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.shadows.ShadowGameManager;
import com.limelight.shadows.ShadowMoonBridge;
import com.limelight.touchlayout.Output;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.Collections;
import java.util.concurrent.TimeUnit;

/** The immersive view with a headset that does what the test says, and without a computer. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, application = Application.class, shadows = {ShadowMoonBridge.class, ShadowGameManager.class}, qualifiers = "en")
public class ImmersiveActivityTest {
    private final FakeDriver driver = new FakeDriver();
    /** Accepts connections but never answers, so that the view goes on connecting. */
    private ServerSocket silentComputer;
    private ActivityController<ImmersiveActivity> controller;
    private ImmersiveActivity activity;

    @Before
    public void setUp() throws IOException {
        silentComputer = new ServerSocket(0);
        // ControllerHandler looks for this service of NVIDIA, and Robolectric pretends that every service exists
        Application application = ApplicationProvider.getApplicationContext();
        shadowOf(application).declareComponentUnbindable(new ComponentName("com.nvidia.blakepairing", "com.nvidia.blakepairing.AccessoryService"));
        ImmersiveActivity.drivers = () -> driver;
        driver.controls[TouchState.HEAD_KNOWN] = 1;
        driver.controls[TouchState.HEAD + 6] = 1;
    }

    @After
    public void tearDown() throws IOException {
        if (controller != null) {
            controller.destroy();
            waitUntil("closed", () -> driver.log.contains("destroy"));
        }
        ImmersiveActivity.drivers = XrNative::new;
        silentComputer.close();
    }

    private static void waitUntil(String what, XrSessionTest.Condition condition) {
        XrSessionTest.waitUntil(what, condition);
    }

    private void open() {
        open(silentComputer.getLocalPort());
    }

    private void open(int port) {
        Context context = ApplicationProvider.getApplicationContext();
        Intent intent = new Intent(context, ImmersiveActivity.class)
                .putExtra(Game.EXTRA_HOST, "127.0.0.1").putExtra(Game.EXTRA_PORT, port)
                .putExtra(Game.EXTRA_APP_NAME, "Path of Exile 2").putExtra(Game.EXTRA_APP_ID, 2)
                .putExtra(Game.EXTRA_UNIQUEID, "0123456789ABCDEF");
        controller = Robolectric.buildActivity(ImmersiveActivity.class, intent).setup();
        activity = controller.get();
    }

    /** Pretends that the computer has answered. */
    private void connect() {
        open();
        driver.flags = XrDriver.RUNNING | XrDriver.FOCUSED;
        String progress = activity.getString(R.string.conn_starting, "Path of Exile 2");
        waitUntil("connecting", () -> panel().message().equals(progress));
        activity.onConnected();
    }

    private HeadsetPanel panel() {
        return activity.panelForTest();
    }

    /** Presses a control and lets it go, like a hand does. */
    private void press(int control) {
        set(control, 0);
        set(control, 1);
        set(control, 0);
    }

    private void set(int control, float value) {
        float[] controls = driver.controls.clone();
        controls[control] = value;
        driver.controls = controls;
        int before = driver.frames;
        waitUntil("frames", () -> driver.frames > before + 3 || activity.isFinishing());
    }

    private void openMenu() {
        TouchBindings.load(ApplicationProvider.getApplicationContext())
                .set(TouchControl.MENU, false, Collections.singletonList(Output.parse(Output.APP_GAME_MENU)));
        connect();
        assertFalse(panel().hasChoices());
        press(TouchState.MENU);
        assertTrue(panel().hasChoices());
    }

    private String chosen() {
        return panel().items().get(panel().selected()).label;
    }

    @Test
    public void withoutAGameThereIsNothingToShow() {
        ActivityController<ImmersiveActivity> empty = Robolectric.buildActivity(ImmersiveActivity.class).create();
        assertTrue(empty.get().isFinishing());
        assertTrue(driver.log.isEmpty());
    }

    @Test
    public void failureOfTheHeadsetLeadsBackToTheWindow() {
        driver.failure = "xrCreateSession: XR_ERROR_RUNTIME_FAILURE";
        open();
        waitUntil("finished", () -> activity.isFinishing());
        Intent home = shadowOf(activity).getNextStartedActivity();
        assertTrue(home.hasCategory(Intent.CATEGORY_HOME));
        assertNotNull(home.getParcelableExtra("extra_launch_in_home_pending_intent"));
    }

    @Test
    public void unreachableComputerIsExplainedAndCanBeTriedAgain() {
        open(9); // nobody listens there
        assertFalse(panel().isVisible());
        driver.flags = XrDriver.RUNNING | XrDriver.FOCUSED;
        waitUntil("connecting", () -> panel().isVisible());
        waitUntil("failed", () -> panel().hasChoices() && chosen().equals(activity.getString(R.string.headset_try_again)));
        assertTrue(panel().message(), panel().message().contains("("));
        waitUntil("picture", () -> driver.panel != null && driver.shownLayers[Placement.LAYER_SIZE] == 1);
        assertEquals("No stream", 0, driver.shownLayers[0], 0);
        StreamSession failed = activity.lastStreamForTest();
        press(TouchState.A);
        assertTrue("A new connection", activity.lastStreamForTest() != failed);
        waitUntil("failed again", () -> chosen().equals(activity.getString(R.string.headset_try_again)));
        press(TouchState.B);
        waitUntil("back", () -> activity.isFinishing());
    }

    @Test
    public void menuChangesTheScreen() {
        openMenu();
        assertEquals("The stream goes on behind it", 1, driver.shownLayers[0], 0);
        float width = driver.shownLayers[8];
        press(TouchState.X); // not a button of the menu
        assertEquals(activity.getString(R.string.headset_resume), chosen());

        set(TouchState.LEFT_Y, -1);
        set(TouchState.LEFT_Y, 0);
        assertEquals(activity.getString(R.string.headset_size), chosen());
        set(TouchState.LEFT_X, 1);
        set(TouchState.LEFT_X, 0);
        waitUntil("larger", () -> driver.shownLayers[8] > width);

        press(TouchState.B);
        assertFalse(panel().isVisible());
        assertFalse(activity.isFinishing());
    }

    @Test
    public void quittingTheGameIsConfirmed() {
        openMenu();
        panel().move(-1);
        assertEquals(activity.getString(R.string.headset_quit), chosen());
        press(TouchState.A);
        assertEquals("The safe answer comes first", activity.getString(R.string.no), chosen());
        press(TouchState.A);
        assertEquals(activity.getString(R.string.headset_resume), chosen());
        assertFalse(activity.isFinishing());
        panel().move(-2);
        press(TouchState.A);
        assertTrue(activity.isFinishing());
        assertNotNull(shadowOf(activity).getNextStartedActivity());
    }

    @Test
    public void backOpensTheMenuInsteadOfEndingTheStream() {
        connect();
        activity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK));
        activity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK));
        assertTrue(panel().hasChoices());
        assertFalse(activity.isFinishing());
    }

    @Test
    public void hintDisappears() {
        connect();
        assertTrue(panel().message(), panel().message().contains(activity.getString(R.string.headset_right_stick)));
        shadowOf(Looper.getMainLooper()).idleFor(9, TimeUnit.SECONDS);
        assertFalse(panel().isVisible());
    }

    @Test
    public void rumbleReachesTheTouchControllers() {
        connect();
        activity.onRumble(0.5f, 1);
        waitUntil("rumble", () -> driver.leftRumble == 0.5f && driver.rightRumble == 1);
        driver.flags = XrDriver.RUNNING; // the menu of the system is open
        waitUntil("quiet", () -> driver.leftRumble == 0 && driver.rightRumble == 0);
    }

    /** Quit in the menu of the system. The user does not want to see this app again. */
    @Test
    public void closingItWithTheSystemOpensNoWindow() {
        connect();
        driver.flags = XrDriver.ENDED;
        waitUntil("finished", () -> activity.isFinishing());
        assertNull(shadowOf(activity).getNextStartedActivity());
    }

    /** The user goes back to the window, changes the resolution and starts the game again. */
    @Test
    public void newResolutionIsUsed() {
        connect();
        StreamSession first = activity.lastStreamForTest();
        PreferenceManager.getDefaultSharedPreferences(activity).edit()
                .putString(PreferenceConfiguration.RESOLUTION_PREF_STRING, "2560x1440").commit();
        controller.newIntent(new Intent(activity.getIntent()));
        waitUntil("another stream", () -> activity.streamForTest() != null && activity.streamForTest() != first);
        assertTrue(driver.log.toString(), driver.log.contains("stream 2560x1440"));
        assertFalse(driver.log.contains("exit"));

        StreamSession second = activity.lastStreamForTest();
        controller.newIntent(new Intent(Intent.ACTION_MAIN)); // only brings it to the front
        assertSame(second, activity.streamForTest());
        controller.newIntent(new Intent(activity.getIntent()));
        assertNotSame(second, activity.streamForTest());
        assertNotNull(activity.streamForTest());
    }

    @Test
    public void screenIsPlacedWhileAMenuOfTheSystemIsOpen() {
        open();
        driver.flags = XrDriver.RUNNING;
        waitUntil("panel", () -> driver.shownLayers[Placement.LAYER_SIZE] == 1);
        press(TouchState.B);
        assertFalse("Not without the focus", activity.isFinishing());
    }

    @Test
    public void volumeButtonsBelongToTheSystem() {
        connect();
        KeyEvent volume = new KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP, 0, 0, -1, 0, 0, InputDevice.SOURCE_KEYBOARD);
        activity.dispatchKeyEvent(volume);
        activity.onRumble(1, 1);
        waitUntil("the Touch controllers still vibrate", () -> driver.leftRumble == 1);
    }

    /** Taking the headset off ends the stream, and putting it on connects again. */
    @Test
    public void streamStartsAgainAfterABreak() {
        openMenu();
        driver.flags = XrDriver.STOPPING;
        waitUntil("ended", () -> driver.log.contains("end"));
        assertNull(activity.streamForTest());
        driver.flags = XrDriver.RUNNING | XrDriver.FOCUSED;
        waitUntil("connecting again", () -> activity.streamForTest() != null
                || chosen().equals(activity.getString(R.string.headset_try_again)));
    }
}
