package com.limelight.touchlayout;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.limelight.R;
import com.limelight.ai.AssistantDialog;
import com.limelight.ai.PainterEditor;
import com.limelight.shadows.ShadowGameManager;
import com.limelight.shadows.ShadowMoonBridge;
import com.limelight.utils.UiHelper;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * What is being written has to be visible while the keyboard covers most of a lying phone. A keyboard
 * that fills the whole screen does not resize the window, so none of the fields may allow that.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 33, shadows = {ShadowMoonBridge.class, ShadowGameManager.class}, qualifiers = "zh-rCN-w800dp-h360dp-land-420dpi")
public class KeyboardSpaceTest {
    /** What a tall keyboard with a row of suggestions leaves of 360 dp. */
    private static final int SPACE_DP = 110;

    public static class DialogActivity extends AppCompatActivity {
        @Override
        protected void onCreate(android.os.Bundle state) {
            setTheme(R.style.SettingsTheme);
            super.onCreate(state);
        }
    }

    @Before
    public void setUp() {
        TestApp.forgetInstances();
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private static List<EditText> fields(View view) {
        List<EditText> fields = new ArrayList<>();
        if (view instanceof EditText) {
            fields.add((EditText) view);
        } else if (view instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
                fields.addAll(fields(((ViewGroup) view).getChildAt(i)));
            }
        }
        return fields;
    }

    private static void assertWindowIsResized(EditText field) {
        EditorInfo info = new EditorInfo();
        assertNotNull(field.onCreateInputConnection(info));
        assertTrue(field.getResources().getResourceName(field.getId() == View.NO_ID ? android.R.id.edit : field.getId()),
                (info.imeOptions & EditorInfo.IME_FLAG_NO_FULLSCREEN) != 0);
    }

    /** All of the field has to be in the window. */
    private static void assertVisible(EditText field) {
        Rect shown = new Rect();
        assertTrue("Not visible at all", field.getGlobalVisibleRect(shown));
        assertEquals("Partly hidden", field.getHeight(), shown.height());
        assertTrue("Has room for a line", field.getHeight() >= field.getLineHeight());
    }

