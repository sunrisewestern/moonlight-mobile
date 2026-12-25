package com.limelight.touchlayout;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/** Places its children next to each other and continues in the next line when a line is full. */
public final class FlowLayout extends ViewGroup {
    private final int gap;

    FlowLayout(Context context, int gap) {
        super(context);
        this.gap = gap;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int available = MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED
                ? Integer.MAX_VALUE : MeasureSpec.getSize(widthSpec);
        for (int i = 0; i < getChildCount(); i++) {
            measureChild(getChildAt(i), widthSpec, MeasureSpec.UNSPECIFIED);
        }
        int[] size = arrange(available, false);
        setMeasuredDimension(MeasureSpec.getMode(widthSpec) == MeasureSpec.EXACTLY ? available : size[0],
                resolveSize(size[1], heightSpec));
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        arrange(right - left, true);
    }

    /** Returns the size needed for the given width. */
    private int[] arrange(int width, boolean place) {
        int x = 0, y = 0, lineHeight = 0, widest = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) {
                continue;
            }
            int w = child.getMeasuredWidth(), h = child.getMeasuredHeight();
            if (x > 0 && x + w > width) {
                x = 0;
                y += lineHeight + gap;
                lineHeight = 0;
            }
            if (place) {
                child.layout(x, y, x + w, y + h);
            }
            x += w + gap;
            lineHeight = Math.max(lineHeight, h);
            widest = Math.max(widest, x - gap);
        }
        return new int[]{widest, y + lineHeight};
    }

    @Override
    protected LayoutParams generateDefaultLayoutParams() {
        return new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
    }
}
