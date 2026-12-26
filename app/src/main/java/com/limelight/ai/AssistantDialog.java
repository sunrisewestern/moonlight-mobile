package com.limelight.ai;

import android.Manifest;
import android.app.Activity;
import android.app.Application;
import android.app.Dialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.limelight.R;
import com.limelight.touchlayout.FlowLayout;
import com.limelight.touchlayout.LayoutEditorActivity;
import com.limelight.touchlayout.LayoutStore;
import com.limelight.touchlayout.TouchGame;
import com.limelight.touchlayout.TouchLayout;
import com.limelight.touchlayout.Ui;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The window for talking to the assistant. It is a dialog so that it can be used on top of a stream, which
 * would end if another activity was opened.
 */
public final class AssistantDialog {
    /** Where the assistant was opened. */
    public static class Host {
        /** Whether there is a picture of the game. */
        public boolean canCapture() {
            return false;
        }

        /** Provides a picture of the game or null. */
        public void capture(Ui.OnValue<Bitmap> onCaptured) {
        }

        public boolean isStreaming() {
            return false;
        }

        /** The IDs of the elements that are selected in the editor. */
        public Set<String> selected() {
            return Collections.emptySet();
        }

        /**
         * A layout was changed.
         *
         * @param layout  the layout or null if a new one is gone again
         * @param created whether it is new
         */
        public void onLayout(@Nullable TouchLayout layout, boolean created) {
        }

        public void onClosed() {
        }
    }

    private static final int MAX_PICTURE_WIDTH = 1280;
    /** If there is less space, only the conversation and the input are shown. */
    private static final int MIN_HEIGHT_WITH_HEADER_DP = 260;
    private static final Pattern MARKS = Pattern.compile("\\*\\*(.+?)\\*\\*|(?m)^#{1,6} +(.+)$|`([^`\n]+)`|(?m)^(\\s*)[-*] +");

    /** Once is enough until the app is started again. */
    private static boolean askedForNotifications;

    private final Activity context;
    private final Host host;
    private final Ui ui;
    private final Assistant assistant;
    private final Dialog dialog;

    private ScrollView scroll;
    private LinearLayout content;
    private FlowLayout chips;
    private EditText input;
    private TextView send;
    private ImageView pictureButton;
    private byte[] picture;
    /** The picture as it was taken. */
    private Bitmap screen;
    private int shownTurns = -1;
    /** The layout before the last new one was created. */
    private TouchLayout before;

    /** @param layout the layout that the user is looking at, or null to keep the last one */
    public static AssistantDialog show(Activity activity, @Nullable TouchLayout layout, Host host) {
        return new AssistantDialog(activity, layout, host);
    }

    /** Prepares a question that the user only has to complete. */
    public AssistantDialog draft(String text) {
        input.setText(text);
        input.setSelection(input.length());
        input.requestFocus();
        return this;
    }

    /** For views of an activity. */
    public static AssistantDialog show(Context context, @Nullable TouchLayout layout, Host host) {
        Context activity = context;
        while (!(activity instanceof Activity) && activity instanceof ContextWrapper) {
            activity = ((ContextWrapper) activity).getBaseContext();
        }
        return show((Activity) activity, layout, host);
    }

    private AssistantDialog(Activity activity, @Nullable TouchLayout layout, Host host) {
        this.context = activity;
        this.host = host;
        ui = new Ui(activity);
        assistant = Assistant.get(activity);
        if (layout != null) {
            assistant.setLayout(layout);
        }
        dialog = new Dialog(activity, android.R.style.Theme_Material_NoActionBar);
        View view = createView();
        dialog.setContentView(view);
        Presence presence = new Presence();
        view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
            }

