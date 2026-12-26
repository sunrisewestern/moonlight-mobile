package com.limelight.touchlayout;

import android.graphics.Bitmap;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.limelight.R;
import com.limelight.ai.IconPainter;
import com.limelight.ai.PainterEditor;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Lets the user choose an icon: a skill of the game, an own picture or one of the built-in glyphs. */
final class IconPicker extends LinearLayout {
    interface Listener {
        /** The icon is null if the control should not have one. */
        void onIcon(String icon);

        /** Cut an icon out of the game's picture. */
        void onSnip();

        /** Import pictures from the device. */
        void onImport();

        void onClose();
    }

    private static final String[] CATEGORIES = {"attack", "element", "defense", "summon", "move", "ui"};
    private static final int[] TABS = {R.string.touch_icons_poe2, R.string.touch_icons_mine, R.string.ai_draw_icon,
            R.string.touch_icons_attack, R.string.touch_icons_element, R.string.touch_icons_defense,
            R.string.touch_icons_summon, R.string.touch_icons_move, R.string.touch_icons_ui};
    private static final int FIRST_CATEGORY = TABS.length - CATEGORIES.length;
    private static final int MAX_DESCRIPTION = 500, MAX_NAME = 60;
    /** The tab that was open last is opened again. */
    private static int lastTab;

    private final Ui ui;
    private final LayoutStore store;
    private final SkillCatalog catalog;
    private final boolean canSnip;
    private final boolean canImport;
    private final Listener listener;
    private final int color;
    private final IconPainter painter;
    private final Runnable onPainter = this::showPainter;
    private final Locale locale;
    private final FrameLayout content;

    private String skillQuery = "";
    private String pictureQuery = "";
    /** Null for all skills, empty for those without a group. */
    private String group;

    IconPicker(Ui ui, LayoutStore store, SkillCatalog catalog, TouchElement element, boolean canSnip,
               boolean canImport, Listener listener) {
        super(ui.context);
        this.ui = ui;
        this.store = store;
        this.catalog = catalog;
        this.color = element.color;
        this.painter = IconPainter.of(element.id, element.label);
        this.canSnip = canSnip;
        this.canImport = canImport;
        this.listener = listener;
        this.locale = ui.context.getResources().getConfiguration().locale;
        setOrientation(VERTICAL);
        setBackground(ui.shape(Ui.PANEL, 16));
        setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(8));
        setClickable(true);

        LinearLayout header = ui.row();
        ui.addToRow(header, ui.heading(ui.context.getString(R.string.touch_choose_icon)), 1);
        ui.addToRow(header, ui.button(R.string.touch_no_icon, false, () -> listener.onIcon(null)), 0);
        ui.addToRow(header, ui.iconButton("close", R.string.touch_close, listener::onClose), 0);
        ui.add(this, header, 0);

        List<String> names = new ArrayList<>();
        for (int tab : TABS) {
            names.add(ui.context.getString(tab));
        }
        ui.add(this, chipBar(names, lastTab, this::showTab), 8);

