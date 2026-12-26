package com.limelight.touchlayout;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Point;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.limelight.R;
import com.limelight.ai.AssistantDialog;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Visual editor for a layout. Every control is moved, sized and configured on its own; several can
 * be selected to change them together. It is used on top of the stream and in its own activity.
 * <p>
 * The board, on which the controls are, usually fills the editor, with the settings on top of it. If the
 * activity is upright, the board shows the lying screen at the top and the settings are below it.
 */
final class LayoutEditorView extends FrameLayout {
    interface Host {
        /** Whether there can be a picture of the game. */
        boolean canCapture();

        /** Provides a picture of the game, or null if there is none. */
        void captureScreen(Ui.OnValue<Bitmap> onCaptured);

        /** Whether files can be opened. While streaming this would end the stream. */
        boolean canImport();

        /** Lets the user choose pictures and adds them to the store. */
        void importPictures(Runnable onImported);

        void closeEditor();

        /**
         * The size of the lying screen that the layout is for, or null if the editor is on top of the
         * stream and the layout is for exactly the area that it covers.
         */
        Point screenSize();

        /** Changes between the lying and the upright editor. Only used if there is a screen size. */
        void turnScreen();
    }

    private static final int MAX_HISTORY = 80;
    private static final float NEW_BUTTON_SIZE = 0.15f;
    /** The rows above and below the board on an upright screen. */
    private static final int UPRIGHT_ROW_DP = 54;
    /** The part of an upright screen that the board may take. The rest is for the settings. */
    private static final float UPRIGHT_BOARD_HEIGHT = 0.5f;

    private final LayoutStore store;
    private final TouchLayout layout;
    private final Host host;
    private final Ui ui;
    private final ElementRenderer renderer;
    private LayoutGeometry geometry = new LayoutGeometry(1, 1);

    private final List<String> history = new ArrayList<>();
    private int historyPosition;
    private final List<TouchElement> selection = new ArrayList<>();
    private boolean menuPage;
    private boolean selectingSeveral;

    private final Board board;
    /** Whether this is the editor's own activity, without a stream behind it. */
    private final boolean ownScreen;
    private Bitmap background;
    private boolean upright;
    private HorizontalScrollView toolbar;
    private boolean toolbarMovedByUser;
    /** The row above the board of the upright editor. */
    private View titleBar;
    private TextView title;
    private TextView pageButton;
    private ImageView undoButton, redoButton, severalButton;
    private View panel;
    private ScrollView panelScroll;
    /** Shows the controls as they will look in the game while a slider for the opacity is in use. */
    private Peek peek;
    /** The controls that the panel is about. */
    private List<String> panelSubject;
    private boolean panelOnRight = true;
    private boolean showingLayoutSettings;
    private View picker;

