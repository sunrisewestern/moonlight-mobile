package com.limelight.touchlayout;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.R;
import com.limelight.shadows.ShadowGameManager;
import com.limelight.shadows.ShadowMoonBridge;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.util.ArrayList;
import java.util.List;

/** Sorting and joining games in the list of layouts, with real touches. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, shadows = {ShadowMoonBridge.class, ShadowGameManager.class}, qualifiers = "zh-rCN-w412dp-h915dp-port-mdpi")
public class LayoutsActivityTest {
    private Context context;
    private LayoutStore store;
    private View root;
    private long downTime;
    private float x;
    private float y;

    @Before
    public void setUp() {
        TestApp.forgetInstances();
        context = ApplicationProvider.getApplicationContext();
        store = LayoutStore.get(context);
        TouchGame poe = store.library().games.get(0);
        poe.layouts.add(LayoutStore.duplicate(poe.layouts.get(0), "女巫"));
        poe.layouts.add(LayoutStore.duplicate(poe.layouts.get(0), "武僧"));
        store.createGame("艾尔登法环", LayoutPresets.Template.gamepad);
    }

    private void open() {
        root = Robolectric.buildActivity(LayoutsActivity.class).setup().get().getWindow().getDecorView();
        TestApp.runMainThread(100);
    }

    private String order() {
        StringBuilder text = new StringBuilder();
        for (TouchGame game : store.library().games) {
            text.append(game.name).append('(');
            for (TouchLayout layout : game.layouts) {
                text.append(layout.name).append(' ');
            }
            text.append(") ");
        }
        return text.toString().replace(" )", ")").trim();
    }

    private void touch(int action, float x, float y) {
        long now = SystemClock.uptimeMillis();
        if (action == MotionEvent.ACTION_DOWN) {
            downTime = now;
        }
        MotionEvent event = MotionEvent.obtain(downTime, now, action, x, y, 0);
        root.dispatchTouchEvent(event);
        event.recycle();
        this.x = x;
        this.y = y;
        TestApp.runMainThread(16);
        layOut();
    }

    /** Draws as well, because dragged views are moved while drawing. */
    private void layOut() {
        root.measure(View.MeasureSpec.makeMeasureSpec(root.getWidth(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(root.getHeight(), View.MeasureSpec.EXACTLY));
        root.layout(0, 0, root.getWidth(), root.getHeight());
        root.draw(new android.graphics.Canvas(android.graphics.Bitmap.createBitmap(
                root.getWidth(), root.getHeight(), android.graphics.Bitmap.Config.ARGB_8888)));
        TestApp.runMainThread(1);
    }

    private void moveTo(float toX, float toY) {
        float fromX = x;
        float fromY = y;
        for (int i = 1; i <= 12; i++) {
            touch(MotionEvent.ACTION_MOVE, fromX + (toX - fromX) * i / 12, fromY + (toY - fromY) * i / 12);
        }
    }

    private void drop() {
        touch(MotionEvent.ACTION_UP, x, y);
        for (int i = 0; i < 40; i++) {
            TestApp.runMainThread(16);
            layOut();
        }
    }

    /** The row that shows this name. */
    private View row(String name) {
        for (TextView text : all(root, TextView.class, new ArrayList<>())) {
            if (name.contentEquals(text.getText())) {
                View view = text;
                while (!(view.getParent() instanceof LayoutList)) {
                    view = (View) view.getParent();
                }
                return view;
            }
        }
        throw new AssertionError(name + " is not in the list");
    }

    private static <T extends View> List<T> all(View view, Class<T> type, List<T> found) {
        if (type.isInstance(view)) {
            found.add(type.cast(view));
        }
        if (view instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
                all(((ViewGroup) view).getChildAt(i), type, found);
            }
        }
        return found;
    }

    private static float[] center(View view) {
        int[] corner = new int[2];
        view.getLocationInWindow(corner);
        return new float[]{corner[0] + view.getWidth() / 2f, corner[1] + view.getHeight() / 2f};
    }

    private View handle(String name) {
        for (View view : all(row(name), View.class, new ArrayList<>())) {
            if (context.getString(R.string.touch_drag_to_sort).contentEquals(
                    view.getContentDescription() == null ? "" : view.getContentDescription())) {
                return view;
            }
        }
        throw new AssertionError(name + " cannot be dragged");
    }

    private void grab(View view) {
        float[] at = center(view);
        touch(MotionEvent.ACTION_DOWN, at[0], at[1]);
    }

    @Test
    public void layoutsAreSortedByDragging() {
        assertEquals("流放之路 2(角色 1 女巫 武僧) 其他游戏(标准手柄) 艾尔登法环(角色 1)", order());
        open();
        grab(handle("女巫"));
        moveTo(x, center(row("流放之路 2"))[1] + 60);
        drop();
        assertEquals("流放之路 2(女巫 角色 1 武僧) 其他游戏(标准手柄) 艾尔登法环(角色 1)", order());

        TestApp.forgetInstances();
        store = LayoutStore.get(context);
        assertTrue("saved", order().startsWith("流放之路 2(女巫 角色 1 武僧)"));
    }

    @Test
    public void aLongPressDragsALayoutToAnotherGame() {
        TouchLayout monk = store.library().games.get(0).layouts.get(2);
        open();
        LayoutList list = TestApp.find(root, LayoutList.class);
        list.scrollBy(0, 350);
        layOut();
        float[] at = center(row("武僧"));
        touch(MotionEvent.ACTION_DOWN, at[0], at[1] - 40);
        TestApp.runMainThread(800);
        moveTo(x, center(row("其他游戏"))[1] + 90);
        drop();
        assertEquals("其他游戏", store.library().gameOf(monk.id).name);
        assertEquals(2, store.library().games.get(0).layouts.size());
    }

    @Test
    public void gamesAreSortedByDragging() {
        open();
        LayoutList list = TestApp.find(root, LayoutList.class);
        list.scrollBy(0, 5000);
        layOut();
        View game = handle("艾尔登法环");
        float start = center(game)[1];
        grab(game);
        moveTo(x, y - 20);
        assertEquals("only the games are left", 3, list.getAdapter().getItemCount());
        assertEquals("it stays below the finger", start, center(handle("其他游戏"))[1] + 60, 50);
        moveTo(x, center(row("流放之路 2"))[1] - 5);
        drop();
        assertEquals("艾尔登法环(角色 1) 流放之路 2(角色 1 女巫 武僧) 其他游戏(标准手柄)", order());
        assertEquals("everything is back", 9, list.getAdapter().getItemCount());

        // Only touching it changes nothing
        grab(handle("艾尔登法环"));
        assertEquals(9, list.getAdapter().getItemCount());
        drop();
        assertEquals("艾尔登法环(角色 1) 流放之路 2(角色 1 女巫 武僧) 其他游戏(标准手柄)", order());
    }

    private static void choose(AlertDialog dialog, String item) {
        for (int i = 0; i < dialog.getListView().getAdapter().getCount(); i++) {
            if (item.equals(dialog.getListView().getAdapter().getItem(i))) {
                shadowOf(dialog).clickOnItem(i);
                TestApp.runMainThread(50);
                return;
            }
        }
        throw new AssertionError(item + " is not offered");
    }

    private static AlertDialog dialog() {
        return (AlertDialog) ShadowDialog.getLatestDialog();
    }

    @Test
    public void gamesCanBeJoined() {
        open();
        View more = TestApp.find(row("流放之路 2"), context.getString(R.string.touch_more));
        more.performClick();
        choose(dialog(), "合并到其他游戏");
        choose(dialog(), "艾尔登法环");
        dialog().getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        TestApp.runMainThread(50);
        assertEquals("其他游戏(标准手柄) 艾尔登法环(角色 1 角色 2 女巫 武僧)", order());
        assertEquals("艾尔登法环", store.library().gameOf(store.layoutFor("pc/1", "Path of Exile 2").id).name);
    }

    @Test
    public void theSameGameIsNotAddedTwiceByAccident() {
        open();
        for (boolean separate : new boolean[]{false, true}) {
            TestApp.find(root, context.getString(R.string.touch_new_game)).performClick();
            EditText name = TestApp.find(dialog().getWindow().getDecorView(), EditText.class);
            assertNotNull(name);
            name.setText("Elden Ring");
            dialog().getButton(DialogInterface.BUTTON_POSITIVE).performClick();
            TestApp.runMainThread(50);
            TextView message = dialog().findViewById(android.R.id.message);
            assertEquals("“Elden Ring”和已有的“艾尔登法环”是同一个游戏。要把新布局放到那里吗？", message.getText().toString());
            dialog().getButton(separate ? DialogInterface.BUTTON_NEGATIVE : DialogInterface.BUTTON_POSITIVE).performClick();
            TestApp.runMainThread(50);
            choose(dialog(), "标准手柄");
            assertEquals(separate ? 4 : 3, store.library().games.size());
            if (!separate) { // asks for the name of the character
                dialog().getButton(DialogInterface.BUTTON_POSITIVE).performClick();
                TestApp.runMainThread(50);
                assertEquals(2, store.library().games.get(2).layouts.size());
            }
        }
        assertFalse(store.library().games.get(3).fallback);
    }
}
