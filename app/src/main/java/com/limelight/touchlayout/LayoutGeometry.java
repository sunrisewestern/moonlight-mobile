package com.limelight.touchlayout;

/** Converts between the relative positions stored in a layout and pixels on a particular screen. */
public final class LayoutGeometry {
    /** The most square screen on which controls keep their full size. */
    private static final float MIN_ASPECT = 1.6f;

    public final int width;
    public final int height;
    /**
     * The length that sizes and distances are fractions of: the short side of the screen. It is
     * less on tablets and unfolded phones, where the controls on the left and right would otherwise
     * meet in the middle.
     */
    public final float unit;

    public LayoutGeometry(int width, int height) {
        this.width = Math.max(1, width);
        this.height = Math.max(1, height);
        this.unit = Math.min(Math.min(this.width, this.height), Math.max(this.width, this.height) / MIN_ASPECT);
    }

    public float width(TouchElement e) {
        return e.w * unit;
    }

    public float height(TouchElement e) {
        return e.h * unit;
    }

    /** Centre of the element, moved if necessary so that all of it is on the screen. */
    public float centerX(TouchElement e) {
        return keepInside((e.anchorX + 1) * width / 2f + e.x * unit, width(e), width);
    }

    public float centerY(TouchElement e) {
        return keepInside((e.anchorY + 1) * height / 2f + e.y * unit, height(e), height);
    }

    public float left(TouchElement e) {
        return centerX(e) - width(e) / 2;
    }

    public float top(TouchElement e) {
        return centerY(e) - height(e) / 2;
    }

    private static float keepInside(float center, float size, float screen) {
        if (size >= screen) {
            return screen / 2;
        }
        return Math.max(size / 2, Math.min(screen - size / 2, center));
    }

    /** Moves the element, attaching it to the nearest edge so that it stays there on other screens. */
    public void place(TouchElement e, float centerX, float centerY) {
        centerX = keepInside(centerX, width(e), width);
        centerY = keepInside(centerY, height(e), height);
        e.anchorX = nearestAnchor(centerX, width);
        e.anchorY = nearestAnchor(centerY, height);
        e.x = (centerX - (e.anchorX + 1) * width / 2f) / unit;
        e.y = (centerY - (e.anchorY + 1) * height / 2f) / unit;
    }

    /**
     * Only a narrow band counts as the middle. A group of buttons would otherwise be split between
     * the middle and the edge and drift apart on a wider screen.
     */
    private static int nearestAnchor(float position, float screen) {
        float offset = position / screen - 0.5f;
        return Math.abs(offset) < 0.06f ? 0 : offset < 0 ? -1 : 1;
    }

    /** Whether a point is on the element's actual shape, with some tolerance around it. */
    public boolean contains(TouchElement e, float px, float py, float slop) {
        float dx = Math.abs(px - centerX(e));
        float dy = Math.abs(py - centerY(e));
        float rx = width(e) / 2 + slop;
        float ry = height(e) / 2 + slop;
        boolean round = !e.isStick() || !e.floating;
        if (round && (e.isStick() || e.shape == TouchElement.Shape.circle || e.shape == TouchElement.Shape.none)) {
            return (dx * dx) / (rx * rx) + (dy * dy) / (ry * ry) <= 1;
        }
        return dx <= rx && dy <= ry;
    }
}
