package com.maimai.library;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Song-detail utilities inspired by easymai:
 *  - Bilibili video search launcher (app scheme + web fallback)
 *  - Note tolerance / loss calculator (Tap/Hold/Slide/Touch/Break + SSS/SSS+ counts)
 *  - Per-constant Rating tier distribution table
 *  - LXNS song collections viewer (trophy/icon/plate/frame + remote previews)
 *  - Diving-Fish chart_stats (fit_diff, avg, dist, fc_dist) with 6h local cache
 *  - LXNS online chart preview launcher
 */
public class DetailTools {

    private static final String URL_CHART_STATS = "https://www.diving-fish.com/api/maimaidxprober/chart_stats";
    private static final String URL_LXNS_COLLECTIONS = "https://maimai.lxns.net/api/v0/maimai/song-collections/";
    public static final String URL_LXNS_ASSET = "https://assets2.lxns.net/maimai/";
    private static final long STATS_TTL_MS = 6L * 3600L * 1000L;

    private static final ExecutorService EXEC = Executors.newCachedThreadPool();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static volatile Map<Integer, List<ChartStat>> statsCache = null;
    private static volatile long statsLoadedAt = 0L;
    private static final Map<Integer, JSONArray> COLLECTION_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, JSONObject> COLLECTION_DETAIL_CACHE = new ConcurrentHashMap<>();
    private static final android.util.LruCache<String, Bitmap> ASSET_IMG_CACHE;
    static {
        int maxKb = (int) (Runtime.getRuntime().maxMemory() / 1024L);
        ASSET_IMG_CACHE = new android.util.LruCache<String, Bitmap>(Math.max(4096, maxKb / 10)) {
            @Override protected int sizeOf(String key, Bitmap b) {
                return Math.max(1, b.getByteCount() / 1024);
            }
        };
    }

    public static void cacheCollectionDetail(String type, int id, JSONObject obj) {
        if (type != null && id > 0 && obj != null) {
            COLLECTION_DETAIL_CACHE.put(type + ":" + id, obj);
        }
    }

    public static class ChartStat {
        public double cnt;
        public String diff = "";
        public boolean hasFitDiff;
        public double fitDiff;
        public double avg;
        public double avgDx;
        public double stdDev;
        public final int[] dist = new int[14];
        public final int[] fcDist = new int[5];
    }

    public interface ChartStatsCallback {
        void onReady(Map<Integer, List<ChartStat>> map);
    }

    // ---------- 1. Bilibili Video Search ----------