    /** Gives a window less space. This lasts until the main thread runs again. */
    private static void squeeze(View window, int height) {
        window.measure(View.MeasureSpec.makeMeasureSpec(window.getWidth(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        window.layout(0, 0, window.getWidth(), height);
        assertEquals(height, window.getHeight());
    }

    private static void save(View view, String name) throws IOException {
        File file = new File("build/outputs/screens", name + ".png");
        assertTrue(file.getParentFile().isDirectory() || file.getParentFile().mkdirs());
        Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(0xFF606060);
        view.draw(canvas);
        try (FileOutputStream out = new FileOutputStream(file)) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    @Test
    public void theAssistantShowsTheInput() throws IOException {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        AssistantDialog.show(activity, null, new AssistantDialog.Host());
        TestApp.runMainThread(100);
        Dialog dialog = ShadowDialog.getLatestDialog();
        assertEquals(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
                dialog.getWindow().getAttributes().softInputMode & WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST);
        View window = dialog.getWindow().getDecorView();
        EditText input = fields(window).get(0);
        assertWindowIsResized(input);
        assertNotNull(TestApp.find(window, activity.getString(R.string.touch_close)));
        assertTrue(TestApp.find(window, activity.getString(R.string.touch_close)).isShown());

        int height = window.getHeight();
        input.setText("把技能按钮调大一点");
        squeeze(window, dp(activity, SPACE_DP));
        assertVisible(input);
        save(window, "keyboard_assistant");
        input.setText("第一行\n第二行\n第三行\n第四行\n第五行");
        squeeze(window, dp(activity, SPACE_DP));
        assertVisible(input);
        squeeze(window, dp(activity, 180));
        assertVisible(input);
        save(window, "keyboard_assistant_lines");

        squeeze(window, height);
        assertTrue("The buttons are back", TestApp.find(window, activity.getString(R.string.touch_close)).isShown());
    }

    @Test
    public void aLineOfTextIsAskedForAtTheTop() throws IOException {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        String[] entered = new String[1];
        new Ui(activity).prompt(R.string.touch_label, "闪电箭", 24, text -> entered[0] = text);
        TestApp.runMainThread(100);
        Dialog dialog = ShadowDialog.getLatestDialog();
        View window = dialog.getWindow().getDecorView();
        EditText input = fields(window).get(0);
        assertWindowIsResized(input);
        assertEquals(Gravity.TOP, dialog.getWindow().getAttributes().gravity & Gravity.VERTICAL_GRAVITY_MASK);
        assertTrue("Above the keyboard: " + window.getHeight(), window.getHeight() <= dp(activity, SPACE_DP));
        assertVisible(input);
        save(window, "keyboard_prompt");

        input.setText(" 冰霜射击 ");
        TestApp.find(window, activity.getString(android.R.string.ok)).performClick();
        assertEquals("冰霜射击", entered[0]);
        assertFalse(dialog.isShowing());
    }

    @Test
    public void aLongTextStaysAboveTheKeyboard() throws IOException {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        new Ui(activity).prompt(R.string.ai_draw_subject, R.string.ai_draw_hint,
                "一个燃烧的红色骷髅，周围有闪电和烟雾，背景是深色的石头，边缘有金色的光，风格和游戏里的技能图标一样，"
                        + "中间是一把断开的剑，剑上刻着发光的符文，下面是碎裂的地面和飞起来的石块", 300, 4, text -> {
                });
        TestApp.runMainThread(100);
        View window = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        EditText input = fields(window).get(0);
        assertTrue("Needs several lines", input.getLineCount() > 2);
        assertTrue("Above the keyboard: " + window.getHeight(), window.getHeight() <= dp(activity, SPACE_DP));
        assertVisible(input);
        save(window, "keyboard_prompt_lines");
    }

    @Test
    public void thePainterAlsoMakesSpace() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        PainterEditor.show(activity, () -> {
        });
        TestApp.runMainThread(100);
        Dialog dialog = ShadowDialog.getLatestDialog();
        assertWindowIsResized(fields(dialog.getWindow().getDecorView()).get(0));
        assertEquals(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN,
                dialog.getWindow().getAttributes().softInputMode);
        assertTrue(isShown(dialog, R.string.ai_painter));
        assertTrue(isShown(dialog, R.string.ai_save));
    }

    @Test
    @Config(qualifiers = "zh-rCN-w800dp-h110dp-land-420dpi")
    public void thePainterHidesItsTitleAndButtons() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        PainterEditor.show(activity, () -> {
        });
        TestApp.runMainThread(100);
        assertFalse(isShown(ShadowDialog.getLatestDialog(), R.string.ai_painter));
        assertFalse(isShown(ShadowDialog.getLatestDialog(), R.string.ai_save));
    }

    private static boolean isShown(Dialog dialog, int text) {
        ArrayList<View> found = new ArrayList<>();
        dialog.getWindow().getDecorView().findViewsWithText(found, dialog.getContext().getString(text), View.FIND_VIEWS_WITH_TEXT);
        return !found.isEmpty(); // only looks at what is visible
    }

    @Test
    @Config(qualifiers = "zh-rCN-w412dp-h915dp-port-420dpi")
    public void anUprightPhoneShowsNormalDialogs() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        String[] entered = new String[1];
        new Ui(activity).prompt(R.string.touch_label, "闪电箭", 24, text -> entered[0] = text);
        TestApp.runMainThread(100);
        android.app.AlertDialog dialog = (android.app.AlertDialog) ShadowDialog.getLatestDialog();
        assertWindowIsResized(fields(dialog.getWindow().getDecorView()).get(0));
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
        TestApp.runMainThread(100);
        assertEquals("闪电箭", entered[0]);
        assertFalse(dialog.isShowing());
    }

    @Test
    public void noFieldAllowsAKeyboardThatHidesIt() {
        Activity activity = Robolectric.buildActivity(DialogActivity.class).setup().get();
        for (int layout : new int[]{R.layout.dialog_ai_service, R.layout.dialog_backup_password, R.layout.dialog_webdav, R.layout.settings_search}) {
            List<EditText> fields = fields(LayoutInflater.from(activity).inflate(layout, null));
            assertFalse(fields.isEmpty());
            for (EditText field : fields) {
                assertWindowIsResized(field);
            }
        }
    }

    private static AlertDialog showService(Activity activity) {
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(R.string.ai_add_service)
                .setView(LayoutInflater.from(activity).inflate(R.layout.dialog_ai_service, null))
                .setPositiveButton(R.string.ai_save, null).setNegativeButton(android.R.string.cancel, null).show();
        UiHelper.keepInputVisible(dialog);
        TestApp.runMainThread(100);
        return dialog;
    }

    @Test
    public void aDialogHasItsTitleWithoutAKeyboard() {
        AlertDialog dialog = showService(Robolectric.buildActivity(DialogActivity.class).setup().get());
        assertEquals(View.VISIBLE, dialog.findViewById(androidx.appcompat.R.id.topPanel).getVisibility());
        assertEquals(View.VISIBLE, dialog.findViewById(androidx.appcompat.R.id.buttonPanel).getVisibility());
    }

    @Test
    @Config(qualifiers = "zh-rCN-w800dp-h110dp-land-420dpi")
    public void aDialogGivesItsSpaceToTheField() throws IOException {
        AlertDialog dialog = showService(Robolectric.buildActivity(DialogActivity.class).setup().get());
        View window = dialog.getWindow().getDecorView();
        assertTrue(window.getHeight() <= dp(dialog.getContext(), SPACE_DP));
        EditText key = dialog.findViewById(R.id.ai_key);
        key.requestFocus();
        key.requestRectangleOnScreen(new Rect(0, 0, key.getWidth(), key.getHeight()), true);
        TestApp.runMainThread(100);
        assertVisible(key);
        save(window, "keyboard_dialog");
    }
}
