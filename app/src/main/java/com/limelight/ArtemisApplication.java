package com.limelight;

import android.app.Application;
import android.content.res.Resources;
import android.widget.Toast;

import com.limelight.backup.AutoBackup;
import com.limelight.profiles.ProfilesManager;
import com.limelight.utils.AppLanguage;

public class ArtemisApplication extends Application {
    /** Resources in the language of the app's settings, which can change while the app is running. */
    private Resources localized;
    private String language;

    @Override
    public void onCreate() {
        super.onCreate();
        ProfilesManager profilesManager = ProfilesManager.getInstance();
        if (!profilesManager.load(this)) {
            Toast.makeText(this, R.string.profile_manager_failed_to_load, Toast.LENGTH_LONG).show();
        }
        AutoBackup.schedule(this, false);
    }

    @Override
    public synchronized Resources getResources() {
        if (getBaseContext() == null) {
            return super.getResources();
        }
        String chosen = AppLanguage.chosen(getBaseContext());
        if (localized == null || !chosen.equals(language)) {
            localized = AppLanguage.wrap(getBaseContext()).getResources();
            language = chosen;
        }
        return localized;
    }
}
