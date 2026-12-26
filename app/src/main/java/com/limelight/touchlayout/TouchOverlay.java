package com.limelight.touchlayout;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.Toast;

import com.limelight.R;
import com.limelight.ai.AssistantDialog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Shows a layout on top of the stream and sends what is pressed on it to the host.
 *
 * Every control is a view of its own next to the one with the picture. Android would otherwise not
 * pass a finger on to the picture while another one holds a button.
 */
public final class TouchOverlay {
    /** The stream below the controls. */
    public interface Host {
        void sendGamepad(int buttons, short leftX, short leftY, short rightX, short rightY,
                         byte leftTrigger, byte rightTrigger);

        void sendKey(int virtualKey, boolean down, int modifiers);

        void sendMouseButton(int button, boolean down);

        void sendWheel(int direction);

        /** Decides what touching the picture does, or restores what the user selected. */
        void setPictureTouch(TouchLayout.MenuTouch mode);

        void toggleKeyboard();

        void showGameMenu();

        /** Whether the game is visible here. If not, this screen is only a gamepad. */
        boolean hasPicture();

        /** Whether touches between the controls reach the picture from now on. */
        void onPictureReachable(boolean reachable);

        /** Provides the current picture without any controls, or null if that is not possible. */
        void capturePicture(PictureCallback callback);
    }

    public interface PictureCallback {
        void onPicture(Bitmap picture);
    }

    /** Extra space around controls in which they can draw, in short sides. */
    private static final float DRAWING_MARGIN = 0.045f;

    private final FrameLayout root;
    private final Context context;
    private final Host host;
    private final LayoutStore store;
    private String appKey;
    private String appName;
    private final IconLibrary icons;
    private final ElementRenderer renderer;
    private final InputMixer mixer;
    private final TouchEngine engine;
    private final Vibrator vibrator;
    /** Marks the place of the controls among the other views of the stream. */
    private final View anchor;
    private final List<View> views = new ArrayList<>();
    private final Map<String, ControlView> controls = new HashMap<>();
    private final Runnable update = this::update;

    private TouchLayout layout;
    private LayoutGeometry geometry = new LayoutGeometry(1, 1);
    private boolean shown;
    private boolean menuPage;
    /** Only the buttons that bring the others back are visible. */
    private boolean collapsed;
    private boolean blockingSuspended;
    /** The quick panel or the editor. */
    private View front;