        content = new FrameLayout(ui.context);
        LayoutParams params = new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1);
        params.topMargin = ui.dp(8);
        addView(content, params);
        showTab(lastTab);
    }

    private View chipBar(List<String> names, int selected, Ui.OnValue<Integer> onSelected) {
        LinearLayout row = ui.row();
        for (int i = 0; i < names.size(); i++) {
            final int index = i;
            ui.addToRow(row, ui.chip(names.get(i), i == selected, () -> {
                for (int j = 0; j < row.getChildCount(); j++) {
                    ui.select((TextView) row.getChildAt(j), j == index);
                }
                onSelected.accept(index);
            }), 0);
        }
        HorizontalScrollView scroll = new HorizontalScrollView(ui.context);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(row);
        return scroll;
    }

    private void showTab(int index) {
        lastTab = index;
        painter.removeListener(onPainter);
        content.removeAllViews();
        if (index == 0) {
            showSkills();
        } else if (index == 1) {
            showPictures();
        } else if (index < FIRST_CATEGORY) {
            painter.setListener(onPainter);
            showPainter();
        } else {
            content.addView(grid(new IconAdapter(ui.icons.glyphs(CATEGORIES[index - FIRST_CATEGORY]), false), 62));
        }
    }

    private GridView grid(BaseAdapter adapter, int columnWidth) {
        GridView grid = new GridView(ui.context);
        grid.setColumnWidth(ui.dp(columnWidth));
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setStretchMode(GridView.STRETCH_SPACING_UNIFORM);
        grid.setVerticalSpacing(ui.dp(6));
        grid.setHorizontalSpacing(ui.dp(6));
        grid.setAdapter(adapter);
        return grid;
    }

    /** A cell with an icon and, below it, an optional name. */
    private LinearLayout cell(View recycled, boolean named) {
        if (recycled != null) {
            return (LinearLayout) recycled;
        }
        LinearLayout cell = ui.column();
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setBackground(ui.shape(Ui.CARD, 10));
        cell.setPadding(ui.dp(5), ui.dp(5), ui.dp(5), ui.dp(5));
        ImageView image = new ImageView(ui.context);
        cell.addView(image, new LinearLayout.LayoutParams(ui.dp(named ? 50 : 40), ui.dp(named ? 50 : 40)));
        if (named) {
            TextView name = ui.text("", 11, Ui.TEXT);
            name.setGravity(Gravity.CENTER);
            name.setLines(2);
            name.setEllipsize(TextUtils.TruncateAt.END);
            ui.add(cell, name, 4);
        }
        return cell;
    }

    private final class IconAdapter extends BaseAdapter {
        private final List<String> icons;
        private final boolean named;

        IconAdapter(List<String> icons, boolean named) {
            this.icons = icons;
            this.named = named;
        }

        @Override
        public int getCount() {
            return icons.size();
        }

        @Override
        public Object getItem(int position) {
            return icons.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View recycled, ViewGroup parent) {
            String icon = icons.get(position);
            LinearLayout cell = cell(recycled, named);
            ui.showIcon((ImageView) cell.getChildAt(0), icon, color);
            cell.setContentDescription(named ? store.pictureName(icon) : icon.substring(icon.indexOf(':') + 1));
            if (named) {
                ((TextView) cell.getChildAt(1)).setText(store.pictureName(icon));
                cell.setOnLongClickListener(v -> {
                    editPicture(icon);
                    return true;
                });
            }
            cell.setOnClickListener(v -> listener.onIcon(icon));
            return cell;
        }
    }

    /** A field that opens a dialog, because the keyboard would cover the results. */
    private TextView searchField(int hint, String query, Ui.OnValue<String> onQuery) {
        TextView field = ui.chip("", false, () -> {
        });
        field.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        Ui.OnValue<String> show = text -> {
            field.setText(text.isEmpty() ? ui.context.getString(hint) : text);
            field.setTextColor(text.isEmpty() ? Ui.MUTED : Ui.TEXT);
            field.setTag(text);
        };
        show.accept(query);
        field.setOnClickListener(v -> ui.prompt(hint, (String) field.getTag(), 40, text -> {
            show.accept(text);
            onQuery.accept(text);
        }));
        return field;
    }

    // The user's pictures

    private void showPictures() {
        LinearLayout column = ui.column();
        LinearLayout actions = ui.row();
        if (canSnip) {
            ui.addToRow(actions, ui.button(R.string.touch_snip, true, listener::onSnip), 0);
        }
        if (canImport) {
            ui.addToRow(actions, ui.button(R.string.touch_import_pictures, false, listener::onImport), 0);
        }
        FrameLayout results = new FrameLayout(ui.context);
        ui.addToRow(actions, searchField(R.string.touch_search_picture, pictureQuery, text -> {
            pictureQuery = text;
            showFoundPictures(results);
        }), 1);
        ui.add(column, actions, 0);
        ui.add(column, ui.hint(canImport ? R.string.touch_pictures_hint : R.string.touch_pictures_hint_stream), 6);
        LayoutParams params = new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1);
        params.topMargin = ui.dp(8);
        column.addView(results, params);
        content.addView(column);
        showFoundPictures(results);
    }

    private void showFoundPictures(FrameLayout results) {
        List<String> found = new ArrayList<>();
        for (String icon : store.pictures()) {
            if (catalog.searchable(store.pictureName(icon)).contains(catalog.searchable(pictureQuery))) {
                found.add(icon);
            }
        }
        results.removeAllViews();
        results.addView(grid(new IconAdapter(found, true), 84));
    }

    private void editPicture(String icon) {
        String[] actions = {ui.context.getString(R.string.touch_rename), ui.context.getString(R.string.touch_delete)};
        ui.dialog().setTitle(store.pictureName(icon)).setItems(actions, (dialog, which) -> {
            if (which == 0) {
                ui.prompt(R.string.touch_rename, store.pictureName(icon), 60, name -> {
                    store.library().pictureNames.put(icon, name);
                    store.save();
                    showTab(1);
                });
            } else {
                ui.confirm(ui.context.getString(R.string.touch_delete_picture), R.string.touch_delete, () -> {
                    ui.icons.deletePicture(icon);
                    store.save();
                    showTab(1);
                });
            }
        }).show();
    }

    // Drawing by a model

    private void showPainter() {
        content.removeAllViews();
        Bitmap picture = painter.picture();
        boolean running = painter.isRunning();
        LinearLayout row = ui.row();
        row.setGravity(Gravity.TOP);

        LinearLayout preview = ui.column();
        preview.setGravity(Gravity.CENTER);
        preview.setBackground(ui.shape(Ui.CARD, 14));
        preview.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12));
        if (picture != null) {
            preview.addView(ui.picture(picture, 112, false), new LinearLayout.LayoutParams(ui.dp(112), ui.dp(112)));
            LinearLayout.LayoutParams small = new LinearLayout.LayoutParams(ui.dp(44), ui.dp(44));
            small.topMargin = ui.dp(10);
            preview.addView(ui.picture(picture, 44, true), small); // about as large as on a button
        } else {
            ImageView symbol = new ImageView(ui.context);
            symbol.setImageDrawable(ui.glyph(IconLibrary.GLYPH_PREFIX + "creation", Ui.MUTED));
            preview.addView(symbol, new LinearLayout.LayoutParams(ui.dp(56), ui.dp(56)));
        }
        preview.setAlpha(running ? 0.45f : 1);
        ui.addToRow(row, preview, 0).setLayoutParams(new LayoutParams(ui.dp(136), ui.dp(picture == null ? 136 : 190)));

        LinearLayout column = ui.column();
        ui.add(column, ui.label(R.string.ai_draw_subject), 0);
        String description = painter.description();
        TextView field = ui.chip(description.isEmpty() ? ui.context.getString(R.string.ai_draw_hint) : description, false,
                () -> editDescription(false));
        field.setTextColor(description.isEmpty() ? Ui.MUTED : Ui.TEXT);
        field.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        field.setMaxLines(4);
        field.setEllipsize(TextUtils.TruncateAt.END);
        ui.add(column, field, 5);

        LinearLayout buttons = ui.row();
        if (running) {
            ui.addToRow(buttons, ui.button(R.string.ai_stop, false, painter::stop), 0);
        } else {
            if (picture != null) {
                ui.addToRow(buttons, ui.button(R.string.ai_use_icon, true, () -> use(picture, painter.pictureName())), 0);
            }
            ui.addToRow(buttons, ui.button(picture == null ? R.string.ai_draw : R.string.ai_draw_again, picture == null, this::draw), 0);
        }
        ui.add(column, buttons, 10);
        if (running || painter.failure() != null) {
            TextView state = ui.text(running ? ui.context.getString(R.string.ai_drawing) : painter.failure(), 13, running ? Ui.ACCENT : Ui.DANGER);
            state.setLineSpacing(0, 1.15f);
            ui.add(column, state, 10);
        }
        String model = IconPainter.describeModel(ui.context);
        if (model == null) {
            TextView missing = ui.text(ui.context.getString(R.string.ai_no_service), 13, Ui.ACCENT);
            missing.setLineSpacing(0, 1.15f);
            ui.add(column, missing, 12);
        } else {
            LinearLayout models = ui.row();
            TextView chip = ui.chip(ui.context.getString(R.string.ai_painter_in_use, model), false,
                    () -> PainterEditor.show(ui.context, this::showPainterAgain));
            chip.setTextSize(12);
            ui.addToRow(models, chip, 0);
            ui.add(column, models, 12);
            ui.add(column, ui.hint(R.string.ai_painter_hint), 6);
        }
        ((LayoutParams) ui.addToRow(row, column, 1).getLayoutParams()).setMarginStart(ui.dp(14));

        ScrollView scroll = new ScrollView(ui.context);
        scroll.addView(row);
        content.addView(scroll);
    }

    /** After a dialog, in case another tab was opened in the meantime. */
    private void showPainterAgain() {
        if (isAttachedToWindow() && TABS[lastTab] == R.string.ai_draw_icon) {
            showPainter();
        }
    }

    private void editDescription(boolean draw) {
        ui.prompt(R.string.ai_draw_subject, R.string.ai_draw_hint, painter.description(), MAX_DESCRIPTION, 4, text -> {
            painter.describe(text);
            if (draw && !text.isEmpty()) {
                painter.start(ui.context);
            } else {
                showPainterAgain();
            }
        });
    }

    private void draw() {
        if (painter.description().isEmpty()) {
            editDescription(true);
        } else {
            painter.start(ui.context);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        painter.removeListener(onPainter);
    }

    // Skills

    private void showSkills() {
        content.removeAllViews();
        LinearLayout column = ui.column();
        TextView progress = ui.text(ui.context.getString(R.string.touch_skills_loading), 12.5f, Ui.ACCENT);
        progress.setVisibility(GONE);
        if (catalog.isImporting()) {
            importSkills(progress);
        }
        if (catalog.skills().isEmpty()) {
            TextView text = ui.text(ui.context.getString(R.string.touch_skills_intro), 13, Ui.TEXT);
            text.setLineSpacing(0, 1.25f);
            ui.add(column, text, 6);
            ui.add(column, ui.button(R.string.touch_skills_download, true, () -> importSkills(progress)), 14);
            ui.add(column, progress, 10);
            content.addView(column);
            return;
        }
        FrameLayout results = new FrameLayout(ui.context);
        LinearLayout searchRow = ui.row();
        ui.addToRow(searchRow, searchField(R.string.touch_search_skill, skillQuery, text -> {
            skillQuery = text;
            showFoundSkills(results);
        }), 1);
        ui.addToRow(searchRow, progress, 0);
        ui.addToRow(searchRow, ui.iconButton("refresh", R.string.touch_skills_update, () -> importSkills(progress)), 0);
        ui.add(column, searchRow, 0);

        List<String> groups = catalog.groups();
        List<String> names = new ArrayList<>();
        names.add(ui.context.getString(R.string.touch_all));
        for (String name : groups) {
            names.add(groupName(name));
        }
        names.add(ui.context.getString(R.string.touch_other));
        int selected = group == null ? 0 : group.isEmpty() ? names.size() - 1 : groups.indexOf(group) + 1;
        ui.add(column, chipBar(names, selected, index -> {
            group = index == 0 ? null : index > groups.size() ? "" : groups.get(index - 1);
            showFoundSkills(results);
        }), 6);

        LayoutParams params = new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1);
        params.topMargin = ui.dp(8);
        column.addView(results, params);
        content.addView(column);
        showFoundSkills(results);
    }

    private void importSkills(TextView progress) {
        progress.setText(R.string.touch_skills_loading);
        progress.setVisibility(VISIBLE);
        catalog.startImport(new SkillCatalog.Progress() {
            @Override
            public void onNames() {
                if (isAttachedToWindow() && lastTab == 0) {
                    showSkills(); // which listens to the rest of the import itself
                }
            }

            @Override
            public void onIcons(int done, int total) {
                progress.setText(ui.context.getString(R.string.touch_skills_progress, done, total));
            }

            @Override
            public void onFinished(boolean complete) {
                progress.setVisibility(GONE);
                Toast.makeText(ui.context, complete ? R.string.touch_skills_finished : R.string.touch_skills_failed,
                        Toast.LENGTH_LONG).show();
            }
        });
    }

    private void showFoundSkills(FrameLayout results) {
        results.removeAllViews();
        List<SkillCatalog.Skill> found = catalog.search(skillQuery, group, locale);
        if (found.isEmpty()) {
            results.addView(ui.hint(R.string.touch_no_results));
        } else {
            results.addView(grid(new SkillAdapter(found), 84));
        }
    }

    /** The game's data only has English names for these groups that are the same in every language file. */
    private String groupName(String name) {
        int[] ids = {R.string.touch_skills_bow, R.string.touch_skills_crossbow, R.string.touch_skills_spear,
                R.string.touch_skills_mace, R.string.touch_skills_quarterstaff, R.string.touch_skills_sword,
                R.string.touch_skills_axe, R.string.touch_skills_flail, R.string.touch_skills_dagger,
                R.string.touch_skills_elemental, R.string.touch_skills_occult, R.string.touch_skills_primal};
        String[] known = {"Bow", "Crossbow", "Spear", "Mace", "Quarterstaff", "Sword", "Axe", "Flail",
                "Dagger & Trap", "Elemental", "Occult", "Primal"};
        for (int i = 0; i < known.length; i++) {
            if (known[i].equals(name)) {
                return ui.context.getString(ids[i]);
            }
        }
        return name;
    }

    private final class SkillAdapter extends BaseAdapter {
        private final List<SkillCatalog.Skill> skills;

        SkillAdapter(List<SkillCatalog.Skill> skills) {
            this.skills = skills;
        }

        @Override
        public int getCount() {
            return skills.size();
        }

        @Override
        public Object getItem(int position) {
            return skills.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View recycled, ViewGroup parent) {
            SkillCatalog.Skill skill = skills.get(position);
            LinearLayout cell = cell(recycled, true);
            ImageView image = (ImageView) cell.getChildAt(0);
            ((TextView) cell.getChildAt(1)).setText(catalog.nameOf(skill, locale));
            cell.setTag(skill);
            image.setImageBitmap(catalog.cachedIcon(skill));
            catalog.loadIcon(skill, bitmap -> {
                if (cell.getTag() == skill) {
                    image.setImageBitmap(bitmap);
                }
            });
            cell.setOnClickListener(v -> choose(skill));
            return cell;
        }
    }

    /** Copies the icon to the user's pictures, so that the layout does not depend on the network. */
    private void choose(SkillCatalog.Skill skill) {
        catalog.loadIcon(skill, (Bitmap bitmap) -> {
            if (bitmap == null) {
                Toast.makeText(ui.context, R.string.touch_skill_icon_failed, Toast.LENGTH_SHORT).show();
                return;
            }
            use(bitmap, catalog.nameOf(skill, locale));
        });
    }

    /** Adds the picture to those of the user and chooses it. */
    private void use(Bitmap picture, String name) {
        try {
            String icon = ui.icons.addPicture(picture, name.length() > MAX_NAME ? name.substring(0, MAX_NAME) : name);
            store.save();
            listener.onIcon(icon);
        } catch (IOException e) {
            Toast.makeText(ui.context, R.string.touch_save_failed, Toast.LENGTH_LONG).show();
        }
    }
}
