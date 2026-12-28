package com.limelight.xr;

/**
 * Where the pictures hang in the room. Both are in front of the place where the head was when the
 * picture was last centred, and face it.
 */
final class Placement {
    /** Numbers per picture: visible, position (3), orientation (4), width, height. */
    static final int LAYER_SIZE = 10;
    /** The stream and the panel. */
    static final int LAYERS = 2;

    static final int MIN_SIZE = 40;
    static final int MAX_SIZE = 110;
    static final int DEFAULT_SIZE = 70;
    static final int MIN_DISTANCE = 10;
    static final int MAX_DISTANCE = 60;
    static final int DEFAULT_DISTANCE = 25;

    /** Below this, the user is just not looking straight ahead. Above, they are lying down. */
    private static final double LYING = Math.toRadians(40);
    private static final double PANEL_ANGLE = Math.toRadians(42);
    private static final double HINT_ANGLE = Math.toRadians(24);
    /** The panel is a little closer than the stream, so that it does not seem to be behind it. */
    private static final float PANEL_DISTANCE = 0.9f;

    /** Angle in degrees that the stream fills from left to right. */
    private int size = DEFAULT_SIZE;
    /** In tenths of a metre. */
    private int distance = DEFAULT_DISTANCE;
    private final float[] head = new float[3];
    private double yaw;
    private double pitch;

    void setScreen(int size, int distance) {
        this.size = Math.max(MIN_SIZE, Math.min(MAX_SIZE, size));
        this.distance = Math.max(MIN_DISTANCE, Math.min(MAX_DISTANCE, distance));
    }

    int size() {
        return size;
    }

    int distance() {
        return distance;
    }

    /**
     * Puts the pictures in front of the head. With {@code exactly} they are also moved up or down to
     * where the user looks, otherwise only for somebody who is lying down.
     */
    void centre(float[] state, boolean exactly) {
        System.arraycopy(state, TouchState.HEAD, head, 0, 3);
        float x = state[TouchState.HEAD + 3];
        float y = state[TouchState.HEAD + 4];
        float z = state[TouchState.HEAD + 5];
        float w = state[TouchState.HEAD + 6];
        // Where the head's own forward direction (0, 0, -1) points
        double forwardX = -2 * (x * z + w * y);
        double forwardY = -2 * (y * z - w * x);
        double forwardZ = -(1 - 2 * (x * x + y * y));
        yaw = Math.atan2(-forwardX, -forwardZ);
        pitch = Math.asin(Math.max(-1, Math.min(1, forwardY)));
        if (Math.abs(pitch) > LYING) {
            // Forward is nearly vertical, but the right ear still tells the direction
            yaw = Math.atan2(-2 * (x * z - w * y), 1 - 2 * (y * y + z * z));
        } else if (!exactly) {
            pitch = 0;
        }
    }

    /** The numbers for the headset. The heights follow from those of the pictures in pixels. */
    float[] layers(boolean showStream, float streamRatio, boolean showPanel, float panelRatio, boolean isHint) {
        float[] layers = new float[LAYERS * LAYER_SIZE];
        float metres = distance / 10f;
        float width = (float) (2 * metres * Math.tan(Math.toRadians(size) / 2));
        put(layers, 0, showStream, metres, 0, width, width / streamRatio);
        float panelMetres = metres * PANEL_DISTANCE;
        float panelWidth = (float) (2 * panelMetres * Math.tan(PANEL_ANGLE / 2));
        put(layers, 1, showPanel, panelMetres, isHint ? -HINT_ANGLE : 0, panelWidth, panelWidth / panelRatio);
        return layers;
    }

    private void put(float[] layers, int layer, boolean visible, float metres, double above, float width, float height) {
        double up = pitch + above;
        int i = layer * LAYER_SIZE;
        layers[i++] = visible ? 1 : 0;
        layers[i++] = head[0] + (float) (-Math.sin(yaw) * Math.cos(up) * metres);
        layers[i++] = head[1] + (float) (Math.sin(up) * metres);
        layers[i++] = head[2] + (float) (-Math.cos(yaw) * Math.cos(up) * metres);
        // First up or down, then around
        layers[i++] = (float) (Math.cos(yaw / 2) * Math.sin(up / 2));
        layers[i++] = (float) (Math.sin(yaw / 2) * Math.cos(up / 2));
        layers[i++] = (float) (-Math.sin(yaw / 2) * Math.sin(up / 2));
        layers[i++] = (float) (Math.cos(yaw / 2) * Math.cos(up / 2));
        layers[i++] = width;
        layers[i] = height;
    }
}