    public TouchOverlay(FrameLayout root, Host host, String appKey, String appName) {
        this.root = root;
        this.context = root.getContext();
        this.host = host;
        this.appKey = appKey;
        this.appName = appName;
        store = LayoutStore.get(context);
        icons = IconLibrary.get(context);
        renderer = new ElementRenderer(icons);
        vibrator = (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
        mixer = new InputMixer(new HostSink());
        engine = new TouchEngine(mixer, new MainThreadClock(), new Feedback());
        layout = store.layoutFor(appKey, appName);

        anchor = new View(context);
        anchor.setVisibility(View.GONE);
        root.addView(anchor, new FrameLayout.LayoutParams(0, 0));
        root.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
                root.removeCallbacks(update);
                root.post(update); // views must not be added while the layout is running
            }
        });
    }

    // Visibility

    public boolean isShown() {
        return shown;
    }

    public void show() {
        shown = true;
        collapsed = false;
        update();
        connected();
    }

    /** Releases everything that is held and removes all views. */
    public void hide() {
        shown = false;
        closeFront();
        setMenuPage(false);
        update();
    }

    /** Lets the host create its virtual gamepad early. Some games only look for one when they start. */
    public void connected() {
        if (shown) {
            host.sendGamepad(0, (short) 0, (short) 0, (short) 0, (short) 0, (byte) 0, (byte) 0);
        }
    }

    /** Lets touches through between the controls, for example to move the picture. */
    public void setBlockingSuspended(boolean suspended) {
        if (blockingSuspended != suspended) {
            blockingSuspended = suspended;
            update();
        }
    }

    /** Changes to the layout of another app, for example if a game was started on another device. */
    public void setApp(String appKey, String appName) {
        if (appKey.equals(this.appKey)) {
            return;
        }
        this.appKey = appKey;
        this.appName = appName;
        TouchLayout selected = store.layoutFor(appKey, appName);
        if (selected != layout) {
            use(selected);
        }
    }

    /** Returns whether there was something to close. */
    public boolean onBackPressed() {
        if (front instanceof LayoutEditorView) {
            ((LayoutEditorView) front).onBackPressed();
            return true;
        }
        if (front != null) {
            closeFront();
            return true;
        }
        return false;
    }

    // Controls

    private void update() {
        root.removeCallbacks(update);
        engine.setElements(Collections.emptyList(), geometry);
        for (View view : views) {
            root.removeView(view);
        }
        views.clear();
        controls.clear();
        boolean blocked = shown && blocksPicture();
        host.onPictureReachable(!blocked);
        if (!shown || front instanceof LayoutEditorView || root.getWidth() == 0) {
            return;
        }
        geometry = new LayoutGeometry(root.getWidth(), root.getHeight());
        List<TouchElement> elements = visibleElements();
        engine.setElements(elements, geometry);

        if (blocked) {
            add(new TouchArea(true), 0, 0, geometry.width, geometry.height);
        }
        for (TouchElement element : elements) {
            if (element.isStick()) {
                add(new TouchArea(false), geometry.left(element), geometry.top(element),
                        geometry.width(element), geometry.height(element));
            }
        }
        for (int pass = 0; pass < 2; pass++) {
            for (TouchElement element : elements) {
                if (element.isStick() == (pass == 0)) {
                    ControlView view = new ControlView(element);
                    controls.put(element.id, view);
                    float halfWidth, halfHeight;
                    if (element.isStick()) {
                        halfWidth = halfHeight = ElementRenderer.stickRadius(element, geometry) * ElementRenderer.STICK_EXTENT;
                    } else {
                        float margin = DRAWING_MARGIN * geometry.unit;
                        halfWidth = geometry.width(element) / 2 + margin;
                        halfHeight = geometry.height(element) / 2 + margin;
                    }
                    add(view, geometry.centerX(element) - halfWidth, geometry.centerY(element) - halfHeight,
                            2 * halfWidth, 2 * halfHeight);
                }
            }
        }
    }

    /** Without a picture, a finger that misses a button would move a mouse that nobody is thinking of. */
    private boolean blocksPicture() {
        return (layout.blockTouch || !host.hasPicture()) && !menuPage && !collapsed && !blockingSuspended;
    }

    private void add(View view, float x, float y, float width, float height) {
        int left = (int) Math.floor(x), top = (int) Math.floor(y);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                (int) Math.ceil(x + width) - left, (int) Math.ceil(y + height) - top, Gravity.TOP | Gravity.LEFT);
        params.leftMargin = left;
        params.topMargin = top;
        root.addView(view, root.indexOfChild(anchor) + 1 + views.size(), params);
        views.add(view);
    }

    private List<TouchElement> visibleElements() {
        List<TouchElement> elements = layout.visible(menuPage);
        if (collapsed) {
            return withFunction(elements, Output.APP_HIDE, Output.APP_PANEL);
        }
        if (menuPage && withFunction(elements, Output.APP_MENU_PAGE, Output.APP_PANEL).isEmpty()) {
            // There has to be a way back
            elements.addAll(withFunction(layout.elements, Output.APP_MENU_PAGE));
        }
        return elements;
    }

    private static List<TouchElement> withFunction(List<TouchElement> elements, String... codes) {
        List<TouchElement> result = new ArrayList<>();
        for (TouchElement element : elements) {
            for (String code : codes) {
                if (element.outputs.contains(code)) {
                    result.add(element);
                    break;
                }
            }
        }
        return result;
    }

    /** Receives touches for a stick or, if it blocks, keeps them away from the picture. */
    private class TouchArea extends View {
        private final boolean blocks;

        TouchArea(boolean blocks) {
            super(context);
            this.blocks = blocks;
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            super.onSizeChanged(w, h, oldW, oldH);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // Swiping from the edge must not go back in the middle of a fight
                setSystemGestureExclusionRects(Collections.singletonList(new Rect(0, 0, w, h)));
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouchEvent(MotionEvent event) {
            // The engine decides which control is meant, since a finger may land between two
            int action = event.getActionMasked();
            int index = event.getActionIndex();
            int pointer = event.getPointerId(index);
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                case MotionEvent.ACTION_POINTER_DOWN:
                    if (event.getToolType(index) == MotionEvent.TOOL_TYPE_MOUSE) {
                        return false;
                    }
                    boolean used = engine.down(pointer, screenX(event, index), screenY(event, index));
                    if (used && action == MotionEvent.ACTION_DOWN) {
                        requestUnbufferedDispatch(event);
                    }
                    return used || (blocks && event.getToolType(index) == MotionEvent.TOOL_TYPE_FINGER);
                case MotionEvent.ACTION_MOVE:
                    for (int i = 0; i < event.getPointerCount(); i++) {
                        engine.move(event.getPointerId(i), screenX(event, i), screenY(event, i));
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_POINTER_UP:
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                            && (event.getFlags() & MotionEvent.FLAG_CANCELED) != 0) {
                        engine.cancel(pointer);
                    } else {
                        engine.up(pointer, screenX(event, index), screenY(event, index));
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    for (int i = 0; i < event.getPointerCount(); i++) {
                        engine.cancel(event.getPointerId(i));
                    }
                    return true;
                default:
                    return false;
            }
        }

        private float screenX(MotionEvent event, int index) {
            return event.getX(index) + getX();
        }

        private float screenY(MotionEvent event, int index) {
            return event.getY(index) + getY();
        }
    }

    /** Draws a control. Buttons receive their touches here as well, sticks have a separate area. */
    private final class ControlView extends TouchArea {
        private final TouchElement element;

        ControlView(TouchElement element) {
            super(false);
            this.element = element;
            setContentDescription(element.label.isEmpty() ? element.keyNames() : element.label);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            return !element.isStick() && super.onTouchEvent(event);
        }

        void refresh() {
            if (element.isStick()) {
                TouchEngine.State state = engine.state(element);
                setTranslationX(state.moving ? state.baseX - geometry.centerX(element) : 0);
                setTranslationY(state.moving ? state.baseY - geometry.centerY(element) : 0);
            }
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            canvas.translate(-getX(), -getY());
            renderer.draw(canvas, layout, element, geometry, engine.state(element), layout.opacity * element.opacity);
        }
    }

    private final class Feedback implements TouchEngine.Listener {
        @Override
        public void onChanged(TouchElement element) {
            ControlView view = controls.get(element.id);
            if (view != null) {
                view.refresh();
            }
        }

        @SuppressLint("MissingPermission")
        @Override
        public void onPressed(TouchElement element) {
            if (!layout.haptics || vibrator == null) {
                return;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK));
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(12, VibrationEffect.DEFAULT_AMPLITUDE));
            } else {
                vibrator.vibrate(12);
            }
        }
    }

    private static final class MainThreadClock implements Clock {
        private final Handler handler = new Handler(Looper.getMainLooper());

        @Override
        public long now() {
            return SystemClock.uptimeMillis();
        }

        @Override
        public void post(Runnable task, long delayMs) {
            handler.postDelayed(task, delayMs);
        }

        @Override
        public void cancel(Runnable task) {
            handler.removeCallbacks(task);
        }
    }

    private final class HostSink implements InputMixer.Sink {
        @Override
        public void gamepad(int buttons, short leftX, short leftY, short rightX, short rightY,
                            byte leftTrigger, byte rightTrigger) {
            host.sendGamepad(buttons, leftX, leftY, rightX, rightY, leftTrigger, rightTrigger);
        }

        @Override
        public void key(int virtualKey, boolean down, int modifiers) {
            host.sendKey(virtualKey, down, modifiers);
        }

        @Override
        public void mouseButton(int button, boolean down) {
            host.sendMouseButton(button, down);
        }

        @Override
        public void wheel(int direction) {
            host.sendWheel(direction);
        }

        @Override
        public void appAction(String code) {
            root.post(() -> run(code)); // it may replace the controls, which are in use right now
        }

        @Override
        public void peek(boolean active) {
            // Invisible views still receive touches, so whatever the other fingers do goes on
            for (View control : controls.values()) {
                control.setAlpha(active ? 0 : 1);
            }
        }
    }

    // Functions of the app

    private void run(String code) {
        if (!shown) {
            return;
        }
        switch (code) {
            case Output.APP_MENU_PAGE:
                setMenuPage(!menuPage);
                break;
            case Output.APP_PANEL:
                openPanel();
                break;
            case Output.APP_KEYBOARD:
                host.toggleKeyboard();
                break;
            case Output.APP_GAME_MENU:
                host.showGameMenu();
                break;
            case Output.APP_NEXT_LAYOUT:
                select(store.library().next(layout));
                Toast.makeText(context, layout.name, Toast.LENGTH_SHORT).show();
                break;
            case Output.APP_HIDE:
                collapsed = !collapsed;
                update();
                break;
            default:
                break;
        }
    }

    private void setMenuPage(boolean show) {
        if (menuPage == show) {
            return;
        }
        menuPage = show;
        host.setPictureTouch(show ? layout.menuTouch : TouchLayout.MenuTouch.keep);
        update();
    }

    /** Uses another layout, now and the next time this app is streamed. */
    private void select(TouchLayout selected) {
        store.library().remember(appKey, selected);
        if (!store.save()) {
            Toast.makeText(context, R.string.touch_save_failed, Toast.LENGTH_LONG).show();
        }
        use(selected);
    }

    private void use(TouchLayout selected) {
        setMenuPage(false);
        layout = selected;
        collapsed = false;
        update();
    }

    private void bringUp(View view) {
        closeFront();
        front = view;
        // Some of the stream's own buttons use an elevation to stay on top
        view.setElevation(100000);
        view.setOutlineProvider(null);
        root.addView(view, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        update();
    }

    private void closeFront() {
        if (front != null) {
            root.removeView(front);
            front = null;
            update();
        }
    }

    /** Opens the panel for switching layouts. */
    public void openPanel() {
        bringUp(new QuickPanel(new Ui(context, icons), store, layout, menuPage, appName, new QuickPanel.Listener() {
            @Override
            public void onSelect(TouchLayout selected) {
                closeFront();
                select(selected);
            }

            @Override
            public void onEdit() {
                openEditor();
            }

            @Override
            public void onAssistant() {
                closeFront();
                openAssistant();
            }

            @Override
            public void onMenuPage(boolean show) {
                closeFront();
                setMenuPage(show);
            }

            @Override
            public void onAction(String code) {
                closeFront();
                run(code);
            }

            @Override
            public void onOpacity() {
                for (View control : controls.values()) {
                    control.invalidate();
                }
            }

            @Override
            public void onClose() {
                closeFront();
                store.save();
            }
        }));
    }

    public void openAssistant() {
        if (front instanceof LayoutEditorView) {
            ((LayoutEditorView) front).openAssistant();
            return;
        }
        TouchLayout before = layout;
        AssistantDialog.show(context, layout, new AssistantDialog.Host() {
            @Override
            public boolean canCapture() {
                return host.hasPicture();
            }

            @Override
            public void capture(Ui.OnValue<Bitmap> onCaptured) {
                host.capturePicture(onCaptured::accept);
            }

            @Override
            public boolean isStreaming() {
                return true;
            }

            @Override
            public void onLayout(TouchLayout changed, boolean created) {
                if (created) {
                    select(changed);
                } else if (changed == null && store.library().gameOf(layout.id) == null) {
                    select(before); // the new one is gone again
                } else {
                    update();
                }
            }
        });
    }

    public void openEditor() {
        LayoutEditorView editor = new LayoutEditorView(context, store, layout, menuPage, new LayoutEditorView.Host() {
            @Override
            public void captureScreen(Ui.OnValue<Bitmap> onCaptured) {
                host.capturePicture(onCaptured::accept);
            }

            @Override
            public boolean canCapture() {
                return host.hasPicture();
            }

            @Override
            public boolean canImport() {
                return false;
            }

            @Override
            public void importPictures(Runnable onImported) {
            }

            @Override
            public void closeEditor() {
                closeFront();
            }

            @Override
            public Point screenSize() {
                return null;
            }

            @Override
            public void turnScreen() {
            }
        });
        bringUp(editor);
    }
}
