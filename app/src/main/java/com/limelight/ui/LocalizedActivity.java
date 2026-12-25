package com.limelight.ui;

import android.content.Context;

import androidx.appcompat.app.AppCompatActivity;

import com.limelight.utils.AppLanguage;

/** An activity in the language of the app's settings. */
public abstract class LocalizedActivity extends AppCompatActivity {
    private String language;

    @Override
    protected void attachBaseContext(Context base) {
        language = AppLanguage.chosen(base);
        super.attachBaseContext(AppLanguage.wrap(base));
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (!AppLanguage.chosen(this).equals(language)) {
            onLanguageChanged();
        }
    }

    /** The user has chosen another language while this activity was in the background. */
    protected void onLanguageChanged() {
        recreate();
    }
}
