package com.limelight.xr;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;

import androidx.preference.PreferenceManager;

import com.limelight.LimeLog;
import com.limelight.PcView;
import com.limelight.R;
import com.limelight.preferences.PreferenceConfiguration;

/** What is different when the app runs on a Meta Quest. */
public final class Headset {
    public static final String IMMERSIVE_PREFERENCE = "checkbox_headset_immersive";

    private static final String FEATURE = "oculus.hardware.standalone_vr";
    private static final String CATEGORY_IMMERSIVE = "com.oculus.intent.category.VR";
    /** Opens a window as soon as the user is back in the home environment. */
    private static final String EXTRA_OPEN_IN_HOME = "extra_launch_in_home_pending_intent";
    private static final String EXTRA_FAILURE = "HeadsetFailure";

    private Headset() {
    }

    public static boolean isHeadset(Context context) {
        PackageManager packages = context.getPackageManager();
        return packages.hasSystemFeature(FEATURE);
    }

    /** Whether streams open in the immersive view and not in a window. */
    public static boolean isImmersive(Context context) {
        return isHeadset(context) && PreferenceManager.getDefaultSharedPreferences(context)
                .getBoolean(IMMERSIVE_PREFERENCE, true);
    }

    /** Opens the same stream in the immersive view. */
    public static Intent immersive(Context context, Intent stream) {
        return new Intent(stream).setClass(context, ImmersiveActivity.class)
                .setAction(Intent.ACTION_MAIN)
                .addCategory(CATEGORY_IMMERSIVE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    /** The picture is much larger than on a phone, so it starts with a higher resolution. */
    public static void applyDefaults(Context context) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        if (isHeadset(context) && !prefs.contains(PreferenceConfiguration.RESOLUTION_PREF_STRING)) {
            prefs.edit().putString(PreferenceConfiguration.RESOLUTION_PREF_STRING, PreferenceConfiguration.RES_1080P).apply();
        }
    }

    /** Goes from the immersive view back to the list of computers, which is a window in the home environment. */
    static void openWindow(Activity activity, String failure) {
        Intent window = new Intent(activity, PcView.class)
                .setAction(Intent.ACTION_MAIN)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        if (failure != null) {
            window.putExtra(EXTRA_FAILURE, failure);
        }
        PendingIntent pending = PendingIntent.getActivity(activity.getApplicationContext(), 0, window,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        activity.startActivity(new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(EXTRA_OPEN_IN_HOME, pending));
    }

    /** Tells the user why the immersive view did not open, if this is why the activity has been started. */
    public static void showFailure(Activity activity) {
        String failure = activity.getIntent().getStringExtra(EXTRA_FAILURE);
        if (failure == null) {
            return;
        }
        activity.getIntent().removeExtra(EXTRA_FAILURE);
        LimeLog.warning("The immersive view did not open: " + failure);
        new AlertDialog.Builder(activity)
                .setTitle(R.string.headset_failed_title)
                .setMessage(activity.getString(R.string.headset_failed, failure))
                .setPositiveButton(R.string.headset_use_window, (dialog, which) ->
                        PreferenceManager.getDefaultSharedPreferences(activity).edit()
                                .putBoolean(IMMERSIVE_PREFERENCE, false).apply())
                .setNegativeButton(R.string.touch_close, null)
                .show();
    }
}
