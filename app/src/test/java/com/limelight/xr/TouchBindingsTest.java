package com.limelight.xr;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.preference.PreferenceManager;
import androidx.test.core.app.ApplicationProvider;

import com.limelight.R;
import com.limelight.shadows.ShadowMoonBridge;
import com.limelight.touchlayout.Output;
import com.limelight.touchlayout.OutputPicker;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.util.Arrays;
import java.util.List;

/** What the user has chosen for the Touch controllers, and the screen for it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class, shadows = ShadowMoonBridge.class, qualifiers = "en-w1024dp-h640dp-land")
public class TouchBindingsTest {
    private Context context;
    private SharedPreferences prefs;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        prefs = PreferenceManager.getDefaultSharedPreferences(context);
    }

    private static List<Output> outputs(String... codes) {
        Output[] outputs = new Output[codes.length];
        for (int i = 0; i < codes.length; i++) {
            outputs[i] = Output.parse(codes[i]);
        }
        return Arrays.asList(outputs);
    }

    @Test
    public void defaultsExist() {
        TouchBindings bindings = TouchBindings.load(context);
        for (TouchControl control : TouchControl.values()) {
            for (boolean grip : new boolean[]{false, true}) {
                assertNotNull(control + " " + grip, bindings.get(control, grip).get(0));
            }
        }
        assertFalse(bindings.isChanged());
    }

    @Test
    public void everyButtonOfTheGamepadCanBeReached() {
        TouchBindings bindings = TouchBindings.load(context);
        for (String code : new String[]{"pad:a", "pad:b", "pad:x", "pad:y", "pad:lb", "pad:rb", "pad:lt", "pad:rt", "pad:l3",
                "pad:r3", "pad:up", "pad:down", "pad:left", "pad:right", "pad:menu", "pad:view", Output.APP_GAME_MENU}) {
            boolean found = false;
            for (TouchControl control : TouchControl.values()) {
                found |= bindings.get(control, false).equals(outputs(code)) || bindings.get(control, true).equals(outputs(code));
            }
            assertTrue(code, found);
        }
    }

    @Test
    public void changesAreStoredAndCanBeUndone() {
        TouchBindings.load(context).set(TouchControl.A, true, outputs("pad:up", "pad:lb"));
        TouchBindings loaded = TouchBindings.load(context);
        assertEquals("Modifiers come first", outputs("pad:lb", "pad:up"), loaded.get(TouchControl.A, true));
        assertEquals(outputs("pad:a"), loaded.get(TouchControl.A, false));
        assertTrue(loaded.isChanged());
        loaded.reset();
        assertFalse(TouchBindings.load(context).isChanged());
        assertFalse(prefs.contains(TouchBindings.PREFERENCE));
    }

    @Test
    public void damagedSettingsAreIgnored() {
        for (String stored : new String[]{"{", "[]", "{\"a\":1}", "{\"a\":{\"normal\":\"pad:b\"}}", "{\"a\":{\"normal\":[{}]}}", "null"}) {
            prefs.edit().putString(TouchBindings.PREFERENCE, stored).commit();
            assertEquals(stored, outputs("pad:a"), TouchBindings.load(context).get(TouchControl.A, false));
        }
        prefs.edit().putString(TouchBindings.PREFERENCE, "{\"a\":{\"normal\":[\"pad:new\",\"pad:b\"]},\"new\":{}}").commit();
        assertEquals(outputs("pad:b"), TouchBindings.load(context).get(TouchControl.A, false));
    }

    private static View find(View view, String description) {
        if (description.contentEquals(view.getContentDescription() != null ? view.getContentDescription()
                : view instanceof TextView ? ((TextView) view).getText() : "") && view.isClickable()) {
            return view;
        }
        if (view instanceof ViewGroup) {
            for (int i = ((ViewGroup) view).getChildCount() - 1; i >= 0; i--) {
                View found = find(((ViewGroup) view).getChildAt(i), description);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static void click(TouchBindingsActivity activity, String description) {
        View view = find(activity.getWindow().getDecorView(), description);
        assertNotNull(description, view);
        view.performClick();
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test
    public void userChoosesAnotherButton() {
        TouchBindingsActivity activity = Robolectric.buildActivity(TouchBindingsActivity.class).setup().get();
        click(activity, "Left grip + A: ←");
        click(activity, "←"); // what it has been
        click(activity, "↑");
        click(activity, activity.getString(android.R.string.ok));
        assertEquals(outputs("pad:up"), TouchBindings.load(context).get(TouchControl.A, true));
        assertNotNull(find(activity.getWindow().getDecorView(), "Left grip + A: ↑"));

        click(activity, activity.getString(R.string.headset_reset));
        ((AlertDialog) ShadowDialog.getLatestDialog()).getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertNotNull(find(activity.getWindow().getDecorView(), "Left grip + A: ←"));
        assertFalse(TouchBindings.load(context).isChanged());
    }

    /** Functions for a touchscreen would do nothing on a headset. */
    @Test
    public void onlyTheMenuOfTheHeadsetIsOffered() {
        TouchBindingsActivity activity = Robolectric.buildActivity(TouchBindingsActivity.class).setup().get();
        click(activity, "A: A");
        click(activity, activity.getString(R.string.touch_tab_functions));
        View screen = activity.getWindow().getDecorView();
        assertNotNull(find(screen, OutputPicker.describe(activity, outputs(Output.APP_GAME_MENU))));
        assertNull(find(screen, OutputPicker.describe(activity, outputs(Output.APP_PANEL))));
        activity.getOnBackPressedDispatcher().onBackPressed();
        assertFalse("Back only closes the choice", activity.isFinishing());
        assertNotNull(find(activity.getWindow().getDecorView(), "A: A"));
    }
}
