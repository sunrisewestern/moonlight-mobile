package com.limelight.touchlayout;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns fingers on a layout into input. It knows nothing about views and has to be used from a
 * single thread.
 */
public final class TouchEngine {
    public interface Listener {
        /** The control's state changed and it has to be redrawn. */
        void onChanged(TouchElement element);

        /** A finger landed on a button. */
        void onPressed(TouchElement element);
    }

    /** What a control currently shows. */
    public static final class State {
        public boolean pressed;
        /** Whether a stick or an aiming button is being moved. */
        public boolean moving;
        /** Finger position relative to the centre, from -1 to 1. Down is positive. */
        public float knobX, knobY;
        /** Centre and radius of a stick in use, in pixels. */
        public float baseX, baseY, radius;
    }

    /** Tolerance around controls, in short sides. */
    public static final float SLOP = 0.02f;
    /** Finger movement that turns a press into aiming, in short sides. */
    private static final float AIM_START = 0.02f;
    /** Deflection that games no longer take for the inaccuracy of a stick at rest. */
    private static final float AIM_READY = 0.4f;
    /** A finger that has not aimed by then is meant to hold the button. */
    static final int AIM_WAIT_MS = 200;
    private static final int TAP_MS = 250;

    private final InputMixer mixer;
    private final Clock clock;
    private final Listener listener;

    /** The visible controls. Later ones lie on top. */
    private List<TouchElement> elements = new ArrayList<>();
    private LayoutGeometry geometry = new LayoutGeometry(1, 1);

    private final Map<Integer, Finger> fingers = new HashMap<>();
    private final Map<String, State> states = new HashMap<>();
    private final Map<String, ChordPlayer> latched = new HashMap<>();
    private final Map<String, Long> lastTaps = new HashMap<>();
    private final List<ChordPlayer> players = new ArrayList<>();

    public TouchEngine(InputMixer mixer, Clock clock, Listener listener) {
        this.mixer = mixer;
        this.clock = clock;
        this.listener = listener;
    }

    /** Replaces the controls. Whatever is held is released first. */
    public void setElements(List<TouchElement> elements, LayoutGeometry geometry) {
        releaseAll();
        this.elements = elements;
        this.geometry = geometry;
    }

    public State state(TouchElement element) {
        State state = states.get(element.id);
        if (state == null) {
            state = new State();
            states.put(element.id, state);
        }
        return state;
    }

    /** Lets go of everything at once. */
    public void releaseAll() {
        for (ChordPlayer player : players) {
            player.abort();
        }
        players.clear();
        latched.clear();
        fingers.clear();
        lastTaps.clear();
        mixer.releaseAll();
        states.clear();
        for (TouchElement element : elements) {
            listener.onChanged(element);
        }
    }

    /** The control at a point: buttons before the sticks they may lie on, the topmost one first. */
    public TouchElement hit(float x, float y) {
        TouchElement near = null;
        float nearDistance = Float.MAX_VALUE;
        for (int i = elements.size() - 1; i >= 0; i--) {
            TouchElement e = elements.get(i);
            if (e.isStick()) {
                continue;
            }
            if (geometry.contains(e, x, y, 0)) {
                return e;
            }
            float distance = (float) Math.hypot(x - geometry.centerX(e), y - geometry.centerY(e));
            if (distance < nearDistance && geometry.contains(e, x, y, SLOP * geometry.unit)) {
                near = e;
                nearDistance = distance;
            }
        }
        if (near != null) {
            return near;
        }
        for (int i = elements.size() - 1; i >= 0; i--) {
            TouchElement e = elements.get(i);
            if (e.isStick() && geometry.contains(e, x, y, 0)) {
                return e;
            }
        }
        return null;
    }

    /** Returns false if there is no control at this point. */
    public boolean down(int pointer, float x, float y) {
        cancel(pointer);
        TouchElement element = hit(x, y);
        if (element == null) {
            return false;
        }
        Finger finger = touch(element, x, y);
        if (finger != null) {
            fingers.put(pointer, finger);
        }
        return true;
    }

    private Finger touch(TouchElement element, float x, float y) {
        if (!element.isStick()) {
            return new ButtonFinger(element, x, y);
        }
        for (Finger finger : fingers.values()) {
            if (finger.element == element) {
                return null; // already in use
            }
        }
        return new StickFinger(element, x, y);
    }

