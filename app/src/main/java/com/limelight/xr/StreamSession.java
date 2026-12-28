package com.limelight.xr;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;

import com.limelight.Game;
import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.binding.PlatformBinding;
import com.limelight.binding.audio.AndroidAudioRenderer;
import com.limelight.binding.input.ControllerHandler;
import com.limelight.binding.video.MediaCodecDecoderRenderer;
import com.limelight.binding.video.MediaCodecHelper;
import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.NvConnectionListener;
import com.limelight.nvstream.StreamConfiguration;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.input.KeyboardPacket;
import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.preferences.GlPreferences;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.touchlayout.InputMixer;
import com.limelight.touchlayout.Output;
import com.limelight.ui.GameGestures;
import com.limelight.utils.Messages;
import com.limelight.utils.ServerHelper;
import com.limelight.utils.UiHelper;

import java.io.ByteArrayInputStream;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * One connection to the computer, from the first request to its end. It is started like in {@link Game},
 * but shows nothing itself. To connect again, create another one.
 */
final class StreamSession implements NvConnectionListener {
    /** Called on the main thread, and not any more after {@link #stop()}. */
    interface Listener {
        void onProgress(String text);

        void onConnected();

        /** A message about something that goes on working. */
        void onNotice(String text);

        void onFailed(String title, String reason);

        /** The computer has ended the stream, for example because the game was closed. */
        void onEnded();

        /** Strength from 0 to 1 of the heavy and the light motor of the first gamepad. */
        void onRumble(float heavy, float light);
    }

    /** Marks a virtual key code that does not depend on the keyboard layout of the host. */
    private static final int KEY_PREFIX = 0x8000;
    private static final int ERROR_FORBIDDEN = 403;
    private static final int ERROR_TIMEOUT = -408;
    /** Starts connections, and quits games before that. NvConnection itself waits for the end of the last one. */
    private static final ExecutorService CONNECTIONS = Executors.newSingleThreadExecutor();

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Activity activity;
    private final PreferenceConfiguration prefs;
    private final Listener listener;
    private final NvConnection connection;
    private final MediaCodecDecoderRenderer decoder;
    private final ControllerHandler gamepads;
    private final WifiManager.WifiLock[] wifiLocks;
    private final CountDownLatch stopped = new CountDownLatch(1);
    private NvHTTP http;
    private volatile boolean stopping;
    /** The last message while connecting. It tells more than the name of the stage that has failed. */
    private volatile String explanation = "";

    /** The settings of the stream, without what the headset cannot do. */
    static PreferenceConfiguration preferences(Context context) {
        PreferenceConfiguration prefs = PreferenceConfiguration.readPreferences(context);
        // The game always has a first gamepad, which the Touch controllers and a real one share
        prefs.onscreenController = true;
        prefs.onlyL3R3 = false;
        prefs.vibrateOsc = false;
        prefs.vibrateFallbackToDevice = false;
        prefs.enableHdr = false;
        prefs.renderMode = 0;
        prefs.enablePerfOverlay = false;
        // Holding Start would turn the gamepad into a mouse, and nothing would show it
        prefs.mouseEmulation = false;
        // The headset itself decides when a picture is shown. The other modes follow the clock of the panels.
        prefs.framePacing = PreferenceConfiguration.FRAME_PACING_MIN_LATENCY;
        return prefs;
    }

