package com.maimai.library;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.TextPaint;
import android.text.TextUtils;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * UnionApp-style Best50 generator (2200x2500) using themes/sprites under assets/union_b50/.
 */
public class CreateBest50 {

    public static final String[] THEMES = {"circle_2027", "default", "circle", "buddies", "SatouEko", "yuzusoft"};
    public static final String[] THEME_LABELS = {"CiRCLE", "Prism+", "CiRCLE (旧版)", "BUDDiES", "SatouEko", "Yuzusoft"};

    private static final int CANVAS_W = 2200;
    private static final int CANVAS_H = 2500;
    private static final int CARD_W = 396;
    private static final int CARD_H = 160;
    private static final int COLS = 5;
    private static final int GAP_X = 21;
    private static final int GAP_Y = 16;
    private static final int MARGIN_X = 68; // 68 + 5*396 + 4*21 + 68 = 2200

    public static class SaveResult {
        public final String path;
        public final Uri uri;
        public final Bitmap preview;
        SaveResult(String path, Uri uri, Bitmap preview) {
            this.path = path; this.uri = uri; this.preview = preview;
        }
    }

    public interface Callback {
        void onDone(boolean ok, SaveResult result, String err);
    }

    public static String themeLabel(String theme) {
        for (int i = 0; i < THEMES.length; i++) {
            if (THEMES[i].equals(theme)) return THEME_LABELS[i];
        }
        return THEME_LABELS[0];
    }

