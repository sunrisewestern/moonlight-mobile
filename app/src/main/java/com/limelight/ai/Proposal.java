package com.limelight.ai;

import android.content.Context;
import android.text.TextUtils;
import android.view.View;

import androidx.annotation.Nullable;

import com.google.gson.JsonObject;
import com.limelight.R;
import com.limelight.touchlayout.LayoutChanges;
import com.limelight.touchlayout.LayoutStore;
import com.limelight.touchlayout.TouchLayout;
import com.limelight.touchlayout.Ui;

import java.util.ArrayList;
import java.util.List;

/** Changes that the assistant proposes. The user decides whether they are carried out. */
final class Proposal {
    enum State { open, applied, undone }

    /** Is told which layout looks different now. */
    interface OnLayout {
        /** @param created whether the layout is new; it is null if a new layout is gone again */
        void onLayout(@Nullable TouchLayout layout, boolean created);
    }

    private final Context context;
    private final LayoutChanges changes;
    @Nullable
    private final JsonObject settings, layout, newLayout;
    private final String layoutId;

    /** What would change or has changed, one line each. */
    List<String> lines = new ArrayList<>();
    /** What is not possible. */
    List<String> problems = new ArrayList<>();
    State state = State.open;
    boolean changesSettings;
    /** What changes in layouts, for a preview. */
    List<LayoutChanges.Plan> plans = new ArrayList<>();
    /** The layout that was created, or null. */
    @Nullable
    TouchLayout created;
    private SettingsCatalog.Undo undoSettings;
    private LayoutChanges.Undo undoLayout, undoNewLayout;

    /** @param layoutId the layout that the assistant has seen, or null */
    Proposal(Context context, LayoutChanges changes, JsonObject json, @Nullable String layoutId) {
        this.context = context;
        this.changes = changes;
        this.layoutId = layoutId;
        settings = AiClient.object(json, "settings");
        layout = AiClient.object(json, "layout");
        newLayout = AiClient.object(json, "new_layout");
        check(false, null);
    }

    boolean isEmpty() {
        return lines.isEmpty();
    }

    /** Looks at the changes again, because the user may have changed something as well in the meantime. */
    private void check(boolean apply, @Nullable OnLayout onLayout) {
        List<String> newLines = new ArrayList<>();
        List<LayoutChanges.Plan> newPlans = new ArrayList<>();
        problems = new ArrayList<>();
        if (settings != null) {
            SettingsCatalog catalog = new SettingsCatalog(context);
            SettingsCatalog.Plan plan = catalog.plan(settings);
            newLines.addAll(plan.lines);
            problems.addAll(plan.problems);
            changesSettings = !plan.lines.isEmpty();
            if (apply && changesSettings) {
                undoSettings = catalog.apply(plan);
            }
        }
        if (layout != null) {
            TouchLayout target = LayoutStore.get(context).library().findLayout(layoutId);
            if (target == null) {
                problems.add(context.getString(R.string.ai_problem_no_layout));
            } else {
                LayoutChanges.Plan plan = changes.plan(target, layout);
                newPlans.add(plan);
                newLines.addAll(plan.lines);
                problems.addAll(plan.problems);
                if (apply && !plan.lines.isEmpty()) {
                    undoLayout = changes.apply(plan, target, () -> onLayout.onLayout(target, false));
                    onLayout.onLayout(target, false);
                }
            }
        }
        if (newLayout != null) {
            LayoutChanges.Plan plan = changes.planNew(newLayout);
            newPlans.add(plan);
            newLines.addAll(plan.lines);
            problems.addAll(plan.problems);
            if (apply && !plan.lines.isEmpty()) {
                TouchLayout created = LayoutChanges.createdBy(plan);
                this.created = created;
                undoNewLayout = changes.apply(plan, null, () -> onLayout.onLayout(created, false));
                onLayout.onLayout(created, true);
            }
        }
        if (!apply || !newLines.isEmpty()) {
            lines = newLines;
            plans = newPlans;
        }
    }

    /** Pictures of the layouts as they will be. */
    List<View> previews(Ui ui) {
        List<View> views = new ArrayList<>();
        for (LayoutChanges.Plan plan : plans) {
            if (!plan.lines.isEmpty()) {
                views.add(changes.preview(ui, plan));
            }
        }
        return views;
    }

    void apply(OnLayout onLayout) {
        undoSettings = null;
        undoLayout = null;
        undoNewLayout = null;
        check(true, onLayout);
        state = State.applied;
    }

    /** Whether the user has changed the layout after the assistant, which {@link #undo} would take back as well. */
    boolean undoLosesOtherChanges() {
        return (undoLayout != null && undoLayout.losesOtherChanges()) || (undoNewLayout != null && undoNewLayout.losesOtherChanges());
    }

    void undo(OnLayout onLayout) {
        if (undoSettings != null) {
            undoSettings.undo();
        }
        if (undoLayout != null) {
            TouchLayout restored = undoLayout.undo();
            if (restored != null) {
                onLayout.onLayout(restored, false);
            }
        }
        if (undoNewLayout != null) {
            undoNewLayout.undo();
            created = null;
            onLayout.onLayout(null, false);
        }
        state = State.undone;
    }

    /** For the model, which otherwise would not know what has become of its proposal. */
    String describe() {
        String result = state == State.applied ? "The user has applied your last proposal."
                : state == State.undone ? "The user has applied your last proposal and then undone it."
                : "The user has not applied your last proposal.";
        return problems.isEmpty() ? result : result + " The app had to skip parts of it: " + TextUtils.join("; ", problems);
    }
}
