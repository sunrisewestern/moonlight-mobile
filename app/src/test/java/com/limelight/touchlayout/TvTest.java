package com.limelight.touchlayout;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.app.Application;
import android.app.UiModeManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;

import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceManager;
import androidx.test.core.app.ApplicationProvider;

import com.limelight.Game;
import com.limelight.GameMenu;
import com.limelight.PcView;
import com.limelight.ProfilesActivity;
import com.limelight.R;
import com.limelight.binding.input.ControllerHandler;
import com.limelight.binding.input.GameInputDevice;
import com.limelight.computers.ComputerManagerService;
import com.limelight.nvstream.ConnectionContext;
import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.input.KeyboardPacket;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.preferences.StreamSettings;
import com.limelight.shadows.ShadowGameManager;
import com.limelight.shadows.ShadowMoonBridge;
import com.limelight.ui.StreamContainer;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowInputDevice;
import org.robolectric.shadows.ShadowInputEvent;
import org.robolectric.shadows.ShadowInputManager;
import org.robolectric.shadows.ShadowInputMethodManager;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The app on a TV such as the Chromecast with Google TV, which has a remote control and no touchscreen. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 33, shadows = {ShadowMoonBridge.class, ShadowGameManager.class},
        qualifiers = "zh-rCN-w960dp-h540dp-land-television-xhdpi-notouch-dpad")
public class TvTest {
    private Context context;

    @Before
    public void setUp() {
        TestApp.forgetInstances();
        Remote.pickUp();
        context = ApplicationProvider.getApplicationContext();
        PackageManager features = context.getPackageManager();
        shadowOf(features).setSystemFeature(PackageManager.FEATURE_TOUCHSCREEN, false);
        shadowOf(features).setSystemFeature(PackageManager.FEATURE_LEANBACK, true);
        shadowOf(features).setSystemFeature(PackageManager.FEATURE_TELEVISION, true);
        shadowOf((UiModeManager) context.getSystemService(Context.UI_MODE_SERVICE))
                .setCurrentModeType(Configuration.UI_MODE_TYPE_TELEVISION);
    }

    /** What is selected fades in after it was drawn for the first time. */
    private static Bitmap picture(View root, String name) throws IOException {
        ScreensTest.save(root, name);
        TestApp.runMainThread(600);
        return ScreensTest.save(root, name);
    }

    @Test
    public void aTvStartsWithFullHd() {
        PreferenceConfiguration config = PreferenceConfiguration.readPreferences(context);
        assertEquals(1920, config.width);
        assertEquals(20000, config.bitrate);
        PreferenceConfiguration.resetStreamingSettings(context); // after crashes of the decoder
        assertEquals(1280, PreferenceConfiguration.readPreferences(context).width);
    }

    @Test
    public void theRemoteControlReachesTheSettings() throws IOException {
        StreamSettings activity = Robolectric.buildActivity(StreamSettings.class).setup().get();
        TestApp.runMainThread(600);
        View root = activity.getWindow().getDecorView();
        Remote.press(root, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT);
        View focused = root.findFocus();
        assertNotNull(focused);
        assertNotNull("in the page on the right", activity.findViewById(R.id.stream_settings).findFocus());
        int[] place = new int[2];
        focused.getLocationInWindow(place);
        Bitmap picture = picture(root, "tv_settings");
        assertNotEquals("the selection is visible", 0xFF1A1A1A, picture.getPixel(place[0] + 4, place[1] + 4));
        assertEquals(0xFF1A1A1A, picture.getPixel(place[0] + 4, place[1] - 4));
    }

    @Test
    public void settingsForFingersAreGone() {
        StreamSettings activity = Robolectric.buildActivity(StreamSettings.class).setup().get();
        for (String[] setting : new String[][]{{"page_pointer", "mouse_mode_list", "checkbox_mouse_nav_buttons"},
                {"page_video", "checkbox_auto_orientation", "list_resolution"},
                {"page_interface", "checkbox_enable_floating_button", "checkbox_enable_quit_dialog"}}) {
            activity.openPage(setting[0], null);
            TestApp.runMainThread(300);
            PreferenceFragmentCompat page = (PreferenceFragmentCompat) activity.getSupportFragmentManager()
                    .findFragmentById(R.id.stream_settings);
            assertNull(setting[1], page.findPreference(setting[1]));
            assertNotNull(setting[2], page.findPreference(setting[2]));
        }
    }