    public static void generateAsync(final Context ctx,
                                     final List<ProberRecord> oldList,
                                     final List<ProberRecord> newList,
                                     final Callback cb) {
        if ((oldList == null || oldList.isEmpty()) && (newList == null || newList.isEmpty())) {
            Toast.makeText(ctx, "尚未取得歌曲信息，请稍后重试", Toast.LENGTH_SHORT).show();
            if (cb != null) cb.onDone(false, null, "empty");
            return;
        }
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            public void run() {
                try {
                    String theme = ProberPrefs.getB50Theme(ctx);
                    Bitmap container = renderBitmap(ctx, oldList, newList, theme);
                    String time = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.CHINA).format(new Date());
                    final SaveResult res = savePicture(ctx, container, "best50_" + time);
                    container.recycle();
                    main.post(new Runnable() {
                        public void run() {
                            if (res != null) {
                                Toast.makeText(ctx, "文件已保存至 " + res.path, Toast.LENGTH_LONG).show();
                                if (cb != null) cb.onDone(true, res, null);
                            } else {
                                Toast.makeText(ctx, "图片生成失败", Toast.LENGTH_SHORT).show();
                                if (cb != null) cb.onDone(false, null, "save failed");
                            }
                        }
                    });
                } catch (final Exception e) {
                    e.printStackTrace();
                    main.post(new Runnable() {
                        public void run() {
                            Toast.makeText(ctx, "图片生成失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                            if (cb != null) cb.onDone(false, null, e.getMessage());
                        }
                    });
                }
            }
        }).start();
    }

    private static Bitmap loadAssetCached(Context ctx, Map<String, Bitmap> cache, String relPath) {
        Bitmap b = cache.get(relPath);
        if (b != null) return b;
        b = Covers.loadAsset(ctx, relPath);
        if (b != null) cache.put(relPath, b);
        return b;
    }

    private static Bitmap renderBitmap(Context ctx, List<ProberRecord> oldList, List<ProberRecord> newList, String theme) {
        if (theme == null || theme.isEmpty()) theme = "circle_2027";
        boolean isCircle2027 = "circle_2027".equals(theme);
        boolean isSatou = "SatouEko".equals(theme);
        String scoreTheme = isSatou ? "SatouEko" : "default";

        List<ProberRecord> filteredOld = filterUtage(oldList);
        List<ProberRecord> filteredNew = filterUtage(newList);
        int oldLimit = Math.min(35, filteredOld.size());
        int newLimit = Math.min(15, filteredNew.size());

        int oldSum = 0, newSum = 0;
        double oldAchiSum = 0, newAchiSum = 0;
        for (int i = 0; i < oldLimit; i++) {
            ProberRecord r = filteredOld.get(i);
            oldSum += r.computedRating();
            oldAchiSum += r.achievements;
        }
        for (int i = 0; i < newLimit; i++) {
            ProberRecord r = filteredNew.get(i);
            newSum += r.computedRating();
            newAchiSum += r.achievements;
        }
        int totalRating = oldSum + newSum;
        double oldAvgRa = oldLimit > 0 ? (double) oldSum / oldLimit : 0;
        double newAvgRa = newLimit > 0 ? (double) newSum / newLimit : 0;
        double oldAvgAchi = oldLimit > 0 ? oldAchiSum / oldLimit : 0;
        double newAvgAchi = newLimit > 0 ? newAchiSum / newLimit : 0;

        Map<String, Bitmap> spriteCache = new HashMap<>();

        Bitmap out = Bitmap.createBitmap(CANVAS_W, CANVAS_H, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);

        // 1. Background 2200x2500
        Bitmap bg = loadAssetCached(ctx, spriteCache, "union_b50/themes/bg/" + theme + "/b50_bg.png");
        if (bg == null) bg = loadAssetCached(ctx, spriteCache, "union_b50/themes/bg/default/b50_bg.png");
        if (bg != null) {
            canvas.drawBitmap(bg, null, new Rect(0, 0, CANVAS_W, CANVAS_H), null);
        } else {
            canvas.drawColor(Color.WHITE);
        }

        // 2. Frosted header panel (x=68..2132, y=42..330)
        Paint panelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        panelPaint.setColor(isCircle2027 ? 0xD4FFF8FC : 0xC8FFFFFF);
        canvas.drawRoundRect(new RectF(MARGIN_X, 42f, CANVAS_W - MARGIN_X, 330f), 32f, 32f, panelPaint);
        Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(3f);
        borderPaint.setColor(isCircle2027 ? 0xF5FFFFFF : 0xE8FFFFFF);
        canvas.drawRoundRect(new RectF(MARGIN_X, 42f, CANVAS_W - MARGIN_X, 330f), 32f, 32f, borderPaint);

        // Player info: Top-left theme logo + Rating Plate + Digits + Nameplate shifted right
        boolean useCircleLogo = isCircle2027 || "circle".equals(theme);
        Bitmap logoBmp = loadAssetCached(ctx, spriteCache,
                useCircleLogo ? "union_b50/circle_logo.png" : "union_b50/prism_plus_logo.png");
        if (logoBmp != null) {
            if (useCircleLogo) {
                // 332x160 -> 412x198 centered vertically in header (y=42..330)
                float lw = 412f;
                float lh = lw * logoBmp.getHeight() / Math.max(1f, (float) logoBmp.getWidth());
                float lx = 86f;
                float ly = 42f + (288f - lh) / 2f;
                canvas.drawBitmap(logoBmp, null, new RectF(lx, ly, lx + lw, ly + lh), null);
            } else {
                // 333x141 -> 396x168 centered vertically in header (y=42..330)
                canvas.drawBitmap(logoBmp, null, new RectF(96f, 102f, 492f, 270f), null);
            }
        }

        String nickname = ProberPrefs.getCustomNickname(ctx);
        if (nickname == null || nickname.isEmpty()) nickname = ProberPrefs.getDivingFishNickname(ctx);
        if (nickname == null || nickname.isEmpty()) nickname = ProberPrefs.getUserName(ctx);
        if (nickname == null || nickname.isEmpty()) nickname = "PLAYER";

        // DX Rating plate (664x130 -> 518x101 at x=518, y=66)
        float plateX = 518f, plateY = 66f, plateW = 518f, plateH = 101f;
        String plateAsset = "union_b50/" + resolveRatingPlateAsset(totalRating);
        Bitmap plate = loadAssetCached(ctx, spriteCache, plateAsset);
        if (plate != null) {
            canvas.drawBitmap(plate, null, new RectF(plateX, plateY, plateX + plateW, plateY + plateH), null);
        }
        drawRatingDigits(ctx, canvas, spriteCache, totalRating, plateX, plateY, plateW / 664f, plateH / 130f);

        // Nameplate Name.png (454x70 -> 518x80 at x=518, y=182)
        float nameX = 518f, nameY = 182f, nameW = 518f, nameH = 80f;
        Bitmap nameBox = loadAssetCached(ctx, spriteCache, "union_b50/Name.png");
        if (nameBox != null) {
            canvas.drawBitmap(nameBox, null, new RectF(nameX, nameY, nameX + nameW, nameY + nameH), null);
        }
        TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        tp.setTypeface(Typeface.DEFAULT_BOLD);
        tp.setColor(0xFF1F2433);
        tp.setTextSize(36f);
        String nickDraw = TextUtils.ellipsize(nickname, tp, nameW - 48f, TextUtils.TruncateAt.END).toString();
        canvas.drawText(nickDraw, nameX + 24f, nameY + 53f, tp);

        // Rating formula & sub-averages under nameplate
        tp.setTypeface(Typeface.DEFAULT);
        tp.setColor(0xFF3E475C);
        tp.setTextSize(24f);
        String breakdown = String.format(Locale.CHINA,
                "Total: %d   =   B35: %d (均 %.1f / %.2f%%)   +   B15: %d (均 %.1f / %.2f%%)",
                totalRating, oldSum, oldAvgRa, oldAvgAchi, newSum, newAvgRa, newAvgAchi);
        canvas.drawText(breakdown, 520f, 304f, tp);

        // Right-side summary badge on header
        tp.setTypeface(Typeface.DEFAULT_BOLD);
        tp.setTextAlign(Paint.Align.RIGHT);
        tp.setColor(isCircle2027 ? 0xFF3A234E : 0xFF2B3553);
        tp.setTextSize(38f);
        canvas.drawText("BEST 50 · " + themeLabel(theme), CANVAS_W - MARGIN_X - 38f, 124f, tp);
        tp.setTypeface(Typeface.DEFAULT);
        tp.setColor(isCircle2027 ? 0xFF5D466D : 0xFF535D75);
        tp.setTextSize(24f);
        String nowStr = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(new Date());
        canvas.drawText("maimai library  |  " + nowStr, CANVAS_W - MARGIN_X - 38f, 168f, tp);

        // Rank & AP/FC summary pills in header right
        int sssCount = 0, apCount = 0;
        for (int i = 0; i < oldLimit; i++) {
            ProberRecord r = filteredOld.get(i);
            if (r.achievements >= 100.0) sssCount++;
            if (r.fc != null && r.fc.startsWith("ap")) apCount++;
        }
        for (int i = 0; i < newLimit; i++) {
            ProberRecord r = filteredNew.get(i);
            if (r.achievements >= 100.0) sssCount++;
            if (r.fc != null && r.fc.startsWith("ap")) apCount++;
        }
        tp.setTextSize(24f);
        tp.setColor(isCircle2027 ? 0xFFC02572 : 0xFF3D4B7A);
        canvas.drawText(String.format(Locale.CHINA, "SSS+: %d   |   SSS及以上: %d   |   AP/AP+: %d",
                countSssPlus(filteredOld, oldLimit) + countSssPlus(filteredNew, newLimit), sssCount, apCount),
                CANVAS_W - MARGIN_X - 38f, 224f, tp);
        tp.setTextAlign(Paint.Align.LEFT);

        // 3. B35 Section Banner (y=354..398)
        drawSectionHeader(canvas, MARGIN_X, 354f, CANVAS_W - MARGIN_X * 2f,
                String.format(Locale.CHINA, "BEST 35  ·  旧版本乐曲 (Sum %d · Avg %.1f)", oldSum, oldAvgRa), isCircle2027);

        // B35 7x5 Grid (start y=412, pitchY=176 -> ends at 412 + 7*160 + 6*16 = 1628)
        float b35StartY = 412f;
        for (int i = 0; i < oldLimit; i++) {
            int col = i % COLS;
            int row = i / COLS;
            float cx = MARGIN_X + col * (CARD_W + GAP_X);
            float cy = b35StartY + row * (CARD_H + GAP_Y);
            drawCard(ctx, canvas, spriteCache, scoreTheme, isSatou, filteredOld.get(i), i + 1, cx, cy);
        }

        // 4. B15 Section Banner (y=1652..1696)
        drawSectionHeader(canvas, MARGIN_X, 1652f, CANVAS_W - MARGIN_X * 2f,
                String.format(Locale.CHINA, "BEST 15  ·  当前版本新曲 (Sum %d · Avg %.1f)", newSum, newAvgRa), isCircle2027);

        // B15 3x5 Grid (start y=1710, pitchY=176 -> ends at 1710 + 3*160 + 2*16 = 2222)
        float b15StartY = 1710f;
        for (int i = 0; i < newLimit; i++) {
            int col = i % COLS;
            int row = i / COLS;
            float cx = MARGIN_X + col * (CARD_W + GAP_X);
            float cy = b15StartY + row * (CARD_H + GAP_Y);
            drawCard(ctx, canvas, spriteCache, scoreTheme, isSatou, filteredNew.get(i), i + 1, cx, cy);
        }

        // 5. Footer Watermark pill (y=2248..2298)
        Paint footBg = new Paint(Paint.ANTI_ALIAS_FLAG);
        footBg.setColor(isCircle2027 ? 0xD6FFF8FC : 0xBEFFFFFF);
        canvas.drawRoundRect(new RectF(820f, 2248f, 1380f, 2298f), 25f, 25f, footBg);
        if (isCircle2027) {
            Paint footBorder = new Paint(Paint.ANTI_ALIAS_FLAG);
            footBorder.setStyle(Paint.Style.STROKE);
            footBorder.setStrokeWidth(2.5f);
            footBorder.setColor(0x99F03B8C);
            canvas.drawRoundRect(new RectF(820f, 2248f, 1380f, 2298f), 25f, 25f, footBorder);
        }
        tp.setTextAlign(Paint.Align.CENTER);
        tp.setTypeface(Typeface.DEFAULT_BOLD);
        tp.setColor(isCircle2027 ? 0xFF3A234E : 0xFF2D3652);
        tp.setTextSize(24f);
        canvas.drawText("Generated by maimai library", CANVAS_W / 2f, 2281f, tp);
        tp.setTextAlign(Paint.Align.LEFT);

        for (Bitmap b : spriteCache.values()) {
            if (b != null && !b.isRecycled()) b.recycle();
        }
        spriteCache.clear();
        return out;
    }

    private static List<ProberRecord> filterUtage(List<ProberRecord> src) {
        List<ProberRecord> res = new java.util.ArrayList<>();
        if (src == null) return res;
        for (ProberRecord r : src) {
            if (r == null) continue;
            if (r.title != null && r.title.trim().startsWith("[")) continue;
            res.add(r);
        }
        return res;
    }

    private static int countSssPlus(List<ProberRecord> list, int limit) {
        int c = 0;
        for (int i = 0; i < limit; i++) {
            if (list.get(i).achievements >= 100.5) c++;
        }
        return c;
    }

    private static void drawSectionHeader(Canvas canvas, float x, float y, float w, String label, boolean isCircle2027) {
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        int[] gradColors = isCircle2027
                ? new int[]{0xE6F03B8C, 0xD4B055CC, 0xB8FFFFFF}
                : new int[]{0xD84F5E9E, 0xCC7B58A8, 0xB8FFFFFF};
        bg.setShader(new LinearGradient(x, y, x + w, y,
                gradColors,
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(new RectF(x, y, x + w, y + 44f), 22f, 22f, bg);

        TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        tp.setTypeface(Typeface.DEFAULT_BOLD);
        tp.setColor(Color.WHITE);
        tp.setTextSize(24f);
        tp.setShadowLayer(4f, 0f, 1.5f, 0x55000000);
        canvas.drawText(label, x + 24f, y + 30f, tp);
    }

    private static void drawRatingDigits(Context ctx, Canvas canvas, Map<String, Bitmap> cache,
                                         int rating, float plateX, float plateY, float sx, float sy) {
        String s = String.valueOf(Math.max(0, rating));
        int len = Math.min(5, s.length());
        // Slot centers inside 664x130 image: 5 boxes spanning x=[313..571], y=[22..107]
        float cellW = 51.6f * sx;
        float startBoxX = plateX + 313f * sx;
        float digitH = 66f * sy;
        float digitW = 44f * sx;
        float dy = plateY + (64.5f * sy) - digitH / 2f;

        for (int i = 0; i < len; i++) {
            int digitIdx = 5 - len + i;
            char ch = s.charAt(s.length() - len + i);
            if (ch < '0' || ch > '9') continue;
            Bitmap d = loadAssetCached(ctx, cache, "union_b50/UI_NUM_Drating_" + ch + ".png");
            if (d != null) {
                float dx = startBoxX + digitIdx * cellW + (cellW - digitW) / 2f;
                canvas.drawBitmap(d, null, new RectF(dx, dy, dx + digitW, dy + digitH), null);
            }
        }
    }

    private static void drawCard(Context ctx, Canvas canvas, Map<String, Bitmap> cache,
                                 String scoreTheme, boolean isSatou,
                                 ProberRecord r, int rankNo, float x, float y) {
        // 1. Card background (396x160)
        String diffName = diffFileName(r.levelIndex);
        Bitmap cardBg = loadAssetCached(ctx, cache, "union_b50/themes/score/" + scoreTheme + "/b50_score_" + diffName + ".png");
        if (cardBg != null) {
            canvas.drawBitmap(cardBg, null, new RectF(x, y, x + CARD_W, y + CARD_H), null);
        } else {
            Paint fb = new Paint(Paint.ANTI_ALIAS_FLAG);
            fb.setColor(0xFF8C2CC8);
            canvas.drawRoundRect(new RectF(x, y, x + CARD_W, y + CARD_H), 14f, 14f, fb);
        }

        // 2. Song cover in left column (122x122 rounded 10px at x+10, y+9)
        Model.Song song = Model.byDfId(r.songId);
        Bitmap jacket = song != null ? Covers.get(ctx, song.id, 140) : null;
        RectF coverRect = new RectF(x + 10f, y + 9f, x + 132f, y + 131f);
        if (jacket != null) {
            canvas.save();
            Path clip = new Path();
            clip.addRoundRect(coverRect, 10f, 10f, Path.Direction.CW);
            canvas.clipPath(clip);
            canvas.drawBitmap(jacket, null, coverRect, null);
            canvas.restore();
        } else {
            Paint ph = new Paint(Paint.ANTI_ALIAS_FLAG);
            ph.setColor(0x55000000);
            canvas.drawRoundRect(coverRect, 10f, 10f, ph);
        }

        // #Rank pill at top-left of cover
        Paint rankBg = new Paint(Paint.ANTI_ALIAS_FLAG);
        rankBg.setColor(0xAA000000);
        canvas.drawRoundRect(new RectF(x + 12f, y + 11f, x + 58f, y + 32f), 6f, 6f, rankBg);
        TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        tp.setTypeface(Typeface.DEFAULT_BOLD);
        tp.setColor(Color.WHITE);
        tp.setTextSize(15f);
        canvas.drawText("#" + rankNo, x + 17f, y + 27f, tp);

        // DX/SD badge + song ID under cover (y+134 .. y+154)
        boolean isDx = "DX".equalsIgnoreCase(r.type);
        Bitmap typeBmp = loadAssetCached(ctx, cache, isDx ? "union_b50/DX.png" : "union_b50/SD.png");
        if (typeBmp != null) {
            canvas.drawBitmap(typeBmp, null, new RectF(x + 10f, y + 134f, x + 64f, y + 154f), null);
        }
        tp.setTextSize(14f);
        tp.setColor(isSatou ? 0xFF333948 : (r.levelIndex == 4 ? 0xFF3B1B54 : 0xF0FFFFFF));
        canvas.drawText("id:" + r.songId, x + 68f, y + 149f, tp);

        // 3. Title strip above white/colored divider (y+6..y+31, x+146..x+388)
        boolean darkTextTop = isSatou || r.levelIndex == 4;
        tp.setColor(darkTextTop ? 0xFF1F2433 : Color.WHITE);
        tp.setTextSize(19.5f);
        if (!darkTextTop) tp.setShadowLayer(2f, 0f, 1f, 0x66000000);
        String title = TextUtils.ellipsize(r.title == null ? "" : r.title, tp, 238f, TextUtils.TruncateAt.END).toString();
        canvas.drawText(title, x + 148f, y + 26f, tp);
        tp.setShadowLayer(0f, 0f, 0f, 0);

        // 4. Middle region: Achievement % + DS -> Rating + Rank Sprite (y+38..y+98)
        tp.setColor(darkTextTop ? 0xFF1A1E2B : Color.WHITE);
        tp.setTextSize(23.5f);
        String achi = String.format(Locale.CHINA, "%.4f%%", r.achievements);
        canvas.drawText(achi, x + 148f, y + 66f, tp);

        tp.setTypeface(Typeface.DEFAULT);
        tp.setColor(darkTextTop ? 0xFF424A5E : 0xF2FFFFFF);
        tp.setTextSize(17.5f);
        canvas.drawText(String.format(Locale.CHINA, "%.1f → %d", r.ds, r.computedRating()), x + 148f, y + 91f, tp);

        // Rank Sprite on right side of middle region
        String rankAsset = resolveRankAsset(r.rate, r.achievements);
        if (rankAsset != null) {
            Bitmap rankBmp = loadAssetCached(ctx, cache, "union_b50/" + rankAsset);
            if (rankBmp != null) {
                canvas.drawBitmap(rankBmp, null, new RectF(x + 286f, y + 40f, x + 388f, y + 88f), null);
            }
        }

        // 5. White Bottom Pill (x+145..x+394, y+100..y+141)
        // Left of bottom pill: DX score text (x+150..x+245)
        int maxDx = resolveMaxDxScore(ctx, song, r.levelIndex, r.type);
        if (r.dxScore > 0) {
            tp.setTypeface(Typeface.DEFAULT_BOLD);
            tp.setColor(0xFF2D3342);
            tp.setTextSize(14.5f);
            String dxTxt = maxDx > 0 ? (r.dxScore + "/" + maxDx) : ("DX:" + r.dxScore);
            canvas.drawText(dxTxt, x + 150f, y + 126f, tp);
        }

        // Two circular badge slots at center x+267.5 and x+312.5, center y+120.5 (36x36)
        String fcAsset = resolveFcAsset(r.fc);
        if (fcAsset != null) {
            Bitmap fcBmp = loadAssetCached(ctx, cache, "union_b50/" + fcAsset);
            if (fcBmp != null) {
                canvas.drawBitmap(fcBmp, null, new RectF(x + 249.5f, y + 102.5f, x + 285.5f, y + 138.5f), null);
            }
        }
        String fsAsset = resolveFsAsset(r.fs);
        if (fsAsset != null) {
            Bitmap fsBmp = loadAssetCached(ctx, cache, "union_b50/" + fsAsset);
            if (fsBmp != null) {
                canvas.drawBitmap(fsBmp, null, new RectF(x + 294.5f, y + 102.5f, x + 330.5f, y + 138.5f), null);
            }
        }

        // DX Star icon at right edge of bottom pill (x+336..x+386, y+105..y+135)
        if (r.dxScore > 0 && maxDx > 0) {
            int stars = dxStars(r.dxScore, maxDx);
            if (stars >= 1) {
                Bitmap stBmp = loadAssetCached(ctx, cache, "union_b50/UI_GAM_Gauge_DXScoreIcon_0" + stars + ".png");
                if (stBmp != null) {
                    canvas.drawBitmap(stBmp, null, new RectF(x + 336f, y + 105.5f, x + 386f, y + 135.5f), null);
                }
            }
        }
    }

    public static int resolveMaxDxScore(Context ctx, Model.Song song, int levelIndex, String type) {
        if (song == null || song.sheets == null) return 0;
        String wantDiff = diffUpperName(levelIndex);
        for (Model.Sheet sh : song.sheets) {
            if (sh.diff != null && sh.diff.equalsIgnoreCase(wantDiff)
                    && (type == null || type.isEmpty() || sh.type == null || sh.type.equalsIgnoreCase(type))) {
                int notes = parseTotalNotes(sh.notes);
                if (notes > 0) return notes * 3;
            }
        }
        return 0;
    }

    public static int parseTotalNotes(String notesStr) {
        if (notesStr == null || notesStr.isEmpty()) return 0;
        int idx = notesStr.indexOf("总");
        if (idx >= 0) {
            String tail = notesStr.substring(idx + 1).replaceAll("[^0-9]", "");
            if (!tail.isEmpty()) {
                try { return Integer.parseInt(tail); } catch (Exception ignore) {}
            }
        }
        int sum = 0;
        for (String part : notesStr.split("/")) {
            String d = part.replaceAll("[^0-9]", "");
            if (!d.isEmpty()) {
                try { sum += Integer.parseInt(d); } catch (Exception ignore) {}
            }
        }
        return sum;
    }

    public static int dxStars(int dxScore, int maxDx) {
        if (maxDx <= 0 || dxScore <= 0) return 0;
        double ratio = (double) dxScore / (double) maxDx;
        if (ratio >= 0.97) return 5;
        if (ratio >= 0.95) return 4;
        if (ratio >= 0.93) return 3;
        if (ratio >= 0.90) return 2;
        if (ratio >= 0.85) return 1;
        return 0;
    }

    private static String diffFileName(int idx) {
        switch (idx) {
            case 0: return "basic";
            case 1: return "advanced";
            case 2: return "expert";
            case 4: return "remaster";
            default: return "master";
        }
    }

    private static String diffUpperName(int idx) {
        switch (idx) {
            case 0: return "BASIC";
            case 1: return "ADVANCED";
            case 2: return "EXPERT";
            case 4: return "Re:MASTER";
            default: return "MASTER";
        }
    }

    private static String resolveRatingPlateAsset(int rating) {
        if (rating < 1000) return "UI_CMN_DXRating_1.png";
        if (rating < 2000) return "UI_CMN_DXRating_2.png";
        if (rating < 4000) return "UI_CMN_DXRating_3.png";
        if (rating < 7000) return "UI_CMN_DXRating_4.png";
        if (rating < 10000) return "UI_CMN_DXRating_5.png";
        if (rating < 12000) return "UI_CMN_DXRating_6.png";
        if (rating < 13000) return "UI_CMN_DXRating_7.png";
        if (rating < 14000) return "UI_CMN_DXRating_8.png";
        if (rating < 14250) return "UI_CMN_DXRating_9.png";
        if (rating < 14500) return "UI_CMN_DXRating_9_1.png";
        if (rating < 14750) return "UI_CMN_DXRating_10.png";
        if (rating < 15000) return "UI_CMN_DXRating_10_1.png";
        if (rating < 15150) return "UI_CMN_DXRating_11.png";
        if (rating < 15300) return "UI_CMN_DXRating_11_1.png";
        if (rating < 15400) return "UI_CMN_DXRating_11_2.png";
        if (rating < 15500) return "UI_CMN_DXRating_11_3.png";
        if (rating < 15750) return "UI_CMN_DXRating_12_0.png";
        if (rating < 16000) return "UI_CMN_DXRating_12_1.png";
        if (rating < 16250) return "UI_CMN_DXRating_12_2.png";
        return "UI_CMN_DXRating_12_3.png";
    }

    private static String resolveRankAsset(String rate, double achi) {
        String r = rate == null ? "" : rate.toLowerCase(Locale.ROOT).trim();
        if ("sssp".equals(r)) return "UI_TTR_Rank_SSSp.png";
        if ("sss".equals(r)) return "UI_TTR_Rank_SSS.png";
        if ("ssp".equals(r)) return "UI_TTR_Rank_SSp.png";
        if ("ss".equals(r)) return "UI_TTR_Rank_SS.png";
        if ("sp".equals(r)) return "UI_TTR_Rank_Sp.png";
        if ("s".equals(r)) return "UI_TTR_Rank_S.png";
        if ("aaa".equals(r)) return "UI_TTR_Rank_AAA.png";
        if ("aa".equals(r)) return "UI_TTR_Rank_AA.png";
        if ("a".equals(r)) return "UI_TTR_Rank_A.png";
        if ("bbb".equals(r)) return "UI_TTR_Rank_BBB.png";
        if ("bb".equals(r)) return "UI_TTR_Rank_BB.png";
        if ("b".equals(r)) return "UI_TTR_Rank_B.png";
        if ("c".equals(r)) return "UI_TTR_Rank_C.png";
        if ("d".equals(r)) return "UI_TTR_Rank_D.png";
        if (achi >= 100.5) return "UI_TTR_Rank_SSSp.png";
        if (achi >= 100.0) return "UI_TTR_Rank_SSS.png";
        if (achi >= 99.5) return "UI_TTR_Rank_SSp.png";
        if (achi >= 99.0) return "UI_TTR_Rank_SS.png";
        if (achi >= 98.0) return "UI_TTR_Rank_Sp.png";
        if (achi >= 97.0) return "UI_TTR_Rank_S.png";
        if (achi >= 94.0) return "UI_TTR_Rank_AAA.png";
        if (achi >= 90.0) return "UI_TTR_Rank_AA.png";
        if (achi >= 80.0) return "UI_TTR_Rank_A.png";
        return "UI_TTR_Rank_BBB.png";
    }

    private static String resolveFcAsset(String fc) {
        if (fc == null || fc.isEmpty()) return null;
        String v = fc.toLowerCase(Locale.ROOT).trim();
        if ("app".equals(v)) return "UI_MSS_MBase_Icon_APp.png";
        if ("ap".equals(v)) return "UI_MSS_MBase_Icon_AP.png";
        if ("fcp".equals(v)) return "UI_MSS_MBase_Icon_FCp.png";
        if ("fc".equals(v)) return "UI_MSS_MBase_Icon_FC.png";
        return null;
    }

    private static String resolveFsAsset(String fs) {
        if (fs == null || fs.isEmpty()) return null;
        String v = fs.toLowerCase(Locale.ROOT).trim();
        if ("fsdp".equals(v)) return "UI_MSS_MBase_Icon_FSDp.png";
        if ("fsd".equals(v)) return "UI_MSS_MBase_Icon_FSD.png";
        if ("fsp".equals(v)) return "UI_MSS_MBase_Icon_FSp.png";
        if ("fs".equals(v)) return "UI_MSS_MBase_Icon_FS.png";
        if ("sync".equals(v)) return "UI_MSS_MBase_Icon_Sync.png";
        return null;
    }

    public static SaveResult savePicture(Context ctx, Bitmap bitmap, String fileName) throws Exception {
        Bitmap preview = Bitmap.createScaledBitmap(bitmap,
                Math.max(1, bitmap.getWidth() / 2),
                Math.max(1, bitmap.getHeight() / 2), true);
        String relPath = Environment.DIRECTORY_PICTURES + "/maimailibrary_image/";
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentResolver cr = ctx.getContentResolver();
            Uri col = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.MediaColumns.RELATIVE_PATH, relPath);
            cv.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
            cv.put(MediaStore.MediaColumns.MIME_TYPE, "image/png");
            Uri uri = cr.insert(col, cv);
            if (uri == null) return null;
            try (OutputStream os = cr.openOutputStream(uri)) {
                if (os == null) return null;
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, os);
                os.flush();
            }
            return new SaveResult(relPath + fileName + ".png", uri, preview);
        } else {
            File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "maimailibrary_image");
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, fileName + ".png");
            try (FileOutputStream fos = new FileOutputStream(f)) {
                bitmap.compress(Bitmap.CompressFormat.PNG, 95, fos);
                fos.flush();
            }
            MediaScannerConnection.scanFile(ctx, new String[]{f.getAbsolutePath()}, null, null);
            return new SaveResult(f.getAbsolutePath(), null, preview);
        }
    }
}
