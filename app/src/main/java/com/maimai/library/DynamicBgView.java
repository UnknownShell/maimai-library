package com.maimai.library;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LightingColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/**
 * Optimized parallax scene recreated from "MaimaiData" (PaperPig/MaimaiData, v2.7.0):
 *  - Supports Day (Rainbow Sky) and Night (Aurora Moon & Stars) themes seamlessly
 *  - Global continuous timeline (never resets on page/level changes)
 *  - Shared raw assets + pre-composited static background + pre-scaled sprites
 *  - Vsync-locked postInvalidateOnAnimation() for smooth 60/90/120fps rendering
 */
public class DynamicBgView extends View {

    public static final int MODE_SMOOTH = 0;
    public static final int MODE_ECO = 1;
    public static final int MODE_STATIC = 2;

    private static int cachedBgMode = -1;
    private static final Set<DynamicBgView> ACTIVE_VIEWS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<DynamicBgView, Boolean>()));

    private static final long GLOBAL_START = SystemClock.uptimeMillis();

    // Shared decoded source bitmaps (loaded once per process)
    private static Bitmap rawPat, rawAurora, rawStarWhite, rawStarYellow, rawRainbow,
            rawRainbowBottom, rawShines, rawChara, rawLaundry, rawStarHead, rawStarTail, rawMoon;
    private static boolean rawLoaded = false;

    // Shared pre-composited / pre-scaled cache for the current viewport size
    private static int cachedW = 0, cachedH = 0;
    private static float cachedDens = 0f;
    private static boolean cachedDark = false;
    private static Bitmap staticBg; // RGB_565: gradient + rainbow + rainbowBottom + shines (+ moon in night)
    private static Bitmap sAurora, sChara, sLaundry, sMoon;
    private static Bitmap sCloudBl, sCloudBr, sCloudBc, sCloudFl, sCloudFr, sCloudFc;
    private static Bitmap sStarY30, sStarY20, sStarW30;
    private static final Bitmap[] sShootHead = new Bitmap[4];
    private static final Bitmap[] sShootTail = new Bitmap[4];
    private static LinearGradient cachedScrim;

    private static final ColorFilter NIGHT_CLOUD_FILTER = new LightingColorFilter(0xFF4B5994, 0x000A0E24);
    private static final ColorFilter NIGHT_CHARA_FILTER = new LightingColorFilter(0xFFD6DCFF, 0x00080A1C);
    private static final ColorFilter NIGHT_RAINBOW_FILTER = new LightingColorFilter(0xFF4B5896, 0x00070B1E);

    private final float dens;
    private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint opaquePaint = new Paint();
    private final Paint patPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint scrimPaint = new Paint();
    private BitmapShader patShader;
    private final Matrix shaderM = new Matrix();
    private boolean attached = false;

    public DynamicBgView(Context c) {
        super(c);
        getBgMode(c);
        ACTIVE_VIEWS.add(this);
        dens = c.getResources().getDisplayMetrics().density;
        ensureRawLoaded(c.getApplicationContext());
        if (rawPat != null) {
            patShader = new BitmapShader(rawPat, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
            patPaint.setShader(patShader);
        }
    }

    private static synchronized void ensureRawLoaded(Context c) {
        if (rawLoaded) return;
        rawPat = Covers.loadAsset(c, "pat.png");
        rawAurora = Covers.loadAsset(c, "aurora.png");
        rawStarWhite = Covers.loadAsset(c, "star_white.png");
        rawStarYellow = Covers.loadAsset(c, "star_yellow.png");
        rawRainbow = Covers.loadAsset(c, "rainbow.png");
        rawRainbowBottom = Covers.loadAsset(c, "rainbow_bottom.png");
        rawShines = Covers.loadAsset(c, "shines.png");
        rawChara = Covers.loadAsset(c, "chara.png");
        rawLaundry = Covers.loadAsset(c, "laundry.png");
        rawStarHead = Covers.loadAsset(c, "star_head.png");
        rawStarTail = Covers.loadAsset(c, "star_tail.png");
        rawMoon = Covers.loadAsset(c, "moon.png");
        rawCloudBl = Covers.loadAsset(c, "cloud_bl.png");
        rawCloudBr = Covers.loadAsset(c, "cloud_br.png");
        rawCloudBc = Covers.loadAsset(c, "cloud_bc.png");
        rawCloudFl = Covers.loadAsset(c, "cloud_fl.png");
        rawCloudFr = Covers.loadAsset(c, "cloud_fr.png");
        rawCloudFc = Covers.loadAsset(c, "cloud_fc.png");
        rawLoaded = true;
    }

    private static Bitmap rawCloudBl, rawCloudBr, rawCloudBc, rawCloudFl, rawCloudFr, rawCloudFc;

    private static Bitmap scaleTo(Bitmap src, int w, int h) {
        if (src == null || w <= 0 || h <= 0) return null;
        if (src.getWidth() == w && src.getHeight() == h) return src;
        return Bitmap.createScaledBitmap(src, w, h, true);
    }

    private static void ensureScaledCache(int w, int h, float dens, boolean dark) {
        if (w <= 0 || h <= 0) return;
        if (w == cachedW && h == cachedH && Math.abs(dens - cachedDens) < 0.01f
                && dark == cachedDark && staticBg != null) {
            return;
        }
        ensureScaledCacheLocked(w, h, dens, dark);
    }

    private static synchronized void ensureScaledCacheLocked(int w, int h, float dens, boolean dark) {
        if (w <= 0 || h <= 0) return;
        if (w == cachedW && h == cachedH && Math.abs(dens - cachedDens) < 0.01f
                && dark == cachedDark && staticBg != null) {
            return;
        }
        boolean sizeChanged = (w != cachedW || h != cachedH || Math.abs(dens - cachedDens) >= 0.01f || sAurora == null);
        cachedW = w;
        cachedH = h;
        cachedDens = dens;
        cachedDark = dark;

        // Pre-composite static full-screen layers (gradient + rainbow + rainbowBottom + shines [+ moon])
        Bitmap bg = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
        Canvas bc = new Canvas(bg);
        Paint gp = new Paint();
        if (dark) {
            gp.setShader(new LinearGradient(0, 0, 0, h,
                    new int[]{0xFF0B0F26, 0xFF151C42, 0xFF21244E},
                    new float[]{0f, 0.52f, 1f},
                    Shader.TileMode.CLAMP));
        } else {
            gp.setShader(new LinearGradient(0, 0, 0, h, 0xFF7C81FF, 0xFFC1F7E1, Shader.TileMode.CLAMP));
        }
        bc.drawRect(0, 0, w, h, gp);

        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        if (rawRainbow != null || rawRainbowBottom != null) {
            float rbW = w, rbH = w * 216f / 800f, rbTop = 0.9f * h - rbH;
            float rW = w, rH = w * 399f / 763f, rBottom = rbTop + 30f * dens, rTop = rBottom - rH;
            if (dark) {
                p.setAlpha(95);
                p.setColorFilter(NIGHT_RAINBOW_FILTER);
            }
            if (rawRainbow != null) bc.drawBitmap(rawRainbow, null, new RectF(0, rTop, rW, rTop + rH), p);
            if (rawRainbowBottom != null) bc.drawBitmap(rawRainbowBottom, null, new RectF(0, rbTop, rbW, rbTop + rbH), p);
            p.setAlpha(255);
            p.setColorFilter(null);
        }
        if (rawShines != null) {
            p.setAlpha(dark ? 165 : 255);
            bc.drawBitmap(rawShines, null, new RectF(0, 0, w, h), p);
            p.setAlpha(255);
        }
        staticBg = bg;

        if (sizeChanged) {
            sAurora = scaleTo(rawAurora, (int) (1010f * dens), (int) (168f * dens));
            sMoon = scaleTo(rawMoon, Math.round(70f * dens), Math.round(70f * dens));
            sCloudBl = scaleTo(rawCloudBl, (int) (253f * dens), (int) (132f * dens));
            sCloudBr = scaleTo(rawCloudBr, (int) (185f * dens), (int) (97f * dens));
            sCloudBc = scaleTo(rawCloudBc, (int) (115f * dens), (int) (75f * dens));
            sCloudFl = scaleTo(rawCloudFl, (int) (148f * dens), (int) (70f * dens));
            sCloudFr = scaleTo(rawCloudFr, (int) (178f * dens), (int) (82f * dens));
            sCloudFc = scaleTo(rawCloudFc, (int) (127f * dens), (int) (61f * dens));

            sStarY30 = scaleTo(rawStarYellow, (int) (30f * dens), (int) (30f * dens));
            sStarY20 = scaleTo(rawStarYellow, (int) (20f * dens), (int) (20f * dens));
            sStarW30 = scaleTo(rawStarWhite, (int) (30f * dens), (int) (30f * dens));

            float[] shootSizes = {77f * dens, 77f * dens, 154f * dens, 232f * dens};
            for (int i = 0; i < 4; i++) {
                int head = Math.max(1, Math.round(shootSizes[i] * 0.14f));
                int tail = Math.max(1, Math.round(shootSizes[i] * 0.91f));
                sShootHead[i] = scaleTo(rawStarHead, head, head);
                sShootTail[i] = scaleTo(rawStarTail, tail, tail);
            }

            float cw = 0.8f * w, ch = cw * 879f / 800f;
            sChara = scaleTo(rawChara, Math.round(cw), Math.round(ch));
            float lw = 155f * dens, lh = lw * 429f / 466f;
            sLaundry = scaleTo(rawLaundry, Math.round(lw), Math.round(lh));
        }

        if (dark && sMoon != null) {
            Paint mp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
            mp.setAlpha(215);
            bc.drawBitmap(sMoon, w - sMoon.getWidth() - 20f * dens, 90f * dens, mp);
        }

        cachedScrim = dark
                ? new LinearGradient(0, 0, 0, 170f * dens, 0xA80A0D1E, 0x000A0D1E, Shader.TileMode.CLAMP)
                : new LinearGradient(0, 0, 0, 170f * dens, 0xAAFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP);
    }

    private float dp(float v) { return v * dens; }
    private static float phase(long t, long dur) { return (float) ((t % dur) / (double) dur); }
    private static float pulse(float ph, float s, float e) {
        if (ph < s) return ph / s;
        if (ph > e) return 1f - (ph - e) / s;
        return 1f;
    }
    private float floatY(float ph) {
        if (ph < 0.25f) return dp(20) * (ph / 0.25f);
        if (ph < 0.5f) return dp(20) * (1f - (ph - 0.25f) / 0.25f);
        if (ph < 0.75f) return -dp(20) * ((ph - 0.5f) / 0.25f);
        return -dp(20) * (1f - (ph - 0.75f) / 0.25f);
    }

    private void drawBmp(Canvas c, Bitmap b, float l, float t, float a) {
        if (b == null || a <= 0f) return;
        bmpPaint.setAlpha((int) (Math.min(1f, a) * 255));
        c.drawBitmap(b, l, t, bmpPaint);
    }

    private void drawRot(Canvas c, Bitmap b, float l, float t, float a, float angle) {
        if (b == null || a <= 0f) return;
        bmpPaint.setAlpha((int) (Math.min(1f, a) * 255));
        c.save();
        c.rotate(angle, l + b.getWidth() * 0.5f, t + b.getHeight() * 0.5f);
        c.drawBitmap(b, l, t, bmpPaint);
        c.restore();
    }

    private void drawCloud(Canvas c, Bitmap b, boolean fromRight, float margin, float top,
                           long dur, long t, float dist, boolean dark) {
        if (b == null) return;
        float left = fromRight ? (getWidth() - b.getWidth() - margin) : margin;
        float ph = phase(t, dur);
        float a = pulse(ph, 0.2f, 0.8f) * (dark ? 0.42f : 1f);
        bmpPaint.setColorFilter(dark ? NIGHT_CLOUD_FILTER : null);
        drawBmp(c, b, left + dist * ph, top, a);
        bmpPaint.setColorFilter(null);
    }

    public static int getBgMode(Context c) {
        if (cachedBgMode < 0 && c != null) {
            SharedPreferences sp = c.getApplicationContext().getSharedPreferences("ui_prefs", Context.MODE_PRIVATE);
            cachedBgMode = sp.getInt("bg_mode", MODE_SMOOTH);
        }
        return cachedBgMode < 0 ? MODE_SMOOTH : cachedBgMode;
    }

    public static void setBgMode(Context c, int mode) {
        int clamped = Math.max(MODE_SMOOTH, Math.min(MODE_STATIC, mode));
        cachedBgMode = clamped;
        if (c != null) {
            c.getApplicationContext().getSharedPreferences("ui_prefs", Context.MODE_PRIVATE)
                    .edit().putInt("bg_mode", clamped).apply();
        }
        notifyThemeChanged();
    }

    public static void notifyThemeChanged() {
        synchronized (ACTIVE_VIEWS) {
            for (DynamicBgView v : ACTIVE_VIEWS) {
                if (v != null && v.attached) {
                    v.postInvalidate();
                }
            }
        }
    }

    public static String bgModeLabel(int mode) {
        if (mode == MODE_ECO) return "省电低帧 (30fps)";
        if (mode == MODE_STATIC) return "静态纯背景 (零动画)";
        return "流畅动态 (60fps)";
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        ensureScaledCache(w, h, dens, UiTheme.isDark(getContext()));
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        ACTIVE_VIEWS.add(this);
        attached = true;
        if (getBgMode(getContext()) != MODE_STATIC) {
            postInvalidateOnAnimation();
        }
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE && attached && getBgMode(getContext()) != MODE_STATIC) {
            postInvalidateOnAnimation();
        }
    }

    @Override protected void onDetachedFromWindow() {
        attached = false;
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        boolean dark = UiTheme.isDark(getContext());
        ensureScaledCache(w, h, dens, dark);

        long t = SystemClock.uptimeMillis() - GLOBAL_START;
        int mode = getBgMode(getContext());

        // 0 + 8 + 9) pre-composited static background (gradient + rainbow + shines [+ moon])
        if (staticBg != null) {
            c.drawBitmap(staticBg, 0f, 0f, opaquePaint);
        }
        if (mode == MODE_STATIC) {
            if (cachedScrim != null) {
                if (scrimPaint.getShader() != cachedScrim) scrimPaint.setShader(cachedScrim);
                c.drawRect(0, 0, w, dp(170), scrimPaint);
            }
            return;
        }

        // 1-2) auroras
        if (sAurora != null) {
            float aw = sAurora.getWidth();
            float ph = phase(t, 90000);
            float a1 = pulse(ph, 0.01f, 0.99f) * (dark ? 0.92f : 1f);
            drawBmp(c, sAurora, -(aw - w) * ph, dp(-66), a1);
            float ph2 = phase(t, 120000);
            float a2 = pulse(ph2, 0.01f, 0.99f) * (dark ? 0.92f : 1f);
            drawBmp(c, sAurora, (w - aw) + (aw - w) * ph2, dp(-66), a2);
        }

        // 3) tiling pattern
        if (patShader != null) {
            float pr = phase(t, 50000);
            shaderM.setTranslate(-pr * w, -(1f - pr) * h);
            patShader.setLocalMatrix(shaderM);
            patPaint.setAlpha(dark ? 64 : 255);
            c.drawRect(0, 0, w, h, patPaint);
        }

        // 4) clouds
        drawCloud(c, sCloudBl, false, dp(-82), 0, 12000, t, dp(253), dark);
        drawCloud(c, sCloudBr, true,  dp(50),  dp(164), 14000, t, dp(185), dark);
        drawCloud(c, sCloudBc, true,  dp(0),   dp(324), 13000, t, dp(115), dark);
        drawCloud(c, sCloudFl, false, dp(18),  dp(268), 18000, t, dp(148), dark);
        drawCloud(c, sCloudFr, true,  dp(0),   dp(146), 20000, t, dp(178), dark);
        drawCloud(c, sCloudFc, true,  dp(20),  dp(360), 19000, t, dp(127), dark);

        // 6) twinkling stars
        drawRot(c, sStarY30, dp(12), dp(115), pulse(phase(t, 2000), 0.45f, 0.55f), 360f * phase(t, 2000));
        drawRot(c, sStarY20, dp(120), dp(20), pulse(phase(t, 3000), 0.45f, 0.55f), 360f * phase(t, 3000));
        drawRot(c, sStarW30, w - dp(20) - dp(30), dp(30), pulse(phase(t, 2500), 0.45f, 0.55f), 360f * phase(t, 2500));

        // 7) shooting stars
        drawShooting(c, 0, dp(16), dp(-46), dp(77), 2000, t);
        drawShooting(c, 1, w - dp(77) + dp(30), dp(-44), dp(77), 2800, t);
        drawShooting(c, 2, dp(36), dp(46), dp(154), 2400, t);
        drawShooting(c, 3, w - dp(232), dp(256), dp(232), 3000, t);

        // 10) mascot characters (1:1 pre-scaled blit)
        float fy = floatY(phase(t, 20000));
        if (sChara != null) {
            float cx = (w - sChara.getWidth()) * 0.5f;
            float cy = (h - sChara.getHeight()) * 0.5f + fy;
            bmpPaint.setColorFilter(dark ? NIGHT_CHARA_FILTER : null);
            bmpPaint.setAlpha(dark ? 200 : 255);
            c.drawBitmap(sChara, cx, cy, bmpPaint);
            if (sLaundry != null) {
                float lx = (w + sChara.getWidth()) * 0.5f - sLaundry.getWidth();
                float ly = cy + sChara.getHeight() - sLaundry.getHeight();
                c.drawBitmap(sLaundry, lx, ly, bmpPaint);
            }
            bmpPaint.setColorFilter(null);
            bmpPaint.setAlpha(255);
        }

        // subtle scrim at top
        if (cachedScrim != null) {
            if (scrimPaint.getShader() != cachedScrim) scrimPaint.setShader(cachedScrim);
            c.drawRect(0, 0, w, dp(170), scrimPaint);
        }

        if (attached && getWindowVisibility() == VISIBLE) {
            if (mode == MODE_ECO) {
                postInvalidateDelayed(33L);
            } else if (mode == MODE_SMOOTH) {
                postInvalidateOnAnimation();
            }
        }
    }

    private void drawShooting(Canvas c, int idx, float left, float top, float s, long dur, long t) {
        Bitmap head = sShootHead[idx];
        Bitmap tail = sShootTail[idx];
        if (head == null && tail == null) return;
        float ph = phase(t, dur);
        float boxL = left - s * ph, boxT = top + s * ph;
        float a = pulse(ph, 0.2f, 0.8f);
        if (tail != null) {
            drawBmp(c, tail, boxL + (s - tail.getWidth()), boxT, a);
        }
        if (head != null) {
            drawRot(c, head, boxL, boxT + (s - head.getHeight()), a, 360f * phase(t, 2000));
        }
    }
}