    /** Creates the connection that an intent for {@link Game} describes. */
    StreamSession(Activity activity, Intent intent, PreferenceConfiguration prefs, GameGestures gestures, Listener listener) {
        this.activity = activity;
        this.prefs = prefs;
        this.listener = listener;

        String host = intent.getStringExtra(Game.EXTRA_HOST);
        int port = intent.getIntExtra(Game.EXTRA_PORT, NvHTTP.DEFAULT_HTTP_PORT);
        int httpsPort = intent.getIntExtra(Game.EXTRA_HTTPS_PORT, 0);
        String uniqueId = intent.getStringExtra(Game.EXTRA_UNIQUEID);
        String appName = intent.getStringExtra(Game.EXTRA_APP_NAME);
        NvApp app = new NvApp(appName != null ? appName : "app", intent.getStringExtra(Game.EXTRA_APP_UUID),
                intent.getIntExtra(Game.EXTRA_APP_ID, StreamConfiguration.INVALID_APP_ID),
                intent.getBooleanExtra(Game.EXTRA_APP_HDR, false));
        ComputerDetails.AddressTuple address = new ComputerDetails.AddressTuple(host, port);
        X509Certificate certificate = certificate(intent.getByteArrayExtra(Game.EXTRA_SERVER_CERT));
        if (certificate != null) {
            try {
                http = new NvHTTP(address, httpsPort, uniqueId, certificate, PlatformBinding.getCryptoProvider(activity));
            } catch (Exception e) {
                LimeLog.warning("The game cannot be quit from here: " + e);
            }
        }

        ConnectivityManager network = (ConnectivityManager) activity.getSystemService(Context.CONNECTIVITY_SERVICE);
        boolean isMetered = network.isActiveNetworkMetered();
        String renderer = GlPreferences.readPreferences(activity).glRenderer;
        MediaCodecHelper.initialize(activity, renderer);
        decoder = new MediaCodecDecoderRenderer(activity, prefs, e -> LimeLog.severe("The decoder has crashed: " + e),
                0, isMetered, false, false, renderer, text -> {
        });
        decoder.setForceTightThresholds(prefs.forceTightThresholds);
        decoder.setPreferLowerDelays(prefs.preferLowerDelays);
        decoder.setPreferLowerDelaysTimeoutUs(prefs.preferLowerDelays ? 500 : 2000);

        int formats = MoonBridge.VIDEO_FORMAT_H264;
        if (decoder.isHevcSupported()) {
            formats |= MoonBridge.VIDEO_FORMAT_H265;
        }
        if (decoder.isAv1Supported()) {
            formats |= MoonBridge.VIDEO_FORMAT_AV1_MAIN8;
        }
        int gamepadMask = (prefs.multiController ? ControllerHandler.getAttachedControllerMask(activity) : 0) | 1;
        StreamConfiguration config = new StreamConfiguration.Builder()
                .setResolution(prefs.width, prefs.height)
                .setLaunchRefreshRate(prefs.fps)
                .setRefreshRate(prefs.fps)
                .setVirtualDisplay(intent.getBooleanExtra(Game.EXTRA_VDISPLAY, false))
                .setResolutionScaleFactor(prefs.resolutionScaleFactor)
                .setApp(app)
                .setEnableUltraLowLatency(prefs.enableUltraLowLatency)
                .setBitrate(isMetered ? prefs.meteredBitrate : prefs.bitrate)
                .setEnableSops(prefs.enableSops)
                .enableLocalAudioPlayback(prefs.playHostAudio)
                .setMaxPacketSize(1392)
                .setRemoteConfiguration(StreamConfiguration.STREAM_CFG_AUTO)
                .setSupportedVideoFormats(formats)
                .setAttachedGamepadMask(gamepadMask)
                .setClientRefreshRateX100((int) (prefs.fps * 100))
                .setAudioConfiguration(prefs.audioConfiguration)
                .setColorSpace(decoder.getPreferredColorSpace())
                .setColorRange(decoder.getPreferredColorRange())
                .setPersistGamepadsAfterDisconnect(!prefs.multiController)
                .build();
        connection = new NvConnection(activity.getApplicationContext(), address, httpsPort, uniqueId, config,
                PlatformBinding.getCryptoProvider(activity), certificate);
        gamepads = new ControllerHandler(activity, connection, gestures, prefs);
        wifiLocks = createWifiLocks(activity);
    }

