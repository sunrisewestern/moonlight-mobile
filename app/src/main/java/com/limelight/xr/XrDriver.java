package com.limelight.xr;

import android.app.Activity;
import android.graphics.Bitmap;
import android.view.Surface;

/** The calls to OpenXR. All of them have to come from the same thread. */
interface XrDriver {
    // What frame() reports
    /** The headset shows the pictures. */
    int RUNNING = 1;
    /** The controllers belong to this app, and not to a menu of the system. */
    int FOCUSED = 2;
    /** Nobody may draw on the surface any more, and endSession() has to be called. */
    int STOPPING = 4;
    /** The system has ended the session for good. */
    int ENDED = 8;
    /** The user has asked the system to centre the view. */
    int RECENTRED = 16;

    /** Starts a session. Returns whether that was possible. */
    boolean create(Activity activity);

    /**
     * Returns the surface for a stream of this size, or null if that is impossible. The one before must
     * not be used any more.
     */
    Surface createStream(int width, int height);

    /** What has gone wrong first, or an empty text. */
    String error();

    float[] refreshRates();

    void setRefreshRate(float rate);

    /** The next picture of the panel. */
    void showPanel(Bitmap picture);

    /**
     * Waits for the next frame, shows the layers and reads the controllers.
     *
     * @param state  receives the values described in {@link TouchState}
     * @param layers see {@link Placement#layers}
     */
    int frame(float[] state, float[] layers, float leftRumble, float rightRumble);

    void endSession();

    void requestExit();

    void destroy();
}
