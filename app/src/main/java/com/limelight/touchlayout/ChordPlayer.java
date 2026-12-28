package com.limelight.touchlayout;

import java.util.ArrayList;
import java.util.List;

/**
 * Plays one press of a button. The outputs of a combination go down one after the other, stay down
 * as long as the finger does, and are released at the same moment.
 */
public final class ChordPlayer {
    /** A shorter press can fall between two frames of the game and be missed. */
    static final int MIN_HOLD_MS = 40;
    /** How long an output has to be up for the game to see a new press. */
    static final int GAP_MS = 25;

    final List<Output> chord;
    private final InputMixer mixer;
    private final Clock clock;
    private final int stepMs;
    private final List<Runnable> whenFinished = new ArrayList<>();
    private final Runnable advance = this::advance;
    private final Runnable finish = this::finish;

    /** Number of outputs that are down. */
    private int down;
    private boolean released;
    private boolean finished;
    private int pauses;
    private boolean resumed;
    /** Latest time at which a press that is already released is over. */
    private long endsAt;
    private long pressedAt;

    public ChordPlayer(InputMixer mixer, Clock clock, List<Output> chord, int stepMs) {
        this.mixer = mixer;
        this.clock = clock;
        this.chord = chord;
        this.stepMs = stepMs;
    }

    public void start(long delayMs) {
        endsAt = clock.now() + delayMs + (long) stepMs * chord.size() + GAP_MS + MIN_HOLD_MS;
        if (delayMs > 0) {
            clock.post(advance, delayMs);
        } else {
            advance();
        }
    }

    private void advance() {
        while (down < chord.size()) {
            Output output = chord.get(down);
            boolean last = down == chord.size() - 1;
            if (last && mixer.isDown(output)) {
                // Another finger holds the same button. Without letting go first, the game would
                // not notice that it has been pressed again.
                mixer.lift(output);
                mixer.commit();
                clock.post(advance, GAP_MS);
                return;
            }
            boolean changed = mixer.press(output);
            down++;
            if (changed && !last && stepMs > 0) {
                mixer.commit();
                clock.post(advance, stepMs);
                return;
            }
        }
        mixer.commit();
        pressedAt = clock.now();
        endsAt = pressedAt + MIN_HOLD_MS;
        if (released) {
            clock.post(finish, MIN_HOLD_MS);
        }
    }

    /** The finger is gone. A quick tap is still played in full. */
    public void release() {
        if (released || finished) {
            return;
        }
        released = true;
        if (pauses > 0 || (resumed && down < chord.size())) {
            // It has been played once already
            finish();
        } else if (down == chord.size()) {
            long remaining = remaining();
            if (remaining > 0) {
                clock.post(finish, remaining);
            } else {
                finish();
            }
        }
    }

    /** Lets go of everything until {@link #resume()} is called. */
    void pause() {
        if (pauses++ == 0) {
            stop();
        }
    }

    void resume() {
        if (--pauses == 0 && !finished) {
            resumed = true;
            start(GAP_MS);
        }
    }

    private void stop() {
        clock.cancel(advance);
        clock.cancel(finish);
        while (down > 0) {
            mixer.release(chord.get(--down));
        }
    }

    private void finish() {
        stop();
        finished = true;
        mixer.commit();
        for (Runnable task : whenFinished) {
            task.run();
        }
    }

    /** Stops without playing the rest and without telling anyone. */
    public void abort() {
        stop();
        finished = true;
    }

    boolean isReleased() {
        return released;
    }

    /** Runs a task when the press is over, or now if it already is. */
    public void whenFinished(Runnable task) {
        if (finished) {
            task.run();
        } else {
            whenFinished.add(task);
        }
    }

    /** Time until a released press is over. */
    long remaining() {
        return Math.max(0, endsAt - clock.now());
    }

    /** When the last output of the chord went down. */
    long pressedAt() {
        return pressedAt;
    }

    Output action() {
        return chord.isEmpty() ? null : chord.get(chord.size() - 1);
    }

    boolean hasOnlyModifiers() {
        for (Output output : chord) {
            if (!output.isModifier()) {
                return false;
            }
        }
        return true;
    }
}
