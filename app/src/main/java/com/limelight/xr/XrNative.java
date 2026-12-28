package com.limelight.xr;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.view.Surface;

/** {@link XrDriver} on a headset, see jni/xr/xr.c. */
final class XrNative implements XrDriver {
    private long handle;

    XrNative() {
        // Not in a static block: the library only exists for the processors of headsets
        System.loadLibrary("thumblight-xr");
        handle = nativeNew();
    }

    @Override
    public boolean create(Activity activity) {
        return nativeCreate(handle, activity.getApplicationContext(), activity, HeadsetPanel.WIDTH, HeadsetPanel.HEIGHT);
    }

    @Override
    public Surface createStream(int width, int height) {
        return nativeCreateStream(handle, width, height);
    }

    @Override
    public String error() {
        return nativeError(handle);
    }

    @Override
    public float[] refreshRates() {
        return nativeRefreshRates(handle);
    }

    @Override
    public void setRefreshRate(float rate) {
        nativeSetRefreshRate(handle, rate);
    }

    @Override
    public void showPanel(Bitmap picture) {
        nativeShowPanel(handle, picture);
    }

    @Override
    public int frame(float[] state, float[] layers, float leftRumble, float rightRumble) {
        return nativeFrame(handle, state, layers, leftRumble, rightRumble);
    }

    @Override
    public void endSession() {
        nativeEndSession(handle);
    }

    @Override
    public void requestExit() {
        nativeRequestExit(handle);
    }

    @Override
    public void destroy() {
        nativeDestroy(handle);
        handle = 0;
    }

    private static native long nativeNew();

    private static native boolean nativeCreate(long handle, Context context, Activity activity, int panelWidth, int panelHeight);

    private static native Surface nativeCreateStream(long handle, int width, int height);

    private static native String nativeError(long handle);

    private static native float[] nativeRefreshRates(long handle);

    private static native void nativeSetRefreshRate(long handle, float rate);

    private static native void nativeShowPanel(long handle, Bitmap picture);

    private static native int nativeFrame(long handle, float[] state, float[] layers, float leftRumble, float rightRumble);

    private static native void nativeEndSession(long handle);

    private static native void nativeRequestExit(long handle);

    private static native void nativeDestroy(long handle);
}