    public static void openBilibiliSearch(Activity act, String songTitle) {
        if (act == null || songTitle == null || songTitle.trim().isEmpty()) return;
        String q = songTitle.trim();
        ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("曲名", q));
        }
        Toast.makeText(act, "已复制曲名「" + q + "」并跳转 B站搜索", Toast.LENGTH_SHORT).show();
        try {
            String encoded = URLEncoder.encode(q, "UTF-8");
            try {
                Intent appIt = new Intent(Intent.ACTION_VIEW, Uri.parse("bilibili://search?keyword=" + encoded));
                act.startActivity(appIt);
                return;
            } catch (Exception ignore) {}
            Intent webIt = new Intent(Intent.ACTION_VIEW, Uri.parse("https://search.bilibili.com/all?keyword=" + encoded));
            act.startActivity(webIt);
        } catch (Exception e) {
            Toast.makeText(act, "跳转失败，请手动打开 B站搜索", Toast.LENGTH_SHORT).show();
        }
    }

    // ---------- 2. LXNS Chart Preview ----------

    public static void openChartPreview(Activity act, int dfId, int diffIdx) {
        if (act == null || dfId <= 0) {
            if (act != null) Toast.makeText(act, "该谱面暂无谱面 ID", Toast.LENGTH_SHORT).show();
            return;
        }
        int d = Math.max(0, Math.min(4, diffIdx));
        String url = "https://maimai.lxns.net/chart?chart_id=" + dfId + "&difficulty=" + d;
        try {
            act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(act, "无法打开浏览器预览谱面", Toast.LENGTH_SHORT).show();
        }
    }

    // ---------- 3. Note Count Parser & Loss Calculator ----------

    /** Parses "tap / hold / slide / [touch /] break · 总 X" -> [tap, hold, slide, touch, break] or null. */
    public static int[] parseNoteCounts(String notesStr) {
        if (notesStr == null || notesStr.isEmpty() || "—".equals(notesStr.trim())) return null;
        String head = notesStr;
        int dot = head.indexOf('·');
        if (dot >= 0) head = head.substring(0, dot);
        String[] parts = head.split("/");
        if (parts.length != 4 && parts.length != 5) return null;
        int[] vals = new int[parts.length];
        int sum = 0;
        for (int i = 0; i < parts.length; i++) {
            String p = parts[i].trim();
            if ("-".equals(p) || p.isEmpty()) {
                vals[i] = 0;
            } else {
                try {
                    vals[i] = Integer.parseInt(p);
                } catch (Exception e) {
                    return null;
                }
            }
            sum += vals[i];
        }
        if (sum <= 0) return null;
        if (parts.length == 4) {
            return new int[]{vals[0], vals[1], vals[2], 0, vals[3]};
        }
        return new int[]{vals[0], vals[1], vals[2], vals[3], vals[4]};
    }

    public static void showLossCalculatorDialog(final Activity act, Model.Song s, Model.Sheet sh, final int[] notes) {
        if (act == null || notes == null) return;
        final String[] typeNames = {"TAP", "HOLD", "SLIDE", "TOUCH", "BREAK"};
        final int[] weights = {1, 2, 3, 1, 5};
        final int totalNotes = notes[0] + notes[1] + notes[2] + notes[3] + notes[4];
        final int totalWeight = notes[0] + 2 * notes[1] + 3 * notes[2] + notes[3] + 5 * notes[4];
        final int breakBonusWeight = 5 * notes[4];

        if (totalNotes <= 0 || totalWeight <= 0) {
            Toast.makeText(act, "该谱面暂无物量数据", Toast.LENGTH_SHORT).show();
            return;
        }

        int maxIdx = 0;
        for (int i = 1; i < 5; i++) {
            if (notes[i] > notes[maxIdx]) maxIdx = i;
        }
        final int[] selIdx = new int[]{maxIdx};

        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);

        final TextView topSummary = new TextView(act);
        topSummary.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        topSummary.setTextSize(12f);
        topSummary.setPadding(0, 0, 0, UiTheme.dp(act, 8));
        root.addView(topSummary);

        LinearLayout segBar = new LinearLayout(act);
        final LinearLayout detailContainer = new LinearLayout(act);
        detailContainer.setOrientation(LinearLayout.VERTICAL);

        final Runnable refreshView = new Runnable() {
            public void run() {
                int idx = selIdx[0];
                int cnt = notes[idx];
                int w = weights[idx];
                double weightPct = totalWeight > 0 ? (w * cnt * 100.0 / totalWeight) : 0.0;
                topSummary.setText(String.format(Locale.US,
                        "%s %s · 总物量 %d · 修正物量 %d · %s 数量 %d（占 %.2f%%）",
                        sh.type, sh.diff, totalNotes, totalWeight, typeNames[idx], cnt, weightPct));

                detailContainer.removeAllViews();
                if (cnt <= 0) {
                    TextView empty = new TextView(act);
                    empty.setText("该谱面没有 " + typeNames[idx] + " 音符");
                    empty.setTextColor(UiTheme.ON_SURFACE_VARIANT);
                    empty.setTextSize(13f);
                    empty.setPadding(0, UiTheme.dp(act, 14), 0, UiTheme.dp(act, 14));
                    empty.setGravity(Gravity.CENTER);
                    detailContainer.addView(empty);
                    return;
                }

                double unitBase = (double) w / totalWeight;
                boolean isBreak = (idx == 4);

                LinearLayout tableCard = new LinearLayout(act);
                tableCard.setOrientation(LinearLayout.VERTICAL);
                tableCard.setBackground(UiTheme.glass(act, 14));
                tableCard.setPadding(UiTheme.dp(act, 12), UiTheme.dp(act, 10), UiTheme.dp(act, 12), UiTheme.dp(act, 10));

                addCalcRow(act, tableCard, true,
                        "判定", "损失达成率", isBreak ? "奖励分损失" : "占单颗权重");

                double greatTolLoss, goodTolLoss, missTolLoss;
                if (isBreak) {
                    double bonusUnit = breakBonusWeight > 0 ? (1.0 / breakBonusWeight) : 0.0;
                    double pHighB = (1.0 - 0.75) * bonusUnit * 5.0;
                    double pLowB = (1.0 - 0.50) * bonusUnit * 5.0;
                    double gHighA = unitBase * (1.0 - 0.8) * 100.0;
                    double gMidA = unitBase * (1.0 - 0.6) * 100.0;
                    double gLowA = unitBase * (1.0 - 0.5) * 100.0;
                    double gBonus = (1.0 - 0.4) * bonusUnit * 5.0;
                    double goodA = unitBase * (1.0 - 0.5) * 100.0;
                    double goodB = (1.0 - 0.3) * bonusUnit * 5.0;
                    double missA = unitBase * 100.0;
                    double missB = bonusUnit * 5.0;

                    addCalcRow(act, tableCard, false, "100落 Perfect (75%)", "0.0000%", fmtLoss(pHighB));
                    addCalcRow(act, tableCard, false, "100落 Perfect (50%)", "0.0000%", fmtLoss(pLowB));
                    addCalcRow(act, tableCard, false, "80% Great", fmtLoss(gHighA), fmtLoss(gBonus));
                    addCalcRow(act, tableCard, false, "60% Great", fmtLoss(gMidA), fmtLoss(gBonus));
                    addCalcRow(act, tableCard, false, "50% Great", fmtLoss(gLowA), fmtLoss(gBonus));
                    addCalcRow(act, tableCard, false, "Good", fmtLoss(goodA), fmtLoss(goodB));
                    addCalcRow(act, tableCard, false, "Miss", fmtLoss(missA), fmtLoss(missB));

                    greatTolLoss = gLowA + gBonus;
                    goodTolLoss = goodA + goodB;
                    missTolLoss = missA + missB;
                } else {
                    double greatA = unitBase * (1.0 - 0.8) * 100.0;
                    double goodA = unitBase * (1.0 - 0.5) * 100.0;
                    double missA = unitBase * 100.0;

                    addCalcRow(act, tableCard, false, "Great (80%)", fmtLoss(greatA), "基础×0.8");
                    addCalcRow(act, tableCard, false, "Good (50%)", fmtLoss(goodA), "基础×0.5");
                    addCalcRow(act, tableCard, false, "Miss (0%)", fmtLoss(missA), "基础×0");

                    greatTolLoss = greatA;
                    goodTolLoss = goodA;
                    missTolLoss = missA;
                }
                detailContainer.addView(tableCard);

                // SSS+ / SSS tolerance box
                LinearLayout tolCard = new LinearLayout(act);
                tolCard.setOrientation(LinearLayout.VERTICAL);
                tolCard.setBackground(UiTheme.round(act, UiTheme.PRIMARY_CONTAINER, 14, 0));
                tolCard.setPadding(UiTheme.dp(act, 12), UiTheme.dp(act, 10), UiTheme.dp(act, 12), UiTheme.dp(act, 10));
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tlp.topMargin = UiTheme.dp(act, 10);

                TextView tolTitle = new TextView(act);
                tolTitle.setText(typeNames[idx] + " 容错颗数估算"
                        + (isBreak ? "（按最低 50% Great 口径，总计 " + cnt + " 颗，奖励权重 " + breakBonusWeight + "）" : ""));
                tolTitle.setTextColor(UiTheme.ON_PRIMARY_CONTAINER);
                tolTitle.setTextSize(12.5f);
                tolTitle.setTypeface(Typeface.DEFAULT_BOLD);
                tolCard.addView(tolTitle);

                TextView sssPlusLine = new TextView(act);
                sssPlusLine.setText(String.format(Locale.US,
                        "SSS+ (0.5%%) 容错：Great %s  ·  Good %s  ·  Miss %s",
                        fmtTol(0.5, greatTolLoss, cnt), fmtTol(0.5, goodTolLoss, cnt), fmtTol(0.5, missTolLoss, cnt)));
                sssPlusLine.setTextColor(UiTheme.ON_PRIMARY_CONTAINER);
                sssPlusLine.setTextSize(12f);
                sssPlusLine.setPadding(0, UiTheme.dp(act, 6), 0, 0);
                tolCard.addView(sssPlusLine);

                TextView sssLine = new TextView(act);
                sssLine.setText(String.format(Locale.US,
                        "SSS (1.0%%)  容错：Great %s  ·  Good %s  ·  Miss %s",
                        fmtTol(1.0, greatTolLoss, cnt), fmtTol(1.0, goodTolLoss, cnt), fmtTol(1.0, missTolLoss, cnt)));
                sssLine.setTextColor(UiTheme.ON_PRIMARY_CONTAINER);
                sssLine.setTextSize(12f);
                sssLine.setPadding(0, UiTheme.dp(act, 4), 0, 0);
                tolCard.addView(sssLine);

                detailContainer.addView(tolCard, tlp);
            }
        };

        final TextView[] tabBtns = new TextView[typeNames.length];
        segBar.setOrientation(LinearLayout.HORIZONTAL);
        segBar.setBackground(UiTheme.round(act, UiTheme.SURFACE, 14, UiTheme.OUTLINE));
        segBar.setPadding(UiTheme.dp(act, 2), UiTheme.dp(act, 2), UiTheme.dp(act, 2), UiTheme.dp(act, 2));

        final Runnable updateTabStyles = new Runnable() {
            public void run() {
                for (int i = 0; i < typeNames.length; i++) {
                    boolean active = (i == selIdx[0]);
                    tabBtns[i].setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                    tabBtns[i].setTextColor(active ? UiTheme.ON_SECONDARY_CONTAINER : UiTheme.ON_SURFACE_VARIANT);
                    tabBtns[i].setBackground(active ? UiTheme.round(act, UiTheme.SECONDARY_CONTAINER, 12, 0) : null);
                }
            }
        };

        for (int i = 0; i < typeNames.length; i++) {
            final int ti = i;
            TextView tv = new TextView(act);
            tv.setText(typeNames[i]);
            tv.setSingleLine(true);
            tv.setGravity(Gravity.CENTER);
            tv.setTextSize(11f);
            tv.setPadding(UiTheme.dp(act, 4), UiTheme.dp(act, 7), UiTheme.dp(act, 4), UiTheme.dp(act, 7));
            tv.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (selIdx[0] == ti) return;
                    selIdx[0] = ti;
                    updateTabStyles.run();
                    refreshView.run();
                }
            });
            tabBtns[i] = tv;
            segBar.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        updateTabStyles.run();

        LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sblp.bottomMargin = UiTheme.dp(act, 10);
        root.addView(segBar, sblp);
        root.addView(detailContainer);

        refreshView.run();
        UiTheme.showGlassDialog(act, "容错计算 · " + s.title, root, "关闭", null, null);
    }

    private static void addCalcRow(Activity act, LinearLayout parent, boolean header,
                                   String c1, String c2, String c3) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, UiTheme.dp(act, header ? 2 : 5), 0, UiTheme.dp(act, header ? 6 : 5));
        if (!header) {
            View sep = new View(act);
            sep.setBackgroundColor(UiTheme.DIVIDER);
            parent.addView(sep, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiTheme.dp(act, 1)));
        }
        String[] cols = {c1, c2, c3};
        float[] weights = {1.35f, 1.0f, 1.0f};
        for (int i = 0; i < 3; i++) {
            TextView tv = new TextView(act);
            tv.setText(cols[i]);
            tv.setTextSize(header ? 11.5f : 12f);
            tv.setTypeface(header || i == 1 ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            tv.setTextColor(header ? UiTheme.PRIMARY : UiTheme.ON_SURFACE);
            tv.setGravity(i == 0 ? Gravity.START : Gravity.END);
            row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weights[i]));
        }
        parent.addView(row);
    }

    private static String fmtLoss(double v) {
        return String.format(Locale.US, "-%.4f%%", v);
    }

    private static String fmtTol(double budgetPct, double singleLossPct, int maxCount) {
        if (singleLossPct <= 0) return "∞";
        int allow = (int) Math.floor(budgetPct / singleLossPct + 1e-9);
        if (allow > maxCount) return allow + "(全)";
        return String.valueOf(allow);
    }

    // ---------- 4. Rating Tier Distribution Table ----------

    public static void showRatingDistDialog(Activity act, Model.Song s, Model.Sheet sh) {
        if (act == null || !sh.hasInternal || sh.internal <= 0) {
            if (act != null) Toast.makeText(act, "该谱面暂无定数数据", Toast.LENGTH_SHORT).show();
            return;
        }
        double ds = sh.internal;
        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);

        TextView headInfo = new TextView(act);
        headInfo.setText(String.format(Locale.US, "%s %s · 内部定数 %.1f", sh.type, sh.diff, ds));
        headInfo.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        headInfo.setTextSize(12.5f);
        headInfo.setPadding(0, 0, 0, UiTheme.dp(act, 8));
        root.addView(headInfo);

        String[] tierNames = {"SSS+ (100.5%+)", "SSS [100.0, 100.5)", "SS+ [99.5, 100.0)",
                "SS [99.0, 99.5)", "S+ [98.0, 99.0)", "S [97.0, 98.0)"};
        double[] mins = {100.5, 100.0, 99.5, 99.0, 98.0, 97.0};
        double[] uppers = {101.0, 100.5, 100.0, 99.5, 99.0, 98.0};

        for (int t = 0; t < tierNames.length; t++) {
            LinearLayout card = new LinearLayout(act);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(UiTheme.glass(act, 14));
            card.setPadding(UiTheme.dp(act, 12), UiTheme.dp(act, 10), UiTheme.dp(act, 12), UiTheme.dp(act, 10));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (t > 0) clp.topMargin = UiTheme.dp(act, 8);

            TextView tierTv = new TextView(act);
            tierTv.setText(tierNames[t]);
            tierTv.setTextColor(UiTheme.PRIMARY);
            tierTv.setTextSize(13f);
            tierTv.setTypeface(Typeface.DEFAULT_BOLD);
            card.addView(tierTv);

            List<String> rows = buildRatingTierRows(t, mins[t], uppers[t], ds);
            FlowLayout fl = new FlowLayout(act, UiTheme.dp(act, 6), UiTheme.dp(act, 6));
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            flp.topMargin = UiTheme.dp(act, 6);
            for (String rStr : rows) {
                TextView chip = new TextView(act);
                chip.setText(rStr);
                chip.setTextSize(11f);
                chip.setTextColor(t <= 1 ? UiTheme.ON_PRIMARY_CONTAINER : UiTheme.ON_SURFACE);
                chip.setBackground(t <= 1 ? UiTheme.primaryContainerBg(act, 8) : UiTheme.chipBg(act, false));
                chip.setPadding(UiTheme.dp(act, 8), UiTheme.dp(act, 3), UiTheme.dp(act, 8), UiTheme.dp(act, 3));
                fl.addView(chip);
            }
            card.addView(fl, flp);
            root.addView(card, clp);
        }

        UiTheme.showGlassDialog(act, "Rating 档位分布 · " + s.title, root, "关闭", null, null);
    }

    private static List<String> buildRatingTierRows(int tierIdx, double minAchi, double upperAchi, double ds) {
        List<String> out = new ArrayList<>();
        if (tierIdx == 0) {
            int ra = (int) Math.floor(ds * 22.512);
            out.add(String.format(Locale.US, "100.5000%% → Ra %d (×22.512)", ra));
            return out;
        }
        double sys = ratingFactor(minAchi);
        double maxAchi = upperAchi - 0.0001;
        int minRa = Math.max(1, (int) Math.floor(ds * sys * minAchi / 100.0));
        int maxRa = (int) Math.floor(ds * sys * maxAchi / 100.0);
        Map<String, Double> best = new LinkedHashMap<>();

        // Special breakpoints from easymai: 100.4999% -> 22.2, 99.9999% -> 21.4
        if (tierIdx == 1) {
            double spSys = 22.2;
            int spRa = (int) Math.floor(ds * spSys * 100.4999 / 100.0);
            best.put(spRa + "|" + String.format(Locale.US, "%.1f", spSys), 100.4999);
        } else if (tierIdx == 2) {
            double spSys = 21.4;
            int spRa = (int) Math.floor(ds * spSys * 99.9999 / 100.0);
            best.put(spRa + "|" + String.format(Locale.US, "%.1f", spSys), 99.9999);
        }

        for (int r = maxRa; r >= minRa; r--) {
            double req = 100.0 * r / (ds * sys);
            if (req < minAchi) req = minAchi;
            if (req > maxAchi + 1e-6) continue;
            String key = r + "|" + String.format(Locale.US, "%.1f", sys);
            if (!best.containsKey(key) || req < best.get(key)) {
                best.put(key, req);
            }
        }
        for (Map.Entry<String, Double> en : best.entrySet()) {
            String[] parts = en.getKey().split("\\|");
            out.add(String.format(Locale.US, "Ra %s · %.4f%% (×%s)", parts[0], en.getValue(), parts[1]));
        }
        return out;
    }

    private static double ratingFactor(double achi) {
        if (achi >= 100.5) return 22.512;
        if (Math.abs(achi - 100.4999) < 1e-4) return 22.2;
        if (achi >= 100.0) return 21.6;
        if (Math.abs(achi - 99.9999) < 1e-4) return 21.4;
        if (achi >= 99.5) return 21.1;
        if (achi >= 99.0) return 20.8;
        if (achi >= 98.0) return 20.3;
        if (achi >= 97.0) return 20.0;
        return 16.8;
    }

    // ---------- 5. Diving-Fish Chart Stats ----------

    public static Map<Integer, List<ChartStat>> getCachedChartStats() {
        return statsCache;
    }

    public static ChartStat findChartStat(Map<Integer, List<ChartStat>> map, int dfId, int dIdx, String level) {
        if (map == null || dfId <= 0 || dIdx < 0) return null;
        List<ChartStat> list = map.get(dfId);
        if (list == null || list.isEmpty()) return null;
        if (dIdx < list.size() && list.get(dIdx) != null) return list.get(dIdx);
        if (level != null && !level.isEmpty()) {
            for (ChartStat cs : list) {
                if (cs != null && level.equals(cs.diff)) return cs;
            }
        }
        return null;
    }

    public static void fetchChartStatsAsync(final Context ctx, final ChartStatsCallback cb) {
        long now = System.currentTimeMillis();
        if (statsCache != null && (now - statsLoadedAt) < STATS_TTL_MS) {
            if (cb != null) MAIN.post(new Runnable() { public void run() { cb.onReady(statsCache); } });
            return;
        }
        EXEC.execute(new Runnable() {
            public void run() {
                File cacheFile = new File(ctx.getApplicationContext().getFilesDir(), "cache_df_chart_stats.json");
                String raw = null;
                if (cacheFile.exists() && (System.currentTimeMillis() - cacheFile.lastModified()) < STATS_TTL_MS) {
                    raw = readFileQuiet(cacheFile);
                }
                if (raw == null || raw.isEmpty()) {
                    try {
                        raw = httpGet(URL_CHART_STATS);
                        if (raw != null && raw.length() > 1000) {
                            writeFileQuiet(cacheFile, raw);
                        }
                    } catch (Exception ignore) {
                        raw = readFileQuiet(cacheFile);
                    }
                }
                if (raw == null || raw.isEmpty()) {
                    if (cb != null) MAIN.post(new Runnable() { public void run() { cb.onReady(null); } });
                    return;
                }
                try {
                    JSONObject root = new JSONObject(raw);
                    JSONObject charts = root.optJSONObject("charts");
                    if (charts == null) {
                        if (cb != null) MAIN.post(new Runnable() { public void run() { cb.onReady(null); } });
                        return;
                    }
                    Map<Integer, List<ChartStat>> parsed = new HashMap<>(2048);
                    Iterator<String> it = charts.keys();
                    while (it.hasNext()) {
                        String k = it.next();
                        int id;
                        try { id = Integer.parseInt(k); } catch (Exception e) { continue; }
                        JSONArray arr = charts.optJSONArray(k);
                        if (arr == null) continue;
                        List<ChartStat> list = new ArrayList<>(arr.length());
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject o = arr.optJSONObject(i);
                            if (o == null) { list.add(null); continue; }
                            ChartStat cs = new ChartStat();
                            cs.cnt = o.optDouble("cnt", 0);
                            cs.diff = o.optString("diff", "");
                            cs.hasFitDiff = o.has("fit_diff") && !o.isNull("fit_diff");
                            cs.fitDiff = o.optDouble("fit_diff", 0);
                            cs.avg = o.optDouble("avg", 0);
                            cs.avgDx = o.optDouble("avg_dx", 0);
                            cs.stdDev = o.optDouble("std_dev", 0);
                            JSONArray da = o.optJSONArray("dist");
                            if (da != null) {
                                for (int j = 0; j < Math.min(14, da.length()); j++) cs.dist[j] = da.optInt(j, 0);
                            }
                            JSONArray fca = o.optJSONArray("fc_dist");
                            if (fca != null) {
                                for (int j = 0; j < Math.min(5, fca.length()); j++) cs.fcDist[j] = (int) Math.round(fca.optDouble(j, 0));
                            }
                            list.add(cs);
                        }
                        parsed.put(id, list);
                    }
                    statsCache = parsed;
                    statsLoadedAt = System.currentTimeMillis();
                    if (cb != null) {
                        MAIN.post(new Runnable() { public void run() { cb.onReady(statsCache); } });
                    }
                } catch (Exception ignore) {
                    if (cb != null) MAIN.post(new Runnable() { public void run() { cb.onReady(null); } });
                }
            }
        });
    }

    public static void showChartStatsDialog(Activity act, Model.Song s, Model.Sheet sh, ChartStat cs) {
        if (act == null || cs == null) {
            if (act != null) Toast.makeText(act, "暂无该谱面的全服统计数据", Toast.LENGTH_SHORT).show();
            return;
        }
        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);

        // Overview card
        LinearLayout ovCard = new LinearLayout(act);
        ovCard.setOrientation(LinearLayout.VERTICAL);
        ovCard.setBackground(UiTheme.glass(act, 14));
        ovCard.setPadding(UiTheme.dp(act, 12), UiTheme.dp(act, 10), UiTheme.dp(act, 12), UiTheme.dp(act, 10));

        TextView ovTitle = new TextView(act);
        ovTitle.setText(sh.type + " " + sh.diff + (sh.level.isEmpty() ? "" : " Lv." + sh.level)
                + (sh.hasInternal ? "（标定 " + DetailActivity.fmt(sh.internal) + "）" : ""));
        ovTitle.setTextColor(UiTheme.ON_SURFACE);
        ovTitle.setTextSize(13.5f);
        ovTitle.setTypeface(Typeface.DEFAULT_BOLD);
        ovCard.addView(ovTitle);

        StringBuilder meta = new StringBuilder();
        if (cs.hasFitDiff) meta.append(String.format(Locale.US, "拟合定数：%.2f    ", cs.fitDiff));
        if (cs.avg > 0) meta.append(String.format(Locale.US, "全服均分：%.2f%%", cs.avg));
        if (cs.cnt > 0) meta.append(String.format(Locale.US, "\n样本人数：%.0f 人", cs.cnt));
        if (cs.stdDev > 0) meta.append(String.format(Locale.US, "    标准差：%.2f", cs.stdDev));
        TextView ovSub = new TextView(act);
        ovSub.setText(meta.toString());
        ovSub.setTextColor(UiTheme.PRIMARY);
        ovSub.setTextSize(12.5f);
        ovSub.setTypeface(Typeface.DEFAULT_BOLD);
        ovSub.setPadding(0, UiTheme.dp(act, 6), 0, 0);
        ovCard.addView(ovSub);
        root.addView(ovCard);

        // Cumulative achievement distribution (S / S+ / SS / SS+ / SSS / SSS+)
        int totalDist = 0;
        for (int v : cs.dist) totalDist += v;
        if (totalDist > 0) {
            LinearLayout distCard = new LinearLayout(act);
            distCard.setOrientation(LinearLayout.VERTICAL);
            distCard.setBackground(UiTheme.glass(act, 14));
            distCard.setPadding(UiTheme.dp(act, 12), UiTheme.dp(act, 10), UiTheme.dp(act, 12), UiTheme.dp(act, 10));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlp.topMargin = UiTheme.dp(act, 10);

            TextView dh = new TextView(act);
            dh.setText("达成率累计分布（达到该评级及以上占比）");
            dh.setTextColor(UiTheme.ON_SURFACE);
            dh.setTextSize(13f);
            dh.setTypeface(Typeface.DEFAULT_BOLD);
            dh.setPadding(0, 0, 0, UiTheme.dp(act, 6));
            distCard.addView(dh);

            String[] labels = {"S 及以上", "S+ 及以上", "SS 及以上", "SS+ 及以上", "SSS 及以上", "SSS+"};
            int[] startIdxs = {8, 9, 10, 11, 12, 13};
            for (int i = 0; i < labels.length; i++) {
                int sum = 0;
                for (int k = startIdxs[i]; k < cs.dist.length; k++) sum += cs.dist[k];
                addStatBarRow(act, distCard, labels[i], sum, totalDist, i >= 4 ? UiTheme.PRIMARY : 0xFF7B88CC);
            }
            root.addView(distCard, dlp);
        }

        // Cumulative combo distribution (FC / FC+ / AP / AP+)
        int totalFc = 0;
        for (int v : cs.fcDist) totalFc += v;
        if (totalFc > 0) {
            LinearLayout fcCard = new LinearLayout(act);
            fcCard.setOrientation(LinearLayout.VERTICAL);
            fcCard.setBackground(UiTheme.glass(act, 14));
            fcCard.setPadding(UiTheme.dp(act, 12), UiTheme.dp(act, 10), UiTheme.dp(act, 12), UiTheme.dp(act, 10));
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            flp.topMargin = UiTheme.dp(act, 10);

            TextView fch = new TextView(act);
            fch.setText("连击累计分布（达到该牌子及以上占比）");
            fch.setTextColor(UiTheme.ON_SURFACE);
            fch.setTextSize(13f);
            fch.setTypeface(Typeface.DEFAULT_BOLD);
            fch.setPadding(0, 0, 0, UiTheme.dp(act, 6));
            fcCard.addView(fch);

            String[] fcLabels = {"FC 及以上", "FC+ 及以上", "AP 及以上", "AP+"};
            int[] fcColors = {0xFF4CAF50, 0xFF26A69A, 0xFFFF9800, 0xFFFF5FA2};
            for (int i = 0; i < fcLabels.length; i++) {
                int sum = 0;
                for (int k = i + 1; k < cs.fcDist.length; k++) sum += cs.fcDist[k];
                addStatBarRow(act, fcCard, fcLabels[i], sum, totalFc, fcColors[i]);
            }
            root.addView(fcCard, flp);
        }

        UiTheme.showGlassDialog(act, "谱面统计 · " + s.title, root, "关闭", null, null);
    }

    private static void addStatBarRow(Activity act, LinearLayout parent, String label, int count, int total, int barColor) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = UiTheme.dp(act, 4);

        TextView lblTv = new TextView(act);
        lblTv.setText(label);
        lblTv.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        lblTv.setTextSize(11.5f);
        row.addView(lblTv, new LinearLayout.LayoutParams(UiTheme.dp(act, 78), ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout barBg = new FrameLayout(act);
        barBg.setBackground(UiTheme.round(act, UiTheme.DIVIDER, 5, 0));
        double pct = total > 0 ? (count * 100.0 / total) : 0.0;
        View fill = new View(act);
        fill.setBackground(UiTheme.round(act, barColor, 5, 0));
        // Width percentage set dynamically via LinearLayout weights inside inner row
        LinearLayout barSplit = new LinearLayout(act);
        barSplit.setOrientation(LinearLayout.HORIZONTAL);
        float wFill = Math.max(0.01f, (float) pct);
        float wRest = Math.max(0f, 100f - wFill);
        barSplit.addView(fill, new LinearLayout.LayoutParams(0, UiTheme.dp(act, 10), wFill));
        if (wRest > 0.01f) {
            barSplit.addView(new View(act), new LinearLayout.LayoutParams(0, UiTheme.dp(act, 10), wRest));
        }
        barBg.addView(barSplit, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiTheme.dp(act, 10)));
        row.addView(barBg, new LinearLayout.LayoutParams(0, UiTheme.dp(act, 10), 1f));

        TextView valTv = new TextView(act);
        valTv.setText(String.format(Locale.US, "%.1f%% (%d)", pct, count));
        valTv.setTextColor(UiTheme.ON_SURFACE);
        valTv.setTextSize(11f);
        valTv.setGravity(Gravity.END);
        valTv.setPadding(UiTheme.dp(act, 8), 0, 0, 0);
        row.addView(valTv, new LinearLayout.LayoutParams(UiTheme.dp(act, 92), ViewGroup.LayoutParams.WRAP_CONTENT));

        parent.addView(row, rlp);
    }

    // ---------- 6. LXNS Song Collections ----------

    public static void showCollectionDialog(final Activity act, final Model.Song s) {
        if (act == null || s == null) return;
        int lxnsSongId = -1;
        for (Model.Sheet sh : s.sheets) {
            if (sh.id > 0) {
                lxnsSongId = sh.id < 100000 ? (sh.id % 10000) : sh.id;
                break;
            }
        }
        if (lxnsSongId <= 0) {
            Toast.makeText(act, "该曲目暂无可用收藏品查询 ID", Toast.LENGTH_SHORT).show();
            return;
        }
        final int queryId = lxnsSongId;
        final LinearLayout body = new LinearLayout(act);
        body.setOrientation(LinearLayout.VERTICAL);

        final TextView stateTv = new TextView(act);
        stateTv.setText("正在从落雪查分器加载相关收藏品...");
        stateTv.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        stateTv.setTextSize(13f);
        stateTv.setGravity(Gravity.CENTER);
        stateTv.setPadding(0, UiTheme.dp(act, 18), 0, UiTheme.dp(act, 18));
        body.addView(stateTv);

        UiTheme.showGlassDialog(act, "曲目收藏品 · " + s.title, body, "关闭", null, null);

        JSONArray cached = COLLECTION_CACHE.get(queryId);
        if (cached != null) {
            renderCollections(act, body, cached);
            return;
        }
        EXEC.execute(new Runnable() {
            public void run() {
                try {
                    String raw = httpGet(URL_LXNS_COLLECTIONS + queryId);
                    final JSONArray arr = new JSONArray(raw);
                    COLLECTION_CACHE.put(queryId, arr);
                    MAIN.post(new Runnable() {
                        public void run() {
                            if (!act.isFinishing() && !act.isDestroyed()) {
                                renderCollections(act, body, arr);
                            }
                        }
                    });
                } catch (final Exception e) {
                    MAIN.post(new Runnable() {
                        public void run() {
                            if (!act.isFinishing() && !act.isDestroyed()) {
                                stateTv.setText("加载失败：" + (e.getMessage() == null ? "网络异常" : e.getMessage()));
                            }
                        }
                    });
                }
            }
        });
    }

    private static void renderCollections(Activity act, LinearLayout body, JSONArray arr) {
        body.removeAllViews();
        if (arr == null || arr.length() == 0) {
            TextView empty = new TextView(act);
            empty.setText("该曲目暂无关联收藏品");
            empty.setTextColor(UiTheme.ON_SURFACE_VARIANT);
            empty.setTextSize(13f);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, UiTheme.dp(act, 18), 0, UiTheme.dp(act, 18));
            body.addView(empty);
            return;
        }

        String[] order = {"trophy", "icon", "plate", "frame"};
        String[] titles = {"称号", "头像", "姓名框", "背景"};
        for (int g = 0; g < order.length; g++) {
            List<JSONObject> group = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null && order[g].equals(o.optString("type"))) group.add(o);
            }
            if (group.isEmpty()) continue;

            TextView hdr = new TextView(act);
            hdr.setText(titles[g] + "（" + group.size() + "）");
            hdr.setTextColor(UiTheme.PRIMARY);
            hdr.setTextSize(13f);
            hdr.setTypeface(Typeface.DEFAULT_BOLD);
            hdr.setPadding(0, UiTheme.dp(act, g == 0 ? 2 : 10), 0, UiTheme.dp(act, 6));
            body.addView(hdr);

            for (JSONObject item : group) {
                final String type = item.optString("type", "");
                final int id = item.optInt("id", 0);
                final String name = item.optString("name", "");
                final String desc = item.optString("description", "");
                final String color = item.optString("color", "");

                LinearLayout card = new LinearLayout(act);
                card.setOrientation(LinearLayout.HORIZONTAL);
                card.setGravity(Gravity.CENTER_VERTICAL);
                card.setBackground(UiTheme.glass(act, 14));
                card.setPadding(UiTheme.dp(act, 10), UiTheme.dp(act, 8), UiTheme.dp(act, 10), UiTheme.dp(act, 8));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.bottomMargin = UiTheme.dp(act, 6);

                if ("trophy".equals(type)) {
                    TextView badge = new TextView(act);
                    badge.setText(name);
                    badge.setTextSize(11.5f);
                    badge.setTypeface(Typeface.DEFAULT_BOLD);
                    int bgCol = trophyColor(color);
                    badge.setTextColor(0xFF1C1B22);
                    badge.setBackground(UiTheme.round(act, bgCol, 10, 0x331C1B22));
                    badge.setPadding(UiTheme.dp(act, 10), UiTheme.dp(act, 5), UiTheme.dp(act, 10), UiTheme.dp(act, 5));
                    card.addView(badge, new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                } else {
                    ImageView preview = new ImageView(act);
                    preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    int pw = "icon".equals(type) ? UiTheme.dp(act, 52) : UiTheme.dp(act, 128);
                    int ph = UiTheme.dp(act, 52);
                    LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(pw, ph);
                    plp.rightMargin = UiTheme.dp(act, 10);
                    card.addView(preview, plp);
                    if (id > 0) loadRemoteAssetInto(act, URL_LXNS_ASSET + type + "/" + id + ".png", preview);

                    LinearLayout col = new LinearLayout(act);
                    col.setOrientation(LinearLayout.VERTICAL);
                    TextView nameTv = new TextView(act);
                    nameTv.setText(name);
                    nameTv.setTextColor(UiTheme.ON_SURFACE);
                    nameTv.setTextSize(13f);
                    nameTv.setTypeface(Typeface.DEFAULT_BOLD);
                    col.addView(nameTv);
                    if (!desc.isEmpty()) {
                        TextView dTv = new TextView(act);
                        dTv.setText(desc);
                        dTv.setTextColor(UiTheme.ON_SURFACE_VARIANT);
                        dTv.setTextSize(11f);
                        col.addView(dTv);
                    }
                    card.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                }

                TextView moreTv = new TextView(act);
                moreTv.setText("条件 ›");
                moreTv.setTextColor(UiTheme.PRIMARY);
                moreTv.setTextSize(11.5f);
                moreTv.setTypeface(Typeface.DEFAULT_BOLD);
                moreTv.setPadding(UiTheme.dp(act, 8), 0, UiTheme.dp(act, 2), 0);
                card.addView(moreTv);

                card.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        showCollectionDetailDialog(act, type, id, name, desc, color);
                    }
                });
                body.addView(card, clp);
            }
        }
    }

    /** Shows detailed unlock requirements for a single collection item via LXNS /api/v0/maimai/{type}/{id}. */
    public static void showCollectionDetailDialog(final Activity act, final String type, final int id,
                                                  final String name, final String fallbackDesc, final String color) {
        if (act == null || id <= 0 || type == null || type.isEmpty()) return;

        final LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);

        // Preview header
        LinearLayout headCard = new LinearLayout(act);
        headCard.setOrientation(LinearLayout.VERTICAL);
        headCard.setBackground(UiTheme.glass(act, 14));
        headCard.setPadding(UiTheme.dp(act, 12), UiTheme.dp(act, 10), UiTheme.dp(act, 12), UiTheme.dp(act, 10));

        TextView nameTv = new TextView(act);
        nameTv.setText(name + "  #" + id);
        nameTv.setTextColor(UiTheme.ON_SURFACE);
        nameTv.setTextSize(14.5f);
        nameTv.setTypeface(Typeface.DEFAULT_BOLD);
        headCard.addView(nameTv);

        if ("trophy".equals(type)) {
            TextView badge = new TextView(act);
            badge.setText(name);
            badge.setTextSize(12f);
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            badge.setTextColor(0xFF1C1B22);
            badge.setGravity(Gravity.CENTER);
            badge.setBackground(UiTheme.round(act, trophyColor(color), 10, 0x331C1B22));
            badge.setPadding(UiTheme.dp(act, 12), UiTheme.dp(act, 6), UiTheme.dp(act, 12), UiTheme.dp(act, 6));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.topMargin = UiTheme.dp(act, 8);
            headCard.addView(badge, blp);
        } else {
            final ImageView preview = new ImageView(act);
            preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int ph = "frame".equals(type) ? UiTheme.dp(act, 96) : UiTheme.dp(act, 64);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ph);
            plp.topMargin = UiTheme.dp(act, 8);
            headCard.addView(preview, plp);
            final String imgUrl = URL_LXNS_ASSET + type + "/" + id + ".png";
            loadRemoteAssetInto(act, imgUrl, preview);
            preview.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    Bitmap b = ASSET_IMG_CACHE.get(imgUrl);
                    if (b != null && !b.isRecycled()) {
                        ZoomImageViewer.show(act, b, name, "collection_" + type + "_" + id);
                    }
                }
            });
        }
        root.addView(headCard);

        final LinearLayout reqContainer = new LinearLayout(act);
        reqContainer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rclp.topMargin = UiTheme.dp(act, 10);

        final TextView stateTv = new TextView(act);
        stateTv.setText("正在加载获取条件...");
        stateTv.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        stateTv.setTextSize(12.5f);
        stateTv.setGravity(Gravity.CENTER);
        stateTv.setPadding(0, UiTheme.dp(act, 14), 0, UiTheme.dp(act, 14));
        reqContainer.addView(stateTv);
        root.addView(reqContainer, rclp);

        final String typeTitle = "trophy".equals(type) ? "称号"
                : ("icon".equals(type) ? "头像" : ("plate".equals(type) ? "姓名框" : "背景"));
        UiTheme.showGlassDialog(act, typeTitle + "获取条件", root, "关闭", null, null);

        final String cacheKey = type + ":" + id;
        JSONObject cached = COLLECTION_DETAIL_CACHE.get(cacheKey);
        if (cached != null) {
            renderCollectionRequirements(act, reqContainer, cached, fallbackDesc);
            return;
        }
        EXEC.execute(new Runnable() {
            public void run() {
                try {
                    String raw = httpGet(URL_LXNS_COLLECTIONS.replace("song-collections/", "") + type + "/" + id);
                    final JSONObject obj = new JSONObject(raw);
                    COLLECTION_DETAIL_CACHE.put(cacheKey, obj);
                    MAIN.post(new Runnable() {
                        public void run() {
                            if (!act.isFinishing() && !act.isDestroyed()) {
                                renderCollectionRequirements(act, reqContainer, obj, fallbackDesc);
                            }
                        }
                    });
                } catch (final Exception e) {
                    MAIN.post(new Runnable() {
                        public void run() {
                            if (!act.isFinishing() && !act.isDestroyed()) {
                                stateTv.setText(fallbackDesc != null && !fallbackDesc.isEmpty()
                                        ? fallbackDesc
                                        : ("获取条件加载失败：" + (e.getMessage() == null ? "网络异常" : e.getMessage())));
                            }
                        }
                    });
                }
            }
        });
    }

    private static void renderCollectionRequirements(final Activity act, LinearLayout container,
                                                     JSONObject obj, String fallbackDesc) {
        container.removeAllViews();
        String desc = obj.optString("description", fallbackDesc == null ? "" : fallbackDesc);
        String genre = obj.optString("genre", "");
        String release = obj.optString("release_date", "");

        LinearLayout descCard = new LinearLayout(act);
        descCard.setOrientation(LinearLayout.VERTICAL);
        descCard.setBackground(UiTheme.round(act, UiTheme.PRIMARY_CONTAINER, 14, 0));
        descCard.setPadding(UiTheme.dp(act, 12), UiTheme.dp(act, 10), UiTheme.dp(act, 12), UiTheme.dp(act, 10));

        TextView dlbl = new TextView(act);
        dlbl.setText("解锁 / 获取说明");
        dlbl.setTextColor(UiTheme.ON_PRIMARY_CONTAINER);
        dlbl.setTextSize(12f);
        dlbl.setTypeface(Typeface.DEFAULT_BOLD);
        descCard.addView(dlbl);

        TextView dTv = new TextView(act);
        dTv.setText(desc.isEmpty() ? "暂无详细说明" : desc);
        dTv.setTextColor(UiTheme.ON_PRIMARY_CONTAINER);
        dTv.setTextSize(13f);
        dTv.setPadding(0, UiTheme.dp(act, 4), 0, 0);
        descCard.addView(dTv);

        if (!genre.isEmpty() || !release.isEmpty()) {
            TextView metaTv = new TextView(act);
            StringBuilder msb = new StringBuilder();
            if (!genre.isEmpty()) msb.append("分类：").append(genre);
            if (!release.isEmpty()) {
                if (msb.length() > 0) msb.append("  ·  ");
                msb.append("实装日期：").append(release);
            }
            metaTv.setText(msb.toString());
            metaTv.setTextColor(UiTheme.ON_PRIMARY_CONTAINER);
            metaTv.setTextSize(11f);
            metaTv.setPadding(0, UiTheme.dp(act, 5), 0, 0);
            descCard.addView(metaTv);
        }
        container.addView(descCard);

        JSONArray reqs = obj.optJSONArray("required");
        final List<JSONObject> songList = new ArrayList<>();
        final java.util.Set<String> seenSongs = new java.util.HashSet<>();

        if (reqs != null && reqs.length() > 0) {
            TextView rHdr = new TextView(act);
            rHdr.setText("达成条件明细");
            rHdr.setTextColor(UiTheme.PRIMARY);
            rHdr.setTextSize(13f);
            rHdr.setTypeface(Typeface.DEFAULT_BOLD);
            rHdr.setPadding(0, UiTheme.dp(act, 10), 0, UiTheme.dp(act, 6));
            container.addView(rHdr);

            for (int i = 0; i < reqs.length(); i++) {
                JSONObject r = reqs.optJSONObject(i);
                if (r == null) continue;

                LinearLayout ruleCard = new LinearLayout(act);
                ruleCard.setOrientation(LinearLayout.VERTICAL);
                ruleCard.setBackground(UiTheme.glass(act, 12));
                ruleCard.setPadding(UiTheme.dp(act, 10), UiTheme.dp(act, 8), UiTheme.dp(act, 10), UiTheme.dp(act, 8));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.bottomMargin = UiTheme.dp(act, 6);

                FlowLayout badges = new FlowLayout(act, UiTheme.dp(act, 6), UiTheme.dp(act, 5));
                JSONArray diffs = r.optJSONArray("difficulties");
                if (diffs != null) {
                    for (int d = 0; d < diffs.length(); d++) {
                        int di = diffs.optInt(d, -1);
                        if (di < 0) continue;
                        badges.addView(makeColoredBadge(act, diffName(di), diffColorInt(di), 0xFF10121C));
                    }
                }
                String fc = r.optString("fc", "");
                String fs = r.optString("fs", "");
                String rate = r.optString("rate", "");
                boolean completed = r.optBoolean("completed", false);
                if (!fc.isEmpty()) badges.addView(makeColoredBadge(act, formatFcReq(fc), 0xFFD9F7E4, 0xFF13522B));
                if (!fs.isEmpty()) badges.addView(makeColoredBadge(act, formatFsReq(fs), 0xFFDCEEFF, 0xFF0E477A));
                if (!rate.isEmpty()) badges.addView(makeColoredBadge(act, "达成率 " + formatRateReq(rate), 0xFFFFF0CC, 0xFF664400));
                if (fc.isEmpty() && fs.isEmpty() && rate.isEmpty()) {
                    badges.addView(makeColoredBadge(act, completed ? "完走通关即可" : "游玩关联谱面即可", 0xFFE5E0F7, 0xFF211E3A));
                }
                ruleCard.addView(badges);

                JSONArray rSongs = r.optJSONArray("songs");
                if (rSongs != null && rSongs.length() > 0) {
                    TextView cntTv = new TextView(act);
                    cntTv.setText("对应曲目：" + rSongs.length() + " 首");
                    cntTv.setTextColor(UiTheme.ON_SURFACE_VARIANT);
                    cntTv.setTextSize(11f);
                    cntTv.setPadding(0, UiTheme.dp(act, 5), 0, 0);
                    ruleCard.addView(cntTv);
                    for (int si = 0; si < rSongs.length(); si++) {
                        JSONObject so = rSongs.optJSONObject(si);
                        if (so == null) continue;
                        String sk = so.optInt("id", 0) + ":" + so.optString("type", "");
                        if (seenSongs.add(sk)) songList.add(so);
                    }
                }
                container.addView(ruleCard, rlp);
            }
        }

        if (!songList.isEmpty()) {
            TextView sHdr = new TextView(act);
            sHdr.setText("要求曲目列表（共 " + songList.size() + " 首，点击可查看曲目）");
            sHdr.setTextColor(UiTheme.PRIMARY);
            sHdr.setTextSize(12.5f);
            sHdr.setTypeface(Typeface.DEFAULT_BOLD);
            sHdr.setPadding(0, UiTheme.dp(act, 6), 0, UiTheme.dp(act, 6));
            container.addView(sHdr);

            final FlowLayout songFl = new FlowLayout(act, UiTheme.dp(act, 6), UiTheme.dp(act, 6));
            container.addView(songFl);

            final int limit = Math.min(30, songList.size());
            addCollectionSongChips(act, songFl, songList, 0, limit);
            if (songList.size() > limit) {
                final TextView expandBtn = UiTheme.makeOutlinedBtn(act, "展开剩余 " + (songList.size() - limit) + " 首");
                expandBtn.setTextSize(11.5f);
                expandBtn.setPadding(UiTheme.dp(act, 10), UiTheme.dp(act, 6), UiTheme.dp(act, 10), UiTheme.dp(act, 6));
                LinearLayout.LayoutParams eblp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                eblp.topMargin = UiTheme.dp(act, 8);
                expandBtn.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        expandBtn.setVisibility(View.GONE);
                        addCollectionSongChips(act, songFl, songList, limit, songList.size());
                    }
                });
                container.addView(expandBtn, eblp);
            }
        }
    }

    private static void addCollectionSongChips(final Activity act, FlowLayout fl,
                                               List<JSONObject> songs, int start, int end) {
        Model.ensureLoaded(act);
        for (int i = start; i < end; i++) {
            JSONObject so = songs.get(i);
            int rawId = so.optInt("id", 0);
            String type = so.optString("type", "");
            String title = so.optString("title", "");
            int dfLookup = ("dx".equalsIgnoreCase(type) && rawId > 0 && rawId < 10000) ? (10000 + rawId) : rawId;
            Model.Song matched = dfLookup > 0 ? Model.byDfId(dfLookup) : null;
            if (matched == null && rawId > 0) matched = Model.byDfId(rawId);
            if (matched == null && !title.isEmpty()) matched = Model.findByUnionSong(rawId, title);
            final Model.Song finalSong = matched;

            String prefix = "dx".equalsIgnoreCase(type) ? "[DX] " : ("standard".equalsIgnoreCase(type) ? "[STD] " : "");
            TextView chip = new TextView(act);
            chip.setText(prefix + title);
            chip.setTextSize(11f);
            chip.setTextColor(finalSong != null ? UiTheme.PRIMARY : UiTheme.ON_SURFACE);
            chip.setBackground(UiTheme.chipBg(act, false));
            chip.setPadding(UiTheme.dp(act, 8), UiTheme.dp(act, 4), UiTheme.dp(act, 8), UiTheme.dp(act, 4));
            if (finalSong != null) {
                chip.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        Intent it = new Intent(act, DetailActivity.class);
                        it.putExtra("songId", finalSong.id);
                        act.startActivity(it);
                    }
                });
            }
            fl.addView(chip);
        }
    }

    private static TextView makeColoredBadge(Activity act, String text, int bg, int fg) {
        TextView tv = new TextView(act);
        tv.setText(text);
        tv.setTextSize(11f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(fg);
        tv.setBackground(UiTheme.round(act, bg, 8, 0));
        tv.setPadding(UiTheme.dp(act, 8), UiTheme.dp(act, 3), UiTheme.dp(act, 8), UiTheme.dp(act, 3));
        return tv;
    }

    private static String diffName(int di) {
        switch (di) {
            case 0: return "BASIC";
            case 1: return "ADVANCED";
            case 2: return "EXPERT";
            case 3: return "MASTER";
            case 4: return "Re:MASTER";
            default: return "DIFF " + di;
        }
    }

    private static int diffColorInt(int di) {
        switch (di) {
            case 0: return 0xFF6FD43D;
            case 1: return 0xFFF8B709;
            case 2: return 0xFFFF818D;
            case 3: return 0xFF9F51DC;
            default: return 0xFFEDD2F1;
        }
    }

    private static String formatFcReq(String fc) {
        if ("app".equalsIgnoreCase(fc)) return "ALL PERFECT+";
        if ("ap".equalsIgnoreCase(fc)) return "ALL PERFECT";
        if ("fcp".equalsIgnoreCase(fc)) return "FULL COMBO+";
        if ("fc".equalsIgnoreCase(fc)) return "FULL COMBO";
        return fc.toUpperCase(Locale.ROOT);
    }

    private static String formatFsReq(String fs) {
        if ("fsdp".equalsIgnoreCase(fs)) return "FULL SYNC DX+";
        if ("fsd".equalsIgnoreCase(fs)) return "FULL SYNC DX";
        if ("fsp".equalsIgnoreCase(fs)) return "FULL SYNC+";
        if ("fs".equalsIgnoreCase(fs)) return "FULL SYNC";
        if ("sync".equalsIgnoreCase(fs)) return "SYNC PLAY";
        return fs.toUpperCase(Locale.ROOT);
    }

    private static String formatRateReq(String rate) {
        String up = rate.toUpperCase(Locale.ROOT);
        return up.endsWith("P") ? up.substring(0, up.length() - 1) + "+" : up;
    }

    public static int trophyColor(String c) {
        if (c == null) return 0xFFE5E0F7;
        String lc = c.toLowerCase(Locale.ROOT);
        if (lc.contains("rainbow")) return 0xFFFCE4EC;
        if (lc.contains("gold")) return 0xFFFFF3C4;
        if (lc.contains("silver")) return 0xFFECEFF1;
        if (lc.contains("bronze")) return 0xFFFBE9E7;
        return 0xFFE5E0F7;
    }

    private static File assetDiskFile(Context ctx, String urlStr) {
        File dir = new File(ctx.getApplicationContext().getFilesDir(), "lxns_assets");
        String safeName = Integer.toHexString(urlStr.hashCode()) + "_" + Math.abs(urlStr.length()) + ".png";
        return new File(dir, safeName);
    }

    public static boolean isRemoteAssetCached(Context ctx, String urlStr) {
        if (ctx == null || urlStr == null) return false;
        if (ASSET_IMG_CACHE.get(urlStr) != null) return true;
        File f = assetDiskFile(ctx, urlStr);
        return f.exists() && f.length() > 64;
    }

    public static boolean cacheRemoteAssetSync(Context ctx, String urlStr) {
        if (ctx == null || urlStr == null) return false;
        File diskFile = assetDiskFile(ctx, urlStr);
        if (diskFile.exists() && diskFile.length() > 64) return true;
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setRequestProperty("User-Agent", "maimai-library/" + MainActivity.VERSION_NAME);
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(12000);
            if (conn.getResponseCode() != 200) return false;
            try (InputStream is = conn.getInputStream();
                 ByteArrayOutputStream bo = new ByteArrayOutputStream(16384)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
                byte[] raw = bo.toByteArray();
                if (raw.length <= 64) return false;
                File dir = diskFile.getParentFile();
                if (dir != null && !dir.exists()) dir.mkdirs();
                try (FileOutputStream fos = new FileOutputStream(diskFile)) {
                    fos.write(raw);
                }
                return true;
            }
        } catch (Exception ignore) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    public static void clearCollectiblesCache(Context ctx) {
        if (ctx == null) return;
        ASSET_IMG_CACHE.evictAll();
        CollectiblesActivity.clearMemoryCache();
        Context app = ctx.getApplicationContext();
        deleteDirRecursive(new File(app.getFilesDir(), "lxns_assets"));
        deleteDirRecursive(new File(app.getFilesDir(), "lxns_collections"));
        deleteDirRecursive(new File(app.getCacheDir(), "lxns_assets"));
        File[] cacheFiles = app.getCacheDir().listFiles();
        if (cacheFiles != null) {
            for (File f : cacheFiles) {
                if (f.getName().startsWith("lxns_col_")) f.delete();
            }
        }
    }

    private static void deleteDirRecursive(File dir) {
        if (dir == null || !dir.exists()) return;
        File[] children = dir.listFiles();
        if (children != null) {
            for (File c : children) deleteDirRecursive(c);
        }
        dir.delete();
    }

    public static void loadRemoteAssetInto(final Activity act, final String urlStr, final ImageView iv) {
        if (iv == null || urlStr == null) return;
        iv.setTag(urlStr);
        Bitmap cached = ASSET_IMG_CACHE.get(urlStr);
        if (cached != null && !cached.isRecycled()) {
            iv.setImageBitmap(cached);
            return;
        }
        iv.setImageDrawable(null);
        EXEC.execute(new Runnable() {
            public void run() {
                if (!urlStr.equals(iv.getTag())) return;
                File diskFile = assetDiskFile(act, urlStr);
                if (!diskFile.exists()) {
                    File legacyDir = new File(act.getApplicationContext().getCacheDir(), "lxns_assets");
                    File legacy = new File(legacyDir, diskFile.getName());
                    if (legacy.exists() && legacy.length() > 64) {
                        diskFile = legacy;
                    }
                }
                if (diskFile.exists() && diskFile.length() > 64) {
                    final Bitmap diskBmp = BitmapFactory.decodeFile(diskFile.getAbsolutePath());
                    if (diskBmp != null) {
                        ASSET_IMG_CACHE.put(urlStr, diskBmp);
                        MAIN.post(new Runnable() {
                            public void run() {
                                if (!act.isFinishing() && !act.isDestroyed() && urlStr.equals(iv.getTag())) {
                                    iv.setImageBitmap(diskBmp);
                                }
                            }
                        });
                        return;
                    }
                }
                HttpURLConnection conn = null;
                try {
                    conn = (HttpURLConnection) new URL(urlStr).openConnection();
                    conn.setRequestProperty("User-Agent", "maimai-library/" + MainActivity.VERSION_NAME);
                    conn.setConnectTimeout(8000);
                    conn.setReadTimeout(10000);
                    if (conn.getResponseCode() != 200) return;
                    try (InputStream is = conn.getInputStream();
                         ByteArrayOutputStream bo = new ByteArrayOutputStream(16384)) {
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
                        byte[] raw = bo.toByteArray();
                        final Bitmap bmp = BitmapFactory.decodeByteArray(raw, 0, raw.length);
                        if (bmp != null) {
                            File target = assetDiskFile(act, urlStr);
                            File dir = target.getParentFile();
                            if (dir != null && !dir.exists()) dir.mkdirs();
                            try (FileOutputStream fos = new FileOutputStream(target)) {
                                fos.write(raw);
                            } catch (Exception ignore) {}
                            ASSET_IMG_CACHE.put(urlStr, bmp);
                            MAIN.post(new Runnable() {
                                public void run() {
                                    if (!act.isFinishing() && !act.isDestroyed() && urlStr.equals(iv.getTag())) {
                                        iv.setImageBitmap(bmp);
                                    }
                                }
                            });
                        }
                    }
                } catch (Exception ignore) {
                } finally {
                    if (conn != null) conn.disconnect();
                }
            }
        });
    }

    // ---------- Helpers ----------

    private static String httpGet(String urlStr) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod("GET");
        conn.setRequestProperty("User-Agent", "maimai-library/" + MainActivity.VERSION_NAME);
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(18000);
        try {
            int code = conn.getResponseCode();
            InputStream is = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream(32768);
            byte[] buf = new byte[16384];
            int n;
            while (is != null && (n = is.read(buf)) > 0) bo.write(buf, 0, n);
            if (code >= 400) throw new Exception("HTTP " + code);
            return bo.toString("UTF-8");
        } finally {
            conn.disconnect();
        }
    }

    private static String readFileQuiet(File f) {
        try (FileInputStream fis = new FileInputStream(f);
             ByteArrayOutputStream bo = new ByteArrayOutputStream()) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = fis.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toString("UTF-8");
        } catch (Exception e) {
            return null;
        }
    }

    private static void writeFileQuiet(File f, String content) {
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(content.getBytes("UTF-8"));
        } catch (Exception ignore) {}
    }
}