    LayoutEditorView(Context context, LayoutStore store, TouchLayout layout, boolean menuPage, Host host) {
        super(context);
        this.store = store;
        this.layout = layout;
        this.menuPage = menuPage;
        this.host = host;
        IconLibrary icons = IconLibrary.get(context);
        ui = new Ui(context, icons);
        renderer = new ElementRenderer(icons);
        history.add(LayoutStore.snapshot(layout));

        ownScreen = host.screenSize() != null;
        board = new Board(context);
        addView(board, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        showToolbar();
    }

    /** Shows a picture of the game behind the controls. */
    void setBackgroundPicture(Bitmap picture) {
        background = picture;
        board.invalidate();
    }

    /** Closes whatever is open. Returns false if that was the editor itself. */
    boolean onBackPressed() {
        if (picker != null) {
            closePicker();
        } else if (!selection.isEmpty() || (showingLayoutSettings && !upright)) {
            select(null);
        } else {
            host.closeEditor();
            return false;
        }
        return true;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        arrange(MeasureSpec.getSize(widthSpec), MeasureSpec.getSize(heightSpec));
        super.onMeasure(widthSpec, heightSpec);
    }

    /** Chooses the place of the board. */
    private void arrange(int width, int height) {
        Point screen = height > width ? host.screenSize() : null;
        LayoutParams params = (LayoutParams) board.getLayoutParams();
        if (screen != null) {
            float scale = Math.min((float) width / screen.x, height * UPRIGHT_BOARD_HEIGHT / screen.y);
            params.width = Math.round(screen.x * scale);
            params.height = Math.round(screen.y * scale);
            params.topMargin = ui.dp(UPRIGHT_ROW_DP);
        } else {
            params.width = params.height = LayoutParams.MATCH_PARENT;
            params.topMargin = 0;
        }
        if (upright != (screen != null)) {
            upright = screen != null;
            setBackgroundColor(upright ? Ui.PANEL : 0);
            showToolbar();
            placePicker();
        }
        if (upright) {
            ((LayoutParams) toolbar.getLayoutParams()).topMargin = params.topMargin + params.height;
        }
    }

    // History

    /** Records and saves a completed change. */
    private void changed() {
        String snapshot = LayoutStore.snapshot(layout);
        if (snapshot.equals(history.get(historyPosition))) {
            return;
        }
        history.subList(historyPosition + 1, history.size()).clear();
        history.add(snapshot);
        if (history.size() > MAX_HISTORY) {
            history.remove(1); // the first one is the state before editing
        }
        historyPosition = history.size() - 1;
        save();
    }

    private void save() {
        if (!store.save()) {
            Toast.makeText(getContext(), R.string.touch_save_failed, Toast.LENGTH_LONG).show();
        }
        updateToolbar();
        board.invalidate();
    }

    private void goTo(int position) {
        if (position < 0 || position >= history.size()) {
            return;
        }
        historyPosition = position;
        Set<String> selected = new HashSet<>();
        for (TouchElement element : selection) {
            selected.add(element.id);
        }
        LayoutStore.restore(layout, history.get(position));
        selection.clear();
        for (TouchElement element : layout.visible(menuPage)) {
            if (selected.contains(element.id)) {
                selection.add(element);
            }
        }
        save();
        showPanel();
    }

    private void revertAll() {
        ui.confirm(getContext().getString(R.string.touch_revert_question), R.string.touch_revert, () -> {
            LayoutStore.restore(layout, history.get(0));
            changed();
            select(null);
        });
    }

    // Toolbar

    /** Creates the buttons for the current arrangement. */
    private void showToolbar() {
        removeView(toolbar);
        removeView(titleBar);
        toolbarMovedByUser = false;
        titleBar = title = null;
        LinearLayout bar = ui.row();
        toolbar = new HorizontalScrollView(getContext());
        toolbar.setHorizontalScrollBarEnabled(false);
        toolbar.addView(bar);
        if (upright) {
            LinearLayout top = ui.row();
            top.setPadding(ui.dp(14), 0, ui.dp(8), 0);
            title = ui.addToRow(top, ui.heading(""), 1);
            addCommonButtons(top);
            titleBar = top;
            addView(titleBar, 1, new LayoutParams(LayoutParams.MATCH_PARENT, ui.dp(UPRIGHT_ROW_DP), Gravity.TOP));
            bar.setPadding(ui.dp(8), 0, ui.dp(8), 0);
            addEditingButtons(bar);
            addView(toolbar, 1, new LayoutParams(LayoutParams.WRAP_CONTENT, ui.dp(UPRIGHT_ROW_DP),
                    Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        } else {
            bar.setBackground(ui.shape(Ui.PANEL, 14));
            bar.setPadding(ui.dp(6), ui.dp(6), ui.dp(8), ui.dp(6));
            addGrip(bar);
            addEditingButtons(bar);
            addCommonButtons(bar);
            toolbar.setPadding(ui.dp(4), ui.dp(6), ui.dp(4), ui.dp(6));
            addView(toolbar, 1, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                    Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        }
        updateToolbar();
    }

    @SuppressLint("ClickableViewAccessibility")
    private void addGrip(LinearLayout bar) {
        ImageView grip = ui.iconButton("drag", R.string.touch_move_toolbar, () -> {
        });
        grip.setBackground(null);
        grip.setLayoutParams(new LinearLayout.LayoutParams(ui.dp(28), ui.dp(38)));
        grip.setPadding(ui.dp(2), ui.dp(8), ui.dp(2), ui.dp(8));
        float[] start = new float[4];
        grip.setOnTouchListener((view, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                start[0] = event.getRawX();
                start[1] = event.getRawY();
                start[2] = toolbar.getTranslationX();
                start[3] = toolbar.getTranslationY();
            } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                toolbarMovedByUser = true;
                float limitX = (getWidth() + toolbar.getWidth()) / 2f - ui.dp(48);
                toolbar.setTranslationX(Math.max(-limitX, Math.min(limitX, start[2] + event.getRawX() - start[0])));
                toolbar.setTranslationY(Math.max(0, Math.min(getHeight() - toolbar.getHeight(),
                        start[3] + event.getRawY() - start[1])));
            }
            return true;
        });
        ui.addToRow(bar, grip, 0);
    }

    private void addEditingButtons(LinearLayout bar) {
        pageButton = ui.addToRow(bar, ui.chip("", false, () -> {
            menuPage = !menuPage;
            select(null);
            updateToolbar();
        }), 0);
        pageButton.setMinHeight(ui.dp(38));
        ui.addToRow(bar, ui.button(R.string.touch_add, false, this::openAddPicker), 0);
        severalButton = ui.addToRow(bar, ui.iconButton("selection-multiple", R.string.touch_select_several, () -> {
            selectingSeveral = !selectingSeveral;
            updateToolbar();
            if (selectingSeveral) {
                Toast.makeText(getContext(), R.string.touch_select_several_hint, Toast.LENGTH_SHORT).show();
            }
        }), 0);
        undoButton = ui.addToRow(bar, ui.iconButton("undo", R.string.touch_undo, () -> goTo(historyPosition - 1)), 0);
        redoButton = ui.addToRow(bar, ui.iconButton("redo", R.string.touch_redo, () -> goTo(historyPosition + 1)), 0);
        ui.addToRow(bar, ui.iconButton("tune-variant", R.string.touch_layout_settings, () -> {
            if (upright) { // always shown if nothing is selected
                select(null);
                return;
            }
            selection.clear();
            showingLayoutSettings = !showingLayoutSettings;
            board.invalidate();
            showPanel();
        }), 0);
    }

    private void addCommonButtons(LinearLayout bar) {
        if (ownScreen) {
            ui.addToRow(bar, ui.iconButton("screen-rotation", R.string.touch_turn_screen, host::turnScreen), 0);
        }
        ui.addToRow(bar, ui.button(R.string.ai_short, false, this::openAssistant), 0);
        ui.addToRow(bar, ui.button(R.string.touch_done, true, host::closeEditor), 0);
    }

    void openAssistant() {
        AssistantDialog.show(getContext(), layout, new AssistantDialog.Host() {
            @Override
            public boolean canCapture() {
                return host.canCapture();
            }

            @Override
            public void capture(Ui.OnValue<Bitmap> onCaptured) {
                host.captureScreen(onCaptured);
            }

            @Override
            public boolean isStreaming() {
                return !host.canImport();
            }

            @Override
            public Set<String> selected() {
                Set<String> ids = new HashSet<>();
                for (TouchElement element : selection) {
                    ids.add(element.id);
                }
                return ids;
            }

            @Override
            public void onLayout(TouchLayout changedLayout, boolean created) {
                if (changedLayout == layout) {
                    changed();
                    select(null);
                }
            }
        });
    }

    private void updateToolbar() {
        if (title != null) {
            title.setText(layout.name);
        }
        pageButton.setText(menuPage ? R.string.touch_page_menu : R.string.touch_page_combat);
        setAvailable(undoButton, historyPosition > 0);
        setAvailable(redoButton, historyPosition < history.size() - 1);
        severalButton.setBackground(ui.shape(selectingSeveral ? Ui.ACCENT : Ui.CARD, 10));
        severalButton.setImageDrawable(ui.glyph("glyph:selection-multiple", selectingSeveral ? Ui.ON_ACCENT : Ui.TEXT));
    }

    private static void setAvailable(View view, boolean available) {
        view.setEnabled(available);
        view.setAlpha(available ? 1 : 0.35f);
    }

    /** Keeps the toolbar beside the panel, and at the lower edge if it would cover the selected control. */
    private void placeToolbar() {
        if (toolbarMovedByUser || upright) {
            return;
        }
        // Centred in what the panel leaves over; the toolbar can be scrolled if that is too narrow
        LayoutParams params = (LayoutParams) toolbar.getLayoutParams();
        int panelWidth = panel == null ? 0 : panel.getLayoutParams().width + ui.dp(8);
        int needed = toolbar.getChildAt(0).getMeasuredWidth() + toolbar.getPaddingLeft() + toolbar.getPaddingRight();
        params.width = needed > getWidth() - panelWidth ? getWidth() - panelWidth : LayoutParams.WRAP_CONTENT;
        params.leftMargin = panelOnRight ? 0 : panelWidth / 2;
        params.rightMargin = panelOnRight ? panelWidth / 2 : 0;
        toolbar.setLayoutParams(params);
        if (selection.size() != 1) {
            return;
        }
        TouchElement e = selection.get(0);
        float center = getWidth() / 2f + params.leftMargin - params.rightMargin;
        boolean below = geometry.top(e) < toolbar.getHeight()
                && Math.abs(geometry.centerX(e) - center) < (toolbar.getWidth() + geometry.width(e)) / 2;
        toolbar.setTranslationY(below ? getHeight() - toolbar.getHeight() : 0);
    }

    // Selection

    private void select(TouchElement element) {
        selection.clear();
        showingLayoutSettings = false;
        if (element != null) {
            selection.add(element);
        }
        board.invalidate();
        showPanel();
    }

    /** Hides the panels while something is dragged, so that it can be placed anywhere. */
    private void setPanelsVisible(boolean visible) {
        if (upright) {
            return; // they do not cover the board
        }
        toolbar.setVisibility(visible ? VISIBLE : INVISIBLE);
        if (panel != null) {
            panel.setVisibility(visible ? VISIBLE : INVISIBLE);
        }
    }

    private boolean isPeeking() {
        return peek != null && peek.isActive();
    }

    private void endPeek() {
        if (peek != null) {
            peek.end();
        }
    }

    // Settings

    private void showPanel() {
        List<String> subject = new ArrayList<>();
        for (TouchElement element : selection) {
            subject.add(element.id);
        }
        // It is built again after most changes and must not jump to the top then
        int scrollY = panel != null && subject.equals(panelSubject) ? panelScroll.getScrollY() : 0;
        panelSubject = subject;
        endPeek();
        if (panel != null) {
            removeView(panel);
            panel = null;
        }
        setPanelsVisible(true);
        if (getWidth() == 0 || (selection.isEmpty() && !showingLayoutSettings && !upright)) {
            placeToolbar();
            return;
        }
        LinearLayout column = ui.column();
        column.setBackground(ui.shape(Ui.PANEL, 16));
        column.setClickable(true);
        // The panels of the upright editor do not cover the board
        peek = new Peek(ui, column, !upright, () -> {
            toolbar.setVisibility(isPeeking() && !upright ? INVISIBLE : VISIBLE);
            board.invalidate();
        });
        LinearLayout header = ui.row();
        header.setMinimumHeight(ui.dp(56));
        header.setPadding(ui.dp(14), ui.dp(10), ui.dp(10), ui.dp(8));
        LinearLayout content = ui.column();
        content.setPadding(ui.dp(14), 0, ui.dp(14), ui.dp(16));
        if (selection.isEmpty()) {
            buildLayoutSettings(header, content);
        } else if (selection.size() > 1) {
            buildGroupSettings(header, content);
        } else if (selection.get(0).isStick()) {
            buildStickSettings(header, content, selection.get(0));
        } else {
            buildButtonSettings(header, content, selection.get(0));
        }
        if (!upright || !selection.isEmpty()) {
            ui.addToRow(header, ui.iconButton("close", R.string.touch_close, () -> select(null)), 0);
        }
        ui.add(column, header, 0);
        panelScroll = new ScrollView(getContext());
        panelScroll.addView(content);
        column.addView(panelScroll, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
        if (scrollY > 0) {
            panelScroll.addOnLayoutChangeListener(new OnLayoutChangeListener() {
                @Override
                public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                           int oldLeft, int oldTop, int oldRight, int oldBottom) {
                    view.removeOnLayoutChangeListener(this);
                    view.scrollTo(0, scrollY);
                }
            });
        }

        panel = column;
        LayoutParams params;
        if (upright) {
            params = new LayoutParams(Math.min(ui.dp(600), getWidth()), LayoutParams.MATCH_PARENT, Gravity.CENTER_HORIZONTAL);
            params.topMargin = ((LayoutParams) toolbar.getLayoutParams()).topMargin + ui.dp(UPRIGHT_ROW_DP);
        } else {
            params = besideSelection();
        }
        addView(panel, picker == null ? getChildCount() : getChildCount() - 1, params);
        placeToolbar();
    }

    /** The place of the panel on the side where it does not cover what is being edited. */
    private LayoutParams besideSelection() {
        if (!selection.isEmpty()) {
            float center = 0;
            for (TouchElement element : selection) {
                center += geometry.centerX(element) / selection.size();
            }
            panelOnRight = center < getWidth() / 2f;
        }
        LayoutParams params = new LayoutParams(Math.min(ui.dp(304), Math.round(getWidth() * 0.9f)),
                LayoutParams.MATCH_PARENT, panelOnRight ? Gravity.END : Gravity.START);
        params.setMargins(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8));
        return params;
    }

    private void refresh() {
        changed();
        showPanel();
    }

    private void addHeader(LinearLayout header, String title, boolean withActions) {
        ui.addToRow(header, ui.heading(title), 1);
        if (withActions) {
            ui.addToRow(header, ui.iconButton("content-copy", R.string.touch_duplicate, this::duplicateSelection), 0);
            ui.addToRow(header, ui.iconButton("delete", R.string.touch_delete, this::deleteSelection), 0);
        }
    }

    private void buildButtonSettings(LinearLayout header, LinearLayout content, TouchElement e) {
        List<Output> chord = e.chord();
        String keys = OutputPicker.describe(getContext(), chord);
        addHeader(header, !e.label.isEmpty() ? e.label : keys.isEmpty() ? getContext().getString(R.string.touch_button) : keys, true);

        // What it does
        LinearLayout mapping = ui.row();
        LinearLayout mappingText = ui.column();
        ui.add(mappingText, ui.label(R.string.touch_mapping), 0);
        ui.add(mappingText, ui.text(keys.isEmpty() ? getContext().getString(R.string.touch_nothing) : keys, 15, Ui.TEXT), 4);
        ui.addToRow(mapping, mappingText, 1);
        ui.addToRow(mapping, changeButton(R.string.touch_mapping, true, () -> openOutputPicker(
                R.string.touch_mapping, chord, picked -> {
                    e.setOutputs(picked.toArray(new Output[0]));
                    refresh();
                })), 0);
        ui.add(content, mapping, 0);

        addAppearance(content, e);
        addSize(content, e);

        addReaction(content, Collections.singletonList(e));
        ui.add(content, ui.toggle(R.string.touch_solo, R.string.touch_solo_hint, e.solo, value -> {
            e.solo = value;
            changed();
        }), 14);
        if (chord.size() > 1) {
            ui.add(content, ui.slider(R.string.touch_chord_delay, 0, 120, 5, e.chordDelayMs,
                    value -> Math.round(value) + " ms", value -> e.chordDelayMs = Math.round(value), this::changed), 14);
            ui.add(content, ui.hint(R.string.touch_chord_delay_hint), 4);
        }
        addPageChoice(content, e);
        addOrder(content, e);
    }

    /** When the buttons act and what dragging them does. Nothing is selected if they differ. */
    private void addReaction(LinearLayout content, List<TouchElement> buttons) {
        TouchElement first = buttons.get(0);
        boolean sameTrigger = true, sameDrag = true;
        for (TouchElement e : buttons) {
            sameTrigger &= e.trigger == first.trigger;
            sameDrag &= e.drag == first.drag;
        }
        List<TouchElement.Trigger> triggers = Arrays.asList(TouchElement.Trigger.hold, TouchElement.Trigger.aim,
                TouchElement.Trigger.release, TouchElement.Trigger.toggle);
        ui.add(content, ui.choice(R.string.touch_trigger, new int[]{R.string.touch_trigger_hold,
                R.string.touch_trigger_aim, R.string.touch_trigger_release, R.string.touch_trigger_toggle},
                sameTrigger ? triggers.indexOf(first.trigger) : -1, index -> {
                    for (TouchElement e : buttons) {
                        e.setTrigger(triggers.get(index));
                    }
                    refresh();
                }), 16);
        if (sameTrigger) {
            int[] hints = {sameDrag && first.aims() ? R.string.touch_trigger_hold_aim_hint : R.string.touch_trigger_hold_hint,
                    R.string.touch_trigger_aim_hint, R.string.touch_trigger_release_hint, R.string.touch_trigger_toggle_hint};
            ui.add(content, ui.hint(hints[triggers.indexOf(first.trigger)]), 5);
            if (first.trigger == TouchElement.Trigger.aim) {
                addAimWait(content, buttons);
            }
        }
        ui.add(content, ui.choice(R.string.touch_drag, new int[]{R.string.touch_drag_none, R.string.touch_drag_aim_right,
                R.string.touch_drag_aim_left, R.string.touch_drag_slide}, sameDrag ? first.drag.ordinal() : -1, index -> {
            for (TouchElement e : buttons) {
                e.setDrag(TouchElement.Drag.values()[index]);
            }
            refresh();
        }), 14);
        if (sameDrag && first.aims()) {
            ui.add(content, ui.hint(R.string.touch_drag_aim_hint), 5);
            addTravel(content, buttons, R.string.touch_drag_distance);
        } else if (sameDrag && first.drag == TouchElement.Drag.slide) {
            ui.add(content, ui.hint(R.string.touch_drag_slide_hint), 5);
        }
    }

    /** How long the buttons wait for a direction. The step after the longest time means forever. */
    private void addAimWait(LinearLayout content, List<TouchElement> buttons) {
        int step = 100;
        int forever = TouchElement.MAX_AIM_WAIT_MS + step;
        int current = buttons.get(0).aimWaitMs;
        ui.add(content, ui.slider(R.string.touch_aim_wait, TouchElement.MIN_AIM_WAIT_MS, forever, step,
                current == TouchElement.AIM_WAIT_FOREVER ? forever : current,
                value -> value > TouchElement.MAX_AIM_WAIT_MS ? getContext().getString(R.string.touch_aim_wait_forever)
                        : String.format(Locale.ROOT, "%.1f s", value / 1000), value -> {
                    for (TouchElement e : buttons) {
                        e.aimWaitMs = value > TouchElement.MAX_AIM_WAIT_MS ? TouchElement.AIM_WAIT_FOREVER : Math.round(value);
                    }
                }, this::changed), 12);
    }

    /** A screen reader says what is changed. */
    private View changeButton(int subject, boolean important, Runnable action) {
        View button = ui.button(R.string.touch_change, important, action);
        button.setContentDescription(getContext().getString(subject) + ": " + getContext().getString(R.string.touch_change));
        return button;
    }

    private void buildStickSettings(LinearLayout header, LinearLayout content, TouchElement e) {
        addHeader(header, !e.label.isEmpty() ? e.label : getContext().getString(
                e.rightStick ? R.string.touch_right_stick : R.string.touch_left_stick), true);
        ui.add(content, ui.choice(R.string.touch_mapping, new int[]{R.string.touch_left_stick, R.string.touch_right_stick},
                e.rightStick ? 1 : 0, index -> {
                    e.rightStick = index == 1;
                    refresh();
                }), 0);
        ui.add(content, ui.choice(R.string.touch_stick_mode, new int[]{R.string.touch_stick_fixed,
                R.string.touch_stick_floating}, e.floating ? 1 : 0, index -> {
            float cx = geometry.centerX(e), cy = geometry.centerY(e);
            e.floating = index == 1;
            if (e.floating) {
                e.travel = Math.min(e.w, e.h) / 2;
                e.w = Math.min(0.8f, e.w * 2.2f);
                e.h = Math.min(0.7f, e.h * 2.2f);
            } else {
                e.w = e.h = e.travel * 2;
            }
            geometry.place(e, cx, cy);
            refresh();
        }), 14);
        ui.add(content, ui.hint(e.floating ? R.string.touch_stick_floating_hint : R.string.touch_stick_fixed_hint), 5);
        if (e.floating) {
            addTravel(content, Collections.singletonList(e), R.string.touch_stick_radius);
            ui.add(content, ui.toggle(R.string.touch_stick_follow, R.string.touch_stick_follow_hint, e.follow, value -> {
                e.follow = value;
                changed();
            }), 12);
        } else {
            addSensitivity(content, Collections.singletonList(e));
        }
        ui.add(content, ui.slider(R.string.touch_deadzone, 0, 0.5f, 0.01f, e.deadzone, LayoutEditorView::percent,
                value -> e.deadzone = value, this::changed), 12);
        addSize(content, e);
        addAppearance(content, e);

        List<Output> doubleTap = TouchElement.parse(e.doubleTap);
        LinearLayout tap = ui.row();
        LinearLayout tapText = ui.column();
        ui.add(tapText, ui.label(R.string.touch_double_tap), 0);
        ui.add(tapText, ui.text(doubleTap.isEmpty() ? getContext().getString(R.string.touch_nothing)
                : OutputPicker.describe(getContext(), doubleTap), 15, Ui.TEXT), 4);
        ui.addToRow(tap, tapText, 1);
        ui.addToRow(tap, changeButton(R.string.touch_double_tap, false, () -> openOutputPicker(
                R.string.touch_double_tap, doubleTap, picked -> {
                    TouchElement sorted = new TouchElement();
                    sorted.setOutputs(picked.toArray(new Output[0]));
                    e.doubleTap = sorted.outputs;
                    refresh();
                })), 0);
        ui.add(content, tap, 16);
        addPageChoice(content, e);
    }

    private void addTravel(LinearLayout content, List<TouchElement> elements, int label) {
        ui.add(content, ui.slider(label, 0.05f, 0.35f, 0.005f, elements.get(0).travel, LayoutEditorView::percent, value -> {
            for (TouchElement e : elements) {
                e.travel = value;
            }
            board.invalidate();
        }, this::changed), 12);
        addSensitivity(content, elements);
    }

    private void addSensitivity(LinearLayout content, List<TouchElement> elements) {
        ui.add(content, ui.slider(R.string.touch_sensitivity, 0.4f, 4, 0.1f, elements.get(0).sensitivity,
                value -> String.format(Locale.ROOT, "%.1f×", value), value -> {
                    for (TouchElement e : elements) {
                        e.sensitivity = value;
                    }
                }, this::changed), 12);
    }

    private void addAppearance(LinearLayout content, TouchElement e) {
        LinearLayout icon = ui.row();
        ImageView preview = new ImageView(getContext());
        preview.setBackground(ui.shape(Ui.CARD, 10));
        preview.setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6));
        preview.setLayoutParams(new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        ui.showIcon(preview, IconLibrary.iconOf(e), e.color);
        preview.setContentDescription(getContext().getString(R.string.touch_icon));
        preview.setOnClickListener(v -> openIconPicker(e));
        ui.addToRow(icon, preview, 0);
        ui.addToRow(icon, ui.button(R.string.touch_choose_icon, true, () -> openIconPicker(e)), 1);
        ui.add(content, icon, 16);
        if (e.icon != null) {
            float automatic = e.icon.startsWith(LayoutStore.PICTURE_PREFIX) ? 1 : 0.56f;
            ui.add(content, ui.slider(R.string.touch_icon_size, 0.3f, 1.5f, 0.02f,
                    e.iconScale > 0 ? e.iconScale : automatic, LayoutEditorView::percent, value -> {
                        e.iconScale = value;
                        board.invalidate();
                    }, this::changed), 10);
        }

        LinearLayout label = ui.row();
        LinearLayout labelText = ui.column();
        ui.add(labelText, ui.label(R.string.touch_label), 0);
        ui.add(labelText, ui.text(e.label.isEmpty() ? getContext().getString(R.string.touch_nothing) : e.label, 15, Ui.TEXT), 4);
        ui.addToRow(label, labelText, 1);
        ui.addToRow(label, changeButton(R.string.touch_label, false, () -> ui.prompt(R.string.touch_label, e.label, 24, text -> {
            e.label = text;
            refresh();
        })), 0);
        ui.add(content, label, 14);

        if (!e.isStick()) {
            ui.add(content, ui.choice(R.string.touch_shape, new int[]{R.string.touch_shape_circle, R.string.touch_shape_round,
                    R.string.touch_shape_square, R.string.touch_shape_none}, e.shape.ordinal(), index -> {
                e.shape = TouchElement.Shape.values()[index];
                if (isUniform(e)) {
                    e.w = e.h = Math.min(e.w, e.h);
                }
                refresh();
            }), 14);
        }
        ui.add(content, ui.colors(R.string.touch_color, e.color, color -> {
            e.color = color;
            changed();
            ui.showIcon(preview, IconLibrary.iconOf(e), color);
        }), 14);
        peek.add(content, ui.slider(R.string.touch_opacity, 0, 1, 0.05f, e.opacity, LayoutEditorView::percent, value -> {
            e.opacity = value;
            board.invalidate();
        }, this::changed, peek), 12);
    }

