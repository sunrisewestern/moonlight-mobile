package com.limelight.touchlayout;

import android.annotation.SuppressLint;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;

import androidx.annotation.Nullable;
import androidx.core.graphics.PathParser;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.limelight.LimeLog;

/** Makes the pictures of icons that somebody has described: shapes to draw, or a part of the game's picture. */
public final class IconDrawing {
    /** The pixels of a finished icon, and the width of the square that it is described on. */
    private static final int SIZE = 192, UNITS = 24;
    private static final int MAX_SHAPES = 60;
    private static final int MAX_PATH_LENGTH = 20000;
    private static final int MIN_CROP = 12;

    private IconDrawing() {
    }

    /**
     * Draws an icon from paths as in SVG on a square of 24 units:
     * {"background": "#RRGGBB", "paths": [{"d": "M...", "fill": "#RRGGBB", "stroke": "#RRGGBB", "width": 2}]}
     *
     * @return null if there is nothing that can be drawn
     */
    @Nullable
    @SuppressLint("RestrictedApi") // the only complete parser for these paths, used by vector drawables as well
    public static Bitmap draw(JsonObject drawing) {
        Bitmap bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Integer background = color(drawing, "background");
        if (background != null) {
            canvas.drawColor(background);
        }
        canvas.scale((float) SIZE / UNITS, (float) SIZE / UNITS);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        int shapes = 0;
        for (JsonElement item : drawing.has("paths") && drawing.get("paths").isJsonArray() ? drawing.getAsJsonArray("paths") : new JsonArray()) {
            JsonObject shape = item.isJsonObject() ? item.getAsJsonObject() : new JsonObject();
            String data = item.isJsonPrimitive() ? item.getAsString() : text(shape, "d");
            if (data.trim().isEmpty() || data.length() > MAX_PATH_LENGTH || shapes == MAX_SHAPES) {
                continue;
            }
            Path path;
            try {
                path = PathParser.createPathFromPathData(data);
            } catch (RuntimeException e) {
                LimeLog.info("Unable to draw a path: " + e);
                continue;
            }
            if (path == null || path.isEmpty()) {
                continue;
            }
            Integer fill = color(shape, "fill"), stroke = color(shape, "stroke");
            if (fill != null || stroke == null) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(fill == null ? Color.WHITE : fill);
                canvas.drawPath(path, paint);
            }
            if (stroke != null) {
                float width = 1.5f;
                try {
                    width = Float.parseFloat(text(shape, "width"));
                } catch (NumberFormatException ignored) {
                    // the usual width
                }
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(0.2f, Math.min(12, width)));
                paint.setColor(stroke);
                canvas.drawPath(path, paint);
            }
            shapes++;
        }
        return shapes == 0 ? null : bitmap;
    }

    /**
     * Cuts an icon out of a picture.
     *
     * @param area the left, upper, right and lower edge in percent of the picture
     * @return null if the area is not a part of the picture
     */
    @Nullable
    static Bitmap crop(Bitmap picture, JsonArray area) {
        if (area.size() != 4) {
            return null;
        }
        float[] edges = new float[4];
        for (int i = 0; i < 4; i++) {
            try {
                edges[i] = Math.max(0, Math.min(100, area.get(i).getAsFloat())) / 100 * (i % 2 == 0 ? picture.getWidth() : picture.getHeight());
            } catch (RuntimeException e) { // not a number
                return null;
            }
        }
        int left = Math.round(edges[0]), top = Math.round(edges[1]);
        int width = Math.round(edges[2]) - left, height = Math.round(edges[3]) - top;
        if (width < MIN_CROP || height < MIN_CROP) {
            return null;
        }
        return Bitmap.createBitmap(picture, left, top, width, height);
    }

    private static String text(JsonObject json, String name) {
        JsonElement value = json.get(name);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }

    @Nullable
    private static Integer color(JsonObject json, String name) {
        String text = text(json, name);
        return text.matches("#[0-9a-fA-F]{6}") ? (Integer) (0xFF000000 | Integer.parseInt(text.substring(1), 16)) : null;
    }
}
