package com.limelight.ai;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.limelight.R;
import com.limelight.touchlayout.FlowLayout;
import com.limelight.touchlayout.Ui;
import com.limelight.utils.Messages;
import com.limelight.utils.UiHelper;

import java.util.ArrayList;
import java.util.List;

/** The dialog for choosing what draws icons. It is used in the settings as well as on top of a stream. */
public final class PainterEditor {
    private static final String SAMPLE = "a blazing fireball";

    private final Context context;
    private final Ui ui;
    private final List<Provider> providers = new ArrayList<>();
    private final FlowLayout services;
    private final LinearLayout details;
    private final EditText model;
    private final TextView result;
    private final FrameLayout sample;
    private final AlertDialog dialog;
    private final Work work = new Work();
    private boolean painting;
    /** Null if the model of the conversation draws. */
    @Nullable
    private Provider selected;

    /** @param onClosed is called whether or not something was changed */
    public static PainterEditor show(Context context, Runnable onClosed) {
        return new PainterEditor(context, onClosed);
    }

    private PainterEditor(Context context, Runnable onClosed) {
        this.context = context;
        ui = new Ui(context);
        for (Provider provider : Providers.all(context)) {
            if (provider.canPaint()) {
                providers.add(provider);
            }
        }
        AlertDialog.Builder builder = ui.dialog();
        LinearLayout column = ui.column();
        column.setPadding(ui.dp(22), ui.dp(10), ui.dp(22), ui.dp(8));
        ui.add(column, note(R.string.ai_painter_note, Ui.MUTED), 0);
        services = ui.flow();
        ui.add(column, services, 12);
        ui.add(column, note(providers.isEmpty() ? R.string.ai_painter_no_service : R.string.ai_painter_other_service, Ui.MUTED), 10);

        details = ui.column();
        ui.add(details, ui.text(context.getString(R.string.ai_model), 13, Ui.MUTED), 14);
        LinearLayout row = ui.row();
        model = new EditText(builder.getContext());
        model.setTextSize(15);
        model.setSingleLine();
        model.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        model.setImeOptions(EditorInfo.IME_FLAG_NO_FULLSCREEN);
        model.setContentDescription(context.getString(R.string.ai_model));
        ui.addToRow(row, model, 1);
        ui.addToRow(row, ui.button(R.string.ai_choose_model, false, this::chooseModel), 0);
        ui.add(details, row, 2);
        LinearLayout actions = ui.row();
        ui.addToRow(actions, ui.button(R.string.ai_painter_try, false, this::paintSample), 0);
        ui.add(details, actions, 10);
        result = ui.text("", 13, Ui.TEXT);
        result.setLineSpacing(0, 1.15f);
        result.setTextIsSelectable(true);
        ui.add(details, result, 10);
        sample = new FrameLayout(context);
        ui.add(details, sample, 10);
        ui.add(column, details, 0);

        ScrollView scroll = new ScrollView(context);
        scroll.addView(column);
        dialog = builder.setTitle(R.string.ai_painter).setView(scroll).setPositiveButton(R.string.ai_save, null)
                .setNegativeButton(android.R.string.cancel, null).create();
        dialog.setCanceledOnTouchOutside(false);
        dialog.setOnDismissListener(d -> {
            work.cancel();
            onClosed.run();
        });
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        }
        dialog.show();
        UiHelper.keepInputVisible(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> save());

        Provider painter = Providers.painter(context);
        select(painter == null ? null : find(painter.id), painter == null ? "" : painter.model);
    }

    public void dismiss() {
        dialog.dismiss();
    }

    private TextView note(int text, int color) {
        TextView view = ui.text(context.getString(text), 13, color);
        view.setLineSpacing(0, 1.2f);
        return view;
    }

    @Nullable
    private Provider find(String id) {
        for (Provider provider : providers) {
            if (provider.id.equals(id)) {
                return provider;
            }
        }
        return null;
    }

    private void select(@Nullable Provider provider, String modelName) {
        work.cancel();
        painting = false;
        selected = provider;
        services.removeAllViews();
        services.addView(ui.chip(context.getString(R.string.ai_painter_follow), provider == null, () -> select(null, "")));
        for (Provider candidate : providers) {
            services.addView(ui.chip(candidate.name, candidate == provider, () -> {
                if (candidate != selected) {
                    select(candidate, "");
                    chooseModel();
                }
            }));
        }
        details.setVisibility(provider == null ? View.GONE : View.VISIBLE);
        model.setText(modelName);
        show("", false);
    }

    private void show(String text, boolean failure) {
        result.setText(text);
        result.setTextColor(failure ? Ui.DANGER : Ui.TEXT);
        result.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
        sample.removeAllViews();
    }

    /** What is in the fields. */
    private Provider entered() {
        Provider entered = selected.copy();
        entered.model = model.getText().toString().trim();
        return entered;
    }

    private void chooseModel() {
        if (painting) {
            return; // the picture has to be paid for
        }
        show(context.getString(R.string.ai_loading_models), false);
        work.start(Providers.connect(context, selected), AiClient::pictureModels, models -> {
            show("", false);
            if (models.size() == 1) {
                model.setText(models.get(0));
                return;
            }
            AlertDialog[] chooser = new AlertDialog[1];
            AlertDialog.Builder builder = ui.dialog();
            chooser[0] = builder.setTitle(R.string.ai_model).setView(ModelList.create(builder.getContext(), models, name -> {
                model.setText(name);
                chooser[0].dismiss();
            })).setNegativeButton(android.R.string.cancel, null).show();
            UiHelper.keepInputVisible(chooser[0]);
        }, failure -> show(Messages.of(context, failure), true));
    }

    private void paintSample() {
        if (painting) {
            return;
        }
        if (entered().model.isEmpty()) {
            show(context.getString(R.string.ai_no_model), true);
            return;
        }
        show(context.getString(R.string.ai_drawing), false);
        painting = true;
        work.start(Providers.connect(context, entered()), client -> Painter.paint(client, SAMPLE), picture -> {
            painting = false;
            show("", false);
            showSample(picture);
        }, failure -> {
            painting = false;
            show(Messages.of(context, failure), true);
        });
    }

    private void showSample(Bitmap picture) {
        sample.addView(ui.picture(picture, 96, false));
        sample.post(() -> sample.requestRectangleOnScreen(new android.graphics.Rect(0, 0, sample.getWidth(), sample.getHeight())));
    }

    private void save() {
        if (selected != null && entered().model.isEmpty()) {
            show(context.getString(R.string.ai_no_model), true);
            return;
        }
        Providers.setPainter(context, selected == null ? null : entered());
        dialog.dismiss();
    }
}