    /** Whether width and height are always the same. */
    private static boolean isUniform(TouchElement e) {
        return e.isStick() ? !e.floating
                : e.shape == TouchElement.Shape.circle || e.shape == TouchElement.Shape.none;
    }

    private void addSize(LinearLayout content, TouchElement e) {
        if (isUniform(e)) {
            ui.add(content, sizeSlider(R.string.touch_size, 0.6f, e.w, e, value -> e.w = e.h = value), 14);
        } else {
            ui.add(content, sizeSlider(R.string.touch_width, TouchElement.MAX_SIZE, e.w, e, value -> e.w = value), 14);
            ui.add(content, sizeSlider(R.string.touch_height, 1, e.h, e, value -> e.h = value), 10);
        }
        LinearLayout nudge = ui.row();
        ui.addToRow(nudge, ui.label(R.string.touch_nudge), 1);
        String[] glyphs = {"chevron-left", "chevron-up", "chevron-down", "chevron-right"};
        int[] descriptions = {R.string.touch_move_left, R.string.touch_move_up, R.string.touch_move_down, R.string.touch_move_right};
        int[][] steps = {{-1, 0}, {0, -1}, {0, 1}, {1, 0}};
        for (int i = 0; i < 4; i++) {
            final int[] step = steps[i];
            ui.addToRow(nudge, ui.iconButton(glyphs[i], descriptions[i], () -> {
                float distance = Math.max(1, geometry.unit * 0.004f);
                geometry.place(e, geometry.centerX(e) + step[0] * distance, geometry.centerY(e) + step[1] * distance);
                changed();
            }), 0);
        }
        ui.add(content, nudge, 12);
    }

