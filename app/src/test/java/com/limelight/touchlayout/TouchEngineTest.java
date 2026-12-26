package com.limelight.touchlayout;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Checks what the host receives for fingers on a layout. The screen is 2000 x 1000 pixels. */
public class TouchEngineTest {
    private final FakeClock clock = new FakeClock();
    private final RecordingSink sink = new RecordingSink();
    private final TouchLayout layout = new TouchLayout();
    private TouchEngine engine;

    @Before
    public void setUp() {
        engine = new TouchEngine(new InputMixer(sink), clock, new TouchEngine.Listener() {
            @Override
            public void onChanged(TouchElement element) {
            }

            @Override
            public void onPressed(TouchElement element) {
            }
        });
    }

    /** Adds a 100 px round button centred at the given pixel. */
    private TouchElement button(int x, int y, String... outputs) {
        TouchElement e = new TouchElement();
        e.w = e.h = 0.1f;
        e.outputs.addAll(Arrays.asList(outputs));
        new LayoutGeometry(2000, 1000).place(e, x, y);
        layout.elements.add(e);
        return e;
    }

    private void start() {
        engine.setElements(layout.elements, new LayoutGeometry(2000, 1000));
        sink.log.clear();
    }

    private void expect(String... expected) {
        assertEquals(Arrays.asList(expected), sink.log);
        sink.log.clear();
    }

    @Test
    public void buttonIsHeldAsLongAsTheFinger() {
        button(500, 500, "pad:a");
        start();
        assertTrue(engine.down(0, 500, 500));
        expect("A");
        clock.advance(500);
        expect();
        engine.up(0, 500, 500);
        expect("-");
    }

    @Test
    public void quickTapIsLongEnoughToBeSeen() {
        button(500, 500, "pad:a");
        start();
        engine.down(0, 500, 500);
        clock.advance(5);
        engine.up(0, 500, 500);
        expect("A");
        clock.advance(34);
        expect();
        clock.advance(1);
        expect("-");
    }

    @Test
    public void everyDirectionButtonWorksAlone() {
        button(300, 500, "pad:left");
        button(900, 200, "pad:up");
        button(1500, 800, "pad:right");
        button(100, 100, "pad:down");
        start();
        engine.down(0, 300, 500);
        engine.down(1, 900, 200);
        expect("LEFT", "UP LEFT");
        engine.down(2, 1500, 800);
        engine.down(3, 100, 100);
        clock.advance(100);
        sink.log.clear();
        engine.up(0, 300, 500);
        expect("UP DOWN RIGHT");
    }

    @Test
    public void emptySpaceIsNotTouched() {
        button(500, 500, "pad:a");
        start();
        assertFalse(engine.down(0, 700, 500));
        // The corner of the square around a round button does not belong to it
        assertFalse(engine.down(0, 555, 555));
        // A near miss does
        assertTrue(engine.down(0, 565, 500));
    }

    @Test
    public void combinationPressesModifierFirstAndReleasesTogether() {
        TouchElement e = button(500, 500, "pad:x", "pad:lt");
        e.chordDelayMs = 30;
        start();
        engine.down(0, 500, 500);
        expect("LT");
        clock.advance(30);
        expect("X LT");
        clock.advance(200);
        engine.up(0, 500, 500);
        expect("-");
    }

    @Test
    public void quickTapStillPlaysTheWholeCombination() {
        button(500, 500, "pad:lt", "pad:x");
        start();
        engine.down(0, 500, 500);
        clock.advance(10);
        engine.up(0, 500, 500);
        clock.advance(300);
        expect("LT", "X LT", "-");
    }

    @Test
    public void modifierOfAnEarlierTapDoesNotLeakIntoTheNextButton() {
        button(500, 500, "pad:lt", "pad:x");
        button(700, 500, "pad:a");
        start();
        engine.down(0, 500, 500);
        engine.up(0, 500, 500);
        clock.advance(20);
        engine.down(0, 700, 500);
        clock.advance(500);
        expect("LT", "X LT", "-", "A");
    }

    @Test
    public void secondCombinationReusesTheHeldModifier() {
        button(500, 500, "pad:lt", "pad:x");
        button(700, 500, "pad:lt", "pad:y");
        start();
        engine.down(0, 500, 500);
        clock.advance(100);
        sink.log.clear();
        engine.down(1, 700, 500);
        expect("X Y LT");
        engine.up(0, 500, 500);
        expect("Y LT");
    }

