package com.limelight.touchlayout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Combines what all controls currently hold into one gamepad, keyboard and mouse. Several controls
 * can hold the same output: it stays down until the last of them lets go.
 */
public final class InputMixer {
    /** Receives the resulting input. */
    public interface Sink {
        /** The complete gamepad state. Up and right are positive. */
        void gamepad(int buttons, short leftX, short leftY, short rightX, short rightY,
                     byte leftTrigger, byte rightTrigger);

        void key(int virtualKey, boolean down, int modifiers);

        void mouseButton(int button, boolean down);

        void wheel(int direction);

        void appAction(String code);

        /** Shows the picture without the controls, or with them again. */
        void peek(boolean active);
    }

    private final Sink sink;
    private final Map<Output, Integer> holders = new LinkedHashMap<>();
    private final Set<Output> lifted = new HashSet<>();
    private final Map<Object, float[]> leftStick = new LinkedHashMap<>();
    private final Map<Object, float[]> rightStick = new LinkedHashMap<>();
    /** How far triggers with a position are pulled. Those that are only up or down are holders. */
    private final Map<Object, Float> leftTriggers = new LinkedHashMap<>();
    private final Map<Object, Float> rightTriggers = new LinkedHashMap<>();
    /** Buttons, left and right stick and triggers as last sent. */
    private int[] sent = new int[7];

    public InputMixer(Sink sink) {
        this.sink = sink;
    }

    public boolean isDown(Output output) {
        return holders.containsKey(output) && !lifted.contains(output);
    }

    /** Adds a holder. Returns whether the output was up before. */
    public boolean press(Output output) {
        boolean wasDown = isDown(output);
        Integer count = holders.get(output);
        holders.put(output, count == null ? 1 : count + 1);
        lifted.remove(output);
        if (!wasDown) {
            send(output, true);
        }
        return !wasDown;
    }

    /** Removes a holder. */
    public void release(Output output) {
        Integer count = holders.get(output);
        if (count == null) {
            return;
        }
        if (count > 1) {
            holders.put(output, count - 1);
            return;
        }
        boolean wasDown = isDown(output);
        holders.remove(output);
        lifted.remove(output);
        if (wasDown) {
            send(output, false);
        }
    }

    /** Lets go of an output without removing its holders, so that the next press is a new one. */
    public void lift(Output output) {
        if (isDown(output)) {
            lifted.add(output);
            send(output, false);
        }
    }

    /** Moves a stick. If several controls move the same stick, the one that started last wins. */
    public void setStick(boolean right, Object source, float x, float y) {
        (right ? rightStick : leftStick).put(source, new float[]{x, y});
    }

    public void clearStick(boolean right, Object source) {
        (right ? rightStick : leftStick).remove(source);
    }

    /** Pulls a trigger from 0 to 1. If several controls pull the same trigger, the furthest one counts. */
    public void setTrigger(boolean right, Object source, float position) {
        (right ? rightTriggers : leftTriggers).put(source, Math.max(0, Math.min(1, position)));
    }

    public void clearTrigger(boolean right, Object source) {
        (right ? rightTriggers : leftTriggers).remove(source);
    }

    private void send(Output output, boolean down) {
        switch (output.kind) {
            case KEY:
                sink.key(output.value, down, modifiersExcept(output));
                break;
            case MOUSE:
                sink.mouseButton(output.value, down);
                break;
            case WHEEL:
                if (down) sink.wheel(output.value);
                break;
            case APP:
                if (output.code.equals(Output.APP_PEEK)) {
                    sink.peek(down);
                } else if (down) {
                    sink.appAction(output.code);
                }
                break;
            default:
                break; // sent by commit()
        }
    }

    private int modifiersExcept(Output key) {
        int modifiers = 0;
        for (Output held : holders.keySet()) {
            if (held != key && !lifted.contains(held)) {
                modifiers |= held.modifierFlag();
            }
        }
        return modifiers;
    }

    /**
     * Sends the gamepad state if it changed. Everything that happened since the last call arrives
     * at the game at the same moment.
     */
    public void commit() {
        int buttons = 0;
        byte leftTrigger = furthest(leftTriggers);
        byte rightTrigger = furthest(rightTriggers);
        float[] leftKeys = new float[2];
        float[] rightKeys = new float[2];
        for (Output output : holders.keySet()) {
            if (lifted.contains(output)) {
                continue;
            }
            if (output.kind == Output.Kind.PAD_BUTTON) {
                buttons |= output.value;
            } else if (output.kind == Output.Kind.PAD_TRIGGER) {
                if (output.right) {
                    rightTrigger = (byte) 0xFF;
                } else {
                    leftTrigger = (byte) 0xFF;
                }
            } else if (output.kind == Output.Kind.PAD_STICK) {
                float[] keys = output.right ? rightKeys : leftKeys;
                keys[0] += output.x;
                keys[1] += output.y;
            }
        }
        float[] left = stickPosition(leftStick, leftKeys);
        float[] right = stickPosition(rightStick, rightKeys);
        int[] state = {buttons, axis(left[0]), axis(left[1]), axis(right[0]), axis(right[1]),
                leftTrigger, rightTrigger};
        if (!Arrays.equals(state, sent)) {
            sent = state;
            sink.gamepad(buttons, (short) state[1], (short) state[2], (short) state[3], (short) state[4],
                    leftTrigger, rightTrigger);
        }
    }

    private static float[] stickPosition(Map<Object, float[]> sources, float[] keys) {
        float[] position = keys;
        for (float[] source : sources.values()) {
            position = source;
        }
        float length = (float) Math.hypot(position[0], position[1]);
        return length <= 1 ? position : new float[]{position[0] / length, position[1] / length};
    }

    private static byte furthest(Map<Object, Float> positions) {
        float furthest = 0;
        for (float position : positions.values()) {
            furthest = Math.max(furthest, position);
        }
        return (byte) Math.round(furthest * 0xFF);
    }

    private static int axis(float value) {
        return Math.round(value * 0x7FFE);
    }

    public void releaseAll() {
        List<Output> held = new ArrayList<>(holders.keySet());
        Collections.reverse(held);
        for (Output output : held) {
            holders.put(output, 1);
            release(output);
        }
        leftStick.clear();
        rightStick.clear();
        leftTriggers.clear();
        rightTriggers.clear();
        commit();
    }
}
