package com.limelight.preferences;

import android.os.Bundle;

/** The settings of the app. */
public class StreamSettings extends SettingsActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        showSettings(savedInstanceState);
    }
}
