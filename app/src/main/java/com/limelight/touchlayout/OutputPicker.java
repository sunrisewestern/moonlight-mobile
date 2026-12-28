package com.limelight.touchlayout;

import android.content.Context;
import android.text.TextUtils;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.limelight.R;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Lets the user choose what a button sends: a single key, a combination or several buttons at once. */
public final class OutputPicker extends LinearLayout {
    public interface Listener {
        /** Each inner list is one button. */
        void onPicked(List<List<Output>> buttons);

        void onStick(boolean right);

        void onClose();
    }

    private final Ui ui;
    private final boolean adding;
    private final List<Output> functions;
    private final Listener listener;
    private final Set<Output> selected = new LinkedHashSet<>();
    private final Map<Output, TextView> chips = new LinkedHashMap<>();
    private final LinearLayout content;
    private final TextView summary;
    private final TextView combine;
    private final TextView separate;

    /** Without {@code adding} it edits the outputs of an existing button. */
    OutputPicker(Ui ui, int title, boolean adding, List<Output> initial, Listener listener) {
        this(ui, ui.context.getString(title), adding, initial, Output.ofKind(Output.Kind.APP), listener);
    }

    /** With only these functions of the app. */
    public OutputPicker(Ui ui, CharSequence title, boolean adding, List<Output> initial, List<Output> functions, Listener listener) {
        super(ui.context);
        this.ui = ui;
        this.adding = adding;
        this.functions = functions;
        this.listener = listener;
        selected.addAll(initial);
        setOrientation(VERTICAL);
        setBackground(ui.shape(Ui.PANEL, 16));
        setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
        setClickable(true);

        LinearLayout header = ui.row();
        ui.addToRow(header, ui.heading(title), 1);
        ui.addToRow(header, ui.iconButton("close", R.string.touch_close, listener::onClose), 0);
        ui.add(this, header, 0);

        int[] tabs = {R.string.touch_tab_gamepad, R.string.touch_tab_keyboard, R.string.touch_tab_mouse,
                R.string.touch_tab_functions};
        LinearLayout tabRow = ui.row();
        for (int i = 0; i < tabs.length; i++) {
            final int index = i;
            ui.addToRow(tabRow, ui.chip(ui.context.getString(tabs[i]), i == 0, () -> {
                for (int j = 0; j < tabRow.getChildCount(); j++) {
                    ui.select((TextView) tabRow.getChildAt(j), j == index);
                }
                showTab(index);
            }), 0);
        }
        ui.add(this, tabRow, 8);

        content = ui.column();
        content.setPadding(0, 0, ui.dp(4), ui.dp(8));
        ScrollView scroll = new ScrollView(ui.context);
        scroll.addView(content);
        LayoutParams params = new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1);
        params.topMargin = ui.dp(8);
        addView(scroll, params);

        LinearLayout footer = ui.row();
        summary = ui.text("", 13, Ui.MUTED);
        summary.setMaxLines(2);
        summary.setEllipsize(TextUtils.TruncateAt.END);
        ui.addToRow(footer, summary, 1);
        separate = ui.button("", false, () -> {
            List<List<Output>> buttons = new ArrayList<>();
            for (Output output : selected) {
                buttons.add(Collections.singletonList(output));
            }
            listener.onPicked(buttons);
        });
        combine = ui.button("", true, () -> listener.onPicked(Collections.singletonList(new ArrayList<>(selected))));
        ui.addToRow(footer, separate, 0);
        ui.addToRow(footer, combine, 0);
        ui.add(this, footer, 8);

