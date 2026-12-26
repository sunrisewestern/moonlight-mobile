package com.limelight.touchlayout;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

import java.util.Collections;
import java.util.Map;

/** Draws controls. The stream, the editor and the previews all use it, so they look the same. */
final class ElementRenderer {
    /** A knob reaches this far beyond the ring of its stick, in radii. */
    static final float STICK_EXTENT = 1.46f;
    private static final float KNOB_SIZE = 0.42f;
    private static final int UPPER_EDGE = -1, LOWER_EDGE = 1;

    private final IconLibrary icons;
    /** Pictures that are not in the library yet. */
    private final Map<String, Bitmap> newPictures;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint picture = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Matrix matrix = new Matrix();
    private final Path arrow = new Path();
    private final RectF box = new RectF();

    ElementRenderer(IconLibrary icons) {
        this(icons, Collections.emptyMap());
    }

    ElementRenderer(IconLibrary icons, Map<String, Bitmap> newPictures) {
        this.icons = icons;
        this.newPictures = newPictures;
        line.setStyle(Paint.Style.STROKE);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    }

    private Bitmap picture(String icon) {
        Bitmap bitmap = newPictures.get(icon);
        return bitmap != null ? bitmap : icons.picture(icon);
    }

    /** Draws a whole page, for example as a preview. */
    void drawPage(Canvas canvas, TouchLayout layout, LayoutGeometry geometry, boolean menuPage) {
        for (int pass = 0; pass < 2; pass++) {
            for (TouchElement element : layout.visible(menuPage)) {
                if (element.isStick() == (pass == 0)) {
                    draw(canvas, layout, element, geometry, null, layout.opacity * element.opacity);
                }
            }
        }
    }

    /** Draws a control at its place on the screen. The state is null if it is not in use. */
    void draw(Canvas canvas, TouchLayout layout, TouchElement element, LayoutGeometry geometry,
              TouchEngine.State state, float alpha) {
        if (element.isStick()) {
            drawStick(canvas, layout, element, geometry, state, alpha);
        } else {
            drawButton(canvas, layout, element, geometry, state, alpha);
        }
    }

    private static void color(Paint paint, int color, float alpha) {
        paint.setColor(color);
        paint.setAlpha(Math.round(255 * Math.max(0, Math.min(1, alpha))));
    }

