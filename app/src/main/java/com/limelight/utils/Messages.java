package com.limelight.utils;

import android.content.Context;

import com.limelight.R;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.HostHttpResponseException;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.PairingManager;

import org.xmlpull.v1.XmlPullParserException;

import java.io.FileNotFoundException;
import java.io.InterruptedIOException;
import java.net.SocketException;
import java.net.UnknownHostException;

import javax.net.ssl.SSLException;

/** Explains to the user what other parts of the app only know in English. */
public final class Messages {
    /** Status code that the app itself uses for a host without an audio device. */
    private static final int NO_AUDIO_DEVICE = 418;

    /** The stages of a connection as moonlight-common-c calls them. */
    private static final String[] STAGES = {
            "platform initialization", "name resolution", "audio stream initialization", "RTSP handshake",
            "control stream initialization", "video stream initialization", "input stream initialization",
            "control stream establishment", "video stream establishment", "audio stream establishment",
            "input stream establishment",
    };
    private static final int[] STAGE_TEXTS = {
            R.string.conn_stage_platform_init, R.string.conn_stage_name_resolution, R.string.conn_stage_audio_init,
            R.string.conn_stage_rtsp, R.string.conn_stage_control_init, R.string.conn_stage_video_init,
            R.string.conn_stage_input_init, R.string.conn_stage_control_start, R.string.conn_stage_video_start,
            R.string.conn_stage_audio_start, R.string.conn_stage_input_start,
    };

    private Messages() {
    }

    /** What the user should know about a failure. */
    public static String of(Context context, Throwable failure) {
        if (failure instanceof LocalizedException) {
            return ((LocalizedException) failure).getText(context);
        } else if (failure instanceof HostHttpResponseException) {
            HostHttpResponseException response = (HostHttpResponseException) failure;
            return response.getErrorCode() == NO_AUDIO_DEVICE ? context.getString(R.string.error_no_audio_device)
                    : context.getString(R.string.error_host, response.getErrorMessage(), response.getErrorCode());
        } else if (failure instanceof UnknownHostException) {
            return context.getString(R.string.error_unknown_host);
        } else if (failure instanceof FileNotFoundException) {
            return context.getString(R.string.error_404);
        } else if (failure instanceof InterruptedIOException) { // the base class of timeouts
            return context.getString(R.string.error_connection_timeout);
        } else if (failure instanceof SocketException) {
            return context.getString(R.string.error_connection_refused);
        } else if (failure instanceof SSLException) {
            return context.getString(R.string.error_connection_secure);
        } else if (failure instanceof XmlPullParserException) {
            return context.getString(R.string.error_bad_response);
        }
        String message = failure.getLocalizedMessage();
        return context.getString(R.string.error_unexpected,
                message == null || message.isEmpty() ? failure.getClass().getSimpleName() : message);
    }

    /** The name of a connection stage. Other names, such as that of an app, are returned as they are. */
    public static String stage(Context context, String name) {
        for (int i = 0; i < STAGES.length; i++) {
            if (STAGES[i].equals(name)) {
                return context.getString(STAGE_TEXTS[i]);
            }
        }
        return name;
    }

    public static String describe(Context context, NvApp app) {
        return new Details(context)
                .add(R.string.details_name, app.getAppName())
                .add("UUID", app.getAppUUID())
                .add("ID", app.getAppId())
                .add(R.string.details_hdr, context.getString(app.isHdrSupported() ? R.string.details_yes
                        : R.string.details_state_unknown))
                .toString();
    }

    public static String describe(Context context, ComputerDetails computer) {
        int state = computer.state == ComputerDetails.State.ONLINE ? R.string.details_state_online
                : computer.state == ComputerDetails.State.OFFLINE ? R.string.details_state_offline
                : R.string.details_state_unknown;
        Details details = new Details(context)
                .add(R.string.details_name, computer.name)
                .add(R.string.details_state, context.getString(state))
                .add(R.string.details_paired, computer.pairState == PairingManager.PairState.PAIRED)
                .add("UUID", computer.uuid)
                .line()
                .add(R.string.details_active_address, computer.activeAddress)
                .add(R.string.details_local_address, computer.localAddress)
                .add(R.string.details_remote_address, computer.remoteAddress)
                .add(R.string.details_ipv6_address, computer.ipv6Address)
                .add(R.string.details_manual_address, computer.manualAddress)
                .add(R.string.details_mac_address, computer.macAddress)
                .add(R.string.details_https_port, computer.httpsPort)
                .line()
                .add(R.string.details_running_app, computer.runningGameId == 0 ? null
                        : computer.runningGameId + " / " + computer.runningGameUUID);
        int permission = computer.permission;
        if (permission >= 0) { // only some hosts have permissions
            details.line()
                    .add(R.string.details_permissions, "0x" + Integer.toHexString(permission))
                    .add(R.string.details_permission_controller, (permission & 0x00000100) != 0)
                    .add(R.string.details_permission_touch, (permission & 0x00000200) != 0)
                    .add(R.string.details_permission_pen, (permission & 0x00000400) != 0)
                    .add(R.string.details_permission_mouse, (permission & 0x00000800) != 0)
                    .add(R.string.details_permission_keyboard, (permission & 0x00001000) != 0)
                    .add(R.string.details_permission_command, (permission & 0x00100000) != 0)
                    .add(R.string.details_permission_list, (permission & ComputerDetails.PERMISSION_LIST) != 0)
                    .add(R.string.details_permission_view,
                            (permission & (ComputerDetails.PERMISSION_VIEW | ComputerDetails.PERMISSION_LAUNCH)) != 0)
                    .add(R.string.details_permission_launch, (permission & ComputerDetails.PERMISSION_LAUNCH) != 0);
        }
        return details.toString();
    }

    private static final class Details {
        private final Context context;
        private final StringBuilder text = new StringBuilder();

        Details(Context context) {
            this.context = context;
        }

        Details add(int name, Object value) {
            return add(context.getString(name), value);
        }

        Details add(int name, boolean value) {
            return add(context.getString(name), context.getString(value ? R.string.details_yes : R.string.details_no));
        }

        Details add(String name, Object value) {
            text.append(name).append(": ").append(value == null ? context.getString(R.string.details_none) : value)
                    .append('\n');
            return this;
        }

        Details line() {
            text.append('\n');
            return this;
        }

        @Override
        public String toString() {
            return text.toString().trim();
        }
    }
}