    @Test
    public void buttonHeldByAnotherFingerIsPressedAnew() {
        button(500, 500, "pad:x");
        button(700, 500, "pad:lt", "pad:x");
        start();
        engine.down(0, 500, 500);
        clock.advance(100);
        sink.log.clear();
        engine.down(1, 700, 500);
        clock.advance(100);
        expect("X LT", "LT", "X LT");
        engine.up(1, 700, 500);
        expect("X");
        engine.up(0, 500, 500);
        expect("-");
    }

    @Test
    public void soloButtonInterruptsAndResumesOthers() {
        button(500, 500, "pad:lt", "pad:x");
        button(700, 500, "pad:b").solo = true;
        start();
        engine.down(0, 500, 500);
        clock.advance(100);
        sink.log.clear();
        engine.down(1, 700, 500);
        clock.advance(100);
        expect("-", "B");
        engine.up(1, 700, 500);
        clock.advance(100);
        expect("-", "LT", "X LT");
        engine.up(0, 500, 500);
        expect("-");
    }

    @Test
    public void liftingAnInterruptedButtonDoesNotPlayItAgain() {
        button(500, 500, "pad:rb");
        button(700, 500, "pad:b").solo = true;
        start();
        engine.down(0, 500, 500);
        clock.advance(100);
        engine.down(1, 700, 500);
        clock.advance(100);
        engine.up(1, 700, 500);
        sink.log.clear();
        clock.advance(10);
        engine.up(0, 500, 500);
        clock.advance(500);
        expect();
    }

    @Test
    public void soloButtonKeepsSeparateModifierButton() {
        button(500, 500, "pad:lt");
        button(700, 500, "pad:x").solo = true;
        start();
        engine.down(0, 500, 500);
        engine.down(1, 700, 500);
        expect("LT", "X LT");
    }

    @Test
    public void latchedButtonStaysDownUntilTappedAgain() {
        button(500, 500, "pad:a").trigger = TouchElement.Trigger.toggle;
        start();
        engine.down(0, 500, 500);
        engine.up(0, 500, 500);
        clock.advance(1000);
        expect("A");
        assertTrue(engine.state(layout.elements.get(0)).pressed);
        engine.down(0, 500, 500);
        engine.up(0, 500, 500);
        expect("-");
        assertFalse(engine.state(layout.elements.get(0)).pressed);
    }

    @Test
    public void draggingAButtonAims() {
        TouchElement e = button(1500, 500, "pad:rb");
        e.drag = TouchElement.Drag.aim_right;
        e.travel = 0.1f;
        start();
        engine.down(0, 1500, 500);
        expect("RB");
        engine.move(0, 1510, 500); // too short to be deliberate
        expect();
        engine.move(0, 1500, 450);
        expect("RB rs(0,50)");
        engine.move(0, 1900, 500);
        expect("RB rs(100,0)");
        clock.advance(100);
        engine.up(0, 1900, 500);
        // Attack and aim end together, in any order
        assertEquals("-", sink.log.get(sink.log.size() - 1));
    }

    @Test
    public void releaseTriggerFiresInTheAimedDirection() {
        TouchElement e = button(1500, 500, "pad:lt", "pad:y");
        e.trigger = TouchElement.Trigger.release;
        e.drag = TouchElement.Drag.aim_right;
        e.travel = 0.1f;
        start();
        engine.down(0, 1500, 500);
        clock.advance(300);
        expect();
        engine.move(0, 1400, 500);
        clock.advance(300);
        expect("rs(-100,0)");
        engine.up(0, 1400, 500);
        clock.advance(500);
        expect("LT rs(-100,0)", "Y LT rs(-100,0)", "rs(-100,0)", "-");
    }

    private TouchElement skill(String... outputs) {
        TouchElement e = button(1500, 500, outputs);
        e.trigger = TouchElement.Trigger.aim;
        e.drag = TouchElement.Drag.aim_right;
        e.travel = 0.1f;
        return e;
    }

    /** Drags a finger along a line in steps of 8 ms, like a touch screen reports it. */
    private void drag(int pointer, float fromX, float fromY, float toX, float toY, int ms) {
        for (int time = 8; time <= ms; time += 8) {
            clock.advance(8);
            float part = (float) time / ms;
            engine.move(pointer, fromX + (toX - fromX) * part, fromY + (toY - fromY) * part);
        }
    }