    private static X509Certificate certificate(byte[] encoded) {
        try {
            return encoded == null ? null : (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(new ByteArrayInputStream(encoded));
        } catch (CertificateException e) {
            LimeLog.warning("The certificate of the computer is not valid: " + e);
            return null;
        }
    }

    /** Without them, the headset saves power between two pictures and the stream stutters. */
    private static WifiManager.WifiLock[] createWifiLocks(Context context) {
        WifiManager wifi = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        WifiManager.WifiLock fast = wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "Thumblight fast");
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return new WifiManager.WifiLock[]{fast};
        }
        return new WifiManager.WifiLock[]{fast,
                wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "Thumblight low latency")};
    }

    synchronized void start(Surface surface) {
        if (stopping) {
            return;
        }
        for (WifiManager.WifiLock lock : wifiLocks) {
            lock.setReferenceCounted(false);
            lock.acquire();
        }
        UiHelper.notifyStreamConnecting(activity);
        decoder.setRenderTarget(surface);
        AndroidAudioRenderer audio = new AndroidAudioRenderer(activity, prefs.enableAudioFx);
        CONNECTIONS.execute(() -> connection.start(audio, decoder, this));
    }

    /** Ends the connection. The surface is not used any more soon after this, see {@link #awaitStopped}. */
    void stop() {
        stop(false);
    }

    /** Ends the connection and closes the game on the computer as well. */
    void stopAndQuitGame() {
        stop(true);
    }

    private synchronized void stop(boolean quitGame) {
        if (stopping) {
            return;
        }
        stopping = true;
        decoder.prepareForStop();
        new Thread(() -> {
            connection.cancel();
            stopped.countDown();
        }, "Stream end").start();
        if (quitGame && http != null) {
            CONNECTIONS.execute(this::quitGame);
        }
        // The rest belongs to the main thread, but this can be called on that of the headset
        if (Looper.myLooper() == main.getLooper()) {
            cleanUp();
        } else {
            main.post(this::cleanUp);
        }
    }

    private void quitGame() {
        try {
            stopped.await();
            Thread.sleep(1000); // the computer needs a moment to notice the end
            http.quitApp();
        } catch (Exception e) {
            LimeLog.warning("Unable to quit the game: " + e);
        }
    }

    private void cleanUp() {
        gamepads.stop();
        gamepads.destroy();
        for (WifiManager.WifiLock lock : wifiLocks) {
            if (lock.isHeld()) {
                lock.release();
            }
        }
        UiHelper.notifyStreamEnded(activity);
    }

    /** Waits until nothing draws on the surface any more. */
    void awaitStopped(long milliseconds) {
        try {
            if (!stopped.await(milliseconds, TimeUnit.MILLISECONDS)) {
                LimeLog.warning("XR: the connection is still ending");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // Input

    /** Sends what the Touch controllers do. */
    InputMixer.Sink sink(Runnable onMenu) {
        return new InputMixer.Sink() {
            @Override
            public void gamepad(int buttons, short leftX, short leftY, short rightX, short rightY, byte leftTrigger, byte rightTrigger) {
                gamepads.reportOscState(buttons, leftX, leftY, rightX, rightY, leftTrigger, rightTrigger);
            }

            @Override
            public void key(int virtualKey, boolean down, int modifiers) {
                connection.sendKeyboardInput((short) (KEY_PREFIX | virtualKey),
                        down ? KeyboardPacket.KEY_DOWN : KeyboardPacket.KEY_UP, (byte) modifiers, (byte) 0);
            }

            @Override
            public void mouseButton(int button, boolean down) {
                if (down) {
                    connection.sendMouseButtonDown((byte) button);
                } else {
                    connection.sendMouseButtonUp((byte) button);
                }
            }

            @Override
            public void wheel(int direction) {
                connection.sendMouseScroll((byte) direction);
            }

            @Override
            public void appAction(String code) {
                if (code.equals(Output.APP_GAME_MENU)) { // the others belong to the touch controls
                    onMenu.run();
                }
            }

            @Override
            public void peek(boolean active) {
            }
        };
    }

    /** Without other devices that ControllerHandler accepts, such as the volume buttons of the headset. */
    static boolean isGamepad(InputDevice device) {
        return device != null && (device.supportsSource(InputDevice.SOURCE_GAMEPAD)
                || device.supportsSource(InputDevice.SOURCE_JOYSTICK));
    }

    boolean onGamepadKey(KeyEvent event) {
        return event.getAction() == KeyEvent.ACTION_DOWN ? gamepads.handleButtonDown(event) : gamepads.handleButtonUp(event);
    }

    boolean onGamepadMotion(MotionEvent event) {
        return gamepads.handleMotionEvent(event);
    }

    /** Vibrates a real gamepad. */
    void rumbleGamepad(float heavy, float light) {
        gamepads.handleRumble((short) 0, (short) Math.round(heavy * 0xFFFF), (short) Math.round(light * 0xFFFF));
    }

    // Reports from other threads

    private void report(Runnable task) {
        main.post(() -> {
            if (!stopping) {
                task.run();
            }
        });
    }

    @Override
    public void stageStarting(String stage) {
        LimeLog.info("Starting " + stage);
        report(() -> listener.onProgress(activity.getString(R.string.conn_starting, Messages.stage(activity, stage))));
    }

    @Override
    public void stageComplete(String stage) {
    }

    @Override
    public boolean stageFailed(String stage, int portFlags, int errorCode) {
        LimeLog.severe(stage + " failed: " + errorCode);
        if (stopping) {
            return false;
        }
        int portTest = MoonBridge.testClientConnectivity(ServerHelper.CONNECTION_TEST_SERVER, 443, portFlags);
        boolean isBlocked = portTest != MoonBridge.ML_TEST_RESULT_INCONCLUSIVE && portTest != 0;
        if (errorCode == 0 && portFlags != 0 && !isBlocked) {
            report(() -> listener.onProgress(activity.getString(R.string.unlocking_or_starting)));
            return !stopping;
        }
        StringBuilder reason = new StringBuilder();
        if (!explanation.isEmpty()) {
            reason.append(explanation).append("\n\n");
        }
        reason.append(activity.getString(R.string.conn_error_msg, Messages.stage(activity, stage)))
                .append(" (").append(activity.getString(R.string.error_code_prefix)).append(" ").append(errorCode).append(")");
        if (errorCode == ERROR_FORBIDDEN) {
            reason.append("\n\n").append(activity.getString(R.string.error_msg_permission_denied))
                    .append(" (").append(activity.getString(R.string.permission_launch_app)).append(")");
        } else if (errorCode == ERROR_TIMEOUT) {
            reason.append("\n\n").append(activity.getString(R.string.error_msg_timeout));
        }
        addPorts(reason, portFlags);
        if (isBlocked) {
            reason.append("\n\n").append(activity.getString(R.string.nettest_text_blocked));
        }
        report(() -> listener.onFailed(activity.getString(R.string.conn_error_title), reason.toString()));
        return false;
    }

    private void addPorts(StringBuilder text, int portFlags) {
        if (portFlags != 0) {
            text.append("\n\n").append(activity.getString(R.string.check_ports_msg)).append("\n")
                    .append(MoonBridge.stringifyPortFlags(portFlags, "\n"));
        }
    }

    @Override
    public void connectionStarted() {
        report(() -> {
            explanation = "";
            UiHelper.notifyStreamConnected(activity);
            listener.onConnected();
        });
    }

    @Override
    public void connectionTerminated(int errorCode) {
        LimeLog.severe("Connection terminated: " + errorCode);
        if (stopping) {
            return;
        }
        if (errorCode == MoonBridge.ML_ERROR_GRACEFUL_TERMINATION) {
            report(listener::onEnded);
            return;
        }
        int portFlags = MoonBridge.getPortFlagsFromTerminationErrorCode(errorCode);
        int portTest = MoonBridge.testClientConnectivity(ServerHelper.CONNECTION_TEST_SERVER, 443, portFlags);
        StringBuilder reason = new StringBuilder(terminationText(errorCode,
                portTest != MoonBridge.ML_TEST_RESULT_INCONCLUSIVE && portTest != 0));
        addPorts(reason, portFlags);
        report(() -> listener.onFailed(activity.getString(R.string.conn_terminated_title), reason.toString()));
    }

    private String terminationText(int errorCode, boolean isBlocked) {
        if (isBlocked) {
            return activity.getString(R.string.nettest_text_blocked);
        }
        switch (errorCode) {
            case MoonBridge.ML_ERROR_NO_VIDEO_TRAFFIC:
                return activity.getString(R.string.no_video_received_error);
            case MoonBridge.ML_ERROR_NO_VIDEO_FRAME:
                return activity.getString(R.string.no_frame_received_error);
            case MoonBridge.ML_ERROR_UNEXPECTED_EARLY_TERMINATION:
            case MoonBridge.ML_ERROR_PROTECTED_CONTENT:
                return activity.getString(R.string.early_termination_error);
            case MoonBridge.ML_ERROR_FRAME_CONVERSION:
                return activity.getString(R.string.frame_conversion_error);
            default:
                // Large errors are most likely hexadecimal
                String code = Math.abs(errorCode) > 1000 ? Integer.toHexString(errorCode) : Integer.toString(errorCode);
                return activity.getString(R.string.conn_terminated_msg) + "\n\n"
                        + activity.getString(R.string.error_code_prefix) + " " + code;
        }
    }

    @Override
    public void connectionStatusUpdate(int status) {
        if (!prefs.disableWarnings && status == MoonBridge.CONN_STATUS_POOR) {
            report(() -> listener.onNotice(activity.getString(prefs.bitrate > 5000 ? R.string.slow_connection_msg
                    : R.string.poor_connection_msg)));
        }
    }

    private void explain(String text) {
        LimeLog.info(text);
        explanation = text;
        report(() -> listener.onNotice(text));
    }

    @Override
    public void displayMessage(int message, Object... args) {
        explain(activity.getString(message, args));
    }

    @Override
    public void displayTransientMessage(int message, Object... args) {
        if (!prefs.disableWarnings) {
            String text = activity.getString(message, args);
            report(() -> listener.onNotice(text));
        }
    }

    @Override
    public void displayError(Exception error) {
        explain(Messages.of(activity, error));
    }

    @Override
    public void rumble(short controllerNumber, short heavy, short light) {
        if (!prefs.enableRumble) {
            return;
        }
        if (controllerNumber == 0) {
            report(() -> listener.onRumble((heavy & 0xFFFF) / 65535f, (light & 0xFFFF) / 65535f));
        } else {
            gamepads.handleRumble(controllerNumber, heavy, light);
        }
    }

    @Override
    public void rumbleTriggers(short controllerNumber, short leftTrigger, short rightTrigger) {
        gamepads.handleRumbleTriggers(controllerNumber, leftTrigger, rightTrigger);
    }

    @Override
    public void setHdrMode(boolean enabled, byte[] hdrMetadata) {
        decoder.setHdrMode(enabled, hdrMetadata);
    }

    @Override
    public void setMotionEventState(short controllerNumber, byte motionType, short reportRateHz) {
        gamepads.handleSetMotionEventState(controllerNumber, motionType, reportRateHz);
    }

    @Override
    public void setControllerLED(short controllerNumber, byte r, byte g, byte b) {
        gamepads.handleSetControllerLED(controllerNumber, r, g, b);
    }
}
