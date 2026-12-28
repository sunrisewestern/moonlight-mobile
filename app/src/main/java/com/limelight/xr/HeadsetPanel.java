package com.limelight.xr;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;

import com.limelight.touchlayout.Ui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The panel in front of the stream: messages, hints and the menu. Dialogs of Android cannot be seen
 * in immersive mode, so it is a picture that the headset shows.
 */
final class HeadsetPanel {
    static final int WIDTH = 1200;
    static final int HEIGHT = 900;
    private static final int PADDING = 56;
    private static final int ROW = 84;
    private static final int GAP = 16;

    /** One line that can be chosen. */
    static final class Item {
        final String label;
        final Runnable onClick;
        /** For a setting: its value now, and what left (-1) and right (1) do. */
        final Setting setting;

        Item(String label, Runnable onClick) {
            this(label, onClick, null);
        }

        Item(String label, Setting setting) {
            this(label, null, setting);
        }

        private Item(String label, Runnable onClick, Setting setting) {
            this.label = label;
            this.onClick = onClick;
            this.setting = setting;
        }
    }

    interface Setting {
        String value();

        void change(int steps);
    }

    private String title = "";
    private String message = "";
    private String footer = "";
    private List<Item> items = Collections.emptyList();
    private Runnable onBack;
    private int selected;
    private boolean visible;

    /** Shows text and maybe choices. Without choices, the controllers go on controlling the game. */
    void show(String title, String message, String footer, List<Item> items, Runnable onBack) {
        this.title = title;
        this.message = message;
        this.footer = footer;
        this.items = new ArrayList<>(items);
        this.onBack = onBack;
        selected = 0;
        visible = true;
    }

    void hide() {
        visible = false;
        items = Collections.emptyList();
        onBack = null;
    }

    boolean isVisible() {
        return visible;
    }

    boolean hasChoices() {
        return visible && !items.isEmpty();
    }

    List<Item> items() {
        return items;
    }

    int selected() {
        return selected;
    }

    String message() {
        return message;
    }

    // Input. Each returns whether the picture has to be drawn again.

    boolean move(int steps) {
        if (!hasChoices()) {
            return false;
        }
        selected = (selected + steps + items.size()) % items.size();
        return true;
    }

    boolean change(int steps) {
        if (!hasChoices() || items.get(selected).setting == null) {
            return false;
        }
        items.get(selected).setting.change(steps);
        return true;
    }

    void click() {
        if (hasChoices() && items.get(selected).onClick != null) {
            items.get(selected).onClick.run();
        }
    }

    void back() {
        if (hasChoices() && onBack != null) {
            onBack.run();
        }
    }

    private static TextPaint paint(float size, int color, boolean bold) {
        TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        paint.setTextSize(size);
        paint.setColor(color);
        if (bold) {
            paint.setTypeface(Typeface.DEFAULT_BOLD);
        }
        return paint;
    }

    private static StaticLayout text(String text, TextPaint paint) {
        return new StaticLayout(text, paint, WIDTH - 2 * PADDING, Layout.Alignment.ALIGN_NORMAL, 1.1f, 0, false);
    }

    /** The whole picture. What is not used stays transparent. */
    Bitmap draw() {
        Bitmap picture = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(picture);
        StaticLayout titleText = text(title, paint(48, Ui.TEXT, true));
        StaticLayout messageText = text(message, paint(34, items.isEmpty() ? Ui.TEXT : Ui.MUTED, false));
        StaticLayout footerText = text(footer, paint(28, Ui.MUTED, false));
        int height = 2 * PADDING - GAP + items.size() * ROW;
        height += title.isEmpty() ? 0 : titleText.getHeight() + GAP;
        height += footer.isEmpty() ? 0 : footerText.getHeight() + GAP + (items.isEmpty() ? 0 : GAP);
        // The choices have to fit in any case
        int messageHeight = message.isEmpty() ? 0 : fittingHeight(messageText, HEIGHT - height - GAP);
        height += message.isEmpty() ? 0 : messageHeight + GAP;

        Paint background = new Paint(Paint.ANTI_ALIAS_FLAG);
        background.setColor(Ui.PANEL);
        background.setAlpha(0xF0);
        float top = (HEIGHT - height) / 2f;
        canvas.drawRoundRect(new RectF(0, top, WIDTH, top + height), 40, 40, background);
        canvas.clipRect(0, top, WIDTH, top + height);

        float y = top + PADDING;
        y = draw(canvas, titleText, title, titleText.getHeight(), y);
        y = draw(canvas, messageText, message, messageHeight, y);
        for (int i = 0; i < items.size(); i++) {
            drawItem(canvas, items.get(i), i == selected, y);
            y += ROW;
        }
        draw(canvas, footerText, footer, footerText.getHeight(), items.isEmpty() ? y : y + GAP);
        return picture;
    }

    /** The height of all lines that can be shown completely. */
    private static int fittingHeight(StaticLayout layout, int available) {
        int lines = layout.getLineCount();
        while (lines > 0 && layout.getLineBottom(lines - 1) > available) {
            lines--;
        }
        return lines == 0 ? 0 : layout.getLineBottom(lines - 1);
    }

    private static float draw(Canvas canvas, StaticLayout layout, String text, int height, float y) {
        if (text.isEmpty()) {
            return y;
        }
        canvas.save();
        canvas.translate(PADDING, y);
        canvas.clipRect(0, 0, WIDTH, height);
        layout.draw(canvas);
        canvas.restore();
        return y + height + GAP;
    }

    private static void drawItem(Canvas canvas, Item item, boolean isSelected, float y) {
        RectF box = new RectF(PADDING - 24, y + 4, WIDTH - PADDING + 24, y + ROW - 4);
        if (isSelected) {
            Paint background = new Paint(Paint.ANTI_ALIAS_FLAG);
            background.setColor(Ui.ACCENT);
            canvas.drawRoundRect(box, 20, 20, background);
        }
        TextPaint paint = paint(36, isSelected ? Ui.ON_ACCENT : Ui.TEXT, isSelected);
        float baseline = box.centerY() - (paint.ascent() + paint.descent()) / 2;
        String value = item.setting == null ? "" : "‹  " + item.setting.value() + "  ›";
        float valueWidth = paint.measureText(value);
        CharSequence label = TextUtils.ellipsize(item.label, paint, WIDTH - 2 * PADDING - valueWidth - 24, TextUtils.TruncateAt.END);
        canvas.drawText(label, 0, label.length(), PADDING, baseline, paint);
        canvas.drawText(value, WIDTH - PADDING - valueWidth, baseline, paint);
    }
}