        showTab(0);
        updateFooter();
    }

    private void showTab(int index) {
        content.removeAllViews();
        chips.clear();
        switch (index) {
            case 0:
                if (adding) {
                    addShortcuts();
                }
                List<Output> buttons = Output.ofKind(Output.Kind.PAD_BUTTON, Output.Kind.PAD_TRIGGER);
                section(R.string.touch_group_buttons, buttons.subList(0, 16));
                section(R.string.touch_group_stick_directions, Output.ofKind(Output.Kind.PAD_STICK));
                section(R.string.touch_group_more, buttons.subList(16, buttons.size()));
                break;
            case 1:
                section(R.string.touch_tab_keyboard, Output.ofKind(Output.Kind.KEY));
                break;
            case 2:
                section(R.string.touch_tab_mouse, Output.ofKind(Output.Kind.MOUSE, Output.Kind.WHEEL));
                break;
            default:
                section(R.string.touch_tab_functions, functions);
                break;
        }
    }

    /** Whole groups of controls. Their buttons are independent of each other as well. */
    private void addShortcuts() {
        FlowLayout flow = ui.flow();
        flow.addView(ui.chip(ui.context.getString(R.string.touch_add_left_stick), false, () -> listener.onStick(false)));
        flow.addView(ui.chip(ui.context.getString(R.string.touch_add_right_stick), false, () -> listener.onStick(true)));
        flow.addView(ui.chip(ui.context.getString(R.string.touch_add_dpad), false,
                () -> pickSeparately("pad:up", "pad:down", "pad:left", "pad:right")));
        flow.addView(ui.chip(ui.context.getString(R.string.touch_add_face_buttons), false,
                () -> pickSeparately("pad:y", "pad:a", "pad:x", "pad:b")));
        ui.add(content, ui.label(R.string.touch_group_quick), 0);
        ui.add(content, flow, 6);
        ui.add(content, ui.hint(R.string.touch_add_hint), 6);
    }

    private void pickSeparately(String... codes) {
        List<List<Output>> buttons = new ArrayList<>();
        for (String code : codes) {
            buttons.add(Collections.singletonList(Output.parse(code)));
        }
        listener.onPicked(buttons);
    }

    private void section(int title, List<Output> outputs) {
        ui.add(content, ui.label(title), content.getChildCount() == 0 ? 0 : 12);
        FlowLayout flow = ui.flow();
        for (Output output : outputs) {
            TextView chip = ui.chip(nameOf(ui.context, output), selected.contains(output), () -> {
                if (!selected.remove(output)) {
                    selected.add(output);
                }
                ui.select(chips.get(output), selected.contains(output));
                updateFooter();
            });
            chips.put(output, chip);
            flow.addView(chip);
        }
        ui.add(content, flow, 6);
    }

    private void updateFooter() {
        int count = selected.size();
        summary.setText(count == 0 ? ui.context.getString(R.string.touch_nothing_selected)
                : describe(ui.context, new ArrayList<>(selected)));
        separate.setVisibility(adding && count > 1 ? View.VISIBLE : View.GONE);
        separate.setText(ui.context.getString(R.string.touch_add_separately, count));
        combine.setText(adding ? count > 1 ? R.string.touch_add_combined : R.string.touch_add : android.R.string.ok);
        boolean possible = !adding || count > 0;
        combine.setEnabled(possible);
        combine.setAlpha(possible ? 1 : 0.4f);
    }

    /** All outputs in the order in which they are pressed. */
    public static String describe(Context context, List<Output> outputs) {
        List<Output> sorted = new ArrayList<>(outputs);
        Output.sortForChord(sorted);
        List<String> names = new ArrayList<>();
        for (Output output : sorted) {
            names.add(nameOf(context, output));
        }
        return TextUtils.join(" + ", names);
    }

    static String nameOf(Context context, Output output) {
        switch (output.code) {
            case Output.APP_MENU_PAGE: return context.getString(R.string.touch_function_menu_page);
            case Output.APP_PANEL: return context.getString(R.string.touch_function_panel);
            case Output.APP_KEYBOARD: return context.getString(R.string.touch_function_keyboard);
            case Output.APP_GAME_MENU: return context.getString(R.string.touch_function_game_menu);
            case Output.APP_NEXT_LAYOUT: return context.getString(R.string.touch_function_next_layout);
            case Output.APP_HIDE: return context.getString(R.string.touch_function_hide);
            case Output.APP_PEEK: return context.getString(R.string.touch_function_peek);
            case "mouse:left": return context.getString(R.string.touch_mouse_left);
            case "mouse:right": return context.getString(R.string.touch_mouse_right);
            case "mouse:middle": return context.getString(R.string.touch_mouse_middle);
            case "mouse:x1": return context.getString(R.string.touch_mouse_back);
            case "mouse:x2": return context.getString(R.string.touch_mouse_forward);
            case "wheel:up": return context.getString(R.string.touch_wheel_up);
            case "wheel:down": return context.getString(R.string.touch_wheel_down);
            default: return output.name;
        }
    }
}
