package com.limelight.touchlayout;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.annotation.SuppressLint;
import android.app.Application;
import android.content.Context;
import android.view.ContextThemeWrapper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.R;
import com.limelight.nvstream.input.ControllerPacket;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Touches the controls above a picture and checks what reaches the host and the picture. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
public class TouchOverlayTest {
    private static final int WIDTH = 2400;
    private static final int HEIGHT = 1080;

    private Context context;
    private LayoutStore store;
    private FrameLayout root;
    private Fingers fingers;
    private TouchOverlay overlay;
    private TouchLayout layout;
    private final FakeHost host = new FakeHost();
    private final List<String> picture = new ArrayList<>();

    /** Remembers the last state of the gamepad and everything else in order. */
    private static final class FakeHost implements TouchOverlay.Host {
        int buttons;
        int leftX, leftY, rightX, rightY, leftTrigger, rightTrigger;
        final List<Integer> buttonHistory = new ArrayList<>();
        final List<String> log = new ArrayList<>();
        TouchLayout.MenuTouch pictureTouch = TouchLayout.MenuTouch.keep;
        boolean hasPicture = true;
        boolean pictureReachable;

        @Override
        public void sendGamepad(int buttons, short leftX, short leftY, short rightX, short rightY,
                                byte leftTrigger, byte rightTrigger) {
            this.buttons = buttons;
            this.leftX = leftX;
            this.leftY = leftY;
            this.rightX = rightX;
            this.rightY = rightY;
            this.leftTrigger = leftTrigger & 0xFF;
            this.rightTrigger = rightTrigger & 0xFF;
            buttonHistory.add(buttons);
        }

        @Override
        public void sendKey(int virtualKey, boolean down, int modifiers) {
            log.add(Integer.toHexString(virtualKey) + (down ? " down" : " up"));
        }

        @Override
        public void sendMouseButton(int button, boolean down) {
            log.add("mouse " + button + (down ? " down" : " up"));
        }

        @Override
        public void sendWheel(int direction) {
            log.add("wheel " + direction);
        }

        @Override
        public void setPictureTouch(TouchLayout.MenuTouch mode) {
            pictureTouch = mode;
        }

        @Override
        public void toggleKeyboard() {
            log.add("keyboard");
        }

        @Override
        public void showGameMenu() {
            log.add("game menu");
        }

        @Override
        public boolean hasPicture() {
            return hasPicture;
        }

        @Override
        public void onPictureReachable(boolean reachable) {
            pictureReachable = reachable;
        }

        @Override
        public void capturePicture(TouchOverlay.PictureCallback callback) {
            callback.onPicture(null);
        }

