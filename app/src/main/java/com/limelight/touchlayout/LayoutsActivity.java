package com.limelight.touchlayout;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;

import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.ai.AssistantDialog;
import com.limelight.ui.LocalizedActivity;
import com.limelight.utils.UiHelper;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Shows all games and the layouts of their characters. */
public class LayoutsActivity extends LocalizedActivity {
    private static final String STATE_GAME = "exportedGame";
    private static final String STATE_LAYOUT = "exportedLayout";

    private final ActivityResultLauncher<String> exportFile = registerForActivityResult(
            new ActivityResultContracts.CreateDocument("application/json"), this::writeExport);
    private final ActivityResultLauncher<String[]> layoutFile = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), this::importLayouts);
    private final ActivityResultLauncher<String[]> pictureFiles = registerForActivityResult(
            new ActivityResultContracts.OpenMultipleDocuments(), this::importPictures);

    private Ui ui;
    private LayoutStore store;
    private LayoutList list;
    /** What the user is choosing a file for. */
    private String exportedGame;
    private String exportedLayout;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            exportedGame = savedInstanceState.getString(STATE_GAME);
            exportedLayout = savedInstanceState.getString(STATE_LAYOUT);
        }
        IconLibrary icons = IconLibrary.get(this);
        ui = new Ui(this, icons);
        store = LayoutStore.get(this);
        list = new LayoutList(ui, store.library(), new ElementRenderer(icons), new LayoutList.Listener() {
            @Override
            public void onOpen(TouchLayout layout) {
                startActivity(LayoutEditorActivity.intent(LayoutsActivity.this, layout));
            }

            @Override
            public void onNewLayout(TouchGame game) {
                createCharacter(game);
            }

            @Override
            public void onGameActions(TouchGame game) {
                showGameActions(game);
            }

            @Override
            public void onLayoutActions(TouchGame game, TouchLayout layout) {
                showLayoutActions(game, layout);
            }

            @Override
            public void onSorted() {
                save();
            }
        });
        setContentView(list);
        UiHelper.notifyNewRootView(this);
    }

    /** The activity can be created anew while the user chooses a file, for example by turning the phone. */
    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString(STATE_GAME, exportedGame);
        state.putString(STATE_LAYOUT, exportedLayout);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void save() {
        if (!store.save()) {
            Toast.makeText(this, R.string.touch_save_failed, Toast.LENGTH_LONG).show();
        }
    }

    private void saveAndRefresh() {
        save();
        refresh();
    }

    private void refresh() {
        LinearLayout top = ui.column();
        LinearLayout header = ui.row();
        ui.addToRow(header, ui.iconButton("chevron-left", R.string.touch_close, this::finish), 0);
        TextView title = ui.heading(getString(R.string.touch_layouts));
        title.setTextSize(20);
        ui.addToRow(header, title, 1);
        ui.add(top, header, 0);
        ui.add(top, ui.hint(R.string.touch_layouts_hint), 8);

        FlowLayout actions = ui.flow();
        actions.addView(ui.button(R.string.touch_new_game, true, this::createGame));
        actions.addView(ui.button(R.string.ai_build, false, () -> openAssistant(getString(R.string.touch_game_poe2))));
        actions.addView(ui.button(R.string.touch_import_layouts, false, () -> layoutFile.launch(new String[]{"*/*"})));
        actions.addView(ui.button(R.string.touch_import_pictures, false, () -> pictureFiles.launch(PictureImporter.TYPES)));
        SkillCatalog catalog = SkillCatalog.get(this);
        TextView skills = ui.button(catalog.skills().isEmpty() ? R.string.touch_skills_download
                : R.string.touch_skills_update, false, () -> {
        });
        skills.setOnClickListener(v -> importSkills(skills));
        if (catalog.isImporting()) {
            importSkills(skills);
        }
        actions.addView(skills);
        ui.add(top, actions, 12);
        list.refresh(top);
    }

    // Actions

    private void showActions(String title, List<String> names, List<Runnable> actions) {
        ui.dialog().setTitle(title)
                .setItems(names.toArray(new String[0]), (dialog, which) -> actions.get(which).run())
                .show();
    }

    /** Lets the assistant create a layout from the skills and keys that the user tells it. */
    private void openAssistant(String game) {
        AssistantDialog.show(this, null, new AssistantDialog.Host() {
            @Override
            public void onLayout(TouchLayout layout, boolean created) {
                refresh();
            }
        }).draft(getString(R.string.ai_draft_layout, game));
    }

    private void showLayoutActions(TouchGame game, TouchLayout layout) {
        List<String> names = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        names.add(getString(R.string.touch_edit_layout));
        actions.add(() -> startActivity(LayoutEditorActivity.intent(this, layout)));
        names.add(getString(R.string.touch_rename));
        actions.add(() -> ui.prompt(R.string.touch_rename, layout.name, 40, name -> {
            if (!name.isEmpty()) {
                layout.name = name;
                saveAndRefresh();
            }
        }));
        names.add(getString(R.string.touch_duplicate));
        actions.add(() -> {
            game.layouts.add(game.layouts.indexOf(layout) + 1,
                    LayoutStore.duplicate(layout, LayoutStore.uniqueName(game, layout.name)));
            saveAndRefresh();
        });
        if (store.library().games.size() > 1) {
            names.add(getString(R.string.touch_move_to_game));
            actions.add(() -> chooseGame(R.string.touch_move_to_game, game, target -> {
                layout.name = LayoutStore.uniqueName(target, layout.name);
                store.library().move(layout, target, target.layouts.size());
                saveAndRefresh();
            }));
        }
        names.add(getString(R.string.touch_export));
        actions.add(() -> export(game, layout));
        names.add(getString(R.string.touch_delete));
        actions.add(() -> ui.confirm(getString(R.string.touch_delete_layout, layout.name), R.string.touch_delete, () -> {
            game.layouts.remove(layout);
            saveAndRefresh();
        }));
        showActions(layout.name, names, actions);
    }

    private void showGameActions(TouchGame game) {
        List<String> names = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        names.add(getString(R.string.touch_rename));
        actions.add(() -> ui.prompt(R.string.touch_rename, game.name, 40, name -> {
            if (!name.isEmpty()) {
                game.name = name;
                saveAndRefresh();
            }
        }));
        if (!game.fallback) {
            names.add(getString(R.string.touch_keywords));
            actions.add(() -> ui.prompt(R.string.touch_keywords_hint, TextUtils.join(", ", game.keywords), 300, text -> {
                game.keywords.clear();
                for (String keyword : text.split("[,，;；]")) {
                    if (!keyword.trim().isEmpty()) {
                        game.keywords.add(keyword.trim());
                    }
                }
                saveAndRefresh();
            }));
            if (hasOtherGames(game)) {
                names.add(getString(R.string.touch_merge_into));
                actions.add(() -> chooseGame(R.string.touch_merge_into, game, target ->
                        ui.confirm(getString(R.string.touch_merge_question, game.name, target.name), R.string.touch_merge, () -> {
                            store.merge(game, target);
                            saveAndRefresh();
                        })));
            }
        }
        names.add(getString(R.string.touch_export));
        actions.add(() -> export(game, null));
        names.add(getString(R.string.touch_delete));
        actions.add(() -> ui.confirm(getString(R.string.touch_delete_game, game.name), R.string.touch_delete, () -> {
            store.library().games.remove(game);
            saveAndRefresh();
        }));
        showActions(game.name, names, actions);
    }

    private boolean hasOtherGames(TouchGame game) {
        for (TouchGame other : store.library().games) {
            if (other != game && !other.fallback) {
                return true;
            }
        }
        return false;
    }

    /** Lets the user choose one of the other games. The one for games without their own layouts cannot be merged. */
    private void chooseGame(int title, TouchGame game, Ui.OnValue<TouchGame> onGame) {
        List<String> names = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        for (TouchGame other : store.library().games) {
            if (other != game && !(other.fallback && title == R.string.touch_merge_into)) {
                names.add(other.name);
                actions.add(() -> onGame.accept(other));
            }
        }
        showActions(getString(title), names, actions);
    }

    /** Asks for a template first, because copying another character is usually the better start. */
    private void createCharacter(TouchGame game) {
        List<String> names = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        names.add(getString(R.string.ai_build_long));
        actions.add(() -> openAssistant(game.name));
        for (TouchLayout layout : game.layouts) {
            names.add(getString(R.string.touch_copy_of, layout.name));
            actions.add(() -> nameCharacter(game, name -> LayoutStore.duplicate(layout, name)));
        }
        addTemplates(names, actions, template -> nameCharacter(game, name -> store.createLayout(template, name)));
        showActions(getString(R.string.touch_new_character), names, actions);
    }

    private interface LayoutFactory {
        TouchLayout create(String name);
    }

    private void nameCharacter(TouchGame game, LayoutFactory factory) {
        String suggestion = LayoutStore.uniqueName(game, getString(R.string.touch_character));
        ui.prompt(R.string.touch_new_character, suggestion, 40, name -> {
            if (!name.isEmpty()) {
                TouchLayout layout = factory.create(LayoutStore.uniqueName(game, name));
                game.layouts.add(layout);
                saveAndRefresh();
                startActivity(LayoutEditorActivity.intent(this, layout));
            }
        });
    }

    private void addTemplates(List<String> names, List<Runnable> actions, Ui.OnValue<LayoutPresets.Template> onTemplate) {
        int[] titles = {R.string.touch_template_poe2, R.string.touch_template_gamepad, R.string.touch_template_empty};
        for (int i = 0; i < titles.length; i++) {
            LayoutPresets.Template template = LayoutPresets.Template.values()[i];
            names.add(getString(titles[i]));
            actions.add(() -> onTemplate.accept(template));
        }
    }

    private void createGame() {
        ui.prompt(R.string.touch_new_game, "", 40, name -> {
            if (name.isEmpty()) {
                return;
            }
            ui.checkNewGame(store, name, this::createCharacter, () -> {
                List<String> names = new ArrayList<>();
                List<Runnable> actions = new ArrayList<>();
                names.add(getString(R.string.ai_build_long));
                actions.add(() -> openAssistant(name));
                addTemplates(names, actions, template -> {
                    store.createGame(name, template);
                    saveAndRefresh();
                });
                showActions(getString(R.string.touch_choose_template), names, actions);
            });
        });
    }

    // Files

    private void export(TouchGame game, TouchLayout onlyLayout) {
        exportedGame = game.id;
        exportedLayout = onlyLayout == null ? null : onlyLayout.id;
        String name = onlyLayout == null ? game.name : game.name + " - " + onlyLayout.name;
        exportFile.launch(name.replaceAll("[\\\\/:*?\"<>|]", "_") + ".json");
    }

    private void writeExport(Uri file) {
        if (file == null) {
            return;
        }
        try (OutputStream out = getContentResolver().openOutputStream(file)) {
            TouchGame game = store.library().findGame(exportedGame);
            TouchLayout layout = store.library().findLayout(exportedLayout);
            if (game == null || (exportedLayout != null && layout == null)) {
                throw new IOException("It does not exist any more");
            }
            out.write(store.export(game, layout).getBytes(StandardCharsets.UTF_8));
            Toast.makeText(this, R.string.touch_exported, Toast.LENGTH_SHORT).show();
        } catch (IOException | RuntimeException e) {
            LimeLog.warning("Unable to export: " + e);
            Toast.makeText(this, R.string.touch_export_failed, Toast.LENGTH_LONG).show();
        }
    }

    private void importLayouts(Uri file) {
        if (file == null) {
            return;
        }
        try (InputStream in = getContentResolver().openInputStream(file)) {
            int count = store.importFrom(in);
            Toast.makeText(this, getString(R.string.touch_imported_layouts, count), Toast.LENGTH_LONG).show();
        } catch (IOException | RuntimeException e) {
            LimeLog.warning("Unable to import: " + e);
            Toast.makeText(this, R.string.touch_import_failed, Toast.LENGTH_LONG).show();
        }
        refresh();
    }

    private void importPictures(List<Uri> files) {
        if (files != null && !files.isEmpty()) {
            PictureImporter.start(this, files, count -> Toast.makeText(getApplicationContext(),
                    getString(R.string.touch_imported_pictures, count), Toast.LENGTH_LONG).show());
        }
    }

    private void importSkills(TextView button) {
        button.setEnabled(false);
        button.setText(R.string.touch_skills_loading);
        SkillCatalog.get(this).startImport(new SkillCatalog.Progress() {
            @Override
            public void onNames() {
            }

            @Override
            public void onIcons(int done, int total) {
                button.setText(getString(R.string.touch_skills_progress, done, total));
            }

            @Override
            public void onFinished(boolean complete) {
                button.setEnabled(true);
                button.setText(R.string.touch_skills_update);
                Toast.makeText(getApplicationContext(), complete ? R.string.touch_skills_finished
                        : R.string.touch_skills_failed, Toast.LENGTH_LONG).show();
            }
        });
    }

    // Choosing a layout in the list of apps

    /** Lets the user choose which layout an app of the host uses. */
    public static void chooseFor(Activity activity, String appKey, String appName) {
        LayoutStore store = LayoutStore.get(activity);
        TouchLayout current = store.layoutFor(appKey, appName);
        List<TouchLayout> layouts = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (TouchGame game : store.library().games) {
            for (TouchLayout layout : game.layouts) {
                layouts.add(layout);
                names.add(game.name + " · " + layout.name);
            }
        }
        new Ui(activity, IconLibrary.get(activity)).dialog()
                .setTitle(appName)
                .setSingleChoiceItems(names.toArray(new String[0]), layouts.indexOf(current), (dialog, which) -> {
                    store.library().remember(appKey, layouts.get(which));
                    store.save();
                    dialog.dismiss();
                })
                .setNeutralButton(R.string.touch_manage_layouts, (dialog, which) ->
                        activity.startActivity(new Intent(activity, LayoutsActivity.class)))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
}
