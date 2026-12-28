package com.limelight.xr;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.WindowManager;

import androidx.annotation.VisibleForTesting;
import androidx.preference.PreferenceManager;

import com.limelight.Game;
import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.binding.input.GameInputDevice;
import com.limelight.nvstream.StreamConfiguration;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.touchlayout.Clock;
import com.limelight.touchlayout.InputMixer;
import com.limelight.touchlayout.Output;
import com.limelight.ui.GameGestures;
import com.limelight.ui.LocalizedActivity;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Shows the stream on a large screen inside a headset and turns its Touch controllers into a gamepad.
 * It takes the same intent as {@link Game}. Windows of Android cannot be seen here, so everything
 * that the user has to know is on a {@link HeadsetPanel}.
 */
public class ImmersiveActivity extends LocalizedActivity
        implements XrSession.Listener, StreamSession.Listener, PanelInput.Listener, GameGestures {
    private static final String SIZE_PREFERENCE = "headset_screen_size";
    private static final String DISTANCE_PREFERENCE = "headset_screen_distance";
    private static final int SIZE_STEP = 5;
    private static final int DISTANCE_STEP = 5;
    private static final long HINT_MS = 8000;
    private static final long NOTICE_MS = 4000;
    /** The picture stops when the headset is taken off, and its session has to end soon after that. */
    private static final long STOP_TIMEOUT_MS = 500;

    /** Replaced by tests. */
    static XrSession.DriverFactory drivers = XrNative::new;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Clock clock = new Clock() {
        @Override
        public long now() {
            return SystemClock.uptimeMillis();
        }

        @Override
        public void post(Runnable task, long delayMs) {
            handler.postDelayed(task, delayMs);
        }

        @Override
        public void cancel(Runnable task) {
            handler.removeCallbacks(task);
        }
    };
    private final Placement placement = new Placement();
    private final HeadsetPanel panel = new HeadsetPanel();
    private final PanelInput panelInput = new PanelInput(this);
    private final Runnable hidePanel = this::hidePanel;
    /** Guards the start and the end of the stream, because the headset ends it on its own thread. */
    private final Object streamLock = new Object();

    private PreferenceConfiguration prefs;
    private SharedPreferences store;
    private XrSession xr;
    /** The stream that goes on, or null. */
    private volatile StreamSession stream;
    /** The last one that has used the surface. It may still be ending. */
    private volatile StreamSession lastStream;
    private TouchMapper mapper;
    private Surface surface;
    private boolean connected;
    private boolean focused;
    private boolean centred;
    private boolean leaving;
    /** What the headset has reported last. */
    private float[] lastState;
    /** Whether the last input came from a real gamepad, which then vibrates instead of the Touch controllers. */
    private boolean usesGamepad;
    private float gamepadX;
    private float gamepadY;
    private MotionEvent lastMotion;
    private boolean gamepadClick;
    private boolean gamepadBack;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (!isStream(getIntent())) {
            finish();
            return;
        }
        prefs = StreamSession.preferences(this);
        store = PreferenceManager.getDefaultSharedPreferences(this);
        placement.setScreen(store.getInt(SIZE_PREFERENCE, Placement.DEFAULT_SIZE),
                store.getInt(DISTANCE_PREFERENCE, Placement.DEFAULT_DISTANCE));
        xr = new XrSession(this, drivers, prefs.width, prefs.height, prefs.fps, this);
        xr.start();
    }

    /** The user has gone home without ending this, and now opens a stream again. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (!isStream(intent) || xr == null || leaving) {
            return; // the system only brings this to the front
        }
        setIntent(intent);
        PreferenceConfiguration changed = StreamSession.preferences(this);
        boolean needsSurface = changed.width != prefs.width || changed.height != prefs.height || changed.fps != prefs.fps;
        prefs = changed;
        stopStream(false);
        if (needsSurface) {
            surface = null;
            xr.setFormat(prefs.width, prefs.height, prefs.fps); // onRunning() follows
        } else {
            startStream();
        }
    }

    private static boolean isStream(Intent intent) {
        return intent.getIntExtra(Game.EXTRA_APP_ID, StreamConfiguration.INVALID_APP_ID) != StreamConfiguration.INVALID_APP_ID;
    }

    @Override
    protected void onLanguageChanged() {
        // Creating the activity anew would end the stream
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (xr != null) {
            xr.close();
        }
        stopStream(false);
        super.onDestroy();
    }

    /** Some buttons of real gamepads close the activity that shows the stream. */
    @Override
    public void finish() {
        if (xr != null && !leaving) {
            leave(null);
        } else {
            super.finish();
        }
    }

    /** Ends everything and goes back to the window with the computers. */
    private void leave(String failure) {
        if (!leaving) {
            close();
            Headset.openWindow(this, failure);
            super.finish();
        }
    }

    private void close() {
        leaving = true;
        stopStream(false);
        xr.setRumble(0, 0);
        xr.close();
    }

    // The stream

    private void startStream() {
        StreamSession created;
        synchronized (streamLock) {
            if (!xr.isRunning() || surface == null || stream != null || leaving) {
                return;
            }
            created = new StreamSession(this, getIntent(), prefs, this, this);
            stream = lastStream = created;
        }
        InputMixer.Sink sink = created.sink(() -> handler.post(this::showMenu));
        mapper = new TouchMapper(new InputMixer(sink), clock, TouchBindings.load(this));
        mapper.releaseAll();
        connected = false;
        showStatus(getString(R.string.conn_establishing_title), getString(R.string.conn_establishing_msg));
        created.start(surface);
    }

    /** Can be called on every thread. */
    private void stopStream(boolean quitGame) {
        synchronized (streamLock) {
            StreamSession ended = stream;
            stream = null;
            if (ended != null) {
                if (quitGame) {
                    ended.stopAndQuitGame();
                } else {
                    ended.stop();
                }
            }
        }
    }

    /** Lets go of everything before the stream ends, or while something else has the controllers. */
    private void releaseInput() {
        if (mapper != null) {
            mapper.releaseAll();
        }
        StreamSession current = stream;
        if (lastMotion != null && current != null) {
            current.onGamepadMotion(centred(lastMotion));
            lastMotion = null;
        }
        panelInput.reset();
        gamepadX = gamepadY = 0;
        gamepadClick = gamepadBack = false;
    }

    /** The same gamepad with its sticks and triggers let go. */
    private static MotionEvent centred(MotionEvent event) {
        MotionEvent.PointerProperties pointer = new MotionEvent.PointerProperties();
        event.getPointerProperties(0, pointer);
        return MotionEvent.obtain(event.getDownTime(), SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, 1,
                new MotionEvent.PointerProperties[]{pointer}, new MotionEvent.PointerCoords[]{new MotionEvent.PointerCoords()},
                0, 0, 1, 1, event.getDeviceId(), 0, event.getSource(), 0);
    }

    @Override
    public void onProgress(String text) {
        showStatus(getString(R.string.conn_establishing_title), text);
    }

    @Override
    public void onConnected() {
        LimeLog.info("XR: the stream is running");
        connected = true;
        releaseInput();
        String menu = menuButton();
        if (menu != null) {
            showHint(getString(R.string.headset_hint, menu), HINT_MS);
        } else {
            hidePanel();
        }
    }

    @Override
    public void onNotice(String text) {
        if (connected && !panel.hasChoices()) {
            showHint(text, NOTICE_MS);
        }
    }

    @Override
    public void onFailed(String title, String reason) {
        connected = false;
        releaseInput();
        stopStream(false);
        show(title, reason, Arrays.asList(
                new HeadsetPanel.Item(getString(R.string.headset_try_again), this::startStream),
                new HeadsetPanel.Item(getString(R.string.headset_back), this::finish)), this::finish);
    }

    @Override
    public void onRumble(float heavy, float light) {
        StreamSession current = stream;
        if (usesGamepad && current != null) {
            current.rumbleGamepad(heavy, light);
        } else {
            xr.setRumble(heavy, light);
        }
    }

    private void useGamepad(boolean gamepad) {
        if (usesGamepad != gamepad) {
            onRumble(0, 0); // the one that vibrates now
            usesGamepad = gamepad;
        }
    }

    // The headset

    @Override
    public void onRunning(Surface surface) {
        this.surface = surface;
        startStream();
    }

    @Override
    public void onStopping() {
        stopStream(false);
        StreamSession last = lastStream;
        if (last != null) {
            last.awaitStopped(STOP_TIMEOUT_MS);
        }
        handler.post(() -> {
            connected = false; // otherwise the last picture would show up again
            updateLayers();
        });
    }

    @Override
    public void onFocus(boolean focused) {
        this.focused = focused;
        releaseInput();
        if (focused) {
            closeWindows();
        } else {
            onRumble(0, 0);
        }
    }

    /** Otherwise the window with the computers would float beside the screen. */
    private void closeWindows() {
        ActivityManager activities = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        for (ActivityManager.AppTask task : activities.getAppTasks()) {
            ActivityManager.RecentTaskInfo info = task.getTaskInfo();
            if (info != null && info.id != getTaskId()) {
                task.finishAndRemoveTask();
            }
        }
    }

    @Override
    public void onRecentred() {
        centred = false;
    }

    @Override
    public void onFailed(String reason) {
        leave(reason);
    }

    /** The computer has ended the stream. */
    @Override
    public void onEnded() {
        finish();
    }

    /** The user is somewhere else already, so this does not open a window. */
    @Override
    public void onClosed() {
        if (!leaving) {
            close();
            super.finish();
        }
    }

    @Override
    public void onInput(float[] state) {
        if (!centred && state[TouchState.HEAD_KNOWN] > 0) {
            centred = true;
            placement.centre(state, false);
            updateLayers();
        }
        lastState = state;
        if (!focused) {
            return;
        }
        if (panel.hasChoices()) {
            float[] left = TouchState.stick(state, false);
            float[] right = TouchState.stick(state, true);
            boolean useRight = Math.hypot(right[0], right[1]) > Math.hypot(left[0], left[1]);
            float[] stick = useRight ? right : left;
            boolean isMoved = stick[0] != 0 || stick[1] != 0;
            panelInput.update(isMoved ? stick[0] : gamepadX, isMoved ? stick[1] : gamepadY,
                    state[TouchState.A] > 0 || state[TouchState.RIGHT_TRIGGER] > 0.5f || gamepadClick,
                    state[TouchState.B] > 0 || gamepadBack, SystemClock.uptimeMillis());
        } else if (mapper != null && connected) {
            if (isUsed(state)) {
                useGamepad(false);
            }
            mapper.update(state);
        }
    }

    private static boolean isUsed(float[] state) {
        for (int i = 0; i < TouchState.HEAD_KNOWN; i++) {
            if (Math.abs(state[i]) > 0.5f) {
                return true;
            }
        }
        return false;
    }

    // Real gamepads

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        boolean isPress = event.getAction() == KeyEvent.ACTION_DOWN;
        StreamSession current = stream;
        if (StreamSession.isGamepad(event.getDevice())) {
            if (panel.hasChoices()) {
                boolean isUsed = onPanelKey(event.getKeyCode(), isPress);
                if (!isPress && current != null) {
                    current.onGamepadKey(event); // it may have gone down before the panel opened
                }
                if (isUsed) {
                    return true;
                }
            } else if (current != null && current.onGamepadKey(event)) {
                useGamepad(true);
                return true;
            }
        }
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (!isPress) {
                if (panel.hasChoices()) {
                    panel.back();
                } else {
                    showMenu();
                }
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    /** Returns whether the panel uses this key. */
    private boolean onPanelKey(int key, boolean isPress) {
        switch (key) {
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_DPAD_CENTER:
                gamepadClick = isPress;
                break;
            case KeyEvent.KEYCODE_BUTTON_B:
            case KeyEvent.KEYCODE_BACK:
                gamepadBack = isPress;
                break;
            case KeyEvent.KEYCODE_DPAD_UP:
                gamepadY = isPress ? 1 : 0;
                break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                gamepadY = isPress ? -1 : 0;
                break;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                gamepadX = isPress ? -1 : 0;
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                gamepadX = isPress ? 1 : 0;
                break;
            default:
                return KeyEvent.isGamepadButton(key);
        }
        return true;
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        StreamSession current = stream;
        if ((event.getSource() & InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK
                || !StreamSession.isGamepad(event.getDevice())) {
            return super.dispatchGenericMotionEvent(event);
        }
        if (panel.hasChoices()) {
            float hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X);
            float hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y);
            gamepadX = hatX != 0 ? hatX : event.getAxisValue(MotionEvent.AXIS_X);
            gamepadY = -(hatY != 0 ? hatY : event.getAxisValue(MotionEvent.AXIS_Y));
        } else if (current != null) {
            useGamepad(true);
            if (lastMotion != null) {
                lastMotion.recycle();
            }
            lastMotion = MotionEvent.obtain(event);
            current.onGamepadMotion(event);
        }
        return true;
    }

    @VisibleForTesting
    HeadsetPanel panelForTest() {
        return panel;
    }

    @VisibleForTesting
    StreamSession streamForTest() {
        return stream;
    }

    @VisibleForTesting
    StreamSession lastStreamForTest() {
        return lastStream;
    }

    @Override
    public void toggleKeyboard() {
    }

    @Override
    public void showGameMenu(GameInputDevice device) {
        handler.post(this::showMenu);
    }

    // The panel

    private void updatePanel() {
        if (panel.isVisible()) {
            xr.showPanel(panel.draw());
        }
        updateLayers();
    }

    private void updateLayers() {
        boolean isHint = panel.isVisible() && !panel.hasChoices() && connected;
        xr.setLayers(placement.layers(connected && centred, (float) prefs.width / prefs.height, panel.isVisible() && centred,
                (float) HeadsetPanel.WIDTH / HeadsetPanel.HEIGHT, isHint));
    }

    private void hidePanel() {
        handler.removeCallbacks(hidePanel);
        panel.hide();
        updatePanel();
    }

    /** What happens while connecting. It takes long if the computer does not answer. */
    private void showStatus(String title, String text) {
        handler.removeCallbacks(hidePanel);
        panel.show(title, text, "", Collections.singletonList(
                new HeadsetPanel.Item(getString(android.R.string.cancel), this::finish)), this::finish);
        updatePanel();
    }

    private void showHint(String text, long milliseconds) {
        handler.removeCallbacks(hidePanel);
        panel.show("", text, "", Collections.emptyList(), null);
        updatePanel();
        handler.postDelayed(hidePanel, milliseconds);
    }

    /** Where the user has put the menu, or null. */
    private String menuButton() {
        TouchBindings bindings = TouchBindings.load(this);
        List<Output> menu = Collections.singletonList(Output.parse(Output.APP_GAME_MENU));
        for (TouchControl control : TouchControl.values()) {
            if (bindings.get(control, false).equals(menu)) {
                return control.label(this);
            } else if (bindings.get(control, true).equals(menu)) {
                return getString(R.string.headset_grip_and, control.label(this));
            }
        }
        return null;
    }

    private void show(String title, String text, List<HeadsetPanel.Item> items, Runnable onBack) {
        handler.removeCallbacks(hidePanel);
        releaseInput();
        onRumble(0, 0);
        panel.show(title, text, getString(R.string.headset_panel_keys), items, onBack);
        updatePanel();
    }

    /** The menu of the headset. The game goes on behind it, but does not get any input. */
    private void showMenu() {
        if (!connected || panel.hasChoices()) {
            return;
        }
        List<HeadsetPanel.Item> items = new ArrayList<>();
        items.add(new HeadsetPanel.Item(getString(R.string.headset_resume), this::resume));
        items.add(new HeadsetPanel.Item(getString(R.string.headset_size), new HeadsetPanel.Setting() {
            @Override
            public String value() {
                return placement.size() + "°";
            }

            @Override
            public void change(int steps) {
                setScreen(placement.size() + steps * SIZE_STEP, placement.distance());
            }
        }));
        items.add(new HeadsetPanel.Item(getString(R.string.headset_distance), new HeadsetPanel.Setting() {
            @Override
            public String value() {
                return getString(R.string.headset_metres, placement.distance() / 10f);
            }

            @Override
            public void change(int steps) {
                setScreen(placement.size(), placement.distance() + steps * DISTANCE_STEP);
            }
        }));
        items.add(new HeadsetPanel.Item(getString(R.string.headset_centre), () -> {
            if (lastState != null && lastState[TouchState.HEAD_KNOWN] > 0) {
                placement.centre(lastState, true);
                updateLayers();
            }
        }));
        items.add(new HeadsetPanel.Item(getString(R.string.headset_disconnect), this::finish));
        items.add(new HeadsetPanel.Item(getString(R.string.headset_quit), this::confirmQuit));
        show(getString(R.string.headset_menu), "", items, this::resume);
    }

    private void resume() {
        hidePanel();
        releaseInput();
    }

    private void setScreen(int size, int distance) {
        placement.setScreen(size, distance);
        store.edit().putInt(SIZE_PREFERENCE, placement.size()).putInt(DISTANCE_PREFERENCE, placement.distance()).apply();
    }

    private void confirmQuit() {
        Runnable back = () -> {
            panel.hide();
            showMenu();
        };
        show(getString(R.string.game_dialog_title_quit_confirm), getString(R.string.game_dialog_message_quit_confirm), Arrays.asList(
                new HeadsetPanel.Item(getString(R.string.no), back),
                new HeadsetPanel.Item(getString(R.string.yes), () -> {
                    stopStream(true);
                    finish();
                })), back);
    }

    @Override
    public void onMove(int steps) {
        if (panel.move(steps)) {
            updatePanel();
        }
    }

    @Override
    public void onChange(int steps) {
        if (panel.change(steps)) {
            updatePanel();
        }
    }

    @Override
    public void onClick() {
        panel.click();
    }

    @Override
    public void onBack() {
        panel.back();
    }
}
