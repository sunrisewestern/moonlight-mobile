package com.limelight.touchlayout;

import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.PixelCopy;
import android.view.SurfaceView;

import com.limelight.Game;
import com.limelight.LimeLog;
import com.limelight.binding.input.ControllerHandler;
import com.limelight.nvstream.input.KeyboardPacket;

/** Connects the controls with the activity that shows the stream. */
public final class StreamHost implements TouchOverlay.Host {
    /** Marks a virtual key code that does not depend on the keyboard layout of the host. */
    private static final int KEY_PREFIX = 0x8000;
    private static final int MAX_PICTURE_WIDTH = 2560;

    private final Game game;
    private final ControllerHandler controllers;
    private final SurfaceView video;

    public StreamHost(Game game, ControllerHandler controllers, SurfaceView video) {
        this.game = game;
        this.controllers = controllers;
        this.video = video;
    }

    @Override
    public void sendGamepad(int buttons, short leftX, short leftY, short rightX, short rightY,
                            byte leftTrigger, byte rightTrigger) {
        controllers.reportOscState(buttons, leftX, leftY, rightX, rightY, leftTrigger, rightTrigger);
    }

    @Override
    public void sendKey(int virtualKey, boolean down, int modifiers) {
        game.conn.sendKeyboardInput((short) (KEY_PREFIX | virtualKey),
                down ? KeyboardPacket.KEY_DOWN : KeyboardPacket.KEY_UP, (byte) modifiers, (byte) 0);
    }

    @Override
    public void sendMouseButton(int button, boolean down) {
        if (down) {
            game.conn.sendMouseButtonDown((byte) button);
        } else {
            game.conn.sendMouseButtonUp((byte) button);
        }
    }

    @Override
    public void sendWheel(int direction) {
        game.conn.sendMouseScroll((byte) direction);
    }

    @Override
    public void setPictureTouch(TouchLayout.MenuTouch mode) {
        switch (mode) {
            case tap:
                game.overrideMouseMode(1);
                break;
            case trackpad:
                game.overrideMouseMode(2);
                break;
            default:
                game.restoreMouseMode();
                break;
        }
    }

    @Override
    public void toggleKeyboard() {
        game.toggleKeyboard();
    }

    @Override
    public void showGameMenu() {
        game.showGameMenu(null);
    }

    @Override
    public boolean hasPicture() {
        return !game.isInputOnly;
    }

    @Override
    public void onPictureReachable(boolean reachable) {
        game.onPictureReachable(reachable);
    }

    @Override
    public void capturePicture(TouchOverlay.PictureCallback callback) {
        Rect frame = video.getHolder().getSurfaceFrame();
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N || !video.getHolder().getSurface().isValid()
                || frame.isEmpty()) {
            callback.onPicture(null);
            return;
        }
        int width = Math.min(MAX_PICTURE_WIDTH, frame.width());
        Bitmap picture = Bitmap.createBitmap(width, Math.max(1, Math.round((float) width * frame.height() / frame.width())),
                Bitmap.Config.ARGB_8888);
        try {
            PixelCopy.request(video, picture, result -> {
                if (result != PixelCopy.SUCCESS) {
                    LimeLog.warning("Unable to copy the picture: " + result);
                }
                callback.onPicture(result == PixelCopy.SUCCESS ? picture : null);
            }, new Handler(Looper.getMainLooper()));
        } catch (IllegalArgumentException e) {
            callback.onPicture(null); // the surface has just been destroyed
        }
    }
}
