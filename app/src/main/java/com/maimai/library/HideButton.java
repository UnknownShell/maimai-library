package com.maimai.library;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** MD3 TonalIconButton (40dp circle) with 4-corner fullscreen/immersive icon. */
public class HideButton extends View {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint icon = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private final float dens;

    public HideButton(Context c) {
        super(c);
        dens = c.getResources().getDisplayMetrics().density;
        setClickable(true);
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(dp(1f));
        icon.setStyle(Paint.Style.STROKE);
        icon.setStrokeWidth(dp(2.0f));
        icon.setStrokeCap(Paint.Cap.ROUND);
        syncThemeColors();
    }

    private void syncThemeColors() {
        fill.setColor(UiTheme.SURFACE_HIGH);
        border.setColor(UiTheme.OUTLINE_VARIANT);
        shadow.setColor(UiTheme.SHADOW_COLOR);
        icon.setColor(UiTheme.ON_SURFACE_VARIANT);
    }

    private float dp(float v) { return v * dens; }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int def = (int) dp(42);
        setMeasuredDimension(resolve(wSpec, def), resolve(hSpec, def));
    }

    private int resolve(int spec, int def) {
        int mode = MeasureSpec.getMode(spec), size = MeasureSpec.getSize(spec);
        if (mode == MeasureSpec.EXACTLY) return size;
        if (mode == MeasureSpec.AT_MOST) return Math.min(def, size);
        return def;
    }

    @Override protected void onDraw(Canvas c) {
        syncThemeColors();
        float w = getWidth(), h = getHeight();
        float cx = w / 2f, cy = h / 2f;
        float r = Math.min(w, h) / 2f - dp(1.5f);

        oval.set(cx - r, cy - r + dp(1.5f), cx + r, cy + r + dp(1.5f));
        c.drawOval(oval, shadow);

        oval.set(cx - r, cy - r, cx + r, cy + r);
        c.drawOval(oval, fill);
        c.drawOval(oval, border);

        float in = r * 0.39f;
        float len = r * 0.31f;
        float l = cx - in, rt = cx + in, t = cy - in, b = cy + in;
        c.drawLine(l, t + len, l, t, icon); c.drawLine(l, t, l + len, t, icon);
        c.drawLine(rt - len, t, rt, t, icon); c.drawLine(rt, t, rt, t + len, icon);
        c.drawLine(l, b - len, l, b, icon); c.drawLine(l, b, l + len, b, icon);
        c.drawLine(rt - len, b, rt, b, icon); c.drawLine(rt, b, rt, b - len, icon);
    }
}
