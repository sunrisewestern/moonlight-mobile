package com.limelight.xr;

import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.nvstream.input.ControllerPacket;
import com.limelight.touchlayout.InputMixer;
import com.limelight.touchlayout.Output;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Checks what the game receives for the Touch controllers. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
public class TouchMapperTest {
    private final FakeClock clock = new FakeClock();
    private final List<String> actions = new ArrayList<>();
    private final float[] state = new float[TouchState.SIZE];
    private TouchBindings bindings;
    private TouchMapper mapper;
    private int buttons;
    private int[] sticks = new int[4];
    private int leftTrigger;
    private int rightTrigger;

    @Before
    public void setUp() {
        Context context = ApplicationProvider.getApplicationContext();
        bindings = TouchBindings.load(context);
        mapper = new TouchMapper(new InputMixer(new InputMixer.Sink() {
            @Override
            public void gamepad(int newButtons, short leftX, short leftY, short rightX, short rightY, byte left, byte right) {
                buttons = newButtons;
                sticks = new int[]{leftX, leftY, rightX, rightY};
                leftTrigger = left & 0xFF;
                rightTrigger = right & 0xFF;
            }

            @Override
            public void key(int virtualKey, boolean down, int modifiers) {
                actions.add((down ? "key " : "key up ") + Integer.toHexString(virtualKey));
            }

            @Override
            public void mouseButton(int button, boolean down) {
            }

            @Override
            public void wheel(int direction) {
            }

            @Override
            public void appAction(String code) {
                actions.add(code);
            }

            @Override
            public void peek(boolean active) {
            }
        }), clock, bindings);
    }

    private void set(int index, float value) {
        state[index] = value;
        mapper.update(state);
        clock.advance(100); // longer than the shortest press and a combination of two
    }

    @Test
    public void buttonsAreThoseOfTheGamepad() {
        int[][] expected = {
                {TouchState.A, ControllerPacket.A_FLAG}, {TouchState.B, ControllerPacket.B_FLAG},
                {TouchState.X, ControllerPacket.X_FLAG}, {TouchState.Y, ControllerPacket.Y_FLAG},
                {TouchState.RIGHT_GRIP, ControllerPacket.RB_FLAG}, {TouchState.MENU, ControllerPacket.PLAY_FLAG},
                {TouchState.LEFT_STICK, ControllerPacket.LS_CLK_FLAG}, {TouchState.RIGHT_STICK, ControllerPacket.RS_CLK_FLAG}};
        for (int[] pair : expected) {
            set(pair[0], 1);
            assertEquals("control " + pair[0], pair[1], buttons);
            set(pair[0], 0);
            assertEquals("control " + pair[0], 0, buttons);
        }
    }

    @Test
    public void leftGripGivesTheButtonsASecondFunction() {
        int[][] expected = {
                {TouchState.A, ControllerPacket.LEFT_FLAG}, {TouchState.B, ControllerPacket.RIGHT_FLAG},
                {TouchState.X, ControllerPacket.DOWN_FLAG}, {TouchState.Y, ControllerPacket.UP_FLAG},
                {TouchState.RIGHT_GRIP, ControllerPacket.LB_FLAG}, {TouchState.MENU, ControllerPacket.BACK_FLAG}};
        set(TouchState.LEFT_GRIP, 0.4f);
        assertEquals("The grip itself does nothing", 0, buttons);
        for (int[] pair : expected) {
            set(pair[0], 1);
            assertEquals("control " + pair[0], pair[1], buttons);
            set(pair[0], 0);
        }
        set(TouchState.RIGHT_STICK, 1);
        assertEquals(Collections.singletonList(Output.APP_GAME_MENU), actions);
        assertEquals(0, buttons);
    }

    @Test
    public void functionIsDecidedWhenTheButtonGoesDown() {
        set(TouchState.LEFT_GRIP, 1);
        set(TouchState.A, 1);
        set(TouchState.LEFT_GRIP, 0);
        assertEquals("Still the flask", ControllerPacket.LEFT_FLAG, buttons);
        set(TouchState.A, 0);
        assertEquals(0, buttons);
        set(TouchState.A, 1);
        set(TouchState.LEFT_GRIP, 1);
        assertEquals("Still the skill", ControllerPacket.A_FLAG, buttons);
    }

    /** The second set of skills in Path of Exile 2. */
    @Test
    public void leftTriggerWorksTogetherWithEveryButton() {
        set(TouchState.LEFT_TRIGGER, 1);
        for (int[] pair : new int[][]{{TouchState.A, ControllerPacket.A_FLAG}, {TouchState.X, ControllerPacket.X_FLAG},
                {TouchState.Y, ControllerPacket.Y_FLAG}, {TouchState.RIGHT_GRIP, ControllerPacket.RB_FLAG}}) {
            set(pair[0], 1);
            assertEquals(pair[1], buttons);
            assertEquals(0xFF, leftTrigger);
            set(pair[0], 0);
        }
        set(TouchState.RIGHT_TRIGGER, 1);
        assertEquals(0xFF, leftTrigger);
        assertEquals(0xFF, rightTrigger);
    }

