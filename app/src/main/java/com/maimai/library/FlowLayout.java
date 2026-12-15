package com.maimai.library;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

/** Minimal flow layout: lays children left-to-right and wraps to new rows. */
public class FlowLayout extends ViewGroup {
    private final int hSpace;
    private final int vSpace;

    public FlowLayout(Context c, int hSpace, int vSpace) {
        super(c);
        this.hSpace = hSpace;
        this.vSpace = vSpace;
    }

    @Override protected LayoutParams generateDefaultLayoutParams() {
        return new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
    }

    @Override public LayoutParams generateLayoutParams(AttributeSet attrs) {
        return new LayoutParams(getContext(), attrs);
    }

    @Override protected LayoutParams generateLayoutParams(LayoutParams p) {
        return p;
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int widthMode = MeasureSpec.getMode(widthSpec);
        int widthSize = MeasureSpec.getSize(widthSpec);
        int maxWidth = (widthMode == MeasureSpec.UNSPECIFIED) ? Integer.MAX_VALUE : widthSize;

        int x = 0, y = 0, rowH = 0, maxRowW = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View ch = getChildAt(i);
            if (ch.getVisibility() == View.GONE) continue;
            measureChild(ch, MeasureSpec.makeMeasureSpec(maxWidth, MeasureSpec.AT_MOST),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            int cw = ch.getMeasuredWidth();
            int chh = ch.getMeasuredHeight();
            if (x > 0 && x + cw > maxWidth) {
                y += rowH + vSpace;
                x = 0; rowH = 0;
            }
            x += cw + hSpace;
            maxRowW = Math.max(maxRowW, x);
            rowH = Math.max(rowH, chh);
        }
        int totalH = y + rowH;
        int finalW = (widthMode == MeasureSpec.UNSPECIFIED) ? maxRowW : widthSize;
        setMeasuredDimension(finalW, totalH);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int maxWidth = r - l;
        int x = 0, y = 0, rowH = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View ch = getChildAt(i);
            if (ch.getVisibility() == View.GONE) continue;
            int cw = ch.getMeasuredWidth();
            int chh = ch.getMeasuredHeight();
            if (x > 0 && x + cw > maxWidth) {
                y += rowH + vSpace;
                x = 0; rowH = 0;
            }
            ch.layout(x, y, x + cw, y + chh);
            x += cw + hSpace;
            rowH = Math.max(rowH, chh);
        }
    }
}
