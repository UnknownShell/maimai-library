package com.maimai.library;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Shared helper for VersionCheckActivity & LevelCheckActivity:
 *  1) Tile click popup showing personal score details + jump to DetailActivity
 *  2) High-resolution progress checklist PNG export to Pictures/maimailibrary_image/
 */
public class ProgressImageExporter {

    public static class TileEntry {
        public final Model.Song song;
        public final int borderColor;
        public final ProberRecord record;
        public TileEntry(Model.Song song, int borderColor, ProberRecord record) {
            this.song = song;
            this.borderColor = borderColor;
            this.record = record;
        }
    }

    public static class TileGroup {
        public final String heading;
        public final List<TileEntry> entries;
        public TileGroup(String heading, List<TileEntry> entries) {
            this.heading = heading;
            this.entries = entries;
        }
    }

    public static void showTileDetailDialog(final Activity act, final Model.Song song,
                                            String diffLabel, double internalDs, ProberRecord r) {
        showTileDetailDialog(act, song, null, -1, diffLabel, internalDs, r);
    }

    public static void showTileDetailDialog(final Activity act, final Model.Song song,
                                            final String chartType, final int diffIdx,
                                            String diffLabel, double internalDs, ProberRecord r) {
        if (act == null || song == null) return;
        int dp8 = UiTheme.dp(act, 8), dp10 = UiTheme.dp(act, 10), dp12 = UiTheme.dp(act, 12);

        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);

        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        ImageView iv = new ImageView(act);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackground(UiTheme.round(act, 0xFF0B0E16, 12, 0));
        Covers.loadInto(act, song.id, UiTheme.dp(act, 72), iv);
        head.addView(iv, new LinearLayout.LayoutParams(UiTheme.dp(act, 68), UiTheme.dp(act, 68)));

        LinearLayout meta = new LinearLayout(act);
        meta.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        mlp.leftMargin = dp12;

        TextView tTv = new TextView(act);
        tTv.setText(song.title);
        tTv.setTextColor(UiTheme.ON_SURFACE);
        tTv.setTextSize(15f);
        tTv.setTypeface(Typeface.DEFAULT_BOLD);
        meta.addView(tTv);

        TextView sTv = new TextView(act);
        String typePrefix = (chartType != null && !chartType.isEmpty())
                ? (chartType.toUpperCase(Locale.ROOT) + " · ")
                : "";
        String dsStr = internalDs > 0 ? (" · 定数 " + internalDs) : "";
        sTv.setText(typePrefix + (diffLabel == null ? "MASTER" : diffLabel) + dsStr);
        sTv.setTextColor(UiTheme.PRIMARY);
        sTv.setTextSize(12.5f);
        sTv.setTypeface(Typeface.DEFAULT_BOLD);
        sTv.setPadding(0, UiTheme.dp(act, 4), 0, 0);
        meta.addView(sTv);

        head.addView(meta, mlp);
        box.addView(head);

        LinearLayout scoreCard = new LinearLayout(act);
        scoreCard.setOrientation(LinearLayout.VERTICAL);
        scoreCard.setBackground(UiTheme.glass(act, 14));
        scoreCard.setPadding(dp12, dp10, dp12, dp10);
        LinearLayout.LayoutParams sclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sclp.topMargin = dp12;