            @Override
            public void onViewDetachedFromWindow(View v) { // also if the activity is gone
                activity.getApplication().unregisterActivityLifecycleCallbacks(presence);
                assistant.setListener(null);
            }
        });
        activity.getApplication().registerActivityLifecycleCallbacks(presence);
        dialog.setOnDismissListener(d -> host.onClosed());
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(0x99000000));
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        // Keeps the bars of the system hidden on top of a stream
        int bars = activity.getWindow().getDecorView().getSystemUiVisibility() & (View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        window.getDecorView().setSystemUiVisibility(bars);
        dialog.show();
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        assistant.setListener(this::update);
        update();
    }

    public void dismiss() {
        dialog.dismiss();
    }

    /** Notices when the user leaves the app or comes back while the window is open. */
    private final class Presence implements Application.ActivityLifecycleCallbacks {
        @Override
        public void onActivityStarted(@NonNull Activity activity) {
            if (activity == context) {
                assistant.setVisible(true);
            }
        }

        @Override
        public void onActivityStopped(@NonNull Activity activity) {
            if (activity == context) {
                assistant.setVisible(false);
            }
        }

        @Override
        public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle state) {
        }

        @Override
        public void onActivityResumed(@NonNull Activity activity) {
        }

        @Override
        public void onActivityPaused(@NonNull Activity activity) {
        }

        @Override
        public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle state) {
        }

        @Override
        public void onActivityDestroyed(@NonNull Activity activity) {
        }
    }

    // Window

    private View createView() {
        LinearLayout panel = ui.column();
        panel.setBackgroundColor(Ui.PANEL);

        LinearLayout header = ui.row();
        header.setPadding(ui.dp(16), ui.dp(10), ui.dp(10), ui.dp(8));
        chips = ui.flow();
        boolean low = ui.isLow();
        ui.addToRow(header, ui.heading(context.getString(R.string.ai_assistant)), low ? 0 : 1);
        if (low) { // the keyboard leaves little space there
            ((LinearLayout.LayoutParams) ui.addToRow(header, chips, 1).getLayoutParams()).setMarginStart(ui.dp(14));
        }
        ui.addToRow(header, ui.button(R.string.ai_new_chat, false, assistant::clear), 0);
        ui.addToRow(header, ui.iconButton("close", R.string.touch_close, this::dismiss), 0);
        ui.add(panel, header, 0);
        LinearLayout subjects = ui.column();
        if (!low) {
            subjects.setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(8));
            ui.add(subjects, chips, 0);
            ui.add(panel, subjects, 0);
        }

        content = ui.column();
        content.setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(12));
        scroll = new ScrollView(context);
        scroll.addView(content);
        panel.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout bottom = ui.row();
        bottom.setGravity(Gravity.BOTTOM);
        bottom.setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(10));
        if (host.canCapture()) {
            pictureButton = ui.addToRow(bottom, ui.iconButton("image-plus", R.string.ai_attach, this::togglePicture), 0);
            ((LinearLayout.LayoutParams) pictureButton.getLayoutParams()).bottomMargin = ui.dp(2);
        }
        input = new EditText(context);
        input.setHint(R.string.ai_hint);
        input.setHintTextColor(Ui.MUTED);
        input.setTextColor(Ui.TEXT);
        input.setTextSize(15);
        input.setBackground(ui.shape(Ui.CARD, 12));
        input.setPadding(ui.dp(12), ui.dp(9), ui.dp(12), ui.dp(9));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        // A keyboard that fills a lying screen does not resize this window and would cover the input
        input.setImeOptions(EditorInfo.IME_FLAG_NO_FULLSCREEN);
        input.setMaxLines(4);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4000)});
        ui.addToRow(bottom, input, 1);
        send = ui.addToRow(bottom, ui.button(R.string.ai_send, true, this::onSend), 0);
        send.setMinHeight(ui.dp(42));
        ui.add(panel, bottom, 0);

        FrameLayout root = new FrameLayout(context) {
            @Override
            protected void onMeasure(int widthSpec, int heightSpec) {
                // The input would otherwise be pushed below the edge while the keyboard is open
                int visibility = MeasureSpec.getSize(heightSpec) < ui.dp(MIN_HEIGHT_WITH_HEADER_DP) ? GONE : VISIBLE;
                header.setVisibility(visibility);
                subjects.setVisibility(visibility);
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        int width = Math.min(ui.dp(600), context.getResources().getDisplayMetrics().widthPixels);
        root.addView(panel, new FrameLayout.LayoutParams(width == ui.dp(600) ? width : ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER_HORIZONTAL));
        return root;
    }

    private void updateChips() {
        chips.removeAllViews();
        Provider provider = Providers.current(context);
        if (provider != null) {
            chips.addView(chip(Providers.describe(provider), this::chooseProvider));
        }
        Provider painter = Providers.painter(context);
        if (painter != null) {
            chips.addView(chip(context.getString(R.string.ai_painter_in_use, painter.model), () -> PainterEditor.show(context, this::updateChips)));
        }
        TouchLayout layout = assistant.layout();
        chips.addView(chip(context.getString(R.string.ai_about_layout,
                layout == null ? context.getString(R.string.touch_nothing) : nameOf(layout)), this::chooseLayout));
    }

    private TextView chip(String text, Runnable onClick) {
        TextView chip = ui.chip(text, false, onClick);
        chip.setTextSize(12.5f);
        chip.setMaxLines(1);
        return chip;
    }

    private String nameOf(TouchLayout layout) {
        TouchGame game = LayoutStore.get(context).library().gameOf(layout.id);
        return game == null ? layout.name : game.name + " / " + layout.name;
    }

    private void chooseProvider() {
        List<Provider> providers = Providers.all(context);
        List<String> names = new ArrayList<>();
        int selected = 0;
        for (Provider provider : providers) {
            if (provider.id.equals(Providers.current(context).id)) {
                selected = names.size();
            }
            names.add(Providers.describe(provider));
        }
        ui.dialog().setTitle(R.string.ai_used_service).setSingleChoiceItems(names.toArray(new String[0]), selected, (d, which) -> {
            Providers.select(context, providers.get(which));
            updateChips();
            d.dismiss();
        }).show();
    }

    private void chooseLayout() {
        List<TouchLayout> layouts = new ArrayList<>();
        List<String> names = new ArrayList<>();
        layouts.add(null);
        names.add(context.getString(R.string.touch_nothing));
        for (TouchGame game : LayoutStore.get(context).library().games) {
            for (TouchLayout layout : game.layouts) {
                layouts.add(layout);
                names.add(nameOf(layout));
            }
        }
        ui.dialog().setTitle(R.string.ai_choose_layout).setSingleChoiceItems(names.toArray(new String[0]),
                Math.max(0, layouts.indexOf(assistant.layout())), (d, which) -> {
                    assistant.setLayout(layouts.get(which));
                    updateChips();
                    d.dismiss();
                }).show();
    }

    // Asking

    private void onSend() {
        if (assistant.isRunning()) {
            assistant.stop();
        } else if (!input.getText().toString().trim().isEmpty()) {
            ask(input.getText().toString().trim());
        }
    }

    private void ask(String question) {
        Provider provider = Providers.current(context);
        if (provider == null) {
            Toast.makeText(context, R.string.ai_no_service, Toast.LENGTH_LONG).show();
            return;
        }
        if (provider.model.isEmpty()) {
            Toast.makeText(context, R.string.ai_no_model, Toast.LENGTH_LONG).show();
            return;
        }
        byte[] sent = picture;
        Bitmap full = screen;
        picture = null;
        screen = null;
        updatePictureButton();
        input.setText("");
        assistant.ask(context, provider, question, sent, full, host.selected());
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
        askForNotifications();
    }

    /** They tell the user about an answer that comes after leaving the app. A question from Android would disturb a stream. */
    private void askForNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !askedForNotifications && !host.isStreaming()
                && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && !context.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) { // already refused
            askedForNotifications = true;
            ActivityCompat.requestPermissions(context, new String[]{Manifest.permission.POST_NOTIFICATIONS}, 0);
        }
    }

    private void togglePicture() {
        if (picture != null) {
            picture = null;
            screen = null;
            updatePictureButton();
            return;
        }
        host.capture(bitmap -> {
            if (bitmap == null) {
                Toast.makeText(context, R.string.touch_snip_failed, Toast.LENGTH_SHORT).show();
                return;
            }
            picture = compress(bitmap);
            screen = bitmap;
            updatePictureButton();
            Toast.makeText(context, R.string.ai_attached, Toast.LENGTH_SHORT).show();
        });
    }

    private void updatePictureButton() {
        if (pictureButton != null) {
            pictureButton.setBackground(ui.shape(picture == null ? Ui.CARD : 0xFF6B5427, 10));
            pictureButton.setSelected(picture != null);
        }
    }

    private static byte[] compress(Bitmap bitmap) {
        Bitmap small = bitmap.getWidth() <= MAX_PICTURE_WIDTH ? bitmap : Bitmap.createScaledBitmap(bitmap, MAX_PICTURE_WIDTH,
                Math.max(1, Math.round((float) MAX_PICTURE_WIDTH * bitmap.getHeight() / bitmap.getWidth())), true);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        small.compress(Bitmap.CompressFormat.JPEG, 82, out);
        return out.toByteArray();
    }

    // Conversation

    private void update() {
        List<Assistant.Turn> turns = assistant.turns();
        boolean atEnd = !scroll.canScrollVertically(1);
        if (shownTurns == turns.size() && shownTurns > 0) {
            content.removeViewAt(content.getChildCount() - 1); // only the last one can change by itself
            add(turns.get(turns.size() - 1), true);
        } else {
            rebuild();
            updateChips();
        }
        send.setText(assistant.isRunning() ? R.string.ai_stop : R.string.ai_send);
        if (atEnd) {
            scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
        }
        // Scrolling moves the focus away
        if (!input.isFocused() && !assistant.isRunning()) {
            input.requestFocus();
        }
    }

    private void rebuild() {
        List<Assistant.Turn> turns = assistant.turns();
        shownTurns = turns.size();
        content.removeAllViews();
        if (turns.isEmpty()) {
            addIntroduction();
        }
        for (int i = 0; i < turns.size(); i++) {
            add(turns.get(i), i == turns.size() - 1);
        }
    }

    private void addIntroduction() {
        ui.add(content, paragraph(context.getString(R.string.ai_introduction), Ui.TEXT), 8);
        if (Providers.current(context) == null) {
            ui.add(content, paragraph(context.getString(R.string.ai_no_service), Ui.ACCENT), 12);
            return;
        }
        FlowLayout suggestions = ui.flow();
        int[] questions = assistant.layout() == null
                ? new int[]{R.string.ai_question_latency, R.string.ai_question_quality, R.string.ai_question_heat}
                : new int[]{R.string.ai_question_bigger, R.string.ai_question_arrange, R.string.ai_question_aim, R.string.ai_question_latency,
                R.string.ai_question_quality};
        for (int question : questions) {
            suggestions.addView(ui.chip(context.getString(question), false, () -> ask(context.getString(question))));
        }
        suggestions.addView(ui.chip(context.getString(R.string.ai_question_build), true, () -> draft(context.getString(R.string.ai_draft_layout, gameName()))), 0);
        ui.add(content, suggestions, 14);
        TextView example = paragraph(context.getString(R.string.ai_build_example), Ui.MUTED);
        example.setTextSize(13);
        ui.add(content, example, 12);
        TextView note = paragraph(context.getString(R.string.ai_privacy), Ui.MUTED);
        note.setTextSize(12);
        ui.add(content, note, 16);
    }

    /** The game that is being talked about, or else the first one, which usually is Path of Exile 2. */
    private String gameName() {
        TouchLayout layout = assistant.layout();
        TouchGame game = layout == null ? null : LayoutStore.get(context).library().gameOf(layout.id);
        return game == null || game.fallback ? context.getString(R.string.touch_game_poe2) : game.name;
    }

    private void add(Assistant.Turn turn, boolean last) {
        LinearLayout view = ui.column();
        LinearLayout bubble = ui.column();
        bubble.setBackground(ui.shape(0xFF3A3222, 12));
        bubble.setPadding(ui.dp(12), ui.dp(9), ui.dp(12), ui.dp(9));
        if (turn.picture != null) {
            ImageView image = new ImageView(context);
            image.setImageBitmap(BitmapFactory.decodeByteArray(turn.picture, 0, turn.picture.length));
            image.setAdjustViewBounds(true);
            image.setMaxHeight(ui.dp(90));
            image.setScaleType(ImageView.ScaleType.FIT_START);
            ui.add(bubble, image, 0);
        }
        ui.add(bubble, paragraph(turn.question, Ui.TEXT), turn.picture == null ? 0 : 6);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.gravity = Gravity.END;
        params.setMarginStart(ui.dp(40));
        view.addView(bubble, params);

        String text = turn.text();
        if (!text.isEmpty()) {
            TextView answer = paragraph(format(text), Ui.TEXT);
            answer.setTextIsSelectable(!turn.running);
            ui.add(view, answer, 12);
        }
        if (turn.running && (turn.pictures > 0 || text.isEmpty() || turn.isPreparing())) {
            ui.add(view, paragraph(turn.status(context), Ui.MUTED), 12);
        }
        if (turn.proposal != null) {
            ui.add(view, card(turn.proposal, last), 12);
        }
        if (turn.failure != null) {
            TextView failure = paragraph(turn.failure, Ui.DANGER);
            failure.setTextIsSelectable(true);
            ui.add(view, failure, 12);
            if (last) {
                LinearLayout row = ui.row();
                ui.addToRow(row, ui.button(R.string.ai_retry, false, () -> retry(turn)), 0);
                ui.add(view, row, 8);
            }
        }
        ui.add(content, view, content.getChildCount() == 0 ? 6 : 20);
    }

    private void retry(Assistant.Turn turn) {
        if (!assistant.isRunning()) {
            picture = turn.picture;
            screen = picture == null ? null : BitmapFactory.decodeByteArray(picture, 0, picture.length);
            assistant.turns().remove(turn);
            ask(turn.question);
        }
    }

    private View card(Proposal proposal, boolean last) {
        LinearLayout card = ui.column();
        card.setBackground(ui.shape(Ui.CARD, 12));
        card.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
        TextView title = ui.text(context.getString(proposal.isEmpty() ? R.string.ai_no_changes : R.string.ai_changes), 14, Ui.TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        ui.add(card, title, 0);
        for (View preview : proposal.previews(ui)) {
            ui.add(card, preview, 10);
        }
        for (String line : proposal.lines) {
            ui.add(card, small(line, Ui.TEXT), 7);
        }
        for (String problem : proposal.problems) {
            ui.add(card, small(context.getString(R.string.ai_skipped, problem), Ui.MUTED), 7);
        }
        boolean canFix = last && !proposal.problems.isEmpty() && proposal.state == Proposal.State.open;
        if (proposal.isEmpty()) {
            if (canFix) {
                LinearLayout row = ui.row();
                ui.addToRow(row, fixButton(), 0);
                ui.add(card, row, 12);
            }
            return card;
        }
        if (proposal.changesSettings && host.isStreaming()) {
            ui.add(card, small(context.getString(R.string.ai_next_stream), Ui.ACCENT), 9);
        }
        LinearLayout buttons = ui.row();
        if (proposal.state == Proposal.State.applied) {
            ui.addToRow(buttons, ui.text(context.getString(R.string.ai_applied), 13.5f, 0xFF7BD15A), 1);
            if (proposal.created != null && !host.isStreaming()) {
                TouchLayout created = proposal.created;
                ui.addToRow(buttons, ui.button(R.string.ai_open_layout, false, () ->
                        context.startActivity(LayoutEditorActivity.intent(context, created))), 0);
            }
            ui.addToRow(buttons, ui.button(R.string.touch_undo, false, () -> undo(proposal)), 0);
        } else {
            ui.addToRow(buttons, ui.text(proposal.state == Proposal.State.undone ? context.getString(R.string.ai_undone) : "", 13.5f, Ui.MUTED), 1);
            if (canFix) {
                ui.addToRow(buttons, fixButton(), 0);
            }
            ui.addToRow(buttons, ui.button(R.string.ai_apply, true, () -> {
                proposal.apply(this::onLayout);
                afterProposal();
            }), 0);
        }
        ui.add(card, buttons, 12);
        return card;
    }

    /** The model gets to know what was not possible with the next question. */
    private View fixButton() {
        return ui.button(R.string.ai_fix, false, () -> {
            if (!assistant.isRunning()) {
                ask(context.getString(R.string.ai_fix_question));
            }
        });
    }

    private void undo(Proposal proposal) {
        Runnable undo = () -> {
            proposal.undo(this::onLayout);
            afterProposal();
        };
        if (proposal.undoLosesOtherChanges()) {
            ui.confirm(context.getString(R.string.ai_undo_question), R.string.touch_undo, undo);
        } else {
            undo.run();
        }
    }

    private void onLayout(@Nullable TouchLayout layout, boolean created) {
        if (created) {
            before = assistant.layout();
            assistant.setLayout(layout); // further questions are about the new one
        } else if (layout == null) {
            assistant.setLayout(before);
        }
        host.onLayout(layout, created);
    }

    private void afterProposal() {
        int position = scroll.getScrollY();
        rebuild();
        updateChips();
        scroll.post(() -> scroll.scrollTo(0, position));
    }

    private TextView paragraph(CharSequence text, int color) {
        TextView view = ui.text(text, 14.5f, color);
        view.setLineSpacing(0, 1.2f);
        view.setHighlightColor(0x66E8B866);
        view.setLinkTextColor(ColorStateList.valueOf(Ui.ACCENT));
        return view;
    }

    private TextView small(String text, int color) {
        TextView view = ui.text(text, 13, color);
        view.setLineSpacing(0, 1.15f);
        return view;
    }

    /** Shows the few marks that models use although they should not. */
    static CharSequence format(String text) {
        SpannableStringBuilder result = new SpannableStringBuilder();
        Matcher matcher = MARKS.matcher(text);
        int position = 0;
        while (matcher.find()) {
            result.append(text, position, matcher.start());
            String bold = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
            if (bold != null) {
                int start = result.length();
                result.append(bold);
                result.setSpan(new StyleSpan(Typeface.BOLD), start, result.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (matcher.group(3) != null) {
                result.append(matcher.group(3));
            } else {
                result.append(matcher.group(4)).append("• ");
            }
            position = matcher.end();
        }
        return result.append(text, position, text.length());
    }
}