    @Test
    public void theSelectedButtonHasAFrame() throws IOException {
        ProfilesActivity activity = Robolectric.buildActivity(ProfilesActivity.class).setup().get();
        TestApp.runMainThread(600);
        View root = activity.getWindow().getDecorView();
        View add = activity.findViewById(R.id.addProfileFab);
        add.clearFocus();
        add.requestFocus();
        assertNotNull(add.getForeground());
        picture(root, "tv_profiles");
    }

    @Test
    public void aFileCannotBeChosenWithoutAnAppForIt() {
        StreamSettings activity = Robolectric.buildActivity(StreamSettings.class).setup().get();
        activity.openPage("page_interface", null);
        TestApp.runMainThread(300);
        shadowOf((Application) context).checkActivities(true);
        ((PreferenceFragmentCompat) activity.getSupportFragmentManager().findFragmentById(R.id.stream_settings))
                .findPreference("import_special_button_file").performClick();
        assertEquals(context.getString(R.string.backup_no_files_app), ShadowToast.getTextOfLatestToast());
    }

    @Test
    @Config(application = Application.class)
    public void aStreamHasNothingToTouch() throws IOException {
        shadowOf((Application) context).declareComponentUnbindable( // only exists on devices of NVIDIA
                new ComponentName("com.nvidia.blakepairing", "com.nvidia.blakepairing.AccessoryService"));
        Game game = Robolectric.buildActivity(Game.class, new Intent(context, Game.class)
                .putExtra(Game.EXTRA_HOST, "192.168.1.2").putExtra(Game.EXTRA_APP_NAME, "App")
                .putExtra(Game.EXTRA_APP_UUID, "6D1B2E0C-0000-4000-8000-000000000002").putExtra(Game.EXTRA_APP_ID, 7)
                .putExtra(Game.EXTRA_PC_UUID, "pc").putExtra(Game.EXTRA_UNIQUEID, "0123456789ABCDEF")).create().get();
        TestApp.runMainThread(50);
        PreferenceConfiguration config = ReflectionHelpers.getField(game, "prefConfig");
        assertFalse("nobody could hide the controls", config.onscreenController);

        List<String> menu = GamepadScreenTest.menu(game);
        assertTrue(menu.contains(context.getString(R.string.game_menu_disconnect)));
        assertTrue(menu.contains(context.getString(R.string.game_menu_toggle_keyboard)));
        assertFalse(menu.contains(context.getString(R.string.game_menu_rotate_screen)));
        assertFalse(menu.contains(context.getString(R.string.game_menu_enable_zoom_mode)));
        assertTrue(menu.contains(context.getString(R.string.game_menu_unlock_computer)));

        ReflectionHelpers.callInstanceMethod(new GameMenu(game), "showAdvancedMenu",
                ReflectionHelpers.ClassParameter.from(GameInputDevice.class, null));
        List<String> advanced = GamepadScreenTest.texts();
        assertTrue(advanced.contains(context.getString(R.string.game_menu_toggle_hud)));
        assertTrue(advanced.contains(context.getString(R.string.game_menu_send_keys)));
        for (int text : new int[]{R.string.game_menu_toggle_floating_button, R.string.game_menu_toggle_keyboard_model,
                R.string.game_menu_toggle_virtual_model, R.string.game_menu_toggle_virtual_keyboard_model,
                R.string.game_menu_switch_touch_sensitivity_model}) {
            assertFalse(context.getString(text), advanced.contains(context.getString(text)));
        }
        View root = ((AlertDialog) ShadowDialog.getLatestDialog()).getWindow().getDecorView();
        Remote.press(root, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN);
        picture(root, "tv_menu");
    }

    @Test
    public void theChannelHasTheIconOfTheApp() throws IOException {
        View icon = new View(context);
        icon.setBackgroundResource(R.drawable.ic_channel);
        TestApp.layOut(icon, 160, 160);
        assertEquals("the moon", 0xFFF3E3BF, ScreensTest.save(icon, "tv_channel").getPixel(40, 95));
    }

