package com.limelight.touchlayout;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.view.ContextMenu;
import android.view.MenuItem;
import android.view.View;
import android.widget.AbsListView;
import android.widget.AdapterView;

import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.TwoStatePreference;
import androidx.test.core.app.ApplicationProvider;

import com.limelight.AppView;
import com.limelight.R;
import com.limelight.computers.ComputerManagerService;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.preferences.StreamSettings;
import com.limelight.shadows.ShadowGameManager;
import com.limelight.shadows.ShadowMoonBridge;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowToast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** The places in the rest of the app that lead to the layouts. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, shadows = {ShadowMoonBridge.class, ShadowGameManager.class}, qualifiers = "zh-rCN")
public class EntryPointsTest {
    private static final String HOST = "5b0a7f3e-0000-4000-8000-1f2e3d4c5b6a";

    private Context context;
    private LayoutStore store;

    @Before
    public void setUp() {
        TestApp.forgetInstances();
        context = ApplicationProvider.getApplicationContext();
        store = LayoutStore.get(context);
        shadowOf(context.getPackageManager()).setSystemFeature(PackageManager.FEATURE_TOUCHSCREEN, true);
    }

    private static PreferenceFragmentCompat openSettings(StreamSettings settings) {
        settings.openPage("page_touch", null);
        TestApp.runMainThread(100);
        return (PreferenceFragmentCompat) settings.getSupportFragmentManager().findFragmentById(R.id.stream_settings);
    }

    @Test
    public void theSettingsLeadToTheLayouts() {
        StreamSettings settings = Robolectric.buildActivity(StreamSettings.class).setup().get();
        Preference layouts = openSettings(settings).findPreference("option_touch_layouts");
        assertNotNull(layouts);
        layouts.performClick();
        Intent started = shadowOf(settings).getNextStartedActivity();
        assertEquals(LayoutsActivity.class.getName(), started.getComponent().getClassName());
    }

    @Test
    public void theOldControlsAreOnlyUsedOnRequest() {
        PreferenceConfiguration config = PreferenceConfiguration.readPreferences(context);
        assertTrue(config.onscreenController);
        assertFalse(config.legacyOnscreenControls);

        StreamSettings settings = Robolectric.buildActivity(StreamSettings.class).setup().get();
        PreferenceFragmentCompat fragment = openSettings(settings);
        TwoStatePreference legacy = fragment.findPreference("checkbox_legacy_onscreen_controls");
        assertFalse(fragment.findPreference("option_reset_osc_preference").isEnabled());
        legacy.performClick();
        assertTrue(fragment.findPreference("option_reset_osc_preference").isEnabled());
        assertTrue(PreferenceConfiguration.readPreferences(context).legacyOnscreenControls);
    }

    /** Opens the app list of a host, which was visited before. */
    private AppView openAppList() throws IOException {
        File list = new File(context.getCacheDir(), "applist/" + HOST);
        assertTrue(list.getParentFile().mkdirs());
        try (FileOutputStream out = new FileOutputStream(list)) {
            out.write(("<root status_code=\"200\">"
                    + "<App><AppTitle>Desktop</AppTitle><ID>1</ID></App>"
                    + "<App><AppTitle>Path of Exile 2</AppTitle><ID>2</ID></App></root>").getBytes(StandardCharsets.UTF_8));
        }
        ComputerDetails computer = new ComputerDetails();
        computer.uuid = HOST;
        computer.name = "PC";
        ComputerManagerService.ComputerManagerBinder binder = mock(ComputerManagerService.ComputerManagerBinder.class);
        when(binder.getComputer(anyString())).thenReturn(computer);
        when(binder.getUniqueId()).thenReturn("0123456789ABCDEF");
        when(binder.createAppListPoller(any())).thenReturn(mock(ComputerManagerService.ApplistPoller.class));
        shadowOf((android.app.Application) context).setComponentNameAndServiceForBindService(
                new ComponentName(context, ComputerManagerService.class), binder);

        AppView activity = Robolectric.buildActivity(AppView.class, new Intent(context, AppView.class)
                .putExtra(AppView.UUID_EXTRA, HOST).putExtra(AppView.NAME_EXTRA, "PC")).setup().get();
        TestApp.waitUntil(() -> {
            AbsListView grid = activity.findViewById(R.id.fragmentView);
            return grid != null && grid.getAdapter() != null && grid.getAdapter().getCount() == 2;
        });
        return activity;
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "zh-rCN-w412dp-h915dp-port-420dpi")
    public void aPhoneCanBeAGamepadForAHost() throws IOException {
        shadowOf(context.getPackageManager()).setSystemFeature(PackageManager.FEATURE_TOUCHSCREEN, false);
        AppView activity = openAppList();
        assertEquals("a TV is no gamepad", View.GONE, activity.findViewById(R.id.gamepadButton).getVisibility());

        shadowOf(context.getPackageManager()).setSystemFeature(PackageManager.FEATURE_TOUCHSCREEN, true);
        AppView phone = Robolectric.buildActivity(AppView.class, activity.getIntent()).setup().get();
        TestApp.waitUntil(() -> {
            AbsListView grid = phone.findViewById(R.id.fragmentView);
            return grid != null && grid.getAdapter() != null && grid.getAdapter().getCount() == 2;
        });
        View button = phone.findViewById(R.id.gamepadButton);
        assertEquals(View.VISIBLE, button.getVisibility());
        TestApp.layOut(phone.getWindow().getDecorView(), 1081, 2401);
        ScreensTest.save(phone.getWindow().getDecorView(), "app_list");
        button.performClick();
        assertEquals(context.getString(R.string.pair_pc_offline), ShadowToast.getTextOfLatestToast());
    }

