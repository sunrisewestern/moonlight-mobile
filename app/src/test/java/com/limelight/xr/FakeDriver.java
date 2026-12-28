package com.limelight.xr;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.SurfaceTexture;
import android.view.Surface;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** A headset for tests. The test decides what each frame reports. */
final class FakeDriver implements XrDriver {
    final List<String> log = Collections.synchronizedList(new ArrayList<>());
    final Surface surface = new Surface(new SurfaceTexture(0));
    volatile String failure;
    volatile int flags;
    volatile float[] controls = new float[TouchState.SIZE];
    volatile float[] shownLayers = new float[Placement.LAYERS * Placement.LAYER_SIZE];
    volatile Bitmap panel;
    volatile float leftRumble;
    volatile float rightRumble;
    volatile int frames;

    @Override
    public boolean create(Activity activity) {
        log.add("create");
        return failure == null;
    }

    @Override
    public Surface createStream(int width, int height) {
        log.add("stream " + width + "x" + height);
        return surface;
    }

    @Override
    public String error() {
        return failure == null ? "" : failure;
    }

    @Override
    public float[] refreshRates() {
        return new float[]{72, 80, 90, 120};
    }

    @Override
    public void setRefreshRate(float rate) {
        log.add("rate " + rate);
    }

    @Override
    public void showPanel(Bitmap picture) {
        panel = picture;
    }

    @Override
    public int frame(float[] state, float[] layers, float leftRumble, float rightRumble) {
        try {
            Thread.sleep(2);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        System.arraycopy(controls, 0, state, 0, state.length);
        shownLayers = layers;
        this.leftRumble = leftRumble;
        this.rightRumble = rightRumble;
        frames++;
        int reported = flags;
        flags &= ~RECENTRED;
        return reported;
    }

    @Override
    public void endSession() {
        log.add("end");
        flags = 0;
    }

    @Override
    public void requestExit() {
        log.add("exit");
        flags = STOPPING;
    }

    @Override
    public void destroy() {
        log.add("destroy");
    }
}
