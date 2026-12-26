package com.limelight.ai;

import android.content.Context;
import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceFragmentCompat;

import com.limelight.R;
import com.limelight.preferences.SettingsFragment;

import java.util.ArrayList;
import java.util.List;

/** The page of the settings for the assistant and the services that it uses. */
public class AiFragment extends PreferenceFragmentCompat {
    private AssistantDialog assistant;
    private ServiceEditor editor;
    private PainterEditor painterEditor;

    @Override
    public void onCreatePreferences(@Nullable Bundle state, @Nullable String rootKey) {
        setPreferencesFromResource(R.xml.ai, rootKey);
        for (int i = 0; i < getPreferenceScreen().getPreferenceCount(); i++) {
            Preference preference = getPreferenceScreen().getPreference(i);
            SettingsFragment.useLayout(preference);
            preference.setIconSpaceReserved(false);
        }
        findPreference("ai_open").setOnPreferenceClickListener(preference -> {
            if (Providers.current(requireContext()) == null) {
                chooseService();
            } else {
                assistant = AssistantDialog.show(requireActivity(), null, new AssistantDialog.Host() {
                    @Override
                    public void onClosed() {
                        assistant = null;
                    }
                });
            }
            return true;
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        showServices();
    }

    @Override
    public void onDestroyView() {
        if (assistant != null) {
            assistant.dismiss();
        }
        if (editor != null) {
            editor.dismiss();
        }
        if (painterEditor != null) {
            painterEditor.dismiss();
        }
        super.onDestroyView();
    }

    private void showServices() {
        if (!isAdded()) {
            return;
        }
        Context context = requireContext();
        PreferenceCategory category = findPreference("ai_services");
        category.removeAll();
        List<Provider> providers = Providers.all(context);
        Provider current = Providers.current(context);
        for (Provider provider : providers) {
            Preference preference = new Preference(context);
            preference.setTitle(provider.name);
            String model = provider.model.isEmpty() ? getString(R.string.ai_no_model) : provider.model;
            preference.setSummary(providers.size() > 1 && provider.id.equals(current.id) ? getString(R.string.ai_in_use, model) : model);
            preference.setOnPreferenceClickListener(p -> {
                edit(provider, false);
                return true;
            });
            add(category, preference, "ai_service_" + provider.id);
        }
        if (providers.size() > 1) {
            Preference choose = new Preference(context);
            choose.setTitle(R.string.ai_used_service);
            choose.setSummary(current.name);
            choose.setOnPreferenceClickListener(p -> {
                chooseUsed(providers, current);
                return true;
            });
            add(category, choose, "ai_used_service");
        }
        if (!providers.isEmpty()) {
            Provider painter = Providers.painter(context);
            Preference choose = new Preference(context);
            choose.setTitle(R.string.ai_painter);
            choose.setSummary(painter == null ? getString(R.string.ai_painter_follow) : Providers.describe(painter));
            choose.setOnPreferenceClickListener(p -> {
                painterEditor = PainterEditor.show(requireActivity(), () -> {
                    painterEditor = null;
                    showServices();
                });
                return true;
            });
            add(category, choose, "ai_painter");
        }
        Preference add = new Preference(context);
        add.setTitle(R.string.ai_add_service);
        add.setSummary(R.string.ai_add_service_summary);
        add.setOnPreferenceClickListener(p -> {
            chooseService();
            return true;
        });
        add(category, add, "ai_add_service");
    }

    private static void add(PreferenceCategory category, Preference preference, String key) {
        preference.setKey(key);
        preference.setPersistent(false);
        preference.setIconSpaceReserved(false);
        SettingsFragment.useLayout(preference);
        category.addPreference(preference);
    }

    private void chooseUsed(List<Provider> providers, Provider current) {
        List<String> names = new ArrayList<>();
        int selected = 0;
        for (Provider provider : providers) {
            if (provider.id.equals(current.id)) {
                selected = names.size();
            }
            names.add(provider.name);
        }
        new AlertDialog.Builder(requireContext()).setTitle(R.string.ai_used_service)
                .setSingleChoiceItems(names.toArray(new String[0]), selected, (dialog, which) -> {
                    Providers.select(requireContext(), providers.get(which));
                    showServices();
                    dialog.dismiss();
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private void chooseService() {
        String[] names = new String[Provider.PRESETS.length + 1];
        for (int i = 0; i < Provider.PRESETS.length; i++) {
            Provider.Preset preset = Provider.PRESETS[i];
            names[i] = preset.protocol == Provider.Protocol.chatgpt ? getString(R.string.ai_chatgpt_account) : preset.name;
        }
        names[names.length - 1] = getString(R.string.ai_custom_service);
        new AlertDialog.Builder(requireContext()).setTitle(R.string.ai_add_service).setItems(names, (dialog, which) ->
                edit(which < Provider.PRESETS.length ? Provider.of(Provider.PRESETS[which]) : new Provider(), true))
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void edit(Provider provider, boolean isNew) {
        editor = new ServiceEditor(requireContext(), provider.copy(), isNew, () -> {
            editor = null;
            showServices();
        });
    }
}