        boolean isAtRest() {
            return (buttons | leftX | leftY | rightX | rightY | leftTrigger | rightTrigger) == 0;
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    @Before
    public void setUp() {
        TestApp.forgetInstances();
        context = new ContextThemeWrapper(ApplicationProvider.getApplicationContext(), R.style.StreamTheme);
        store = LayoutStore.get(context);
        root = new FrameLayout(context);
        View view = new View(context);
        view.setOnTouchListener((v, event) -> {
            picture.add(MotionEvent.actionToString(event.getActionMasked()).replace("ACTION_", "")
                    + " " + Math.round(event.getX(event.getActionIndex())) + "," + Math.round(event.getY(event.getActionIndex())));
            return true;
        });
        root.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        fingers = new Fingers(root);
    }

    private void start(String app) {
        overlay = new TouchOverlay(root, host, "pc/" + app, app);
        overlay.show();
        layOut();
        layout = store.layoutFor("pc/" + app, app);
        host.buttonHistory.clear();
    }

    private void layOut() {
        TestApp.show(root, WIDTH, HEIGHT);
    }

    private float[] centerOf(String... outputs) {
        for (TouchElement element : layout.elements) {
            if (element.outputs.equals(Arrays.asList(outputs))) {
                return centerOf(element);
            }
        }
        throw new AssertionError("No control for " + Arrays.toString(outputs));
    }

    private static float[] centerOf(TouchElement element) {
        LayoutGeometry geometry = new LayoutGeometry(WIDTH, HEIGHT);
        return new float[]{geometry.centerX(element), geometry.centerY(element)};
    }

    private void press(int finger, String... outputs) {
        float[] center = centerOf(outputs);
        fingers.down(finger, center[0], center[1]);
    }

    @Test
    public void everyDirectionOfTheDPadIsPressedOnItsOwn() {
        start("Desktop");
        press(0, "pad:up");
        assertEquals(ControllerPacket.UP_FLAG, host.buttons);
        press(1, "pad:right");
        assertEquals(ControllerPacket.UP_FLAG | ControllerPacket.RIGHT_FLAG, host.buttons);
        TestApp.runMainThread(100);
        fingers.up(0);
        assertEquals(ControllerPacket.RIGHT_FLAG, host.buttons);
        fingers.up(1);
        assertTrue(host.isAtRest());
        assertEquals("[]", picture.toString());
    }

    @Test
    public void oneDirectionCanBeMovedAwayFromTheOthers() {
        store.library().games.get(1).layouts.get(0);
        start("Desktop");
        for (TouchElement element : layout.elements) {
            if (element.outputs.contains("pad:up")) {
                new LayoutGeometry(WIDTH, HEIGHT).place(element, 1200, 540);
            }
        }
        overlay.hide();
        overlay.show();
        layOut();
        fingers.down(0, 1200, 540);
        assertEquals(ControllerPacket.UP_FLAG, host.buttons);
        press(1, "pad:down");
        assertEquals(ControllerPacket.UP_FLAG | ControllerPacket.DOWN_FLAG, host.buttons);
    }

    @Test
    public void anotherFingerReachesThePictureWhileAButtonIsHeld() {
        start("Desktop");
        press(0, "pad:a");
        TestApp.runMainThread(100);
        fingers.down(1, 1200, 500);
        fingers.move(1, 1250, 510);
        assertEquals(ControllerPacket.A_FLAG, host.buttons);
        fingers.up(1);
        assertEquals("[DOWN 1200,500, MOVE 1250,510, UP 1250,510]", picture.toString());
        assertEquals(ControllerPacket.A_FLAG, host.buttons);
        fingers.up(0);
        assertTrue(host.isAtRest());
    }

    @Test
    public void strayTouchesAreIgnoredDuringCombat() {
        start("Path of Exile 2");
        fingers.tap(1200, 540);
        press(0, "pad:x");
        fingers.down(1, 1200, 300);
        fingers.up(1);
        fingers.up(0);
        TestApp.runMainThread(200);
        assertEquals("[]", picture.toString());
        assertTrue(host.isAtRest());
    }

    /** The phone is only a gamepad then, and nobody looks at it. */
    @Test
    public void withoutAPictureEveryLayoutIgnoresStrayTouches() {
        host.hasPicture = false;
        start("Desktop");
        assertFalse("while streaming, the picture could be touched", layout.blockTouch);
        assertFalse(host.pictureReachable);
        fingers.tap(1200, 500);
        assertEquals("[]", picture.toString());
        press(0, "pad:a");
        assertEquals(ControllerPacket.A_FLAG, host.buttons);
        fingers.up(0);
        TestApp.runMainThread(100);

        overlay.openPanel();
        layOut();
        TestApp.find(root, context.getString(R.string.touch_page_menu)).performClick();
        layOut();
        assertTrue(host.pictureReachable);
        fingers.tap(1200, 500);
        assertEquals("the menu page is a touchpad", "[DOWN 1200,500, UP 1200,500]", picture.toString());

        overlay.hide();
        assertTrue("without controls as well", host.pictureReachable);
    }

    @Test
    public void theLayoutChangesWithTheGameOnTheOtherScreen() {
        host.hasPicture = false;
        start("Remote Input");
        TouchLayout standard = layout;
        press(0, "pad:a");
        assertEquals(ControllerPacket.A_FLAG, host.buttons);

        overlay.setApp("pc/poe2", "Path of Exile 2");
        assertTrue("nothing stays pressed", host.isAtRest());
        fingers.up(0);
        layOut();
        layout = store.layoutFor("pc/poe2", "Path of Exile 2");
        assertFalse(standard == layout);
        press(0, "pad:lt", "pad:x");
        fingers.up(0);
        TestApp.runMainThread(35);
        assertEquals("the second set only exists there", 255, host.leftTrigger);
        TestApp.runMainThread(300);
        assertTrue(host.isAtRest());

        TouchLayout second = LayoutStore.duplicate(layout, "Witch");
        store.library().gameOf(layout.id).layouts.add(second);
        overlay.openPanel();
        layOut();
        TestApp.find(root, "Witch").performClick();
        assertTrue("remembered for the game", second == store.layoutFor("pc/poe2", "Path of Exile 2"));
        assertTrue(standard == store.layoutFor("pc/Remote Input", "Remote Input"));
    }

    @Test
    public void aMouseStillReachesThePicture() {
        start("Path of Exile 2");
        fingers.toolType = MotionEvent.TOOL_TYPE_MOUSE;
        fingers.tap(1200, 540);
        assertEquals("[DOWN 1200,540, UP 1200,540]", picture.toString());
    }

    @Test
    public void skillsOfTheSecondSetAreUsedWhileMoving() {
        start("Path of Exile 2");
        fingers.down(0, 400, 700);
        fingers.move(0, 700, 700);
        assertEquals(32767, host.leftX, 400);
        press(1, "pad:lt", "pad:x");
        assertEquals("it could still be aimed", 0, host.leftTrigger);
        TestApp.runMainThread(new TouchElement().aimWaitMs);
        assertEquals("the modifier comes first", 0, host.buttons);
        assertEquals(255, host.leftTrigger);
        TestApp.runMainThread(35);
        assertEquals(ControllerPacket.X_FLAG, host.buttons);
        assertEquals(255, host.leftTrigger);
        assertEquals("the movement goes on", 32767, host.leftX, 400);
        TestApp.runMainThread(100);
        fingers.up(1);
        TestApp.runMainThread(200);
        assertEquals(0, host.buttons);
        assertEquals(0, host.leftTrigger);
        fingers.up(0);
        assertTrue(host.isAtRest());
    }

    @Test
    public void aSkillIsAimedByDragging() {
        start("Path of Exile 2");
        float[] center = centerOf("pad:y");
        fingers.down(0, center[0], center[1]);
        assertEquals("not before it has a direction", 0, host.buttons);
        fingers.move(0, center[0], center[1] - 300);
        assertEquals("up", 32767, host.rightY, 400);
        assertEquals("the game has to notice the direction first", 0, host.buttons);
        TestApp.runMainThread(100);
        assertEquals(ControllerPacket.Y_FLAG, host.buttons);
        fingers.move(0, center[0] - 300, center[1]);
        assertEquals("left", -32767, host.rightX, 400);
        assertEquals("still in use", ControllerPacket.Y_FLAG, host.buttons);
        fingers.up(0);
        assertEquals(0, host.buttons);
        TestApp.runMainThread(TouchEngine.AIM_LAST_MS);
        assertTrue(host.isAtRest());
    }

    @Test
    public void theLargeButtonWaitsForItsDirectionAsWell() {
        start("Path of Exile 2");
        float[] center = centerOf("pad:rb");
        fingers.down(0, center[0], center[1]);
        TestApp.runMainThread(100);
        assertEquals("the user may want to aim it", 0, host.buttons);
        fingers.move(0, center[0] - 300, center[1]);
        TestApp.runMainThread(100);
        assertEquals("left", -32767, host.rightX, 400);
        assertEquals(ControllerPacket.RB_FLAG, host.buttons);
        TestApp.runMainThread(1000);
        fingers.up(0);
        assertTrue(host.isAtRest());

        fingers.tap(center[0], center[1]);
        assertEquals("a tap attacks at once", ControllerPacket.RB_FLAG, host.buttons);
        TestApp.runMainThread(100);
        assertTrue(host.isAtRest());
    }

    @Test
    public void menusAreUsedByTouchingThePicture() {
        start("Path of Exile 2");
        fingers.tap(centerOf(Output.APP_MENU_PAGE)[0], centerOf(Output.APP_MENU_PAGE)[1]);
        layOut();
        assertEquals(TouchLayout.MenuTouch.tap, host.pictureTouch);

        fingers.tap(1500, 600);
        assertEquals("[DOWN 1500,600, UP 1500,600]", picture.toString());
        press(0, "key:a2");
        fingers.down(1, 1600, 500);
        assertEquals("Ctrl can be held for a click", "[a2 down]", host.log.toString());
        assertEquals("DOWN 1600,500", picture.get(2));
        fingers.up(1);
        fingers.up(0);
        TestApp.runMainThread(100);
        assertEquals("[a2 down, a2 up]", host.log.toString());

        fingers.tap(centerOf(Output.APP_MENU_PAGE)[0], centerOf(Output.APP_MENU_PAGE)[1]);
        layOut();
        assertEquals(TouchLayout.MenuTouch.keep, host.pictureTouch);
        picture.clear();
        fingers.tap(1500, 600);
        assertEquals("[]", picture.toString());
        press(0, "pad:b");
        assertEquals(ControllerPacket.B_FLAG, host.buttons);
    }

    @Test
    public void hidingLetsGoOfEverything() {
        start("Path of Exile 2");
        fingers.down(0, 400, 700);
        fingers.move(0, 400, 400);
        press(1, "pad:rb");
        assertFalse(host.isAtRest());
        overlay.hide();
        assertTrue(host.isAtRest());
        assertFalse(overlay.isShown());
        assertEquals("only the picture and the marker are left", 2, root.getChildCount());
        fingers.up(1);
        fingers.up(0);
        assertTrue(host.isAtRest());
    }

    /** Adds the button that hides the controls and returns its centre. */
    private float[] addPeekButton() {
        TouchElement peek = new TouchElement();
        peek.setOutputs(Output.parse(Output.APP_PEEK));
        new LayoutGeometry(WIDTH, HEIGHT).place(peek, 1200, 300);
        layout.elements.add(peek);
        overlay.hide();
        overlay.show();
        layOut();
        host.buttonHistory.clear();
        return centerOf(peek);
    }

    /** The number of controls that can be seen. All of them are expected to be the same. */
    private int visibleControls() {
        int visible = 0;
        for (int i = 0; i < root.getChildCount(); i++) {
            View view = root.getChildAt(i);
            if (view.getContentDescription() != null && view.getAlpha() > 0) {
                visible++;
            }
        }
        return visible;
    }

    @Test
    public void thePictureCanBeSeenWithoutControlsWhilePlaying() {
        start("Path of Exile 2");
        float[] peek = addPeekButton();
        int count = layout.visible(false).size();
        assertEquals(count, visibleControls());

        fingers.down(0, 400, 700);
        fingers.move(0, 700, 700);
        fingers.down(1, peek[0], peek[1]);
        assertEquals("not even the button itself", 0, visibleControls());
        TestApp.runMainThread(2000);
        assertEquals(0, visibleControls());
        assertEquals("the character goes on moving", 32767, host.leftX, 400);
        fingers.move(0, 100, 700);
        assertEquals(-32767, host.leftX, 400);
        press(2, "pad:b");
        assertEquals("the buttons still work", ControllerPacket.B_FLAG, host.buttons);
        TestApp.runMainThread(100);
        fingers.up(2);
        assertEquals(0, visibleControls());

        fingers.up(1);
        assertEquals(count, visibleControls());
        assertEquals(-32767, host.leftX, 400);
        fingers.up(0);
        assertTrue(host.isAtRest());
        assertEquals("[]", picture.toString());
    }

    @Test
    public void controlsDoNotStayInvisible() {
        start("Path of Exile 2");
        float[] peek = addPeekButton();
        int count = layout.visible(false).size();
        fingers.down(0, peek[0], peek[1]);
        assertEquals(0, visibleControls());
        TestApp.show(root, 1920, 1080); // they are replaced while the finger is down
        assertEquals(count, visibleControls());
        fingers.up(0);
        assertEquals(count, visibleControls());
    }

    @Test
    public void theBackKeyClosesWhatIsOpen() {
        start("Path of Exile 2");
        assertFalse(overlay.onBackPressed());
        overlay.openPanel();
        layOut();
        assertTrue(overlay.onBackPressed());
        assertFalse(overlay.onBackPressed());

        overlay.openEditor();
        layOut();
        press(0, "pad:b");
        fingers.up(0);
        assertTrue("nothing is pressed while editing", host.buttonHistory.isEmpty() || host.isAtRest());
        assertTrue("the selection", overlay.onBackPressed());
        assertTrue("the editor", overlay.onBackPressed());
        assertFalse(overlay.onBackPressed());
        layOut();
        press(0, "pad:b");
        assertEquals(ControllerPacket.B_FLAG, host.buttons);
    }

    @Test
    public void controlsStayBelowTheOtherViewsOfTheStream() {
        View other = new View(context);
        start("Path of Exile 2");
        root.addView(other);
        overlay.hide();
        overlay.show();
        layOut();
        assertEquals(root.getChildCount() - 1, root.indexOfChild(other));
        assertTrue(root.getChildCount() > 20);
    }

    @Test
    public void controlsFollowTheSizeOfTheScreen() {
        start("Path of Exile 2");
        TestApp.show(root, 1280, 720);
        for (TouchElement element : layout.elements) {
            if (element.outputs.equals(Arrays.asList("pad:b"))) {
                LayoutGeometry geometry = new LayoutGeometry(1280, 720);
                fingers.down(0, geometry.centerX(element), geometry.centerY(element));
            }
        }
        assertEquals(ControllerPacket.B_FLAG, host.buttons);
    }
}
