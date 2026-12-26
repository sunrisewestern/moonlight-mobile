package com.limelight.touchlayout;

import android.annotation.SuppressLint;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

import androidx.annotation.NonNull;

/** Shows how a layout looks during the game. */
@SuppressLint("ViewConstructor")
final class LayoutPreview extends View {
    private final ElementRenderer renderer;
    private final TouchLayout layout;
    private final float aspect;
    private final boolean menuPage;
    private final float corner;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();

    /** @param aspect the width of the screen divided by its height */
    LayoutPreview(Ui ui, ElementRenderer renderer, TouchLayout layout, float aspect, boolean menuPage) {
        super(ui.context);
        this.renderer = renderer;
        this.layout = layout;
        this.aspect = aspect;
        this.menuPage = menuPage;
        this.corner = ui.dp(10);
        setContentDescription(layout.name);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        setMeasuredDimension(width, Math.round(width / aspect));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        box.set(0, 0, w, h);
        paint.setShader(new LinearGradient(0, 0, w, h, 0xFF39424F, 0xFF161A20, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        canvas.drawRoundRect(box, corner, corner, paint);
        renderer.drawPage(canvas, layout, new LayoutGeometry(getWidth(), getHeight()), menuPage);
    }
}
