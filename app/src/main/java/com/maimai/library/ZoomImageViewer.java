package com.maimai.library;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.PointF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Full-screen pinch-to-zoom, pan, double-tap & long-press-to-save image viewer.
 */
public class ZoomImageViewer {

    public static void show(final Activity act, final Bitmap bmp, final String title, final String savePrefix) {
        showInternal(act, bmp, title, savePrefix, null, true);
    }

    /** Full-screen viewer for already-saved images (hides duplicate half-res save action). */
    public static void showPreviewOnly(final Activity act, final Bitmap bmp, final String title, final Uri shareUri) {
        showInternal(act, bmp, title, null, shareUri, false);
    }

    private static void showInternal(final Activity act, final Bitmap bmp, final String title,
                                     final String savePrefix, final Uri shareUri, final boolean allowSave) {
        if (act == null || act.isFinishing() || bmp == null || bmp.isRecycled()) return;

        final Dialog dlg = new Dialog(act);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);

        FrameLayout root = new FrameLayout(act);
        root.setBackgroundColor(0xF00B0E17);

        final ZoomView zoomView = new ZoomView(act, bmp, allowSave ? new Runnable() {
            public void run() {
                saveBitmapToGallery(act, bmp, savePrefix);
            }
        } : null);
        root.addView(zoomView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Top floating MD3 bar
        LinearLayout topBar = new LinearLayout(act);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackground(UiTheme.round(act, 0xCC1E2235, 18, 0x33FFFFFF));
        int p10 = UiTheme.dp(act, 10), p14 = UiTheme.dp(act, 14);
        topBar.setPadding(p14, p10, p10, p10);

        TextView titleTv = new TextView(act);
        titleTv.setText(title == null ? "图片预览" : title);
        titleTv.setTextColor(0xFFFFFFFF);
        titleTv.setTextSize(14f);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setMaxLines(1);
        titleTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        topBar.addView(titleTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (allowSave) {
            TextView saveTv = makeOverlayChip(act, "保存", true);
            saveTv.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { saveBitmapToGallery(act, bmp, savePrefix); }
            });
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.leftMargin = UiTheme.dp(act, 8);
            topBar.addView(saveTv, slp);
        } else if (shareUri != null) {
            TextView shareTv = makeOverlayChip(act, "分享", true);
            shareTv.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    Intent share = new Intent(Intent.ACTION_SEND);
                    share.setType("image/png");
                    share.putExtra(Intent.EXTRA_STREAM, shareUri);
                    share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    act.startActivity(Intent.createChooser(share, "分享图片"));
                }
            });
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.leftMargin = UiTheme.dp(act, 8);
            topBar.addView(shareTv, slp);
        }

        TextView closeTv = makeOverlayChip(act, "关闭", false);
        closeTv.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { dlg.dismiss(); }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = UiTheme.dp(act, 6);
        topBar.addView(closeTv, clp);

        FrameLayout.LayoutParams tblp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        int m = UiTheme.dp(act, 12);
        tblp.setMargins(m, UiTheme.dp(act, 28), m, 0);
        tblp.gravity = Gravity.TOP;
        root.addView(topBar, tblp);

        // Bottom gesture hint
        TextView hintTv = new TextView(act);
        hintTv.setText(allowSave ? "双指缩放 · 双击放大/还原 · 长按保存图片" : "双指缩放 · 拖拽浏览 · 双击放大/还原");
        hintTv.setTextColor(0xCCEAEEFF);
        hintTv.setTextSize(11.5f);
        hintTv.setBackground(UiTheme.round(act, 0x991E2235, 14, 0x22FFFFFF));
        hintTv.setPadding(UiTheme.dp(act, 12), UiTheme.dp(act, 6), UiTheme.dp(act, 12), UiTheme.dp(act, 6));
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = UiTheme.dp(act, 24);
        root.addView(hintTv, hlp);

        dlg.setContentView(root);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0xF00B0E17));
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
        }
        dlg.show();
    }

    private static TextView makeOverlayChip(Activity act, String label, boolean primary) {
        TextView tv = new TextView(act);
        tv.setText(label);
        tv.setTextSize(12.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(primary ? 0xFFFFFFFF : 0xFFE3E7FF);
        tv.setBackground(UiTheme.round(act, primary ? UiTheme.PRIMARY : 0x33FFFFFF, 14, 0));
        tv.setPadding(UiTheme.dp(act, 12), UiTheme.dp(act, 6), UiTheme.dp(act, 12), UiTheme.dp(act, 6));
        return tv;
    }

    public static void saveBitmapToGallery(final Activity act, final Bitmap bmp, final String prefix) {
        Toast.makeText(act, "正在保存图片...", Toast.LENGTH_SHORT).show();
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            public void run() {
                try {
                    String safePrefix = (prefix == null || prefix.isEmpty()) ? "maimai" : prefix;
                    String name = safePrefix + "_" + System.currentTimeMillis();
                    final CreateBest50.SaveResult res = CreateBest50.savePicture(act, bmp, name);
                    main.post(new Runnable() {
                        public void run() {
                            if (res != null) {
                                Toast.makeText(act, "已保存至 " + res.path, Toast.LENGTH_LONG).show();
                            } else {
                                Toast.makeText(act, "保存失败，请检查存储权限", Toast.LENGTH_SHORT).show();
                            }
                        }
                    });
                } catch (final Exception e) {
                    main.post(new Runnable() {
                        public void run() {
                            Toast.makeText(act, "保存失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                        }
                    });
                }
            }
        }).start();
    }

    public static void shareSavedResult(Activity act, CreateBest50.SaveResult res) {
        if (act == null || res == null || res.uri == null) return;
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("image/png");
        share.putExtra(Intent.EXTRA_STREAM, res.uri);
        share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        act.startActivity(Intent.createChooser(share, "分享图片"));
    }

    /** Custom ImageView supporting pan, pinch-zoom, double-tap and long-press. */
    private static class ZoomView extends ImageView {
        private final Matrix matrix = new Matrix();
        private final Matrix savedMatrix = new Matrix();
        private final float[] values = new float[9];
        private final Bitmap bitmap;
        private final Runnable onLongPress;

        private static final int NONE = 0, DRAG = 1, ZOOM = 2;
        private int mode = NONE;
        private final PointF start = new PointF();
        private final PointF mid = new PointF();
        private float oldDist = 1f;
        private float baseScale = 1f;
        private float minScale = 1f;
        private float maxScale = 6f;
        private boolean initialized = false;
        private long lastTapTime = 0L;
        private final float touchSlop;
        private boolean movedDuringTouch = false;
        private final Handler handler = new Handler(Looper.getMainLooper());
        private final Runnable longPressTask;

        ZoomView(Activity act, Bitmap bmp, final Runnable onLongPress) {
            super(act);
            this.bitmap = bmp;
            this.onLongPress = onLongPress;
            this.touchSlop = ViewConfiguration.get(act).getScaledTouchSlop();
            setScaleType(ScaleType.MATRIX);
            setImageBitmap(bmp);
            this.longPressTask = new Runnable() {
                public void run() {
                    if (mode == DRAG && !movedDuringTouch && onLongPress != null) {
                        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                        onLongPress.run();
                    }
                }
            };
        }

        @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w > 0 && h > 0 && !initialized) {
                resetToFit(w, h);
                initialized = true;
            }
        }

        private void resetToFit(int vw, int vh) {
            float bw = bitmap.getWidth(), bh = bitmap.getHeight();
            if (bw <= 0 || bh <= 0) return;
            float sx = vw / bw, sy = vh / bh;
            baseScale = Math.min(sx, sy);
            minScale = baseScale;
            maxScale = baseScale * 6f;
            matrix.reset();
            matrix.postScale(baseScale, baseScale);
            float dx = (vw - bw * baseScale) * 0.5f;
            float dy = (vh - bh * baseScale) * 0.5f;
            matrix.postTranslate(dx, dy);
            setImageMatrix(matrix);
        }

        private float currentScale() {
            matrix.getValues(values);
            return values[Matrix.MSCALE_X];
        }

        private void clampTranslation() {
            int vw = getWidth(), vh = getHeight();
            if (vw <= 0 || vh <= 0) return;
            matrix.getValues(values);
            float sc = values[Matrix.MSCALE_X];
            float tx = values[Matrix.MTRANS_X];
            float ty = values[Matrix.MTRANS_Y];
            float contentW = bitmap.getWidth() * sc;
            float contentH = bitmap.getHeight() * sc;
            float dx = 0f, dy = 0f;
            if (contentW <= vw) {
                dx = (vw - contentW) * 0.5f - tx;
            } else {
                if (tx > 0f) dx = -tx;
                else if (tx + contentW < vw) dx = vw - (tx + contentW);
            }
            if (contentH <= vh) {
                dy = (vh - contentH) * 0.5f - ty;
            } else {
                if (ty > 0f) dy = -ty;
                else if (ty + contentH < vh) dy = vh - (ty + contentH);
            }
            if (dx != 0f || dy != 0f) matrix.postTranslate(dx, dy);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    savedMatrix.set(matrix);
                    start.set(e.getX(), e.getY());
                    mode = DRAG;
                    movedDuringTouch = false;
                    handler.removeCallbacks(longPressTask);
                    handler.postDelayed(longPressTask, ViewConfiguration.getLongPressTimeout());
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                    handler.removeCallbacks(longPressTask);
                    movedDuringTouch = true;
                    oldDist = spacing(e);
                    if (oldDist > 10f) {
                        savedMatrix.set(matrix);
                        midPoint(mid, e);
                        mode = ZOOM;
                    }
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (mode == DRAG) {
                        float dx = e.getX() - start.x;
                        float dy = e.getY() - start.y;
                        if (Math.hypot(dx, dy) > touchSlop) {
                            movedDuringTouch = true;
                            handler.removeCallbacks(longPressTask);
                        }
                        if (movedDuringTouch) {
                            matrix.set(savedMatrix);
                            matrix.postTranslate(dx, dy);
                            clampTranslation();
                            setImageMatrix(matrix);
                        }
                    } else if (mode == ZOOM && e.getPointerCount() >= 2) {
                        float newDist = spacing(e);
                        if (newDist > 10f) {
                            matrix.set(savedMatrix);
                            float rawScale = newDist / oldDist;
                            float cur = currentScale();
                            float target = cur * rawScale;
                            if (target < minScale * 0.85f) rawScale = (minScale * 0.85f) / cur;
                            if (target > maxScale) rawScale = maxScale / cur;
                            matrix.postScale(rawScale, rawScale, mid.x, mid.y);
                            clampTranslation();
                            setImageMatrix(matrix);
                        }
                    }
                    break;
                case MotionEvent.ACTION_UP:
                    handler.removeCallbacks(longPressTask);
                    if (!movedDuringTouch) {
                        long now = System.currentTimeMillis();
                        if (now - lastTapTime < 280L) {
                            lastTapTime = 0L;
                            float cur = currentScale();
                            if (cur > baseScale * 1.35f) {
                                resetToFit(getWidth(), getHeight());
                            } else {
                                float z = 2.6f;
                                matrix.postScale(z, z, e.getX(), e.getY());
                                clampTranslation();
                                setImageMatrix(matrix);
                            }
                        } else {
                            lastTapTime = now;
                        }
                    } else {
                        if (currentScale() < minScale) resetToFit(getWidth(), getHeight());
                    }
                    mode = NONE;
                    break;
                case MotionEvent.ACTION_POINTER_UP:
                case MotionEvent.ACTION_CANCEL:
                    handler.removeCallbacks(longPressTask);
                    mode = NONE;
                    break;
            }
            return true;
        }

        private float spacing(MotionEvent e) {
            if (e.getPointerCount() < 2) return 0f;
            float x = e.getX(0) - e.getX(1);
            float y = e.getY(0) - e.getY(1);
            return (float) Math.hypot(x, y);
        }

        private void midPoint(PointF p, MotionEvent e) {
            p.set((e.getX(0) + e.getX(1)) * 0.5f, (e.getY(0) + e.getY(1)) * 0.5f);
        }
    }
}
