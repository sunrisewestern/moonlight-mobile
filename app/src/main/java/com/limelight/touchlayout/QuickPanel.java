package com.limelight.touchlayout;

import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import com.limelight.R;

import java.util.Locale;

/** A panel on top of the stream for switching between characters and games. */
final class QuickPanel extends FrameLayout {
    interface Listener {
        void onSelect(TouchLayout layout);

        void onEdit();

        void onAssistant();

        void onMenuPage(boolean show);

        /** One of the app functions that buttons can have as well. */
        void onAction(String code);

        /** The controls are more or less opaque now. */
        void onOpacity();

        void onClose();
    }

    private final Ui ui;
    private final LayoutStore store;
    private final TouchLayout current;
    private final Listener listener;

    QuickPanel(Ui ui, LayoutStore store, TouchLayout current, boolean menuPage, String appName, Listener listener) {
        super(ui.context);
        this.ui = ui;
        this.store = store;
        this.current = current;
        this.listener = listener;
        setBackgroundColor(0x73000000);
        setOnClickListener(v -> listener.onClose());

        LinearLayout panel = ui.column();
        panel.setBackground(ui.shape(Ui.PANEL, 16));
        panel.setClickable(true);
        LinearLayout header = ui.row();
        header.setPadding(ui.dp(14), ui.dp(10), ui.dp(10), ui.dp(8));
        ui.addToRow(header, ui.heading(ui.context.getString(R.string.touch_layouts)), 1);
        ui.addToRow(header, ui.iconButton("close", R.string.touch_close, listener::onClose), 0);
        ui.add(panel, header, 0);

        LinearLayout content = ui.column();
        content.setPadding(ui.dp(14), 0, ui.dp(14), ui.dp(14));
        for (TouchGame game : store.library().games) {
            if (!game.layouts.isEmpty()) {
                addGame(content, game);
            }
        }
        LinearLayout create = ui.row();
        ui.addToRow(create, ui.button(R.string.touch_new_character, false, this::createCharacter), 1);
        ui.addToRow(create, ui.button(R.string.touch_new_game, false, () -> createGame(appName)), 1);
        ui.add(content, create, 12);

        LinearLayout change = ui.row();
        ui.addToRow(change, ui.button(R.string.touch_edit_layout, true, listener::onEdit), 1);
        ui.addToRow(change, ui.button(R.string.ai_assistant, false, listener::onAssistant), 1);
        ui.add(content, change, 16);
        ui.add(content, ui.choice(R.string.touch_page, new int[]{R.string.touch_page_combat, R.string.touch_page_menu},
                menuPage ? 1 : 0, index -> listener.onMenuPage(index == 1)), 14);
        Peek peek = new Peek(ui, this, true, () -> {
        });
        peek.add(content, ui.slider(R.string.touch_opacity_all, 0.05f, 1, 0.05f, current.opacity,
                value -> String.format(Locale.ROOT, "%.0f%%", value * 100), value -> {
                    current.opacity = value;
                    listener.onOpacity();
                }, store::save, peek), 12);
        FlowLayout actions = ui.flow();
        actions.addView(ui.button(R.string.touch_function_keyboard, false, () -> listener.onAction(Output.APP_KEYBOARD)));
        actions.addView(ui.button(R.string.touch_function_hide, false, () -> listener.onAction(Output.APP_HIDE)));
        actions.addView(ui.button(R.string.touch_function_game_menu, false, () -> listener.onAction(Output.APP_GAME_MENU)));
        ui.add(content, actions, 14);

        ScrollView scroll = new ScrollView(ui.context);
        scroll.addView(content);
        panel.addView(scroll, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
        LayoutParams params = new LayoutParams(ui.dp(330), LayoutParams.MATCH_PARENT, Gravity.START);
        params.setMargins(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8));
        addView(panel, params);
    }

    private void addGame(LinearLayout content, TouchGame game) {
        ui.add(content, ui.text(game.name, 12.5f, Ui.MUTED), content.getChildCount() == 0 ? 0 : 12);
        FlowLayout flow = ui.flow();
        for (TouchLayout layout : game.layouts) {
            View chip = ui.chip(layout.name, layout == current, () -> listener.onSelect(layout));
            flow.addView(chip);
        }
        ui.add(content, flow, 6);
    }

    /** A new character starts with a copy of the current layout. */
    private void createCharacter() {
        TouchGame game = store.library().gameOf(current.id);
        String suggestion = LayoutStore.uniqueName(game, ui.context.getString(R.string.touch_character));
        ui.prompt(R.string.touch_new_character, suggestion, 40, name -> {
            if (!name.isEmpty()) {
                TouchLayout layout = LayoutStore.duplicate(current, LayoutStore.uniqueName(game, name));
                game.layouts.add(layout);
                listener.onSelect(layout);
            }
        });
    }

    private void createGame(String appName) {
        ui.prompt(R.string.touch_new_game, appName == null ? "" : appName, 40, name -> {
            if (!name.isEmpty()) {
                ui.checkNewGame(store, name,
                        game -> listener.onSelect(store.addLayout(game, LayoutPresets.Template.gamepad)),
                        () -> listener.onSelect(store.createGame(name, LayoutPresets.Template.gamepad).layouts.get(0)));
            }
        });
    }
}