    private View sizeSlider(int label, float max, float value, TouchElement e, Ui.OnValue<Float> apply) {
        return ui.slider(label, TouchElement.MIN_SIZE, max, 0.005f, Math.min(value, max), LayoutEditorView::percent, size -> {
            float cx = geometry.centerX(e), cy = geometry.centerY(e);
            apply.accept(size);
            geometry.place(e, cx, cy);
            board.invalidate();
        }, this::changed);
    }

    private static String percent(float value) {
        return String.format(Locale.ROOT, value * 100 % 1 > 0.05f && value * 100 % 1 < 0.95f ? "%.1f%%" : "%.0f%%", value * 100);
    }

    private void addPageChoice(LinearLayout content, TouchElement e) {
        ui.add(content, ui.choice(R.string.touch_page, new int[]{R.string.touch_page_combat, R.string.touch_page_menu,
                R.string.touch_page_both}, e.page.ordinal(), index -> {
            e.page = TouchElement.Page.values()[index];
            changed();
            if (!e.isOn(menuPage)) {
                select(null);
            }
        }), 16);
    }

    private void addOrder(LinearLayout content, TouchElement e) {
        LinearLayout order = ui.row();
        ui.addToRow(order, ui.button(R.string.touch_to_front, false, () -> {
            layout.elements.remove(e);
            layout.elements.add(e);
            changed();
        }), 1);
        ui.addToRow(order, ui.button(R.string.touch_to_back, false, () -> {
            layout.elements.remove(e);
            layout.elements.add(0, e);
            changed();
        }), 1);
        ui.add(content, order, 16);
    }

