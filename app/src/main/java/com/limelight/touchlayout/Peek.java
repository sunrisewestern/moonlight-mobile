package com.limelight.touchlayout;

import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * Shows what is below a panel while one of its sliders is in use. Everything else of the panel is invisible
 * meanwhile, because it covers controls and makes the rest look darker than it is.
 */
final class Peek {
    /** How long the result can be looked at after the last change. */
    static final long LINGER_MS = 900;
    private static final int BACKGROUND = 0xD9161A20;

    private final Ui ui;
    private final View panel;
    private final boolean hides;
    private final Runnable onChanged;
    private final Runnable end = this::end;
    private final List<View> hidden = new ArrayList<>();
    private final List<Drawable> hiddenBackgrounds = new ArrayList<>();
    private View slider;

    /**
     * @param panel     the outermost view that belongs to the panel
     * @param hides     whether the panel covers the controls and has to get out of the way
     * @param onChanged is called when {@link #isActive} has changed
     */
    Peek(Ui ui, View panel, boolean hides, Runnable onChanged) {
        this.ui = ui;
        this.panel = panel;
        this.hides = hides;
        this.onChanged = onChanged;
    }

    /** Adds a slider with some space around it, so that it can be read on every picture. */
    void add(LinearLayout column, View slider, float marginTop) {
        int x = ui.dp(10), y = ui.dp(8);
        slider.setPadding(x, y, x, y);
        ui.add(column, slider, marginTop);
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) slider.getLayoutParams();
        params.setMargins(-x, params.topMargin - y, -x, -y);
        column.setClipToPadding(false);
    }

    boolean isActive() {
        return slider != null;
    }

    void start(View slider) {
        panel.removeCallbacks(end);
        if (this.slider == slider) {
            return;
        }
        end();
        this.slider = slider;
        if (hides) {
            hidePanel();
        }
        onChanged.run();
    }

    private void hidePanel() {
        for (View view = slider; view != panel; view = (View) view.getParent()) {
            ViewGroup parent = (ViewGroup) view.getParent();
            for (int i = 0; i < parent.getChildCount(); i++) {
                View child = parent.getChildAt(i);
                if (child != view && child.getVisibility() == View.VISIBLE) {
                    child.setVisibility(View.INVISIBLE);
                    hidden.add(child);
                }
            }
            Drawable background = parent.getBackground();
            if (background != null) {
                background.setAlpha(0);
                hiddenBackgrounds.add(background);
            }
        }
        slider.setBackground(ui.shape(BACKGROUND, 12));
    }

    void endSoon() {
        panel.removeCallbacks(end);
        panel.postDelayed(end, LINGER_MS);
    }

    void end() {
        panel.removeCallbacks(end);
        if (slider == null) {
            return;
        }
        for (View view : hidden) {
            view.setVisibility(View.VISIBLE);
        }
        hidden.clear();
        for (Drawable background : hiddenBackgrounds) {
            background.setAlpha(255); // of its colour, which can be translucent itself
        }
        hiddenBackgrounds.clear();
        slider.setBackground(null);
        slider = null;
        onChanged.run();
    }
}