    public void move(int pointer, float x, float y) {
        Finger finger = fingers.get(pointer);
        if (finger == null) {
            return;
        }
        Finger next = finger.move(x, y);
        if (next != finger) {
            fingers.put(pointer, next);
        }
    }

    public void up(int pointer, float x, float y) {
        Finger finger = fingers.remove(pointer);
        if (finger != null) {
            finger.lift(x, y, false);
        }
    }

    /** The system took the finger away. */
    public void cancel(int pointer) {
        Finger finger = fingers.remove(pointer);
        if (finger != null) {
            finger.lift(0, 0, true);
        }
    }

    private ChordPlayer play(TouchElement element, List<Output> chord) {
        long wait = 0;
        final List<ChordPlayer> paused = new ArrayList<>();
        for (ChordPlayer other : players) {
            if (other.isReleased()) {
                // A quick tap on another button is still being played. Its modifier must not
                // affect this press, and a button needed again has to come up in between.
                boolean leaks = false;
                for (Output output : other.chord) {
                    leaks |= output.isModifier() && !chord.contains(output);
                }
                if (leaks || chord.contains(other.action())) {
                    wait = Math.max(wait, other.remaining() + ChordPlayer.GAP_MS);
                }
            } else if (element.solo && !other.hasOnlyModifiers()) {
                paused.add(other);
            }
        }
        for (ChordPlayer other : paused) {
            other.pause();
        }
        if (!paused.isEmpty()) {
            mixer.commit();
            wait = Math.max(wait, ChordPlayer.GAP_MS);
        }
        final ChordPlayer player = new ChordPlayer(mixer, clock, chord, element.chordDelayMs);
        players.add(player);
        player.whenFinished(() -> {
            players.remove(player);
            for (ChordPlayer other : paused) {
                other.resume();
            }
        });
        player.start(wait);
        return player;
    }

    /** Applies dead zone and sensitivity to a finger's offset from the centre. */
    static float[] deflection(float dx, float dy, float radius, float deadzone, float sensitivity) {
        float length = (float) Math.hypot(dx, dy);
        float magnitude = length / radius;
        if (magnitude <= deadzone) {
            return new float[]{0, 0};
        }
        float scaled = Math.min(1, (magnitude - deadzone) / (1 - deadzone) * sensitivity);
        return new float[]{dx / length * scaled, dy / length * scaled};
    }

    private abstract class Finger {
        final TouchElement element;
        final State state;

        Finger(TouchElement element) {
            this.element = element;
            this.state = state(element);
        }

        /** Returns the finger that handles further events, normally this one. */
        abstract Finger move(float x, float y);

        abstract void lift(float x, float y, boolean cancelled);

        final void show(float dx, float dy, float radius) {
            float length = Math.max(radius, (float) Math.hypot(dx, dy));
            state.knobX = dx / length;
            state.knobY = dy / length;
        }
    }

    private final class ButtonFinger extends Finger {
        private final List<Output> chord;
        private final boolean appFunction;
        private final float startX, startY;
        private ChordPlayer player;
        private boolean aiming;

        ButtonFinger(TouchElement element, float x, float y) {
            super(element);
            this.chord = element.chord();
            this.startX = x;
            this.startY = y;
            this.appFunction = !chord.isEmpty() && chord.get(chord.size() - 1).kind == Output.Kind.APP;
            listener.onPressed(element);
            if (appFunction || element.trigger == TouchElement.Trigger.release) {
                state.pressed = true;
            } else if (element.trigger == TouchElement.Trigger.toggle) {
                ChordPlayer running = latched.remove(element.id);
                if (running != null) {
                    running.release();
                } else {
                    latched.put(element.id, play(element, chord));
                }
                state.pressed = running == null;
            } else {
                state.pressed = true;
                if (isWaiting()) {
                    clock.post(() -> {
                        if (isWaiting() && fingers.containsValue(this)) {
                            player = play(element, chord);
                        }
                    }, AIM_WAIT_MS);
                } else {
                    player = play(element, chord);
                }
            }
            listener.onChanged(element);
        }

        /** Whether nothing has been pressed so far, because the finger may still choose a direction. */
        private boolean isWaiting() {
            return player == null && !appFunction && element.trigger == TouchElement.Trigger.aim && element.aims();
        }