    private void buildGroupSettings(LinearLayout header, LinearLayout content) {
        List<TouchElement> group = new ArrayList<>(selection);
        TouchElement first = group.get(0);
        addHeader(header, getContext().getString(R.string.touch_selected_count, group.size()), true);
        ui.add(content, ui.hint(R.string.touch_group_hint), 0);
        ui.add(content, ui.slider(R.string.touch_size, TouchElement.MIN_SIZE, 0.6f, 0.005f, Math.min(0.6f, first.w),
                LayoutEditorView::percent, value -> {
                    for (TouchElement e : group) {
                        float cx = geometry.centerX(e), cy = geometry.centerY(e);
                        e.h = isUniform(e) ? value : e.h * value / e.w;
                        e.w = value;
                        geometry.place(e, cx, cy);
                    }
                    board.invalidate();
                }, this::changed), 12);
        LinearLayout align = ui.row();
        ui.addToRow(align, ui.button(R.string.touch_align_row, false, () -> align(group, false)), 1);
        ui.addToRow(align, ui.button(R.string.touch_align_column, false, () -> align(group, true)), 1);
        ui.add(content, align, 12);
        ui.add(content, ui.colors(R.string.touch_color, first.color, color -> {
            for (TouchElement e : group) {
                e.color = color;
            }
            changed();
        }), 14);
        peek.add(content, ui.slider(R.string.touch_opacity, 0, 1, 0.05f, first.opacity, LayoutEditorView::percent, value -> {
            for (TouchElement e : group) {
                e.opacity = value;
            }
            board.invalidate();
        }, this::changed, peek), 12);
        List<TouchElement> buttons = new ArrayList<>();
        for (TouchElement e : group) {
            if (!e.isStick()) {
                buttons.add(e);
            }
        }
        if (!buttons.isEmpty()) {
            addReaction(content, buttons);
        }
    }

    /** Puts the centres on one line and makes the gaps equal. */
    private void align(List<TouchElement> group, boolean vertical) {
        List<TouchElement> sorted = new ArrayList<>(group);
        Collections.sort(sorted, (a, b) -> Float.compare(vertical ? geometry.centerY(a) : geometry.centerX(a),
                vertical ? geometry.centerY(b) : geometry.centerX(b)));
        TouchElement first = sorted.get(0), last = sorted.get(sorted.size() - 1);
        float from = vertical ? geometry.centerY(first) : geometry.centerX(first);
        float to = vertical ? geometry.centerY(last) : geometry.centerX(last);
        float across = 0;
        for (TouchElement e : sorted) {
            across += (vertical ? geometry.centerX(e) : geometry.centerY(e)) / sorted.size();
        }
        for (int i = 0; i < sorted.size(); i++) {
            float along = from + (to - from) * i / (sorted.size() - 1);
            geometry.place(sorted.get(i), vertical ? across : along, vertical ? along : across);
        }
        changed();
    }

