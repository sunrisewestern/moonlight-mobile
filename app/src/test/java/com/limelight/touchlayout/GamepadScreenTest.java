package com.limelight.touchlayout;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.view.View;
import android.widget.ListAdapter;

import androidx.preference.PreferenceManager;
import androidx.test.core.app.ApplicationProvider;

import com.limelight.Game;
import com.limelight.GameMenu;
import com.limelight.R;
import com.limelight.nvstream.ConnectionContext;
import com.limelight.nvstream.http.NvApp;
import com.limelight.shadows.ShadowGameManager;
import com.limelight.shadows.ShadowMoonBridge;
import com.limelight.ui.GamepadBackdrop;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.List;

/** The real stream activity without a picture. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class, shadows = {ShadowMoonBridge.class, ShadowGameManager.class},
        qualifiers = "w915dp-h412dp-land-420dpi")
public class GamepadScreenTest {
    private Context context;

    @Before
    public void setUp() {
        TestApp.forgetInstances();
        context = ApplicationProvider.getApplicationContext();
        // A service that only exists on devices of NVIDIA
        shadowOf((Application) context).declareComponentUnbindable(
                new ComponentName("com.nvidia.blakepairing", "com.nvidia.blakepairing.AccessoryService"));
        shadowOf(context.getPackageManager()).setSystemFeature(PackageManager.FEATURE_TOUCHSCREEN, true);
        // The user normally plays with a real gamepad
        PreferenceManager.getDefaultSharedPreferences(context).edit()
                .putBoolean("checkbox_show_onscreen_controls", false).commit();
    }

    private Game open(String uuid, boolean showControls) {
        Game game = Robolectric.buildActivity(Game.class, new Intent(context, Game.class)
                .putExtra(Game.EXTRA_HOST, "192.168.1.2").putExtra(Game.EXTRA_APP_NAME, "App")
                .putExtra(Game.EXTRA_APP_UUID, uuid).putExtra(Game.EXTRA_APP_ID, 7)
                .putExtra(Game.EXTRA_PC_UUID, "pc").putExtra(Game.EXTRA_UNIQUEID, "0123456789ABCDEF")
                .putExtra(Game.EXTRA_SHOW_CONTROLS, showControls)).create().get();
        TestApp.runMainThread(50);
        return game;
    }

    private static GamepadBackdrop backdrop(Game game) {
        return TestApp.find(game.getWindow().getDecorView(), GamepadBackdrop.class);
    }

    @Test
    public void thePhoneIsAGamepad() {
        Game game = open(NvApp.REMOTE_INPUT_UUID, true);
        assertTrue(game.isInputOnly);
        assertNotNull(game.getTouchOverlay());
        assertTrue(backdrop(game).getText().toString().contains(context.getString(R.string.gamepad_mode_buttons)));
        assertEquals(View.VISIBLE, backdrop(game).getVisibility());
    }

    @Test
    public void thePhoneAnnouncesTheFirstGamepad() {
        ConnectionContext connection = ReflectionHelpers.getField(open(NvApp.REMOTE_INPUT_UUID, true).conn, "context");
        assertEquals(1, connection.streamConfig.getAttachedGamepadMask());
        connection = ReflectionHelpers.getField(open(NvApp.REMOTE_INPUT_UUID, false).conn, "context");
        assertEquals("it is only a touchpad", 0, connection.streamConfig.getAttachedGamepadMask());
    }

    @Test
    public void thePhoneIsATouchpadWithoutControls() {
        Game game = open(NvApp.REMOTE_INPUT_UUID, false);
        assertTrue(game.isInputOnly);
        assertNull(game.getTouchOverlay());
        assertTrue(backdrop(game).getText().toString().contains(context.getString(R.string.gamepad_mode_touchpad)));
    }

    @Test
    public void theLayoutFitsTheGameOnTheOtherScreen() {
        Game game = open(NvApp.REMOTE_INPUT_UUID, true);
        game.onGameRunning(new NvApp("Path of Exile 2", "6D1B2E0C-0000-4000-8000-000000000002", 2, false));
        assertTrue(backdrop(game).getText().toString().startsWith("Path of Exile 2\n"));
        TestApp.runMainThread(50);
        TestApp.layOut(game.getWindow().getDecorView(), 2401, 1081);
        game.getTouchOverlay().openPanel();
        TestApp.layOut(game.getWindow().getDecorView(), 2401, 1081);
        LayoutStore store = LayoutStore.get(context);
        TouchLayout expected = store.layoutFor("other", "Path of Exile 2");
        assertFalse(expected == store.layoutFor("other", "App"));
        assertNotNull(TestApp.find(game.getWindow().getDecorView(), context.getString(R.string.touch_page_menu)));
        assertTrue(TestApp.shows(game.getWindow().getDecorView(), store.library().gameOf(expected.id).name));
    }

    static List<String> menu(Game game) {
        new GameMenu(game).showMenu(null); // the activity stops before that if there is no decoder
        return texts();
    }

    /** What the menu on the screen offers. */
    static List<String> texts() {
        ListAdapter options = ((AlertDialog) ShadowDialog.getLatestDialog()).getListView().getAdapter();
        TestApp.waitUntil(() -> options.getCount() > 0);
        List<String> texts = new ArrayList<>();
        for (int i = 0; i < options.getCount(); i++) {
            texts.add(options.getItem(i).toString());
        }
        return texts;
    }

    @Test
    public void theMenuDoesNotCloseTheGameOnTheOtherScreen() {
        String quit = context.getString(R.string.game_menu_quit_session);
        String zoom = context.getString(R.string.game_menu_enable_zoom_mode);
        List<String> gamepad = menu(open(NvApp.REMOTE_INPUT_UUID, true));
        assertTrue(gamepad.contains(context.getString(R.string.game_menu_disconnect)));
        assertFalse(gamepad.contains(quit));
        assertFalse(gamepad.contains(zoom));
        List<String> stream = menu(open("6D1B2E0C-0000-4000-8000-000000000002", true));
        assertTrue(stream.contains(quit));
        assertTrue(stream.contains(zoom));
    }

    @Test
    public void aStreamIsNotCovered() {
        Game game = open("6D1B2E0C-0000-4000-8000-000000000002", false);
        assertFalse(game.isInputOnly);
        assertNull(backdrop(game));
    }
}