        @Override
        Finger move(float x, float y) {
            switch (element.drag) {
                case aim_left:
                case aim_right:
                    aim(x - startX, y - startY);
                    break;
                case slide:
                    if (!geometry.contains(element, x, y, 0)) {
                        TouchElement other = hit(x, y);
                        if (other != null && other != element && !other.isStick()
                                && other.drag == TouchElement.Drag.slide) {
                            lift(x, y, true);
                            return new ButtonFinger(other, x, y);
                        }
                    }
                    break;
                default:
                    break;
            }
            return this;
        }

        private void aim(float dx, float dy) {
            if (!aiming && Math.hypot(dx, dy) < AIM_START * geometry.unit) {
                return;
            }
            aiming = true;
            float radius = element.travel * geometry.unit;
            float[] value = deflection(dx, dy, radius, 0, element.sensitivity);
            mixer.setStick(aimsRight(), this, value[0], -value[1]);
            mixer.commit();
            if (isWaiting() && Math.hypot(value[0], value[1]) >= AIM_READY) {
                player = play(element, chord);
            }
            state.moving = true;
            show(dx, dy, radius);
            listener.onChanged(element);
        }

        private boolean aimsRight() {
            return element.drag == TouchElement.Drag.aim_right;
        }

        @Override
        void lift(float x, float y, boolean cancelled) {
            if (appFunction) {
                // Works like any other button on the phone: moving away cancels it
                if (!cancelled && geometry.contains(element, x, y, 2 * SLOP * geometry.unit)) {
                    player = play(element, chord);
                }
            } else if (!cancelled && (element.trigger == TouchElement.Trigger.release || isWaiting())) {
                player = play(element, chord);
            }
            if (element.trigger != TouchElement.Trigger.toggle || appFunction) {
                state.pressed = false;
            }
            state.moving = false;
            listener.onChanged(element);
            if (aiming) {
                // The direction has to last until the press it belongs to is over
                Runnable center = () -> {
                    mixer.clearStick(aimsRight(), this);
                    mixer.commit();
                };
                if (player == null) {
                    center.run();
                } else {
                    player.whenFinished(center);
                }
            }
            if (player != null) {
                player.release();
            }
        }
    }

    private final class StickFinger extends Finger {
        private final long startedAt = clock.now();
        private final float startX, startY;
        private final float radius;
        private boolean moved;
        private ChordPlayer doubleTap;

        StickFinger(TouchElement element, float x, float y) {
            super(element);
            startX = x;
            startY = y;
            state.moving = true;
            if (element.floating) {
                radius = element.travel * geometry.unit;
                state.baseX = x;
                state.baseY = y;
            } else {
                radius = Math.min(geometry.width(element), geometry.height(element)) / 2;
                state.baseX = geometry.centerX(element);
                state.baseY = geometry.centerY(element);
            }
            state.radius = radius;
            Long lastTap = lastTaps.remove(element.id);
            List<Output> chord = TouchElement.parse(element.doubleTap);
            if (lastTap != null && startedAt - lastTap < TAP_MS && !chord.isEmpty()) {
                listener.onPressed(element);
                doubleTap = play(element, chord);
            }
            move(x, y);
        }

        @Override
        Finger move(float x, float y) {
            moved |= Math.hypot(x - startX, y - startY) > AIM_START * geometry.unit;
            float dx = x - state.baseX;
            float dy = y - state.baseY;
            float distance = (float) Math.hypot(dx, dy);
            if (element.floating && element.follow && distance > radius) {
                state.baseX = x - dx / distance * radius;
                state.baseY = y - dy / distance * radius;
                dx = x - state.baseX;
                dy = y - state.baseY;
            }
            float[] value = deflection(dx, dy, radius, element.deadzone, element.sensitivity);
            mixer.setStick(element.rightStick, this, value[0], -value[1]);
            mixer.commit();
            show(dx, dy, radius);
            listener.onChanged(element);
            return this;
        }

        @Override
        void lift(float x, float y, boolean cancelled) {
            if (!moved && !cancelled && clock.now() - startedAt < TAP_MS) {
                lastTaps.put(element.id, clock.now());
            }
            if (doubleTap != null) {
                doubleTap.release();
            }
            mixer.clearStick(element.rightStick, this);
            mixer.commit();
            state.moving = false;
            state.knobX = state.knobY = 0;
            listener.onChanged(element);
        }
    }
}