        if (r != null) {
            TextView aTv = new TextView(act);
            aTv.setText(String.format(Locale.US, "达成率：%.4f%%   (单曲 Rating %d)",
                    r.achievements, r.computedRating()));
            aTv.setTextColor(UiTheme.ON_SURFACE);
            aTv.setTextSize(13.5f);
            aTv.setTypeface(Typeface.DEFAULT_BOLD);
            scoreCard.addView(aTv);

            StringBuilder badges = new StringBuilder();
            if (r.rate != null && !r.rate.isEmpty()) {
                badges.append("评级 ").append(r.rate.toUpperCase(Locale.ROOT).replace("P", "+"));
            }
            if (r.fc != null && !r.fc.isEmpty()) {
                if (badges.length() > 0) badges.append("  ·  ");
                badges.append(r.fc.toUpperCase(Locale.ROOT).replace("P", "+"));
            }
            if (r.fs != null && !r.fs.isEmpty()) {
                if (badges.length() > 0) badges.append("  ·  ");
                badges.append(r.fs.toUpperCase(Locale.ROOT).replace("P", "+"));
            }
            if (r.dxScore > 0) {
                if (badges.length() > 0) badges.append("  ·  ");
                badges.append("DX分数 ").append(r.dxScore);
            }
            if (badges.length() > 0) {
                TextView bTv = new TextView(act);
                bTv.setText(badges.toString());
                bTv.setTextColor(UiTheme.ON_SURFACE_VARIANT);
                bTv.setTextSize(12f);
                bTv.setPadding(0, UiTheme.dp(act, 4), 0, 0);
                scoreCard.addView(bTv);
            }
        } else {
            TextView eTv = new TextView(act);
            eTv.setText("暂无该谱面的个人成绩记录");
            eTv.setTextColor(UiTheme.ON_SURFACE_VARIANT);
            eTv.setTextSize(12.5f);
            scoreCard.addView(eTv);
        }
        box.addView(scoreCard, sclp);