    private void drawButton(Canvas canvas, TouchLayout layout, TouchElement e, LayoutGeometry g,
                            TouchEngine.State state, float alpha) {
        boolean pressed = state != null && state.pressed;
        float glow = !pressed ? 0 : state.waiting ? 0.2f : 0.45f;
        float shrink = pressed ? 0.95f : 1;
        float cx = g.centerX(e), cy = g.centerY(e);
        float w = g.width(e) * shrink, h = g.height(e) * shrink;
        float size = Math.min(w, h);

        String icon = IconLibrary.iconOf(e);
        Bitmap bitmap = picture(icon);
        Path glyph = icons.glyph(icon);

        box.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2);
        if (e.shape != TouchElement.Shape.none) {
            color(fill, pressed ? e.color : Color.BLACK, (pressed ? glow : 0.42f) * alpha);
            drawShape(canvas, e.shape, fill);
        }
        if (bitmap != null) {
            drawPicture(canvas, e, bitmap, cx, cy, w, h, glow, alpha);
        } else if (glyph != null) {
            drawGlyph(canvas, glyph, cx, cy, size * (e.iconScale > 0 ? e.iconScale : 0.56f), e.color, alpha);
        }
        if (e.shape != TouchElement.Shape.none) {
            float stroke = size * 0.03f;
            line.setStrokeWidth(stroke);
            color(line, e.color, (pressed ? 1 : 0.72f) * alpha);
            box.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2);
            box.inset(stroke / 2, stroke / 2);
            drawShape(canvas, e.shape, line);
        }

        String label = layout.showLabels ? e.label.trim() : "";
        String keys = layout.showKeys ? e.keyNames() : "";
        if (bitmap == null && glyph == null) {
            drawText(canvas, label.isEmpty() ? e.keyNames() : label, cx, cy, w * 0.76f, size * 0.36f, e.color, alpha);
            if (!label.isEmpty()) {
                drawTag(canvas, keys, e, g, h, LOWER_EDGE, 0.17f, alpha);
            }
        } else {
            if (e.icon == null) {
                keys = ""; // the icon stands for the key
            }
            if (label.isEmpty()) {
                drawTag(canvas, keys, e, g, h, LOWER_EDGE, 0.17f, alpha);
            } else {
                drawTag(canvas, label, e, g, h, LOWER_EDGE, 0.19f, alpha);
                drawTag(canvas, keys, e, g, h, UPPER_EDGE, 0.16f, alpha);
            }
        }
        if (state != null && state.moving) {
            drawDirection(canvas, e, g, state, alpha);
        }
    }

    /** An arrowhead outside of the button, where the finger does not hide it. */
    private void drawDirection(Canvas canvas, TouchElement e, LayoutGeometry g, TouchEngine.State state, float alpha) {
        float length = (float) Math.hypot(state.knobX, state.knobY);
        if (length == 0) {
            return;
        }
        float x = Math.abs(state.knobX / length), y = Math.abs(state.knobY / length);
        float halfWidth = g.width(e) / 2, halfHeight = g.height(e) / 2;
        float edge = e.shape == TouchElement.Shape.round || e.shape == TouchElement.Shape.square
                ? Math.min(halfWidth / Math.max(x, 0.001f), halfHeight / Math.max(y, 0.001f)) : Math.min(halfWidth, halfHeight);
        arrow.rewind();
        arrow.moveTo(edge + 0.036f * g.unit, 0);
        arrow.lineTo(edge + 0.006f * g.unit, 0.024f * g.unit);
        arrow.lineTo(edge + 0.006f * g.unit, -0.024f * g.unit);
        arrow.close();
        canvas.save();
        canvas.translate(g.centerX(e), g.centerY(e));
        canvas.rotate((float) Math.toDegrees(Math.atan2(state.knobY, state.knobX)));
        float strength = (0.45f + 0.5f * Math.min(1, length)) * alpha;
        if (state.waiting) { // it only points somewhere so far
            line.setStrokeWidth(0.004f * g.unit);
            color(line, Color.WHITE, strength);
            canvas.drawPath(arrow, line);
        } else {
            color(fill, Color.WHITE, strength);
            canvas.drawPath(arrow, fill);
        }
        canvas.restore();
    }

    private void drawShape(Canvas canvas, TouchElement.Shape shape, Paint paint) {
        if (shape == TouchElement.Shape.round || shape == TouchElement.Shape.square) {
            float radius = Math.min(box.width(), box.height()) * (shape == TouchElement.Shape.round ? 0.26f : 0.06f);
            canvas.drawRoundRect(box, radius, radius, paint);
        } else {
            canvas.drawOval(box, paint);
        }
    }

    /** Fills the button with the picture. A shader keeps the edge smooth, unlike clipping. */
    private void drawPicture(Canvas canvas, TouchElement e, Bitmap bitmap, float cx, float cy, float w, float h,
                             float glow, float alpha) {
        float zoom = e.iconScale > 0 ? e.iconScale : 1;
        float scale = zoom * Math.max(w / bitmap.getWidth(), h / bitmap.getHeight());
        matrix.setScale(scale, scale);
        matrix.postTranslate(cx - bitmap.getWidth() * scale / 2, cy - bitmap.getHeight() * scale / 2);
        BitmapShader shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        shader.setLocalMatrix(matrix);
        picture.setShader(shader);
        picture.setAlpha(Math.round(255 * Math.min(1, alpha)));
        float visible = Math.min(1, zoom);
        box.set(cx - w / 2 * visible, cy - h / 2 * visible, cx + w / 2 * visible, cy + h / 2 * visible);
        drawShape(canvas, e.shape, picture);
        if (glow > 0) {
            color(fill, e.color, glow * 0.8f * alpha);
            drawShape(canvas, e.shape, fill);
        }
    }

    void drawGlyph(Canvas canvas, Path glyph, float cx, float cy, float size, int color, float alpha) {
        canvas.save();
        canvas.translate(cx - size / 2, cy - size / 2);
        canvas.scale(size / IconLibrary.GLYPH_SIZE, size / IconLibrary.GLYPH_SIZE);
        color(fill, color, alpha);
        canvas.drawPath(glyph, fill);
        canvas.restore();
    }

    /** Draws text in one line or, if it would become too small, in two. */
    private void drawText(Canvas canvas, String value, float cx, float cy, float maxWidth, float maxSize,
                          int color, float alpha) {
        if (value.isEmpty()) {
            return;
        }
        color(text, color, alpha);
        text.setTextSize(maxSize);
        float needed = text.measureText(value);
        if (needed <= maxWidth || value.length() < 4 || maxWidth / needed > 0.5f) {
            text.setTextSize(maxSize * Math.min(1, maxWidth / needed));
            canvas.drawText(value, cx, cy - (text.ascent() + text.descent()) / 2, text);
            return;
        }
        int split = splitPosition(value);
        String first = value.substring(0, split).trim();
        String second = value.substring(split).trim();
        float widest = Math.max(text.measureText(first), text.measureText(second));
        text.setTextSize(Math.min(maxSize * 0.8f, maxSize * maxWidth / widest));
        float lineHeight = text.descent() - text.ascent();
        float baseline = cy - (text.ascent() + text.descent()) / 2;
        canvas.drawText(first, cx, baseline - lineHeight * 0.46f, text);
        canvas.drawText(second, cx, baseline + lineHeight * 0.46f, text);
    }

    /** The space or, after a plus sign, the position closest to the middle. */
    private static int splitPosition(String value) {
        int middle = (value.length() + 1) / 2;
        int best = -1;
        for (int i = 1; i < value.length(); i++) {
            if ((value.charAt(i) == ' ' || value.charAt(i - 1) == '+')
                    && (best < 0 || Math.abs(i - middle) < Math.abs(best - middle))) {
                best = i;
            }
        }
        return best < 0 ? middle : best;
    }

    /** Small text on the edge of a button, where it covers as little of the icon as possible. */
    private void drawTag(Canvas canvas, String value, TouchElement e, LayoutGeometry g, float height, int edge,
                         float relativeSize, float alpha) {
        if (value.isEmpty()) {
            return;
        }
        float size = Math.min(g.width(e), g.height(e)) * relativeSize;
        size = Math.max(0.022f * g.unit, Math.min(0.034f * g.unit, size));
        float maxWidth = g.width(e) + g.unit * 0.07f;
        text.setTextSize(size);
        float halfWidth = text.measureText(value) / 2 + size * 0.38f;
        if (halfWidth * 2 > maxWidth) {
            size *= maxWidth / (halfWidth * 2);
            text.setTextSize(size);
            halfWidth = maxWidth / 2;
        }
        float halfHeight = size * 0.66f;
        float cx = g.centerX(e), cy = g.centerY(e) + edge * (height / 2 - halfHeight * 0.7f);
        color(fill, 0xFF101216, 0.82f * alpha);
        box.set(cx - halfWidth, cy - halfHeight, cx + halfWidth, cy + halfHeight);
        canvas.drawRoundRect(box, halfHeight, halfHeight, fill);
        color(text, Color.WHITE, alpha);
        canvas.drawText(value, cx, cy - (text.ascent() + text.descent()) / 2, text);
    }

    private void drawStick(Canvas canvas, TouchLayout layout, TouchElement e, LayoutGeometry g,
                           TouchEngine.State state, float alpha) {
        boolean moving = state != null && state.moving;
        float radius = stickRadius(e, g);
        float cx = moving ? state.baseX : g.centerX(e);
        float cy = moving ? state.baseY : g.centerY(e);
        if (!moving && e.floating) {
            alpha *= 0.6f; // only a hint, the stick appears under the finger
        }
        color(fill, Color.BLACK, 0.32f * alpha);
        canvas.drawCircle(cx, cy, radius, fill);
        line.setStrokeWidth(radius * 0.035f);
        color(line, e.color, 0.6f * alpha);
        canvas.drawCircle(cx, cy, radius * 0.98f, line);

        float knob = radius * KNOB_SIZE;
        float kx = cx + (moving ? state.knobX * radius : 0);
        float ky = cy + (moving ? state.knobY * radius : 0);
        color(fill, e.color, (moving ? 0.55f : 0.28f) * alpha);
        canvas.drawCircle(kx, ky, knob, fill);
        color(line, e.color, 0.9f * alpha);
        canvas.drawCircle(kx, ky, knob, line);
        Bitmap bitmap = picture(e.icon);
        Path glyph = icons.glyph(e.icon);
        String label = layout.showLabels && !e.label.isEmpty() ? e.label : layout.showKeys ? e.keyNames() : "";
        if (bitmap != null) {
            TouchElement round = new TouchElement();
            round.iconScale = e.iconScale;
            drawPicture(canvas, round, bitmap, kx, ky, knob * 1.9f, knob * 1.9f, 0, alpha);
        } else if (glyph != null) {
            drawGlyph(canvas, glyph, kx, ky, knob * 2 * (e.iconScale > 0 ? e.iconScale : 0.62f), Color.WHITE, alpha);
        } else if (!moving) {
            drawText(canvas, label, kx, ky, knob * 1.5f, knob * 0.62f, Color.WHITE, 0.85f * alpha);
        }
    }

    static float stickRadius(TouchElement e, LayoutGeometry g) {
        return e.floating ? e.travel * g.unit : Math.min(g.width(e), g.height(e)) / 2;
    }
}
