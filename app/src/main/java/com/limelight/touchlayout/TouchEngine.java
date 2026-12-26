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
        /** Whether a touched button has not been used yet, because it is still being aimed. */
        public boolean waiting;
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
    /** Finger movement that is only trembling, in short sides. */
    private static final float TREMBLE = 0.008f;
    /** Movement of the stick within which it still points in the same direction. */
    private static final float SAME_DIRECTION = 0.08f;
    /** How long a direction has to last to be the one the user wants. Until then the button waits. */
    static final int AIM_SETTLE_MS = 60;
    /**
     * How far the stick is ahead of a button that is pressed because the finger lifts. A game that
     * reads both at the same moment may still use the direction from before.
     */
    static final int AIM_LEAD_MS = 35;
    /**
     * How long a skill keeps its direction, even if the finger has left already. Many skills only
     * leave the hand after a moment and follow the stick until then.
     */
    static final int AIM_LAST_MS = 250;
    private static final int TAP_MS = 250;
    private static final Output PEEK = Output.parse(Output.APP_PEEK);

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
    /** Centre the sticks of fingers that have left. The next press must not go in their direction. */
    private final List<Runnable> lastingAims = new ArrayList<>();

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
        for (Finger finger : fingers.values()) {
            finger.forget();
        }
        for (Runnable end : lastingAims) {
            clock.cancel(end);
        }
        players.clear();
        latched.clear();
        fingers.clear();
        lastTaps.clear();
        lastingAims.clear();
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
        return play(element, chord, 0);
    }

    private ChordPlayer play(TouchElement element, List<Output> chord, long delayMs) {
        for (Runnable end : new ArrayList<>(lastingAims)) {
            clock.cancel(end);
            end.run();
        }
        long wait = delayMs;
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

        /** Everything has been released already. Nothing may happen later on. */
        void forget() {
        }

        final void show(float dx, float dy, float radius) {
            float length = Math.max(radius, (float) Math.hypot(dx, dy));
            state.knobX = dx / length;
            state.knobY = dy / length;
        }
    }

    private final class ButtonFinger extends Finger {
        private final List<Output> chord;
        /** Whether the controls are hidden as long as the finger is down, whatever else the button does. */
        private final boolean peeks;
        private final boolean appFunction;
        private final float startX, startY;
        private ChordPlayer player;
        private boolean aiming;

        // Where the finger and the stick have been since the direction last changed
        private float steadyX, steadyY;
        private float[] steadyValue = {0, 0};
        private long steadySince;
        /** Uses a button that has waited for its direction. */
        private final Runnable use;

        ButtonFinger(TouchElement element, float x, float y) {
            super(element);
            this.chord = element.chord();
            this.peeks = chord.remove(PEEK);
            this.use = () -> {
                player = play(element, chord);
                state.waiting = false;
                listener.onChanged(element);
            };
            this.startX = x;
            this.startY = y;
            this.appFunction = chord.isEmpty() ? peeks : chord.get(chord.size() - 1).kind == Output.Kind.APP;
            listener.onPressed(element);
            if (peeks) {
                mixer.press(PEEK);
            }
            if (appFunction || element.trigger == TouchElement.Trigger.release) {
                state.pressed = true;
                state.waiting = !appFunction;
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
                    state.waiting = true;
                    settle(x, y, steadyValue);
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
                    aim(x, y);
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

        private void aim(float x, float y) {
            float dx = x - startX, dy = y - startY;
            float[] value = {0, 0};
            aiming |= Math.hypot(dx, dy) >= AIM_START * geometry.unit;
            if (aiming) {
                float radius = element.travel * geometry.unit;
                value = deflection(dx, dy, radius, 0, element.sensitivity);
                mixer.setStick(aimsRight(), this, value[0], -value[1]);
                mixer.commit();
                state.moving = true;
                show(dx, dy, radius);
                listener.onChanged(element);
            }
            boolean trembling = Math.hypot(x - steadyX, y - steadyY) <= TREMBLE * geometry.unit
                    || (isDirection(value) && Math.hypot(value[0] - steadyValue[0], value[1] - steadyValue[1]) <= SAME_DIRECTION);
            if (!trembling || isDirection(value) != isDirection(steadyValue)) {
                settle(x, y, value);
            }
        }

        private boolean isDirection(float[] value) {
            return Math.hypot(value[0], value[1]) >= AIM_READY;
        }

        /**
         * The finger is somewhere else now. As long as it goes on moving, the direction is not the
         * one the user wants yet. It is only used once the finger rests or lifts.
         */
        private void settle(float x, float y, float[] value) {
            steadyX = x;
            steadyY = y;
            steadyValue = value;
            steadySince = clock.now();
            clock.cancel(use);
            if (isWaiting()) {
                if (isDirection(value)) {
                    clock.post(use, AIM_SETTLE_MS);
                } else if (element.aimWaitMs != TouchElement.AIM_WAIT_FOREVER) {
                    clock.post(use, element.aimWaitMs);
                }
            }
        }

        private boolean aimsRight() {
            return element.drag == TouchElement.Drag.aim_right;
        }

        @Override
        void forget() {
            clock.cancel(use);
        }

        @Override
        void lift(float x, float y, boolean cancelled) {
            clock.cancel(use);
            if (peeks) {
                mixer.release(PEEK);
            }
            boolean waited = element.trigger == TouchElement.Trigger.release || element.trigger == TouchElement.Trigger.aim;
            if (appFunction) {
                // Works like any other button on the phone: moving away cancels it
                if (!cancelled && !chord.isEmpty() && geometry.contains(element, x, y, 2 * SLOP * geometry.unit)) {
                    player = play(element, chord);
                }
            } else if (!cancelled && waited && player == null) {
                player = play(element, chord, aiming ? Math.max(0, AIM_LEAD_MS - (clock.now() - steadySince)) : 0);
            }
            if (element.trigger != TouchElement.Trigger.toggle || appFunction) {
                state.pressed = false;
            }
            state.waiting = false;
            state.moving = false;
            listener.onChanged(element);
            if (aiming) {
                if (player == null) {
                    centerStick();
                } else {
                    player.whenFinished(() -> endAim(waited ? player.pressedAt() + AIM_LAST_MS - clock.now() : 0));
                }
            }
            if (player != null) {
                player.release();
            }
        }

        private void centerStick() {
            mixer.clearStick(aimsRight(), this);
            mixer.commit();
        }

        /** The direction outlasts the press it belongs to, unless other buttons go on being used. */
        private void endAim(long remainingMs) {
            if (remainingMs <= 0 || !latched.values().containsAll(players)) {
                centerStick();
                return;
            }
            Runnable end = new Runnable() {
                @Override
                public void run() {
                    lastingAims.remove(this);
                    centerStick();
                }
            };
            lastingAims.add(end);
            clock.post(end, remainingMs);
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