    @Test
    public void triggersPassTheirPositionOn() {
        set(TouchState.RIGHT_TRIGGER, 0.05f);
        assertEquals(0, rightTrigger);
        set(TouchState.RIGHT_TRIGGER, 0.55f);
        assertEquals(128, rightTrigger, 1);
        set(TouchState.RIGHT_TRIGGER, 1);
        assertEquals(255, rightTrigger);
        set(TouchState.RIGHT_TRIGGER, 0);
        assertEquals(0, rightTrigger);
    }

    @Test
    public void triggerWithAnotherFunctionIsAButton() {
        bindings.set(TouchControl.LEFT_TRIGGER, false, Collections.singletonList(Output.parse("pad:lb")));
        set(TouchState.LEFT_TRIGGER, 0.4f);
        assertEquals(0, buttons);
        set(TouchState.LEFT_TRIGGER, 0.6f);
        assertEquals(ControllerPacket.LB_FLAG, buttons);
        assertEquals(0, leftTrigger);
        set(TouchState.LEFT_TRIGGER, 0.4f);
        assertEquals("It does not flicker", ControllerPacket.LB_FLAG, buttons);
        set(TouchState.LEFT_TRIGGER, 0.3f);
        assertEquals(0, buttons);
    }

    @Test
    public void combinationIsPressedInOrder() {
        bindings.set(TouchControl.Y, true, Arrays.asList(Output.parse("pad:up"), Output.parse("pad:lb")));
        set(TouchState.LEFT_GRIP, 1);
        state[TouchState.Y] = 1;
        mapper.update(state);
        assertEquals("The modifier comes first", ControllerPacket.LB_FLAG, buttons);
        clock.advance(30);
        assertEquals(ControllerPacket.LB_FLAG | ControllerPacket.UP_FLAG, buttons);
        set(TouchState.Y, 0);
        assertEquals(0, buttons);
    }

    @Test
    public void shortTapIsLongEnoughForTheGame() {
        state[TouchState.A] = 1;
        mapper.update(state);
        clock.advance(8);
        state[TouchState.A] = 0;
        mapper.update(state);
        assertEquals(ControllerPacket.A_FLAG, buttons);
        clock.advance(100);
        assertEquals(0, buttons);
    }

    @Test
    public void sticksHaveADeadZoneAndReachTheEdge() {
        set(TouchState.LEFT_X, 0.09f);
        assertEquals(0, sticks[0]);
        set(TouchState.LEFT_X, 1);
        set(TouchState.RIGHT_Y, -1);
        assertEquals(32767, sticks[0], 1);
        assertEquals(0, sticks[1]);
        assertEquals(-32767, sticks[3], 1);
        set(TouchState.LEFT_X, 0);
        assertEquals(0, sticks[0]);
        assertEquals(-32767, sticks[3], 1);
    }

    /** The button that closes the menu must not reach the game. */
    @Test
    public void heldButtonsAreIgnoredUntilTheyAreLetGo() {
        set(TouchState.A, 1);
        set(TouchState.RIGHT_TRIGGER, 1);
        set(TouchState.LEFT_X, 1);
        mapper.releaseAll();
        assertEquals(0, buttons);
        assertEquals(0, rightTrigger);
        assertEquals(0, sticks[0]);
        mapper.update(state);
        clock.advance(100);
        assertEquals(0, buttons);
        assertEquals(0, rightTrigger);
        assertEquals(0, sticks[0]);
        set(TouchState.B, 1);
        assertEquals("Others work", ControllerPacket.B_FLAG, buttons);
        set(TouchState.A, 0);
        set(TouchState.A, 1);
        set(TouchState.RIGHT_TRIGGER, 0);
        set(TouchState.RIGHT_TRIGGER, 1);
        set(TouchState.LEFT_X, 0);
        set(TouchState.LEFT_X, 1);
        assertEquals(ControllerPacket.A_FLAG | ControllerPacket.B_FLAG, buttons);
        assertEquals(255, rightTrigger);
        assertEquals(32767, sticks[0], 1);
    }

    /** The second part of a combination is still waiting when everything is let go. */
    @Test
    public void nothingIsPressedAfterEverythingHasBeenLetGo() {
        bindings.set(TouchControl.A, false, Arrays.asList(Output.parse("pad:lb"), Output.parse("pad:x")));
        state[TouchState.A] = 1;
        mapper.update(state);
        mapper.releaseAll();
        clock.advance(1000);
        assertEquals(0, buttons);
    }

    @Test
    public void keysOfAKeyboardWork() {
        bindings.set(TouchControl.X, false, Collections.singletonList(Output.parse("key:49")));
        set(TouchState.X, 1);
        set(TouchState.X, 0);
        assertEquals(Arrays.asList("key 49", "key up 49"), actions);
    }
}