    @Test
    public void thePcIsSelectedAsSoonAsItIsFound() {
        context.getSharedPreferences("GlPreferences", 0).edit() // no need to ask the graphics chip
                .putString("Renderer", "Test").putString("Fingerprint", Build.FINGERPRINT).commit();
        withoutService();
        PcView activity = Robolectric.buildActivity(PcView.class).setup().get();
        TestApp.runMainThread(300);
        View root = activity.getWindow().getDecorView();
        activity.findViewById(R.id.settingsButton).requestFocus(); // what Android selects first
        ComputerDetails pc = new ComputerDetails();
        pc.uuid = "pc";
        pc.name = "PC";
        ReflectionHelpers.callInstanceMethod(activity, "updateComputer",
                ReflectionHelpers.ClassParameter.from(ComputerDetails.class, pc));
        TestApp.runMainThread(300);
        assertEquals(R.id.fragmentView, root.findFocus().getId());

        activity.findViewById(R.id.settingsButton).requestFocus(); // later news about it change nothing
        ReflectionHelpers.callInstanceMethod(activity, "updateComputer",
                ReflectionHelpers.ClassParameter.from(ComputerDetails.class, pc));
        TestApp.runMainThread(300);
        assertEquals(R.id.settingsButton, root.findFocus().getId());
    }

    private void withoutService() {
        shadowOf((Application) context).declareComponentUnbindable(
                new ComponentName(context, ComputerManagerService.class));
    }

    /** Android hands these keys over to the focused view, which Robolectric leaves out. */
    @Implements(InputMethodManager.class)
    public static class TypedKeys extends ShadowInputMethodManager {
        static final List<Integer> CODES = new ArrayList<>();

