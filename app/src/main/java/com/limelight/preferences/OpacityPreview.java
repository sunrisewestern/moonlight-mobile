package com.limelight.preferences;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.appcompat.content.res.AppCompatResources;

import com.limelight.R;

/** Samples of on-screen controls on a dark and on a bright picture, for choosing how opaque they are. */
@SuppressLint("ViewConstructor")
final class OpacityPreview extends View {
    private enum Sample { BUTTONS, STICK, KEYBOARD }

    private static final int COUNT = 4;
    private static final int[] BUTTONS = {R.drawable.facebutton_a, R.drawable.facebutton_b, R.drawable.facebutton_x, R.drawable.facebutton_y};
    private static final String[] NAMES = {"A", "B", "X", "Y"};
    private static final int HEIGHT_DP = 84;

    private final Sample sample;
    private final boolean outlines;
    private final float density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint background = new Paint();
    private final RectF box = new RectF();
    private int percent;

    /** Returns null if the preference is not about the opacity of controls. */
    @Nullable
    static OpacityPreview of(Context context, String key) {
        switch (String.valueOf(key)) {
            case "seekbar_osc_opacity":
                return new OpacityPreview(context, Sample.BUTTONS);
            case "seekbar_osc_free_analog_stick_opacity":
                return new OpacityPreview(context, Sample.STICK);
            case "seekbar_keyboard_axi_opacity":
                return new OpacityPreview(context, Sample.KEYBOARD);
            default:
                return null;
        }
    }

    private OpacityPreview(Context context, Sample sample) {
        super(context);
        this.sample = sample;
        outlines = PreferenceConfiguration.readPreferences(context).enableOnScreenStyleOfficial;
        density = getResources().getDisplayMetrics().density;
        paint.setTextAlign(Paint.Align.CENTER);
    }

    void setPercent(int percent) {
        this.percent = percent;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(getDefaultSize(0, widthMeasureSpec), Math.round(HEIGHT_DP * density));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        background.setShader(new LinearGradient(0, 0, w, 0, 0xFF101418, 0xFFE6DCC4, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.drawPaint(background);
        float step = (float) getWidth() / COUNT, y = getHeight() / 2f, radius = Math.min(step, getHeight()) * 0.36f;
        if (sample == Sample.KEYBOARD) {
            canvas.saveLayerAlpha(0, 0, getWidth(), getHeight(), percent * 255 / 100);
            canvas.drawColor(0xFF212121);
        }
        for (int i = 0; i < COUNT; i++) {
            float x = (i + 0.5f) * step;
            switch (sample) {
                case BUTTONS:
                    drawButton(canvas, i, x, y, radius);
                    break;
                case STICK:
                    drawStick(canvas, x, y, radius);
                    break;
                default:
                    drawKey(canvas, i, x, y, step * 0.46f, radius);
                    break;
            }
        }
        if (sample == Sample.KEYBOARD) {
            canvas.restore();
        }
    }

    private int withOpacity(int color) {
        return (percent * 255 / 100) << 24 | (color & 0x00FFFFFF);
    }

    private void drawButton(Canvas canvas, int index, float x, float y, float radius) {
        if (outlines) {
            paint.setColor(withOpacity(0xFF888888));
            paint.setStrokeWidth(2 * density);
            paint.setStyle(Paint.Style.STROKE);
            canvas.drawCircle(x, y, radius, paint);
            drawText(canvas, NAMES[index], x, y, radius);
        } else {
            drawDrawable(canvas, BUTTONS[index], x, y, radius, radius, percent * 255 / 100);
        }
    }

    private void drawStick(Canvas canvas, float x, float y, float radius) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(withOpacity(0xFFF5F5F9));
        canvas.drawCircle(x, y, radius, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2 * density);
        paint.setColor(withOpacity(0xFF7272ED));
        canvas.drawCircle(x, y, radius * 0.3f, paint);
        canvas.drawCircle(x + radius * 0.45f, y - radius * 0.3f, radius * 0.2f, paint);
    }

    private void drawKey(Canvas canvas, int index, float x, float y, float halfWidth, float halfHeight) {
        drawDrawable(canvas, R.drawable.bg_ax_keyboard_button, x, y, halfWidth, halfHeight, 255);
        paint.setColor(0xFFFFFFFF);
        drawText(canvas, NAMES[index], x, y, halfHeight);
    }

    private void drawText(Canvas canvas, String text, float x, float y, float size) {
        paint.setStyle(Paint.Style.FILL);
        paint.setTextSize(size * 0.8f);
        canvas.drawText(text, x, y - (paint.ascent() + paint.descent()) / 2, paint);
    }

    private void drawDrawable(Canvas canvas, int id, float x, float y, float halfWidth, float halfHeight, int alpha) {
        Drawable drawable = AppCompatResources.getDrawable(getContext(), id);
        if (drawable != null) {
            box.set(x - halfWidth, y - halfHeight, x + halfWidth, y + halfHeight);
            drawable = drawable.mutate();
            drawable.setBounds(Math.round(box.left), Math.round(box.top), Math.round(box.right), Math.round(box.bottom));
            drawable.setAlpha(alpha);
            drawable.draw(canvas);
        }
    }
}
