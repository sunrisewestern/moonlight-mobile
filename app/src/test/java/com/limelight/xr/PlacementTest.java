package com.limelight.xr;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Where the screen hangs in the room. Forward is -z, up is y and right is x. */
public class PlacementTest {
    private static final int STREAM = 0;
    private static final int PANEL = Placement.LAYER_SIZE;

    /** The head at (1, 1.5, 2), turned to the left by yaw and up by pitch. */
    private static float[] head(double yaw, double pitch) {
        double y = Math.toRadians(yaw) / 2;
        double p = Math.toRadians(pitch) / 2;
        float[] state = new float[TouchState.SIZE];
        state[TouchState.HEAD_KNOWN] = 1;
        float[] pose = {1, 1.5f, 2, (float) (Math.cos(y) * Math.sin(p)), (float) (Math.sin(y) * Math.cos(p)),
                (float) (-Math.sin(y) * Math.sin(p)), (float) (Math.cos(y) * Math.cos(p))};
        System.arraycopy(pose, 0, state, TouchState.HEAD, pose.length);
        return state;
    }

    private static float[] layers(Placement placement) {
        return placement.layers(true, 16 / 9f, true, 4 / 3f, false);
    }

    private static float[] position(float[] layers, int layer) {
        return new float[]{layers[layer + 1], layers[layer + 2], layers[layer + 3]};
    }

    /** Where the front of the picture points, which is its own +z. */
    private static float[] front(float[] layers, int layer) {
        float x = layers[layer + 4];
        float y = layers[layer + 5];
        float z = layers[layer + 6];
        float w = layers[layer + 7];
        return new float[]{2 * (x * z + w * y), 2 * (y * z - w * x), 1 - 2 * (x * x + y * y)};
    }

    private static void assertFacesHead(float[] layers, int layer) {
        float[] position = position(layers, layer);
        float x = 1 - position[0];
        float y = 1.5f - position[1];
        float z = 2 - position[2];
        float length = (float) Math.sqrt(x * x + y * y + z * z);
        assertArrayEquals(new float[]{x / length, y / length, z / length}, front(layers, layer), 0.001f);
    }

    @Test
    public void screenIsStraightAhead() {
        Placement placement = new Placement();
        placement.centre(head(0, 0), false);
        float[] layers = layers(placement);
        assertArrayEquals(new float[]{1, 1.5f, 2 - 2.5f}, position(layers, STREAM), 0.001f);
        assertFacesHead(layers, STREAM);
        assertFacesHead(layers, PANEL);
    }

    @Test
    public void screenFollowsTheDirectionOfTheHead() {
        Placement placement = new Placement();
        placement.centre(head(90, 0), false); // to the left
        float[] layers = layers(placement);
        assertArrayEquals(new float[]{1 - 2.5f, 1.5f, 2}, position(layers, STREAM), 0.001f);
        assertFacesHead(layers, STREAM);
        placement.centre(head(-150, 0), false);
        assertFacesHead(layers(placement), STREAM);
    }

    @Test
    public void lookingALittleDownDoesNotTiltTheScreen() {
        Placement placement = new Placement();
        placement.centre(head(30, -25), false);
        assertEquals(1.5f, position(layers(placement), STREAM)[1], 0.001f);
        placement.centre(head(30, -25), true);
        assertEquals(1.5f - 2.5f * Math.sin(Math.toRadians(25)), position(layers(placement), STREAM)[1], 0.001f);
        assertFacesHead(layers(placement), STREAM);
    }

    @Test
    public void screenIsAboveSomebodyWhoLiesDown() {
        Placement placement = new Placement();
        placement.centre(head(0, 80), false);
        float[] layers = layers(placement);
        assertEquals(1.5f + 2.5f * Math.sin(Math.toRadians(80)), position(layers, STREAM)[1], 0.001f);
        assertFacesHead(layers, STREAM);
        assertFacesHead(layers, PANEL);
    }

    /** Straight up there is no forward any more, but there still is a left and a right. */
    @Test
    public void screenIsUprightForSomebodyWhoLooksAtTheCeiling() {
        for (int pitch : new int[]{85, 90, 93}) {
            Placement placement = new Placement();
            placement.centre(head(60, pitch), false);
            float[] layers = layers(placement);
            float y = layers[5];
            float z = layers[6];
            float w = layers[7];
            float x = layers[4];
            float[] right = {1 - 2 * (y * y + z * z), 2 * (x * y + w * z), 2 * (x * z - w * y)};
            assertArrayEquals("pitch " + pitch, new float[]{(float) Math.cos(Math.toRadians(60)), 0,
                    (float) -Math.sin(Math.toRadians(60))}, right, 0.01f);
        }
    }

    @Test
    public void sizeIsAnAngle() {
        Placement placement = new Placement();
        placement.setScreen(90, 20);
        float[] layers = layers(placement);
        assertEquals("As wide as twice the distance", 4, layers[8], 0.001f);
        assertEquals(4 * 9 / 16f, layers[9], 0.001f);
        placement.setScreen(500, 0);
        assertEquals(Placement.MAX_SIZE, placement.size());
        assertEquals(Placement.MIN_DISTANCE, placement.distance());
    }

    @Test
    public void onlyWhatIsNeededIsVisible() {
        float[] layers = new Placement().layers(false, 16 / 9f, true, 4 / 3f, false);
        assertEquals(0, layers[STREAM], 0);
        assertEquals(1, layers[PANEL], 0);
    }

    @Test
    public void hintDoesNotCoverTheMiddle() {
        Placement placement = new Placement();
        placement.centre(head(0, 0), false);
        float[] layers = placement.layers(true, 16 / 9f, true, 4 / 3f, true);
        assertEquals(true, position(layers, PANEL)[1] < 1);
        assertFacesHead(layers, PANEL);
    }

    @Test
    public void sticksKeepTheirDirection() {
        float[] state = new float[TouchState.SIZE];
        state[TouchState.LEFT_X] = 0.6f;
        state[TouchState.LEFT_Y] = 0.8f;
        assertArrayEquals(new float[]{0.6f, 0.8f}, TouchState.stick(state, false), 0.001f);
        assertArrayEquals(new float[]{0, 0}, TouchState.stick(state, true), 0);
    }
}