        @Implementation
        protected void dispatchKeyEventFromInputMethod(View view, KeyEvent event) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                CODES.add(event.getKeyCode());
            }
        }
    }

    /** Remembers what the mouse does on the PC. */
    @Implements(value = NvConnection.class, isInAndroidSdk = false)
    public static class Mouse {
        static final List<String> ACTIONS = new ArrayList<>();

        @Implementation
        protected void sendMousePosition(short x, short y, short referenceWidth, short referenceHeight) {
            ACTIONS.add("move " + x * 100 / referenceWidth + "% " + y * 100 / referenceHeight + "%");
        }

        @Implementation
        protected void sendMouseButtonDown(byte button) {
            ACTIONS.add("down " + button);
        }

        @Implementation
        protected void sendMouseButtonUp(byte button) {
            ACTIONS.add("up " + button);
        }
    }

    @Test
    @Config(application = Application.class, shadows = {TypedKeys.class, Mouse.class})
    public void theLockScreenOpensWithAClickBeforeTheKeyboard() {
        Game game = startGame();
        StreamContainer stream = game.findViewById(R.id.streamContainer);
        Mouse.ACTIONS.clear();
        game.unlockComputer();
        assertEquals(Arrays.asList("move 50% 20%", "down 1"), Mouse.ACTIONS);
        assertFalse("the password field has to be there first", stream.onCheckIsTextEditor());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        assertEquals(Arrays.asList("move 50% 20%", "down 1", "up 1"), Mouse.ACTIONS);
        assertTrue(stream.onCheckIsTextEditor());
    }

    @Test
    @Config(application = Application.class, shadows = TypedKeys.class)
    public void theStreamUsesTheChosenFramePacing() {
        assertEquals(PreferenceConfiguration.FRAME_PACING_MIN_LATENCY, framePacing("latency", false));
        assertEquals(PreferenceConfiguration.FRAME_PACING_BALANCED, framePacing("balanced", false));
        assertEquals(PreferenceConfiguration.FRAME_PACING_MAX_SMOOTHNESS, framePacing("smoothness", false));
        assertEquals("the low latency queue needs the balanced mode",
                PreferenceConfiguration.FRAME_PACING_BALANCED, framePacing("latency", true));
    }

    private int framePacing(String chosen, boolean lowLatencyQueue) {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putString("frame_pacing", chosen)
                .putBoolean("pref_low_latency_frame_balance", lowLatencyQueue).commit();
        PreferenceConfiguration used = ReflectionHelpers.getField(startGame(), "prefConfig");
        return used.framePacing;
    }

    /**
     * Remembers which keys and gamepads reach the PC. Use it together with TypedKeys: Robolectric loads Android once
     * more for every new combination of replaced classes.
     */
    @Implements(value = NvConnection.class, isInAndroidSdk = false)
    public static class HostInput {
        static final List<String> RECEIVED = new ArrayList<>();

        @Implementation
        protected void sendKeyboardInput(short key, byte direction, byte modifier, byte flags) {
            RECEIVED.add((direction == KeyboardPacket.KEY_DOWN ? "key down " : "key up ") + Integer.toHexString(key & 0xFF));
        }

        @Implementation
        protected int sendControllerArrivalEvent(byte number, short mask, byte type, int buttons, short capabilities) {
            RECEIVED.add("new gamepad " + number + " of " + mask);
            return 0;
        }

        @Implementation
        protected void sendControllerInput(short number, short mask, int buttons, byte leftTrigger, byte rightTrigger,
                                           short leftX, short leftY, short rightX, short rightY) {
            RECEIVED.add("gamepad " + number + " of " + mask + ": " + buttons);
        }
    }

    /** InputDevice.Builder only exists since Android 14, and these tests run on Android 13. */
    private static InputDevice device(int id, String name, int vendor, int product, int sources) {
        InputDevice device = ShadowInputDevice.makeInputDeviceNamed(name);
        ShadowInputDevice shadow = Shadow.extract(device);
        shadow.setVendorId(vendor);
        shadow.setProductId(product);
        ReflectionHelpers.setField(device, "mId", id);
        ReflectionHelpers.setField(device, "mSources", sources);
        ReflectionHelpers.setField(device, "mKeyboardType", InputDevice.KEYBOARD_TYPE_NON_ALPHABETIC);
        ReflectionHelpers.setField(device, "mMotionRanges", new ArrayList<>());
        if ((sources & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK) {
            for (int axis : new int[]{MotionEvent.AXIS_X, MotionEvent.AXIS_Y}) {
                ReflectionHelpers.callInstanceMethod(device, "addMotionRange",
                        ClassParameter.from(int.class, axis), ClassParameter.from(int.class, InputDevice.SOURCE_JOYSTICK),
                        ClassParameter.from(float.class, -1f), ClassParameter.from(float.class, 1f),
                        ClassParameter.from(float.class, 0f), ClassParameter.from(float.class, 0f),
                        ClassParameter.from(float.class, 0f));
            }
        }
        return device;
    }

    private void connect(InputDevice device) {
        ShadowInputManager devices = Shadow.extract(context.getSystemService(Context.INPUT_SERVICE));
        devices.addInputDevice(device);
    }

    /** What the PC receives if a key is pressed and released. */
    private static List<String> press(Game game, InputDevice device, int key) {
        HostInput.RECEIVED.clear();
        long now = SystemClock.uptimeMillis();
        for (int action : new int[]{KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
            KeyEvent event = new KeyEvent(now, now + 100, action, key, 0, 0, device.getId(), 0, 0, device.getSources());
            Shadow.<ShadowInputEvent>extract(event).setDevice(device);
            if (action == KeyEvent.ACTION_DOWN) {
                game.handleKeyDown(event);
            } else {
                game.handleKeyUp(event);
            }
        }
        return new ArrayList<>(HostInput.RECEIVED);
    }

    private static int announcedGamepads(Game game) {
        ConnectionContext connection = ReflectionHelpers.getField(game.conn, "context");
        return connection.streamConfig.getAttachedGamepadMask();
    }

    @Test
    @Config(application = Application.class, shadows = {TypedKeys.class, HostInput.class})
    public void aTvWithoutAGamepadDoesNotAnnounceOne() {
        assertTrue("the touch controls are on by default",
                PreferenceConfiguration.readPreferences(context).onscreenController);
        Game game = startGame();
        assertEquals(0, announcedGamepads(game));
        short active = ReflectionHelpers.callInstanceMethod(
                ReflectionHelpers.<ControllerHandler>getField(game, "controllerHandler"), "getActiveControllerMask");
        assertEquals(0, active);
    }

    @Test
    @Config(application = Application.class, shadows = {TypedKeys.class, HostInput.class})
    public void theRemoteControlLeavesTheFirstGamepadToThePhone() {
        InputDevice remote = device(7, "Chromecast Remote", 0x18d1, 0x9450,
                InputDevice.SOURCE_KEYBOARD | InputDevice.SOURCE_DPAD);
        InputDevice remoteOfPhone = device(8, "virtual-remote", 0x18d1, 0x0100,
                InputDevice.SOURCE_KEYBOARD | InputDevice.SOURCE_DPAD | InputDevice.SOURCE_GAMEPAD);
        connect(remote);
        connect(remoteOfPhone);
        Game game = startGame();
        ReflectionHelpers.setField(game, "grabbedInput", true); // as soon as the stream is there
        for (InputDevice device : Arrays.asList(remote, remoteOfPhone)) {
            assertEquals(Arrays.asList("key down 26", "key up 26"), press(game, device, KeyEvent.KEYCODE_DPAD_UP));
            assertEquals(Arrays.asList("key down d", "key up d"),
                    press(game, device, KeyEvent.KEYCODE_DPAD_CENTER));
            assertTrue("opens the menu", press(game, device, KeyEvent.KEYCODE_BACK).isEmpty());
        }
    }

    @Test
    @Config(application = Application.class, shadows = {TypedKeys.class, HostInput.class})
    public void aRealGamepadOnATvStaysAGamepad() {
        int buttons = InputDevice.SOURCE_KEYBOARD | InputDevice.SOURCE_DPAD | InputDevice.SOURCE_GAMEPAD;
        InputDevice gamepad = device(9, "Gamepad", 0x045e, 0x02fd, buttons | InputDevice.SOURCE_JOYSTICK);
        InputDevice gamepadWithoutSticks = device(10, "Old gamepad", 0x2dc8, 0x0001, buttons);
        connect(gamepad);
        connect(gamepadWithoutSticks);
        Game game = startGame();
        assertEquals("only the one with sticks is counted", 1, announcedGamepads(game));
        for (InputDevice device : Arrays.asList(gamepad, gamepadWithoutSticks)) {
            boolean isGameController = ReflectionHelpers.callInstanceMethod(game, "isGameController",
                    ClassParameter.from(InputDevice.class, device));
            assertTrue(device.getName(), isGameController);
        }
    }

    private Game startGame() {
        shadowOf((Application) context).declareComponentUnbindable( // only exists on devices of NVIDIA
                new ComponentName("com.nvidia.blakepairing", "com.nvidia.blakepairing.AccessoryService"));
        Game game = Robolectric.buildActivity(Game.class, new Intent(context, Game.class)
                .putExtra(Game.EXTRA_HOST, "192.168.1.2").putExtra(Game.EXTRA_APP_NAME, "App")
                .putExtra(Game.EXTRA_APP_UUID, "6D1B2E0C-0000-4000-8000-000000000002").putExtra(Game.EXTRA_APP_ID, 7)
                .putExtra(Game.EXTRA_PC_UUID, "pc").putExtra(Game.EXTRA_UNIQUEID, "0123456789ABCDEF")).create().get();
        TestApp.runMainThread(50);
        return game;
    }

    @Test
    @Config(application = Application.class, shadows = TypedKeys.class)
    public void theRemoteControlCanTypeAPassword() {
        Game game = startGame();
        StreamContainer stream = game.findViewById(R.id.streamContainer);
        List<KeyEvent> played = new ArrayList<>();
        stream.setInputCallbacks((StreamContainer.InputCallbacks) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class[]{StreamContainer.InputCallbacks.class}, (proxy, method, arguments) -> {
                    if (method.getName().startsWith("handleKey")) {
                        played.add((KeyEvent) arguments[0]);
                    }
                    return true;
                }));
        KeyEvent ok = new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER);
        assertTrue("a gamepad", stream.onKeyPreIme(KeyEvent.KEYCODE_DPAD_CENTER, ok));
        assertFalse("Android would open the keyboard by itself", stream.onCheckIsTextEditor());

        game.toggleKeyboard();
        played.clear();
        assertFalse("for the keyboard", stream.onKeyPreIme(KeyEvent.KEYCODE_DPAD_CENTER, ok));
        assertTrue(played.isEmpty());
        assertTrue(stream.onCheckIsTextEditor());
        EditorInfo editor = new EditorInfo();
        InputConnection keyboard = stream.onCreateInputConnection(editor);
        assertEquals("the keyboard does not appear without a type", InputType.TYPE_CLASS_TEXT,
                editor.inputType & InputType.TYPE_MASK_CLASS);
        assertNotEquals("a password is not learned", 0,
                editor.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);

        TypedKeys.CODES.clear();
        keyboard.commitText(" ", 1);
        keyboard.commitText("7", 1);
        keyboard.commitText("a", 1);
        keyboard.deleteSurroundingText(1, 0);
        keyboard.performEditorAction(EditorInfo.IME_ACTION_GO);
        assertEquals("keys for the PC", Arrays.asList(KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_7, KeyEvent.KEYCODE_A,
                KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_ENTER), TypedKeys.CODES);

        stream.onWindowFocusChanged(false); // the menu is open
        assertFalse(stream.onCheckIsTextEditor());
        assertTrue(stream.onKeyPreIme(KeyEvent.KEYCODE_DPAD_CENTER, ok));
    }
}