    private void buildLayoutSettings(LinearLayout header, LinearLayout content) {
        addHeader(header, getContext().getString(R.string.touch_layout_settings), false);
        if (upright) {
            ui.add(content, ui.hint(R.string.touch_upright_hint), 0);
        }
        LinearLayout name = ui.row();
        LinearLayout nameText = ui.column();
        ui.add(nameText, ui.label(R.string.touch_layout_name), 0);
        ui.add(nameText, ui.text(layout.name, 15, Ui.TEXT), 4);
        ui.addToRow(name, nameText, 1);
        ui.addToRow(name, ui.button(R.string.touch_rename, false, () -> ui.prompt(R.string.touch_layout_name,
                layout.name, 40, text -> {
                    if (!text.isEmpty()) {
                        layout.name = text;
                        refresh();
                    }
                })), 0);
        ui.add(content, name, upright ? 14 : 0);
        peek.add(content, ui.slider(R.string.touch_opacity_all, 0.05f, 1, 0.05f, layout.opacity, LayoutEditorView::percent, value -> {
            layout.opacity = value;
            board.invalidate();
        }, this::changed, peek), 14);
        ui.add(content, ui.toggle(R.string.touch_show_labels, 0, layout.showLabels, value -> {
            layout.showLabels = value;
            changed();
        }), 12);
        ui.add(content, ui.toggle(R.string.touch_show_keys, R.string.touch_show_keys_hint, layout.showKeys, value -> {
            layout.showKeys = value;
            changed();
        }), 10);
        ui.add(content, ui.toggle(R.string.touch_haptics, 0, layout.haptics, value -> {
            layout.haptics = value;
            changed();
        }), 10);
        ui.add(content, ui.toggle(R.string.touch_block, R.string.touch_block_hint, layout.blockTouch, value -> {
            layout.blockTouch = value;
            changed();
        }), 10);
        ui.add(content, ui.choice(R.string.touch_menu_touch, new int[]{R.string.touch_menu_touch_tap,
                R.string.touch_menu_touch_trackpad, R.string.touch_menu_touch_keep}, layout.menuTouch.ordinal(), index -> {
            layout.menuTouch = TouchLayout.MenuTouch.values()[index];
            changed();
        }), 14);
        ui.add(content, ui.hint(R.string.touch_menu_touch_hint), 5);
        LinearLayout scale = ui.row();
        ui.addToRow(scale, ui.label(R.string.touch_scale_all), 1);
        ui.addToRow(scale, ui.button("−5%", false, () -> scaleAll(0.95f)), 0);
        ui.addToRow(scale, ui.button("+5%", false, () -> scaleAll(1 / 0.95f)), 0);
        ui.add(content, scale, 16);
        ui.add(content, ui.button(R.string.touch_revert, false, this::revertAll), 16);
    }

    private void scaleAll(float factor) {
        for (TouchElement e : layout.visible(menuPage)) {
            float cx = geometry.centerX(e), cy = geometry.centerY(e);
            if (!e.isStick() || !e.floating) {
                e.w = Math.max(TouchElement.MIN_SIZE, e.w * factor);
                e.h = Math.max(TouchElement.MIN_SIZE, e.h * factor);
            } else {
                e.travel = Math.max(0.05f, e.travel * factor);
            }
            geometry.place(e, cx, cy);
        }
        changed();
    }

    // Adding and removing

    private void duplicateSelection() {
        List<TouchElement> copies = new ArrayList<>();
        float offset = geometry.unit * 0.05f;
        for (TouchElement element : selection) {
            TouchElement copy = element.copy();
            copy.id = TouchElement.newId();
            geometry.place(copy, geometry.centerX(element) + offset, geometry.centerY(element) - offset);
            layout.elements.add(copy);
            copies.add(copy);
        }
        selection.clear();
        selection.addAll(copies);
        refresh();
    }

    private void deleteSelection() {
        layout.elements.removeAll(selection);
        changed();
        select(null);
    }

    private void openAddPicker() {
        openPicker(new OutputPicker(ui, R.string.touch_add_title, true, Collections.emptyList(), new OutputPicker.Listener() {
            @Override
            public void onPicked(List<List<Output>> buttons) {
                closePicker();
                addButtons(buttons);
            }

            @Override
            public void onStick(boolean right) {
                closePicker();
                TouchElement stick = new TouchElement();
                stick.type = TouchElement.Type.stick;
                stick.rightStick = right;
                stick.w = stick.h = 0.32f;
                addNew(Collections.singletonList(stick));
            }

            @Override
            public void onClose() {
                closePicker();
            }
        }));
    }

    private void addButtons(List<List<Output>> buttons) {
        List<TouchElement> added = new ArrayList<>();
        for (List<Output> outputs : buttons) {
            TouchElement button = new TouchElement();
            button.w = button.h = NEW_BUTTON_SIZE;
            button.setOutputs(outputs.toArray(new Output[0]));
            List<Output> chord = button.chord();
            Output action = chord.get(chord.size() - 1);
            button.solo = chord.size() > 1;
            button.color = LayoutPresets.colorOf(action);
            if (chord.size() == 1 && action.code.matches("pad:(up|down|left|right)")) {
                button.drag = TouchElement.Drag.slide;
            }
            TouchElement similar = layout.findSkill(action);
            if (similar != null) { // a skill of another set is aimed in the same way
                button.trigger = similar.trigger;
                button.drag = similar.drag;
                button.aimWaitMs = similar.aimWaitMs;
                button.travel = similar.travel;
                button.sensitivity = similar.sensitivity;
                button.solo = similar.solo;
            }
            added.add(button);
        }
        addNew(added);
    }

    /** Places new controls where they do not cover others: directions as a cross, the rest in a row. */
    private void addNew(List<TouchElement> added) {
        float spacing = NEW_BUTTON_SIZE * 1.12f * geometry.unit;
        List<float[]> offsets = new ArrayList<>();
        for (int i = 0; i < added.size(); i++) {
            float[] offset = added.size() == 4 ? crossOffset(added.get(i)) : null;
            int perRow = Math.min(added.size(), 6);
            offsets.add(offset != null ? new float[]{offset[0] * spacing * 0.8f, offset[1] * spacing * 0.8f}
                    : new float[]{(i % perRow - (perRow - 1) / 2f) * spacing, (i / perRow) * spacing});
        }
        float[] spot = findSpot(added, offsets);
        for (int i = 0; i < added.size(); i++) {
            TouchElement element = added.get(i);
            element.page = menuPage ? TouchElement.Page.menu : TouchElement.Page.combat;
            geometry.place(element, spot[0] + offsets.get(i)[0], spot[1] + offsets.get(i)[1]);
            layout.elements.add(element);
        }
        selection.clear();
        selection.addAll(added);
        showingLayoutSettings = false;
        refresh();
    }

    private static float[] crossOffset(TouchElement element) {
        switch (element.outputs.isEmpty() ? "" : element.outputs.get(0)) {
            case "pad:up": case "pad:y": return new float[]{0, -1};
            case "pad:down": case "pad:a": return new float[]{0, 1};
            case "pad:left": case "pad:x": return new float[]{-1, 0};
            case "pad:right": case "pad:b": return new float[]{1, 0};
            default: return null;
        }
    }

    /** Searches in growing circles around the middle of the screen. */
    private float[] findSpot(List<TouchElement> added, List<float[]> offsets) {
        float cx = geometry.width / 2f, cy = geometry.height / 2f;
        for (float radius = 0; radius < geometry.unit; radius += geometry.unit * 0.06f) {
            for (int step = 0; step < 12; step++) {
                float x = cx + radius * 1.5f * (float) Math.cos(step * Math.PI / 6);
                float y = cy + radius * (float) Math.sin(step * Math.PI / 6);
                if (isFree(added, offsets, x, y)) {
                    return new float[]{x, y};
                }
            }
        }
        return new float[]{cx, cy};
    }