    /** The state of the gamepad when a button went down for the first time. */
    private String firstUseOf(String button) {
        for (String state : sink.log) {
            if (Arrays.asList(state.split(" ")).contains(button)) {
                return state;
            }
        }
        return null;
    }

    @Test
    public void aSkillIsNotUsedBeforeItHasADirection() {
        TouchElement e = skill("pad:lt", "pad:x");
        start();
        engine.down(0, 1500, 500);
        assertTrue("shows that it is touched", engine.state(e).pressed);
        clock.advance(50);
        engine.move(0, 1530, 500); // games ignore such a small deflection
        expect("rs(30,0)");
        clock.advance(TouchEngine.AIM_SETTLE_MS);
        expect();
        assertTrue("shows that it has not been used", engine.state(e).waiting);
        engine.move(0, 1550, 500);
        clock.advance(300);
        expect("rs(50,0)", "LT rs(50,0)", "X LT rs(50,0)");
        assertFalse(engine.state(e).waiting);
        engine.move(0, 1500, 400); // it stays down, so the game goes on using it there
        clock.advance(300);
        expect("X LT rs(0,100)");
        engine.up(0, 1500, 400);
        clock.advance(100);
        expect("rs(0,100)", "-");
    }

    @Test
    public void aSkillWaitsAsLongAsTheFingerMoves() {
        skill("pad:a");
        start();
        engine.down(0, 1500, 500);
        // To the right at first and then up: the user has not made up their mind before the end
        drag(0, 1500, 500, 1560, 500, 100);
        drag(0, 1560, 500, 1560, 400, 200);
        assertEquals("not on the way", null, firstUseOf("A"));
        clock.advance(TouchEngine.AIM_SETTLE_MS);
        assertEquals("A rs(51,86)", firstUseOf("A"));
    }

    @Test
    public void aLongDragInOneDirectionDoesNotHaveToEnd() {
        skill("pad:a");
        start();
        engine.down(0, 1500, 500);
        drag(0, 1500, 500, 900, 500, 240);
        assertEquals("the direction has been clear for a while", "A rs(-100,0)", firstUseOf("A"));
    }

    @Test
    public void theStickIsAheadOfTheButton() {
        skill("pad:a");
        start();
        engine.down(0, 1500, 500);
        drag(0, 1500, 500, 1500, 380, 40);
        engine.up(0, 1500, 380); // a flick
        assertEquals("the game has to see the direction first", null, firstUseOf("A"));
        clock.advance(TouchEngine.AIM_LEAD_MS);
        assertEquals("A rs(0,100)", firstUseOf("A"));

        clock.advance(1000);
        sink.log.clear();
        engine.down(0, 1500, 500);
        engine.move(0, 1540, 500); // not far enough to begin on its own
        clock.advance(200);
        engine.up(0, 1540, 500);
        assertEquals("it has seen it already", "A rs(40,0)", firstUseOf("A"));
    }

    @Test
    public void theDirectionLastsWhileTheSkillLeavesTheHand() {
        skill("pad:a");
        button(1000, 500, "pad:x");
        start();
        engine.down(0, 1500, 500);
        engine.move(0, 1500, 600);
        engine.up(0, 1500, 600);
        clock.advance(TouchEngine.AIM_LEAD_MS + ChordPlayer.MIN_HOLD_MS);
        expect("rs(0,-100)", "A rs(0,-100)", "rs(0,-100)");
        clock.advance(TouchEngine.AIM_LAST_MS - ChordPlayer.MIN_HOLD_MS - 1);
        expect();
        clock.advance(1);
        expect("-");

        engine.down(0, 1500, 500);
        engine.move(0, 1500, 600);
        engine.up(0, 1500, 600);
        clock.advance(100);
        sink.log.clear();
        engine.down(0, 1000, 500); // something else must not go in that direction
        expect("-", "X");
        clock.advance(1000);
        expect();
    }

    @Test
    public void aSkillCanBeUsedWithoutADirection() {
        TouchElement e = skill("pad:a");
        start();
        engine.down(0, 1500, 500);
        clock.advance(60);
        expect();
        engine.up(0, 1500, 500); // a tap
        expect("A");
        clock.advance(100);
        expect("-");

        engine.down(0, 1500, 500);
        clock.advance(e.aimWaitMs - 1);
        expect();
        clock.advance(1); // the finger stays, so the button is held as well
        expect("A");
        clock.advance(1000);
        engine.move(0, 1600, 500);
        expect("A rs(100,0)");
        engine.up(0, 1600, 500);
        expect("rs(100,0)", "-");
    }

