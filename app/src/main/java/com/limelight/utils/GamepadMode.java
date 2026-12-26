package com.limelight.utils;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.text.TextUtils;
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
import java.util.ArrayList;
import java.util.List;

/**
 * Uses this phone as the gamepad for a game that another device shows. The host must have an app for that,
 * which only accepts input and leaves the running game alone. Apollo and Vibepollo call it "Remote Input".
 */
public final class GamepadMode {
    private static final int MOUSE_AND_KEYBOARD = ComputerDetails.PERMISSION_MOUSE | ComputerDetails.PERMISSION_KEYBOARD;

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
                ComputerDetails host = http.getComputerDetails(true);
                List<NvApp> apps = http.getAppList();
                show(activity, spinner, () -> start(activity, computer, binder, host, apps));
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
                      ComputerDetails host, List<NvApp> apps) {
        NvApp input = null;
        for (NvApp app : apps) {
            if (app.isRemoteInput()) {
                input = app;
            }
        }
        boolean isApollo = host.permission >= 0;
        if (input == null && !isApollo) {
            explain(activity, computer, R.string.gamepad_mode_missing_title,
                    activity.getString(R.string.gamepad_mode_other_host), R.string.ai_retry, () -> start(activity, computer, binder));
            return;
        }

        List<String> problems = new ArrayList<>();
        // Without any permission to see the apps, nobody can tell whether the mode is on
        if (input == null && (host.permission & (ComputerDetails.PERMISSION_LIST | ComputerDetails.PERMISSION_VIEW
                | ComputerDetails.PERMISSION_LAUNCH)) != 0) {
            problems.add(activity.getString(R.string.gamepad_mode_missing));
        }
        List<String> forbidden = isApollo ? findForbidden(activity, host.permission, input == null) : new ArrayList<>();
        if (!forbidden.isEmpty()) {
            problems.add(activity.getString(R.string.gamepad_mode_forbidden, "• " + TextUtils.join("\n• ", forbidden)));
        }
        if (problems.size() > 1) {
            for (int i = 0; i < problems.size(); i++) {
                problems.set(i, (i + 1) + ". " + problems.get(i));
            }
        }
        String message = TextUtils.join("\n\n", problems);

        if (input == null || isApollo && !canStart(host)) {
            explain(activity, computer, R.string.gamepad_mode_missing_title, message,
                    R.string.ai_retry, () -> start(activity, computer, binder));
            return;
        }
        Intent intent = ServerHelper.createStartIntent(activity, input, computer, binder, false)
                .putExtra(Game.EXTRA_SHOW_CONTROLS, true);
        if (isApollo && (host.permission & MOUSE_AND_KEYBOARD) != MOUSE_AND_KEYBOARD) {
            explain(activity, computer, R.string.gamepad_mode_forbidden_title, message,
                    R.string.proceed, () -> activity.startActivity(intent));
        } else {
            activity.startActivity(intent);
        }
    }

    /** Whether the host would accept this device as a gamepad. */
    private static boolean canStart(ComputerDetails host) {
        // Devices that may only watch can join as long as something is running
        boolean isRunning = host.runningGameId != 0 || host.runningGameUUID != null && !host.runningGameUUID.isEmpty();
        int access = ComputerDetails.PERMISSION_LAUNCH | (isRunning ? ComputerDetails.PERMISSION_VIEW : 0);
        return (host.permission & ComputerDetails.PERMISSION_GAMEPAD) != 0 && (host.permission & access) != 0;
    }

    /** The names of the permissions that this device should have, but does not. */
    private static List<String> findForbidden(Context context, int permission, boolean isListIncomplete) {
        List<String> forbidden = new ArrayList<>();
        if (isListIncomplete && (permission & ComputerDetails.PERMISSION_LIST) == 0) {
            forbidden.add(context.getString(R.string.gamepad_mode_permission_list));
        }
        if ((permission & ComputerDetails.PERMISSION_LAUNCH) == 0) {
            forbidden.add(context.getString(R.string.gamepad_mode_permission_launch));
        }
        if ((permission & ComputerDetails.PERMISSION_GAMEPAD) == 0) {
            forbidden.add(context.getString(R.string.gamepad_mode_permission_gamepad));
        }
        if ((permission & ComputerDetails.PERMISSION_MOUSE) == 0) {
            forbidden.add(context.getString(R.string.gamepad_mode_permission_mouse));
        }
        if ((permission & ComputerDetails.PERMISSION_KEYBOARD) == 0) {
            forbidden.add(context.getString(R.string.gamepad_mode_permission_keyboard));
        }
        return forbidden;
    }

    /** The settings of the host can be changed in a browser. */
    private static void explain(Activity activity, ComputerDetails computer, int title, String message,
                                int next, Runnable onNext) {
        new AlertDialog.Builder(activity)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(next, (dialog, which) -> onNext.run())
                .setNegativeButton(R.string.cancel, null)
                .setNeutralButton(R.string.pcview_menu_open_management_page,
                        (dialog, which) -> HelpLauncher.launchUrl(activity, computer.guessManagementUrl()))
                .show();
    }
}
