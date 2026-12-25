package com.limelight.utils;

import android.content.Context;

import androidx.annotation.StringRes;

import java.io.IOException;

/** A failure with a text for the user. */
public class LocalizedException extends IOException {
    @StringRes
    private final int text;
    private final Object[] arguments;

    public LocalizedException(@StringRes int text, Object... arguments) {
        super("Text " + text);
        this.text = text;
        this.arguments = arguments;
    }

    public final String getText(Context context) {
        return context.getString(text, arguments);
    }

    /** For tests and to react to a certain failure. */
    public final boolean is(@StringRes int text) {
        return this.text == text;
    }
}
