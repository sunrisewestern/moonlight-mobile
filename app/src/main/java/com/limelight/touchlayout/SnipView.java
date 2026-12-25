package com.limelight.touchlayout;

import android.annotation.SuppressLint;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.limelight.R;

/**
 * Cuts an icon out of a picture of the game. The frame moves with the finger wherever it touches,
 * so the finger does not have to cover the icon, and an enlarged preview shows the exact result.
 */
final class SnipView extends FrameLayout {
    private final Ui ui;
    private final Bitmap screen;
    private final Frame frame;

    SnipView(Ui ui, Bitmap screen, Runnable onCancel, Ui.OnValue<Bitmap> onCut) {
        super(ui.context);
        this.ui = ui;
        this.screen = screen;
        setBackgroundColor(0xFF0B0D10);
        frame = new Frame();
        addView(frame);

        LinearLayout buttons = ui.row();
        ui.addToRow(buttons, ui.iconButton("minus-thick", R.string.touch_decrease, () -> frame.resize(1 / 1.04f)), 0);
        ui.addToRow(buttons, ui.iconButton("plus-thick", R.string.touch_increase, () -> frame.resize(1.04f)), 0);
        ui.addToRow(buttons, ui.button(android.R.string.cancel, false, onCancel), 0);
        ui.addToRow(buttons, ui.button(R.string.touch_snip_use, true, () -> onCut.accept(frame.cut())), 0);
        TextView hint = ui.hint(R.string.touch_snip_hint);
        hint.setGravity(Gravity.CENTER_VERTICAL);
        hint.setMinHeight(ui.dp(38));
        FlowLayout flow = ui.flow(); // two lines on an upright screen
        flow.addView(hint);
        flow.addView(buttons);
        FrameLayout bar = new FrameLayout(ui.context);
        bar.setBackground(ui.shape(Ui.PANEL, 14));
        bar.setPadding(ui.dp(12), ui.dp(8), ui.dp(10), ui.dp(8));
        bar.addView(flow, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        LayoutParams params = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        params.topMargin = ui.dp(10);
        addView(bar, params);
    }

    private final class Frame extends View {
        private final Paint picture = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final Paint shade = new Paint();
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF shown = new RectF();
        /** Centre and size of the frame in pixels of the picture. */
        private float centerX = screen.getWidth() / 2f;
        private float centerY = screen.getHeight() / 2f;
        private float size = Math.min(screen.getWidth(), screen.getHeight()) * 0.09f;

        private float lastX, lastY, lastDistance;
        private boolean moved;

        Frame() {
            super(ui.context);
            shade.setColor(0x99000000);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(ui.dp(2));
            line.setColor(Ui.ACCENT);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            float scale = Math.min(w / (float) screen.getWidth(), h / (float) screen.getHeight());
            float width = screen.getWidth() * scale, height = screen.getHeight() * scale;
            shown.set((w - width) / 2, (h - height) / 2, (w + width) / 2, (h + height) / 2);
        }

        private float scale() {
            return shown.width() / screen.getWidth();
        }

        void resize(float factor) {
            size = Math.max(12, Math.min(Math.min(screen.getWidth(), screen.getHeight()), size * factor));
            move(0, 0);
        }

        private void move(float dx, float dy) {
            centerX = Math.max(size / 2, Math.min(screen.getWidth() - size / 2, centerX + dx));
            centerY = Math.max(size / 2, Math.min(screen.getHeight() - size / 2, centerY + dy));
            invalidate();
        }

        private Rect source() {
            int side = Math.max(1, Math.round(size));
            int left = Math.max(0, Math.min(screen.getWidth() - side, Math.round(centerX - size / 2)));
            int top = Math.max(0, Math.min(screen.getHeight() - side, Math.round(centerY - size / 2)));
            return new Rect(left, top, left + side, top + side);
        }

        Bitmap cut() {
            Rect rect = source();
            return Bitmap.createBitmap(screen, rect.left, rect.top, rect.width(), rect.height());
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouchEvent(MotionEvent event) {
            float x = event.getX(), y = event.getY();
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    moved = false;
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                    moved = true;
                    lastDistance = distance(event);
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (event.getPointerCount() > 1) {
                        float distance = distance(event);
                        if (lastDistance > 0) {
                            resize(distance / lastDistance);
                        }
                        lastDistance = distance;
                        return true;
                    }
                    if (moved || Math.hypot(x - lastX, y - lastY) > ui.dp(5)) {
                        if (moved) {
                            move((x - lastX) / scale(), (y - lastY) / scale());
                        }
                        moved = true;
                        break;
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (!moved) {
                        move((x - shown.left) / scale() - centerX, (y - shown.top) / scale() - centerY);
                    }
                    return true;
                case MotionEvent.ACTION_POINTER_UP:
                    int remaining = event.getActionIndex() == 0 ? 1 : 0;
                    x = event.getX(remaining);
                    y = event.getY(remaining);
                    break;
                default:
                    return true;
            }
            lastX = x;
            lastY = y;
            return true;
        }

        private float distance(MotionEvent event) {
            return (float) Math.hypot(event.getX(0) - event.getX(1), event.getY(0) - event.getY(1));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            canvas.drawBitmap(screen, null, shown, picture);
            float s = scale();
            float left = shown.left + (centerX - size / 2) * s, top = shown.top + (centerY - size / 2) * s;
            float side = size * s;
            canvas.drawRect(0, 0, getWidth(), top, shade);
            canvas.drawRect(0, top + side, getWidth(), getHeight(), shade);
            canvas.drawRect(0, top, left, top + side, shade);
            canvas.drawRect(left + side, top, getWidth(), top + side, shade);
            canvas.drawRect(left, top, left + side, top + side, line);

            // Preview in the corner that is farther away from the frame
            float preview = Math.min(ui.dp(120), getHeight() * 0.36f);
            float px = left + side / 2 > getWidth() / 2f ? ui.dp(16) : getWidth() - preview - ui.dp(16);
            float py = getHeight() - preview - ui.dp(16);
            RectF box = new RectF(px, py, px + preview, py + preview);
            canvas.drawBitmap(screen, source(), box, picture);
            canvas.drawRect(box, line);
            Path circle = new Path();
            circle.addRect(box, Path.Direction.CW);
            circle.addOval(box, Path.Direction.CCW);
            Paint corner = new Paint(Paint.ANTI_ALIAS_FLAG);
            corner.setColor(Color.argb(150, 0, 0, 0));
            canvas.drawPath(circle, corner); // what remains visible on a round button
        }
    }
}
