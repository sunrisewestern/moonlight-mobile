package com.limelight;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.preference.PreferenceManager;

import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.preferences.SettingsActivity;
import com.limelight.profiles.InMemoryPreferences;
import com.limelight.profiles.ProfilesManager;
import com.limelight.profiles.SettingsProfile;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class EditProfileActivity extends SettingsActivity {
    private static final String STATE_NAME = "name";

    private String profileUuid;
    private SettingsProfile currentProfile;
    private InMemoryPreferences inMemoryPrefs;
    private String pendingProfileName; // Holds new name for unsaved profiles

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // The pages need the settings when they are restored
        profileUuid = getIntent().getStringExtra("profileUuid");
        for (SettingsProfile profile : ProfilesManager.getInstance().getProfiles()) {
            if (profile.getUuid().toString().equals(profileUuid)) {
                currentProfile = profile;
            }
        }
        Object retained = getLastCustomNonConfigurationInstance();
        if (retained instanceof InMemoryPreferences) {
            inMemoryPrefs = (InMemoryPreferences) retained;
        } else {
            PreferenceConfiguration.readPreferences(this); // saves defaults that depend on the device
            inMemoryPrefs = new InMemoryPreferences(currentProfile != null ? currentProfile.getOptions()
                    : PreferenceManager.getDefaultSharedPreferences(this).getAll());
        }
        if (savedInstanceState != null) {
            pendingProfileName = savedInstanceState.getString(STATE_NAME);
        }
        super.onCreate(savedInstanceState);

        if (profileUuid != null && currentProfile == null) {
            Toast.makeText(this, R.string.profile_manager_profile_not_found, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        showSettings(savedInstanceState);
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle state) {
        super.onSaveInstanceState(state);
        state.putString(STATE_NAME, pendingProfileName);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.edit_profile_menu, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();

        if (id == R.id.action_save) {
            saveProfile();
            return true;
        } else if (id == R.id.action_rename) {
            showRenameDialog();
            return true;
        }

        return super.onOptionsItemSelected(item);
    }

    private void saveProfile() {
        // Get the profile options from our in-memory prefs
        Map<String, Object> profileOptions = new HashMap<>(inMemoryPrefs.getAll());

        String displayName;

        if (currentProfile != null) {
            // Update existing profile
            currentProfile.setOptions(profileOptions);
            currentProfile.setModifiedUtc(System.currentTimeMillis());
            displayName = currentProfile.getName();
            ProfilesManager.getInstance().update(currentProfile);
        } else {
            // Create new profile
            String profileName = pendingProfileName != null ? pendingProfileName.trim() : null;
            if (profileName == null || profileName.isEmpty()) {
                profileName = getString(R.string.profile_manager_profile) + (ProfilesManager.getInstance().getProfiles().size() + 1);
            }
            long now = System.currentTimeMillis();
            SettingsProfile newProfile = new SettingsProfile(
                UUID.randomUUID(),
                profileName,
                now,
                now,
                profileOptions
            );
            displayName = profileName;
            ProfilesManager.getInstance().add(newProfile);
        }

        if (ProfilesManager.getInstance().save(this)) {
            // Show confirmation Toast
            Toast.makeText(this,
                    getString(R.string.profile_manager_profile_saved, displayName),
                    Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, R.string.profile_manager_failed_to_save, Toast.LENGTH_LONG).show();
        }

        finish();
    }

    private void showRenameDialog() {
        final android.widget.EditText input = new android.widget.EditText(this);
        String initial = currentProfile != null ? currentProfile.getName() : (pendingProfileName != null ? pendingProfileName : "");
        input.setText(initial);
        input.setSelection(initial.length());

        new AlertDialog.Builder(this)
                .setTitle(R.string.profile_manager_edit_profile_name)
                .setView(input)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    String newName = input.getText().toString().trim();
                    if (newName.isEmpty()) {
                        Toast.makeText(this, R.string.profile_manager_name_cannot_be_blank, Toast.LENGTH_SHORT).show();
                        return;
                    }

                    if (currentProfile != null) {
                        currentProfile.setName(newName);
                        currentProfile.setModifiedUtc(System.currentTimeMillis());
                        ProfilesManager.getInstance().update(currentProfile);
                    } else {
                        pendingProfileName = newName;
                    }
                    showTitle();
                })
                .setNegativeButton(getString(R.string.cancel), null)
                .show();
    }

    @Override
    public SharedPreferences editedPreferences() {
        return inMemoryPrefs;
    }

    @Override
    protected CharSequence settingsTitle() {
        String name = currentProfile != null ? currentProfile.getName() : pendingProfileName;
        return currentProfile != null ? getString(R.string.profile_manager_edit_profile_with, name)
                : name == null ? getString(R.string.profile_manager_new_profile)
                : getString(R.string.profile_manager_new_profile_with, name);
    }

    @Override
    protected CharSequence settingsSubtitle() {
        return getString(R.string.settings_changed_pages);
    }

    /** Keeps the changes when the activity is created anew. */
    @Override
    public Object onRetainCustomNonConfigurationInstance() {
        return inMemoryPrefs;
    }
}
