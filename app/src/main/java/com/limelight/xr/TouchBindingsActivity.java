package com.limelight.xr;

import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;

import com.limelight.R;
import com.limelight.touchlayout.Output;
import com.limelight.touchlayout.OutputPicker;
import com.limelight.touchlayout.Ui;
import com.limelight.ui.LocalizedActivity;
import com.limelight.utils.UiHelper;

import java.util.Collections;
import java.util.List;

/** Lets the user choose what the buttons of the Touch controllers do. */
public class TouchBindingsActivity extends LocalizedActivity {
    private Ui ui;
    private TouchBindings bindings;
    private FrameLayout root;
    private ScrollView list;
    private View picker;
    private final OnBackPressedCallback closePicker = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            closePicker();
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new Ui(this);
        bindings = TouchBindings.load(this);
        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.PANEL);
        list = new ScrollView(this);
        root.addView(list);
        setContentView(root);
        UiHelper.notifyNewRootView(this);
        getOnBackPressedDispatcher().addCallback(this, closePicker);
        refresh();
    }

    private void refresh() {
        LinearLayout column = ui.column();
        column.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(16));
        LinearLayout header = ui.row();
        ui.addToRow(header, ui.iconButton("chevron-left", R.string.touch_close, this::finish), 0);
        TextView title = ui.heading(getString(R.string.title_headset_buttons));
        title.setTextSize(20);
        ui.addToRow(header, title, 1);
        if (bindings.isChanged()) {
            ui.addToRow(header, ui.button(R.string.headset_reset, false, this::confirmReset), 0);
        }
        ui.add(column, header, 0);
        ui.add(column, ui.text(getString(R.string.headset_buttons_hint), 13, Ui.MUTED), 8);

        LinearLayout names = ui.row();
        ui.addToRow(names, ui.text("", 13, Ui.MUTED), 1);
        ui.addToRow(names, ui.text(getString(R.string.headset_alone), 13, Ui.MUTED), 1);
        ui.addToRow(names, ui.text(getString(R.string.headset_with_grip), 13, Ui.MUTED), 1);
        ui.add(column, names, 12);
        for (TouchControl control : TouchControl.values()) {
            LinearLayout row = ui.row();
            ui.addToRow(row, ui.text(control.label(this), 15, Ui.TEXT), 1);
            ui.addToRow(row, button(control, false), 1);
            ui.addToRow(row, button(control, true), 1);
            ui.add(column, row, 6);
        }
        list.removeAllViews();
        list.addView(column);
    }

    private TextView button(TouchControl control, boolean grip) {
        List<Output> outputs = bindings.get(control, grip);
        TextView button = ui.chip(outputs.isEmpty() ? "–" : OutputPicker.describe(this, outputs), false,
                () -> openPicker(control, grip));
        button.setContentDescription(name(control, grip) + ": " + button.getText());
        return button;
    }

    private String name(TouchControl control, boolean grip) {
        return grip ? getString(R.string.headset_grip_and, control.label(this)) : control.label(this);
    }

    private void openPicker(TouchControl control, boolean grip) {
        if (picker != null) { // two taps at the same time
            return;
        }
        // The other functions belong to controls on a touchscreen
        List<Output> functions = Collections.singletonList(Output.parse(Output.APP_GAME_MENU));
        picker = new OutputPicker(ui, name(control, grip), false, bindings.get(control, grip), functions,
                new OutputPicker.Listener() {
                    @Override
                    public void onPicked(List<List<Output>> buttons) {
                        bindings.set(control, grip, buttons.get(0));
                        closePicker();
                        refresh();
                    }

                    @Override
                    public void onStick(boolean right) {
                    }

                    @Override
                    public void onClose() {
                        closePicker();
                    }
                });
        root.addView(picker);
        list.setVisibility(View.INVISIBLE); // so that nothing behind the picker can be selected
        closePicker.setEnabled(true);
    }

    private void closePicker() {
        root.removeView(picker);
        picker = null;
        list.setVisibility(View.VISIBLE);
        closePicker.setEnabled(false);
    }

    private void confirmReset() {
        ui.confirm(getString(R.string.headset_reset_confirm), R.string.headset_reset, () -> {
            bindings.reset();
            refresh();
        });
    }
}
