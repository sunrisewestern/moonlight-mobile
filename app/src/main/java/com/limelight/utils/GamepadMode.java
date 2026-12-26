package com.limelight.utils;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.widget.Toast;

import com.limelight.Game;
import com.limelight.R;
import com.limelight.binding.PlatformBinding;
import com.limelight.computers.ComputerManagerService.ComputerManagerBinder;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.NvHTTP;

import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.util.List;

/**
 * Uses this phone as the gamepad for a game that another device shows. The host must have an app for that,
 * which only accepts input and leaves the running game alone. Apollo calls it "Remote Input".
 */
public final class GamepadMode {
    private GamepadMode() {
    }

    public static boolean isAvailable(Context context) {
        return context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN);
    }

    /** Asks the host whether it is ready for this, and then starts or explains what is missing. */
    public static void start(Activity activity, ComputerDetails computer, ComputerManagerBinder binder) {
        if (binder == null) {
            Toast.makeText(activity, R.string.error_manager_not_running, Toast.LENGTH_LONG).show();
            return;
        }
        if (computer.state == ComputerDetails.State.OFFLINE || computer.activeAddress == null) {
            Toast.makeText(activity, R.string.pair_pc_offline, Toast.LENGTH_SHORT).show();
            return;
        }
        SpinnerDialog spinner = SpinnerDialog.displayDialog(activity, activity.getString(R.string.conn_establishing_title),
                activity.getString(R.string.conn_establishing_msg), false);
        new Thread(() -> {
            try {
                NvHTTP http = new NvHTTP(computer.activeAddress, computer.httpsPort, binder.getUniqueId(),
                        computer.serverCert, PlatformBinding.getCryptoProvider(activity));
                int permission = http.getComputerDetails(true).permission;
                List<NvApp> apps = http.getAppList();
                show(activity, spinner, () -> start(activity, computer, binder, permission, apps));
            } catch (IOException | XmlPullParserException e) {
                show(activity, spinner, () -> Toast.makeText(activity, Messages.of(activity, e), Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private static void show(Activity activity, SpinnerDialog spinner, Runnable result) {
        spinner.dismiss();
        activity.runOnUiThread(() -> {
            if (!activity.isFinishing() && !activity.isDestroyed()) {
                result.run();
            }
        });
    }

    /** Starts with what the host has answered. */
    static void start(Activity activity, ComputerDetails computer, ComputerManagerBinder binder,
                      int permission, List<NvApp> apps) {
        NvApp input = null;
        for (NvApp app : apps) {
            if (app.isRemoteInput()) {
                input = app;
            }
        }
        if (input == null) {
            explain(activity, computer, R.string.gamepad_mode_missing_title, R.string.gamepad_mode_missing);
        } else if (permission >= 0 && (permission & ComputerDetails.PERMISSION_GAMEPAD) == 0) {
            explain(activity, computer, R.string.gamepad_mode_forbidden_title, R.string.gamepad_mode_forbidden);
        } else {
            Intent intent = ServerHelper.createStartIntent(activity, input, computer, binder, false);
            activity.startActivity(intent.putExtra(Game.EXTRA_SHOW_CONTROLS, true));
        }
    }

    /** The settings of the host can be changed in a browser. */
    private static void explain(Activity activity, ComputerDetails computer, int title, int message) {
        UiHelper.displayConfirmationDialog(activity, activity.getString(title), activity.getString(message),
                activity.getString(R.string.pcview_menu_open_management_page), activity.getString(R.string.cancel),
                () -> HelpLauncher.launchUrl(activity, computer.guessManagementUrl()), null);
    }
}