    @Test
    public void hesitatingDoesNotUseTheSkill() {
        TouchElement e = skill("pad:a");
        start();
        engine.down(0, 1500, 500);
        clock.advance(e.aimWaitMs - 50);
        engine.move(0, 1510, 500); // the finger begins to move just in time
        clock.advance(e.aimWaitMs - 50);
        engine.move(0, 1600, 500);
        clock.advance(TouchEngine.AIM_SETTLE_MS);
        assertEquals("A rs(100,0)", firstUseOf("A"));
        engine.up(0, 1600, 500);
        clock.advance(1000);
        sink.log.clear();

        e.aimWaitMs = TouchElement.AIM_WAIT_FOREVER;
        engine.down(0, 1500, 500);
        clock.advance(60000);
        expect();
        engine.up(0, 1500, 500);
        expect("A");
    }

    @Test
    public void aQuickFlickUsesASkillInThatDirection() {
        skill("pad:a");
        start();
        engine.down(0, 1500, 500);
        engine.move(0, 1500, 475);
        engine.up(0, 1500, 475); // before the direction was clear enough to begin
        clock.advance(500);
        expect("rs(0,25)", "A rs(0,25)", "rs(0,25)", "-");
    }

    @Test
    public void aSkillIsForgottenIfItsFingerIsTakenAway() {
        skill("pad:a");
        start();
        engine.down(0, 1500, 500);
        engine.cancel(0);
        clock.advance(1000);
        expect();
        engine.down(0, 1500, 500);
        engine.move(0, 1600, 500);
        engine.releaseAll(); // for example because the editor opens
        clock.advance(1000);
        expect("rs(100,0)", "-");
        engine.down(0, 1500, 500);
        engine.move(0, 1600, 500);
        engine.up(0, 1600, 500);
        clock.advance(100);
        engine.releaseAll();
        sink.log.clear();
        clock.advance(1000);
        expect();
    }

    @Test
    public void cancelledTouchDoesNotFire() {
        button(500, 500, "pad:a").trigger = TouchElement.Trigger.release;
        start();
        engine.down(0, 500, 500);
        engine.cancel(0);
        clock.advance(300);
        expect();
    }

    @Test
    public void fingerSlidesBetweenDirections() {
        TouchElement up = button(300, 400, "pad:up");
        TouchElement right = button(400, 500, "pad:right");
        TouchElement other = button(500, 400, "pad:a");
        up.drag = right.drag = TouchElement.Drag.slide;
        start();
        engine.down(0, 300, 400);
        clock.advance(100);
        engine.move(0, 400, 480);
        clock.advance(100);
        engine.move(0, 500, 400); // not a sliding button
        clock.advance(100);
        expect("UP", "-", "RIGHT");
        assertTrue(engine.state(right).pressed);
        assertFalse(engine.state(up).pressed);
        assertFalse(engine.state(other).pressed);
    }

    private TouchElement stick(int x, int y, float size) {
        TouchElement e = button(x, y);
        e.type = TouchElement.Type.stick;
        e.w = e.h = size;
        e.deadzone = 0;
        return e;
    }

    @Test
    public void fixedStickMeasuresFromItsCentre() {
        stick(300, 700, 0.2f);
        start();
        engine.down(0, 300, 700);
        expect();
        engine.move(0, 350, 700);
        expect("ls(50,0)");
        engine.move(0, 300, 400);
        expect("ls(0,100)");
        engine.up(0, 300, 400);
        expect("-");
    }

    @Test
    public void floatingStickStartsUnderTheFingerAndFollowsIt() {
        TouchElement e = stick(400, 600, 0.6f);
        e.floating = true;
        e.travel = 0.1f;
        start();
        engine.down(0, 200, 800);
        engine.move(0, 500, 800);
        sink.log.clear();
        // After following the finger, turning around only takes one radius
        engine.move(0, 400, 800);
        expect("-");
        engine.move(0, 300, 800);
        expect("ls(-100,0)");
    }

    @Test
    public void deadZoneIsRemovedWithoutAJump() {
        assertEquals(0, TouchEngine.deflection(9, 0, 100, 0.1f, 1)[0], 0.001);
        assertEquals(0.01, TouchEngine.deflection(11, 0, 100, 0.1f, 1)[0], 0.002);
        assertEquals(1, TouchEngine.deflection(100, 0, 100, 0.1f, 1)[0], 0.001);
        assertEquals(1, TouchEngine.deflection(60, 0, 100, 0.1f, 2)[0], 0.001);
    }