        UiTheme.showGlassDialog(act, "曲目进度详情", box, "查看曲目详情", new Runnable() {
            public void run() {
                Intent it = new Intent(act, DetailActivity.class);
                it.putExtra("songId", song.id);
                if (chartType != null && !chartType.isEmpty()) it.putExtra("chartType", chartType);
                if (diffIdx >= 0) it.putExtra("diffIdx", diffIdx);
                act.startActivity(it);
            }
        }, "关闭");
    }

    public static void exportProgressAsync(final Activity act, final String title, final String subtitle,
                                           final List<TileGroup> groups, final int displayMode,
                                           final String filePrefix) {
        if (act == null || groups == null || groups.isEmpty()) {
            Toast.makeText(act, "暂无可导出的进度数据", Toast.LENGTH_SHORT).show();
            return;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            if (act.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(act, "请先授予存储权限（在查分器点一次生成 B50 即可授权）", Toast.LENGTH_LONG).show();
                return;
            }
        }

        Toast.makeText(act, "正在生成进度长图...", Toast.LENGTH_SHORT).show();
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            public void run() {
                try {
                    final int W = 1600;
                    final int pad = 52;
                    final int cols = 8;
                    final int gap = 16;
                    final int tile = (W - pad * 2 - gap * (cols - 1)) / cols; // ~173px

                    int H = 220; // header
                    for (TileGroup g : groups) {
                        int rows = Math.max(1, (g.entries.size() + cols - 1) / cols);
                        H += 56 + rows * (tile + gap) + 18;
                    }
                    H += 72; // footer

                    Bitmap out = Bitmap.createBitmap(W, Math.max(400, H), Bitmap.Config.ARGB_8888);
                    Canvas c = new Canvas(out);

                    Paint bgP = new Paint();
                    bgP.setShader(new LinearGradient(0, 0, W, H,
                            0xFFE8EDFF, 0xFFFCEEF6, Shader.TileMode.CLAMP));
                    c.drawRect(0, 0, W, H, bgP);

                    Paint cardP = new Paint(Paint.ANTI_ALIAS_FLAG);
                    cardP.setColor(0xDCFFFFFF);
                    c.drawRoundRect(new RectF(pad, 36f, W - pad, 184f), 28f, 28f, cardP);

                    Paint titleP = new Paint(Paint.ANTI_ALIAS_FLAG);
                    titleP.setColor(0xFF1C1B22);
                    titleP.setTypeface(Typeface.DEFAULT_BOLD);
                    titleP.setTextSize(46f);
                    c.drawText(title, pad + 32f, 102f, titleP);

                    Paint subP = new Paint(Paint.ANTI_ALIAS_FLAG);
                    subP.setColor(0xFF535D7A);
                    subP.setTextSize(26f);
                    c.drawText(subtitle, pad + 32f, 148f, subP);

                    Paint groupP = new Paint(Paint.ANTI_ALIAS_FLAG);
                    groupP.setColor(0xFF283454);
                    groupP.setTypeface(Typeface.DEFAULT_BOLD);
                    groupP.setTextSize(30f);

                    Paint tileBgP = new Paint(Paint.ANTI_ALIAS_FLAG);
                    Paint dimCoverP = new Paint(Paint.FILTER_BITMAP_FLAG);
                    dimCoverP.setColorFilter(new PorterDuffColorFilter(Color.argb(135, 100, 100, 100), PorterDuff.Mode.SRC_ATOP));
                    Paint plainCoverP = new Paint(Paint.FILTER_BITMAP_FLAG);

                    float y = 220f;
                    for (TileGroup g : groups) {
                        c.drawText(g.heading + "  (" + g.entries.size() + ")", pad, y + 34f, groupP);
                        y += 56f;
                        for (int i = 0; i < g.entries.size(); i++) {
                            int col = i % cols;
                            int row = i / cols;
                            float tx = pad + col * (tile + gap);
                            float ty = y + row * (tile + gap);
                            TileEntry te = g.entries.get(i);

                            tileBgP.setColor(te.borderColor);
                            c.drawRoundRect(new RectF(tx, ty, tx + tile, ty + tile), 14f, 14f, tileBgP);

                            Rect dst = new Rect(Math.round(tx + 5), Math.round(ty + 5),
                                    Math.round(tx + tile - 5), Math.round(ty + tile - 5));
                            Bitmap cov = Covers.get(act, te.song.id, tile);
                            if (cov != null) {
                                c.drawBitmap(cov, null, dst, te.record != null ? dimCoverP : plainCoverP);
                            } else {
                                Paint fallbackP = new Paint(Paint.ANTI_ALIAS_FLAG);
                                fallbackP.setColor(0xFFDCE2F2);
                                c.drawRect(dst, fallbackP);
                            }

                            if (te.record != null) {
                                String asset = displayMode == 0 ? te.record.getRankAsset()
                                        : (displayMode == 1 ? te.record.getFcAsset() : te.record.getFsAsset());
                                Bitmap mb = Covers.loadAssetCached(act, asset);
                                if (mb != null) {
                                    int mw = displayMode == 0 ? Math.round(tile * 0.68f) : Math.round(tile * 0.42f);
                                    int mh = Math.max(1, Math.round((float) mb.getHeight() * mw / Math.max(1, mb.getWidth())));
                                    float mx = tx + (tile - mw) * 0.5f;
                                    float my = ty + (tile - mh) * 0.5f;
                                    c.drawBitmap(mb, null, new RectF(mx, my, mx + mw, my + mh), plainCoverP);
                                }
                            }
                        }
                        int rows = Math.max(1, (g.entries.size() + cols - 1) / cols);
                        y += rows * (tile + gap) + 18f;
                    }

                    Paint footP = new Paint(Paint.ANTI_ALIAS_FLAG);
                    footP.setColor(0xFF6B7390);
                    footP.setTextSize(24f);
                    footP.setTextAlign(Paint.Align.CENTER);
                    String ts = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(new Date());
                    c.drawText("Generated by maimai library  ·  " + ts, W * 0.5f, H - 28f, footP);

                    String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.CHINA).format(new Date());
                    final CreateBest50.SaveResult res = CreateBest50.savePicture(act, out, filePrefix + "_" + stamp);
                    out.recycle();
                    main.post(new Runnable() {
                        public void run() {
                            if (res != null) {
                                Toast.makeText(act, "已保存至 " + res.path, Toast.LENGTH_LONG).show();
                                ZoomImageViewer.showPreviewOnly(act, res.preview, title + " 进度图", res.uri);
                            } else {
                                Toast.makeText(act, "进度图保存失败", Toast.LENGTH_SHORT).show();
                            }
                        }
                    });
                } catch (final Exception e) {
                    main.post(new Runnable() {
                        public void run() {
                            Toast.makeText(act, "导出失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                        }
                    });
                }
            }
        }).start();
    }
}
