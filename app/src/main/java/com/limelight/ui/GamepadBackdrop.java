package com.limelight.ui;

import android.content.Context;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;

import androidx.appcompat.widget.AppCompatTextView;

import com.limelight.R;

/** Covers the empty picture while this phone is only a gamepad, and tells what touching it does. */
public final class GamepadBackdrop extends AppCompatTextView {
    private static final int BACKGROUND = 0xFF0C0E12;
    private static final int TITLE = 0xFF6F7886;
    private static final int HINT = 0xFF565E6B;
    /** The controls are on both sides, so the text has to be narrow. */
    private static final int WIDTH_DP = 190;

    private String game;
    private boolean touchpad = true;

    public GamepadBackdrop(Context context) {
        super(context);
        setBackgroundColor(BACKGROUND);
        setGravity(Gravity.CENTER);
        setTextSize(12);
        setTextColor(HINT);
        setLineSpacing(0, 1.15f);
        showText();
    }

    /** The game that is running on the host. */
    public void setGame(String game) {
        this.game = game;
        showText();
    }

    /** Whether touches between the controls move the mouse. */
    public void setTouchpad(boolean touchpad) {
        if (this.touchpad != touchpad) {
            this.touchpad = touchpad;
            showText();
        }
    }

    private void showText() {
        SpannableStringBuilder text = new SpannableStringBuilder(
                game == null ? getContext().getString(R.string.gamepad_mode_title) : game);
        int end = text.length();
        text.setSpan(new RelativeSizeSpan(1.25f), 0, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new ForegroundColorSpan(TITLE), 0, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.append("\n").append(getContext().getString(
                touchpad ? R.string.gamepad_mode_touchpad : R.string.gamepad_mode_buttons));
        setText(text);
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        int side = Math.max(0, (width - Math.round(WIDTH_DP * getResources().getDisplayMetrics().density)) / 2);
        if (side != getPaddingLeft()) {
            post(() -> setPadding(side, 0, side, 0));
        }
    }
}