    @Test
    public void doubleTapOnStickPressesItsButton() {
        stick(300, 700, 0.2f).doubleTap.add("pad:l3");
        start();
        engine.down(0, 300, 700);
        clock.advance(50);
        engine.up(0, 300, 700);
        clock.advance(100);
        sink.log.clear();
        engine.down(0, 300, 700);
        clock.advance(60);
        engine.move(0, 350, 700);
        engine.up(0, 350, 700);
        expect("L3", "L3 ls(50,0)", "ls(50,0)", "-");
    }

    @Test
    public void buttonOnAStickAreaWins() {
        TouchElement stick = stick(400, 600, 0.6f);
        stick.floating = true;
        TouchElement button = button(400, 600, "pad:a");
        layout.elements.remove(button);
        layout.elements.add(0, button); // even if it is drawn below
        start();
        assertEquals(button, engine.hit(400, 600));
        assertEquals(stick, engine.hit(200, 600));
    }

    @Test
    public void controlsBelongToPages() {
        TouchElement combat = button(500, 500, "pad:a");
        TouchElement menu = button(500, 500, "key:1b");
        TouchElement both = button(700, 500, "app:menu_page");
        menu.page = TouchElement.Page.menu;
        both.page = TouchElement.Page.both;
        assertEquals(Arrays.asList(combat, both), layout.visible(false));
        assertEquals(Arrays.asList(menu, both), layout.visible(true));
    }

    @Test
    public void keysCarryModifiersAndReleaseInReverse() {
        button(500, 500, "key:43", "key:a2"); // C with Ctrl
        start();
        engine.down(0, 500, 500);
        clock.advance(100);
        engine.up(0, 500, 500);
        expect("key a2 down 0", "key 43 down 2", "key 43 up 2", "key a2 up 0");
    }

    @Test
    public void mouseWheelAndAppFunctions() {
        button(500, 500, "mouse:right");
        button(700, 500, "wheel:down");
        button(900, 500, "app:menu_page");
        start();
        engine.down(0, 500, 500);
        engine.down(1, 700, 500);
        engine.down(2, 900, 500);
        expect("mouse 3 down", "wheel -1");
        engine.up(2, 900, 500);
        expect("app:menu_page");
        engine.down(2, 900, 500);
        engine.up(2, 900, 800); // moved away
        expect();
    }

    @Test
    public void controlsAreHiddenAsLongAsTheFingerIsDown() {
        TouchElement peek = button(500, 500, Output.APP_PEEK);
        button(700, 500, "pad:a");
        start();
        for (TouchElement.Trigger trigger : TouchElement.Trigger.values()) {
            peek.trigger = trigger;
            engine.down(0, 500, 500);
            expect("hidden");
            clock.advance(3000);
            engine.move(0, 900, 900); // the finger may wander about
            expect();
            engine.up(0, 900, 900);
            expect("visible");
            clock.advance(1000);
            expect();
        }

        engine.down(0, 500, 500);
        engine.cancel(0);
        expect("hidden", "visible");
        engine.down(0, 500, 500);
        engine.releaseAll();
        engine.up(0, 500, 500);
        expect("hidden", "visible");
    }

    @Test
    public void hidingTheControlsDoesNotDisturbOtherFingers() {
        button(500, 500, Output.APP_PEEK).solo = true;
        button(700, 500, "pad:a");
        TouchElement skill = button(1500, 500, "pad:x");
        skill.setDrag(TouchElement.Drag.aim_right);
        start();
        engine.down(0, 700, 500);
        expect("A");
        engine.down(1, 500, 500);
        expect("hidden");
        clock.advance(100);
        engine.up(0, 700, 500);
        expect("-");
        engine.up(1, 500, 500);
        expect("visible");

        engine.down(0, 1500, 500);
        engine.move(0, 1500, 200);
        clock.advance(TouchEngine.AIM_SETTLE_MS);
        expect("rs(0,100)", "X rs(0,100)");
        clock.advance(100);
        engine.up(0, 1500, 200);
        expect("rs(0,100)");
        engine.down(1, 500, 500);
        expect("hidden"); // the skill that was just used keeps its direction
        clock.advance(TouchEngine.AIM_LAST_MS);
        expect("-");
        engine.up(1, 500, 500);
        expect("visible");
    }