    @Test
    public void everyAppOfAHostCanGetAnotherCharacter() throws IOException {
        TouchGame game = store.library().games.get(0);
        TouchLayout first = game.layouts.get(0), second = LayoutStore.duplicate(first, "女巫");
        game.layouts.add(second);
        AppView activity = openAppList();
        AbsListView grid = activity.findViewById(R.id.fragmentView);
        int position = grid.getAdapter().getItem(1).toString().contains("Exile") ? 1 : 0;
        assertEquals("Path of Exile 2", grid.getAdapter().getItem(position).toString());

        AdapterView.AdapterContextMenuInfo info = new AdapterView.AdapterContextMenuInfo(grid, position, position);
        List<MenuItem> items = new ArrayList<>();
        ContextMenu menu = mock(ContextMenu.class);
        when(menu.add(anyInt(), anyInt(), anyInt(), any(CharSequence.class))).thenAnswer(call -> {
            MenuItem item = mock(MenuItem.class);
            when(item.getItemId()).thenReturn(call.getArgument(1));
            when(item.getTitle()).thenReturn(call.getArgument(3));
            when(item.getMenuInfo()).thenReturn(info);
            items.add(item);
            return item;
        });
        activity.onCreateContextMenu(menu, grid, info);
        MenuItem chosen = null;
        for (MenuItem item : items) {
            if (context.getString(R.string.touch_layout_for_app).contentEquals(item.getTitle())) {
                chosen = item;
            }
        }
        assertNotNull(chosen);
        assertTrue(activity.onContextItemSelected(chosen));

        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        assertEquals(0, dialog.getListView().getCheckedItemPosition());
        assertEquals(game.name + " · 女巫", dialog.getListView().getAdapter().getItem(1));
        shadowOf(dialog).clickOnItem(1);
        TestApp.runMainThread(50);
        assertFalse(dialog.isShowing());
        assertSame(second, store.layoutFor(TouchLibrary.appKey(HOST, null, 2), "Path of Exile 2"));
        TestApp.forgetInstances();
        assertEquals("saved", second.id,
                LayoutStore.get(context).layoutFor(TouchLibrary.appKey(HOST, null, 2), "Path of Exile 2").id);
    }

    @Test
    public void turningThePhoneDoesNotDisturbAnExport() throws IOException {
        ActivityController<LayoutsActivity> controller = Robolectric.buildActivity(LayoutsActivity.class).setup();
        LayoutsActivity activity = controller.get();
        TestApp.find(activity.getWindow().getDecorView(), context.getString(R.string.touch_more)).performClick();
        AlertDialog actions = (AlertDialog) ShadowDialog.getLatestDialog();
        for (int i = 0; i < actions.getListView().getAdapter().getCount(); i++) {
            if (context.getString(R.string.touch_export).equals(actions.getListView().getAdapter().getItem(i))) {
                shadowOf(actions).clickOnItem(i);
                break;
            }
        }
        TestApp.runMainThread(50);
        ShadowActivity.IntentForResult picker = shadowOf(activity).getNextStartedActivityForResult();
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, picker.intent.getAction());

        controller.recreate();
        Uri file = Uri.parse("content://files/layouts.json");
        ByteArrayOutputStream written = new ByteArrayOutputStream();
        shadowOf(context.getContentResolver()).registerOutputStream(file, written);
        shadowOf(controller.get()).callOnActivityResult(picker.requestCode, android.app.Activity.RESULT_OK,
                new Intent().setData(file));
        TestApp.runMainThread(50);
        int before = store.library().games.size();
        assertTrue(written.toString("UTF-8"), written.size() > 1000);
        assertTrue(store.importFrom(new java.io.ByteArrayInputStream(written.toByteArray())) > 0);
        assertEquals("added to the games that exist", before, store.library().games.size());
    }
}