    private boolean isFree(List<TouchElement> added, List<float[]> offsets, float x, float y) {
        for (int i = 0; i < added.size(); i++) {
            float w = geometry.width(added.get(i)), h = geometry.height(added.get(i));
            float ex = x + offsets.get(i)[0], ey = y + offsets.get(i)[1];
            if (ex < w / 2 || ey < h / 2 || ex > geometry.width - w / 2 || ey > geometry.height - h / 2) {
                return false;
            }
            for (TouchElement other : layout.visible(menuPage)) {
                if (!(other.isStick() && other.floating)
                        && Math.abs(ex - geometry.centerX(other)) < (w + geometry.width(other)) / 2
                        && Math.abs(ey - geometry.centerY(other)) < (h + geometry.height(other)) / 2) {
                    return false;
                }
            }
        }
        return true;
    }

    // Pickers

    private void openPicker(View view) {
        closePicker();
        picker = view;
        addView(view, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        placePicker();
    }

    /** On an upright screen a margin would only show parts of the buttons below. */
    private void placePicker() {
        if (picker != null && !(picker instanceof SnipView)) {
            int margin = upright ? 0 : ui.dp(10);
            ((LayoutParams) picker.getLayoutParams()).setMargins(margin, margin, margin, margin);
            picker.setBackground(ui.shape(Ui.PANEL, upright ? 0 : 16));
        }
    }

    private void closePicker() {
        if (picker != null) {
            removeView(picker);
            picker = null;
        }
    }

    private void openOutputPicker(int title, List<Output> current, Ui.OnValue<List<Output>> onPicked) {
        openPicker(new OutputPicker(ui, title, false, current, new OutputPicker.Listener() {
            @Override
            public void onPicked(List<List<Output>> buttons) {
                closePicker();
                onPicked.accept(buttons.get(0));
            }

            @Override
            public void onStick(boolean right) {
            }

            @Override
            public void onClose() {
                closePicker();
            }
        }));
    }

    private void openIconPicker(TouchElement e) {
        openPicker(new IconPicker(ui, store, SkillCatalog.get(getContext()), e, host.canCapture(), host.canImport(), new IconPicker.Listener() {
            @Override
            public void onIcon(String icon) {
                closePicker();
                e.icon = icon;
                e.iconScale = 0;
                refresh();
            }

            @Override
            public void onSnip() {
                openSnip(e);
            }

            @Override
            public void onImport() {
                host.importPictures(() -> openIconPicker(e));
            }

            @Override
            public void onClose() {
                closePicker();
            }
        }));
    }

    private void openSnip(TouchElement e) {
        host.captureScreen(screen -> {
            if (screen == null) {
                Toast.makeText(getContext(), R.string.touch_snip_failed, Toast.LENGTH_LONG).show();
                return;
            }
            closePicker();
            picker = new SnipView(ui, screen, () -> openIconPicker(e), picture -> {
                closePicker();
                try {
                    e.icon = ui.icons.addPicture(picture, e.label.isEmpty() ? e.keyNames() : e.label);
                    e.iconScale = 0;
                } catch (IOException exception) {
                    Toast.makeText(getContext(), R.string.touch_save_failed, Toast.LENGTH_LONG).show();
                }
                refresh();
            });
            addView(picker);
        });
    }

    // Drawing area

    private enum Mode { NONE, TAP, MOVE, RESIZE, PINCH }

    @SuppressLint("ViewConstructor")
    private final class Board extends View {
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint picture = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final int touchSlop;

        private Mode mode = Mode.NONE;
        private float downX, downY;
        private TouchElement grabbed;
        private boolean grabbedWasSelected;
        private float[][] startCenters;
        private float[][] startSizes;
        private float startDistance;
        private Float guideX, guideY;

        Board(Context context) {
            super(context);
            touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
            line.setStyle(Paint.Style.STROKE);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            super.onSizeChanged(w, h, oldW, oldH);
            geometry = new LayoutGeometry(w, h);
            LayoutEditorView.this.post(LayoutEditorView.this::showPanel);
        }

        /** Fills the board without distorting the picture. */
        private void drawBackground(Canvas canvas) {
            canvas.drawColor(0xFF1B2027);
            if (background != null) {
                float scale = Math.max((float) getWidth() / background.getWidth(), (float) getHeight() / background.getHeight());
                float width = background.getWidth() * scale, height = background.getHeight() * scale;
                RectF place = new RectF(0, 0, width, height);
                place.offset((getWidth() - width) / 2, (getHeight() - height) / 2);
                canvas.drawBitmap(background, null, place, picture);
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            boolean peeking = isPeeking();
            if (ownScreen) {
                drawBackground(canvas);
            }
            if (!peeking) {
                canvas.drawColor(0x66000000);
            }
            List<TouchElement> elements = layout.visible(menuPage);
            for (int pass = 0; pass < 2; pass++) {
                for (TouchElement e : elements) {
                    if (e.isStick() == (pass == 0)) {
                        // Nearly invisible controls still have to be found here
                        float alpha = Math.max(peeking ? 0 : 0.35f, layout.opacity * e.opacity);
                        if (e.isStick() && e.floating && !peeking) {
                            drawArea(canvas, e);
                        }
                        renderer.draw(canvas, layout, e, geometry, null, alpha);
                    }
                }
            }
            if (peeking) {
                return;
            }
            for (TouchElement e : selection) {
                drawSelection(canvas, e);
            }
            line.setColor(Ui.ACCENT);
            line.setPathEffect(null);
            line.setStrokeWidth(ui.dp(1));
            if (guideX != null) {
                canvas.drawLine(guideX, 0, guideX, getHeight(), line);
            }
            if (guideY != null) {
                canvas.drawLine(0, guideY, getWidth(), guideY, line);
            }
        }

        private RectF bounds(TouchElement e) {
            float left = geometry.left(e), top = geometry.top(e);
            return new RectF(left, top, left + geometry.width(e), top + geometry.height(e));
        }

        /** The area in which a floating stick can be used. */
        private void drawArea(Canvas canvas, TouchElement e) {
            line.setColor(0x80FFFFFF);
            line.setStrokeWidth(ui.dp(1.2f));
            line.setPathEffect(new DashPathEffect(new float[]{ui.dp(7), ui.dp(6)}, 0));
            canvas.drawRoundRect(bounds(e), ui.dp(14), ui.dp(14), line);
        }

        private void drawSelection(Canvas canvas, TouchElement e) {
            RectF box = bounds(e);
            box.inset(-ui.dp(4), -ui.dp(4));
            line.setPathEffect(null);
            line.setColor(Ui.ACCENT);
            line.setStrokeWidth(ui.dp(2));
            canvas.drawRoundRect(box, ui.dp(10), ui.dp(10), line);
            if (selection.size() == 1) {
                float[] handle = handle(e);
                float radius = Math.max(ui.dp(6), Math.min(ui.dp(10), 0.3f * Math.min(geometry.width(e), geometry.height(e))));
                fill.setColor(Ui.ACCENT);
                canvas.drawCircle(handle[0], handle[1], radius, fill);
                renderer.drawGlyph(canvas, ui.icons.glyph("glyph:arrow-expand-all"), handle[0], handle[1], radius * 1.3f,
                        Ui.ON_ACCENT, 1);
            }
        }

        /** The handle for resizing, at the corner that is closest to the middle of the screen. */
        private float[] handle(TouchElement e) {
            RectF box = bounds(e);
            float gap = ui.dp(4), inset = ui.dp(12);
            float x = box.centerX() > getWidth() / 2f ? box.left - gap : box.right + gap;
            float y = box.centerY() > getHeight() / 2f ? box.top - gap : box.bottom + gap;
            return new float[]{Math.max(inset, Math.min(getWidth() - inset, x)),
                    Math.max(inset, Math.min(getHeight() - inset, y))};
        }

        /** All controls at a point, the topmost first and buttons before sticks. */
        private List<TouchElement> at(float x, float y, float slop) {
            List<TouchElement> found = new ArrayList<>();
            List<TouchElement> elements = layout.visible(menuPage);
            for (int pass = 0; pass < 2; pass++) {
                for (int i = elements.size() - 1; i >= 0; i--) {
                    TouchElement e = elements.get(i);
                    if (e.isStick() == (pass == 1) && geometry.contains(e, x, y, slop)) {
                        found.add(e);
                    }
                }
            }
            return found;
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouchEvent(MotionEvent event) {
            float x = event.getX(), y = event.getY();
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    down(x, y);
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                    if (event.getPointerCount() == 2 && !selection.isEmpty()) {
                        mode = Mode.PINCH;
                        guideX = guideY = null;
                        startDistance = Math.max(1, distance(event));
                        remember();
                        setPanelsVisible(false);
                    }
                    break;
                case MotionEvent.ACTION_MOVE:
                    move(event, x, y);
                    break;
                case MotionEvent.ACTION_CANCEL:
                    if (mode == Mode.TAP) {
                        mode = Mode.NONE;
                    }
                    finish();
                    break;
                case MotionEvent.ACTION_UP:
                    finish();
                    break;
                default:
                    break;
            }
            invalidate();
            return true;
        }

        private void down(float x, float y) {
            endPeek();
            downX = x;
            downY = y;
            mode = Mode.TAP;
            grabbed = null;
            if (selection.size() == 1) {
                TouchElement e = selection.get(0);
                float[] handle = handle(e);
                // On a small control most of the space has to remain for moving it
                double reach = Math.min(ui.dp(22), 0.6 * Math.hypot(geometry.centerX(e) - handle[0], geometry.centerY(e) - handle[1]));
                if (Math.hypot(x - handle[0], y - handle[1]) < reach) {
                    mode = Mode.RESIZE;
                    remember();
                    return;
                }
            }
            List<TouchElement> found = at(x, y, 0);
            if (found.isEmpty()) {
                found = at(x, y, ui.dp(8));
            }
            for (TouchElement e : found) {
                if (selection.contains(e)) {
                    grabbed = e; // dragging moves what is selected, even if it lies below something else
                    break;
                }
            }
            grabbedWasSelected = grabbed != null;
            if (grabbed == null && !found.isEmpty()) {
                grabbed = found.get(0);
            }
        }

        private void remember() {
            startCenters = new float[selection.size()][];
            startSizes = new float[selection.size()][];
            for (int i = 0; i < selection.size(); i++) {
                TouchElement e = selection.get(i);
                startCenters[i] = new float[]{geometry.centerX(e), geometry.centerY(e)};
                startSizes[i] = new float[]{e.w, e.h};
            }
        }

        private void move(MotionEvent event, float x, float y) {
            if (mode == Mode.PINCH) {
                if (event.getPointerCount() > 1) {
                    float factor = distance(event) / startDistance;
                    for (int i = 0; i < selection.size(); i++) {
                        resize(i, startSizes[i][0] * factor, startSizes[i][1] * factor);
                    }
                }
                return;
            }
            if (mode == Mode.RESIZE) {
                setPanelsVisible(false);
                TouchElement e = selection.get(0);
                float w = 2 * Math.abs(x - startCenters[0][0]) / geometry.unit;
                float h = 2 * Math.abs(y - startCenters[0][1]) / geometry.unit;
                if (isUniform(e)) {
                    w = h = Math.max(w, h);
                }
                resize(0, w, h);
                return;
            }
            if (mode == Mode.TAP && grabbed != null && Math.hypot(x - downX, y - downY) > touchSlop) {
                if (!grabbedWasSelected) {
                    if (!selectingSeveral) {
                        selection.clear();
                    }
                    selection.add(grabbed);
                    showingLayoutSettings = false;
                }
                remember();
                setPanelsVisible(false);
                mode = Mode.MOVE;
            }
            if (mode == Mode.MOVE) {
                moveSelection(x - downX, y - downY);
            }
        }

        private void resize(int index, float w, float h) {
            TouchElement e = selection.get(index);
            e.w = Math.max(TouchElement.MIN_SIZE, Math.min(TouchElement.MAX_SIZE, w));
            e.h = Math.max(TouchElement.MIN_SIZE, Math.min(1, h));
            if (isUniform(e)) {
                e.w = e.h = Math.min(0.6f, Math.min(e.w, e.h));
            }
            geometry.place(e, startCenters[index][0], startCenters[index][1]);
        }

        /** Moves the selected controls and aligns the grabbed one with others that are close to a line. */
        private void moveSelection(float dx, float dy) {
            int index = selection.indexOf(grabbed);
            float x = startCenters[index][0] + dx, y = startCenters[index][1] + dy;
            guideX = snap(x, true);
            guideY = snap(y, false);
            if (guideX != null) {
                dx += guideX - x;
            }
            if (guideY != null) {
                dy += guideY - y;
            }
            for (int i = 0; i < selection.size(); i++) {
                geometry.place(selection.get(i), startCenters[i][0] + dx, startCenters[i][1] + dy);
            }
        }

        private Float snap(float position, boolean horizontal) {
            float best = Math.min(ui.dp(4), 0.012f * geometry.unit);
            Float result = null;
            float middle = (horizontal ? getWidth() : getHeight()) / 2f;
            if (Math.abs(position - middle) < best) {
                best = Math.abs(position - middle);
                result = middle;
            }
            for (TouchElement e : layout.visible(menuPage)) {
                if (selection.contains(e) || (e.isStick() && e.floating)) {
                    continue;
                }
                float candidate = horizontal ? geometry.centerX(e) : geometry.centerY(e);
                if (Math.abs(position - candidate) < best) {
                    best = Math.abs(position - candidate);
                    result = candidate;
                }
            }
            return result;
        }

        private void finish() {
            guideX = guideY = null;
            if (mode == Mode.TAP) {
                tap();
            } else if (mode != Mode.NONE) {
                changed();
                showPanel();
            }
            mode = Mode.NONE;
        }

        private void tap() {
            if (grabbed == null) {
                if (!selectingSeveral) {
                    select(null);
                }
            } else if (selectingSeveral) {
                showingLayoutSettings = false;
                if (!selection.remove(grabbed)) {
                    selection.add(grabbed);
                }
                showPanel();
            } else {
                // Tapping again selects the next control below
                List<TouchElement> found = at(downX, downY, 0);
                int position = found.indexOf(grabbed);
                select(selection.size() == 1 && grabbedWasSelected && position >= 0
                        ? found.get((position + 1) % found.size()) : grabbed);
            }
        }

        private float distance(MotionEvent event) {
            return (float) Math.hypot(event.getX(0) - event.getX(1), event.getY(0) - event.getY(1));
        }
    }
}
