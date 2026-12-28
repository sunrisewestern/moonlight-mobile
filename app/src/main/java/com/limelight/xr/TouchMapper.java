package com.limelight.xr;

import com.limelight.touchlayout.ChordPlayer;
import com.limelight.touchlayout.Clock;
import com.limelight.touchlayout.InputMixer;
import com.limelight.touchlayout.Output;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns the Touch controllers into a gamepad. What a button does is decided when it goes down: letting
 * go of the left grip does not change a button that is still held.
 */
final class TouchMapper {
    /** Pause between the parts of a combination. */
    private static final int CHORD_STEP_MS = 30;
    /** Less than for a button, because the grip has to count before the thumb arrives. */
    private static final float GRIP_ON = 0.35f;
    private static final float GRIP_OFF = 0.25f;
    private static final float BUTTON_ON = 0.5f;
    private static final float BUTTON_OFF = 0.35f;
    /** A trigger that passes its position on starts here. */
    private static final float TRIGGER_DEAD_ZONE = 0.1f;

    private static final class Held {
        ChordPlayer player;
        /** For a trigger that passes its position on. */
        Output trigger;
    }

    private final InputMixer mixer;
    private final Clock clock;
    private final TouchBindings bindings;
    private final Held[] held = new Held[TouchControl.values().length];
    /** Buttons and sticks that do nothing until they have been let go. */
    private final boolean[] blocked = new boolean[held.length];
    private final boolean[] blockedSticks = new boolean[2];
    /** Also those of buttons that are up again, because a short tap is played in full. */
    private final List<ChordPlayer> players = new ArrayList<>();
    private boolean gripHeld;

    TouchMapper(InputMixer mixer, Clock clock, TouchBindings bindings) {
        this.mixer = mixer;
        this.clock = clock;
        this.bindings = bindings;
    }

    void update(float[] state) {
        gripHeld = state[TouchState.LEFT_GRIP] > (gripHeld ? GRIP_OFF : GRIP_ON);
        for (TouchControl control : TouchControl.values()) {
            update(control, state[control.index]);
        }
        updateStick(state, false);
        updateStick(state, true);
        mixer.commit();
    }

    private void update(TouchControl control, float value) {
        int i = control.ordinal();
        Held current = held[i];
        Output trigger = current != null ? current.trigger : positionOutput(control);
        boolean down = trigger != null ? value > TRIGGER_DEAD_ZONE
                : value > (current != null ? BUTTON_OFF : BUTTON_ON);
        if (blocked[i]) {
            blocked[i] = down;
            return;
        }
        if (down && current == null) {
            current = held[i] = new Held();
            if (trigger != null) {
                current.trigger = trigger;
            } else {
                current.player = play(bindings.get(control, gripHeld));
            }
        } else if (!down && current != null) {
            held[i] = null;
            if (current.player != null) {
                current.player.release();
            } else {
                mixer.clearTrigger(trigger.right, control);
            }
        }
        if (down && trigger != null) {
            mixer.setTrigger(trigger.right, control, (value - TRIGGER_DEAD_ZONE) / (1 - TRIGGER_DEAD_ZONE));
        }
    }

    /** The trigger of the gamepad that follows this control exactly, or null if it is only up or down. */
    private Output positionOutput(TouchControl control) {
        if (!control.isTrigger()) {
            return null;
        }
        List<Output> outputs = bindings.get(control, gripHeld);
        return outputs.size() == 1 && outputs.get(0).kind == Output.Kind.PAD_TRIGGER ? outputs.get(0) : null;
    }

    private ChordPlayer play(List<Output> outputs) {
        ChordPlayer player = new ChordPlayer(mixer, clock, outputs, CHORD_STEP_MS);
        players.add(player);
        player.whenFinished(() -> players.remove(player));
        player.start(0);
        return player;
    }

    private void updateStick(float[] state, boolean right) {
        float[] position = TouchState.stick(state, right);
        boolean centred = position[0] == 0 && position[1] == 0;
        int i = right ? 1 : 0;
        blockedSticks[i] &= !centred;
        if (centred || blockedSticks[i]) {
            mixer.clearStick(right, this);
        } else {
            mixer.setStick(right, this, position[0], position[1]);
        }
    }

    /**
     * Lets go of everything. Buttons that are held at this moment do nothing until they are pressed
     * anew, so that the button that closes the menu does not reach the game.
     */
    void releaseAll() {
        for (ChordPlayer player : players) {
            player.abort();
        }
        players.clear();
        mixer.releaseAll();
        gripHeld = false;
        for (int i = 0; i < held.length; i++) {
            held[i] = null;
            blocked[i] = true;
        }
        blockedSticks[0] = blockedSticks[1] = true;
    }
}