    @Test
    public void aButtonCanHideTheControlsAndDoSomethingElse() {
        button(500, 500, "pad:lt", Output.APP_PEEK);
        start();
        engine.down(0, 500, 500);
        expect("hidden", "LT");
        clock.advance(100);
        engine.up(0, 500, 500);
        expect("visible", "-");
    }

    @Test
    public void releaseAllLeavesNothingBehind() {
        button(500, 500, "pad:lt", "pad:x");
        button(700, 500, "key:10", "key:a0").trigger = TouchElement.Trigger.toggle;
        stick(300, 800, 0.2f);
        start();
        engine.down(0, 500, 500);
        engine.down(1, 700, 500);
        engine.down(2, 350, 800);
        engine.releaseAll();
        assertEquals("-", sink.log.get(sink.log.size() - 1));
        sink.log.clear();
        clock.advance(1000);
        engine.move(2, 400, 800);
        engine.up(0, 500, 500);
        expect();
    }

    @Test
    public void elementsStayAtTheirEdgeOnAnotherScreen() {
        TouchElement e = button(1900, 900, "pad:a");
        LayoutGeometry wide = new LayoutGeometry(2400, 1000);
        assertEquals(2300, wide.centerX(e), 0.01);
        assertEquals(900, wide.centerY(e), 0.01);
        TouchElement copy = e.copy();
        copy.outputs.add("pad:b");
        assertNotSame(copy.outputs, e.outputs);
        assertEquals(1, e.outputs.size());
        // Larger screen, same proportions
        assertEquals(3800, new LayoutGeometry(4000, 2000).centerX(e), 0.01);
        // Never outside of the screen
        assertEquals(50, new LayoutGeometry(100, 100).centerX(button(1000, 500)), 0.01);
    }

    static final class FakeClock implements Clock {
        private static final class Task {
            final Runnable runnable;
            final long at;

            Task(Runnable runnable, long at) {
                this.runnable = runnable;
                this.at = at;
            }
        }

        private long now = 1000;
        private final List<Task> tasks = new ArrayList<>();

        @Override
        public long now() {
            return now;
        }

        @Override
        public void post(Runnable task, long delayMs) {
            tasks.add(new Task(task, now + delayMs));
        }

        @Override
        public void cancel(Runnable task) {
            tasks.removeIf(t -> t.runnable == task);
        }

        void advance(long ms) {
            long end = now + ms;
            while (true) {
                Task next = null;
                for (Task task : tasks) {
                    if (task.at <= end && (next == null || task.at < next.at)) {
                        next = task;
                    }
                }
                if (next == null) {
                    break;
                }
                tasks.remove(next);
                now = next.at;
                next.runnable.run();
            }
            now = end;
        }
    }

    /** Writes down each packet in readable form. */
    static final class RecordingSink implements InputMixer.Sink {
        final List<String> log = new ArrayList<>();

        @Override
        public void gamepad(int buttons, short lx, short ly, short rx, short ry, byte lt, byte rt) {
            List<String> parts = new ArrayList<>();
            String[] codes = {"a", "b", "x", "y", "up", "down", "left", "right", "lb", "rb", "l3", "r3"};
            for (String code : codes) {
                if ((buttons & Output.parse("pad:" + code).value) != 0) {
                    parts.add(code.toUpperCase());
                }
            }
            if (lt != 0) parts.add("LT");
            if (rt != 0) parts.add("RT");
            if (lx != 0 || ly != 0) parts.add("ls(" + percent(lx) + "," + percent(ly) + ")");
            if (rx != 0 || ry != 0) parts.add("rs(" + percent(rx) + "," + percent(ry) + ")");
            log.add(parts.isEmpty() ? "-" : String.join(" ", parts));
        }

        private static int percent(short value) {
            return Math.round(value * 100f / 0x7FFE);
        }

        @Override
        public void key(int virtualKey, boolean down, int modifiers) {
            log.add("key " + Integer.toHexString(virtualKey) + (down ? " down " : " up ") + modifiers);
        }

        @Override
        public void mouseButton(int button, boolean down) {
            log.add("mouse " + button + (down ? " down" : " up"));
        }

        @Override
        public void wheel(int direction) {
            log.add("wheel " + direction);
        }

        @Override
        public void appAction(String code) {
            log.add(code);
        }

        @Override
        public void peek(boolean active) {
            log.add(active ? "hidden" : "visible");
        }
    }
}
