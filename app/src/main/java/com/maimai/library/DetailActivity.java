package com.maimai.library;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.graphics.Rect;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Redesigned Material Design 3 Song Detail screen:
 *  - Cover-tinted immersive Hero card + quick topbar actions (Collections / Bilibili)
 *  - Type switcher (when STD/DX/Utage coexist) + colored difficulty tab strip
 *  - Single-sheet focused workbench with real score sprite card, proportional note bar,
 *    inline SSS+ (0.5%) tolerance summary, 5-tier Rating strip, tags & 4-tool grid
 *  - Collapsible aliases & multiver constant history cards
 */
public class DetailActivity extends Activity {

    private final Map<String, ProberRecord> userRecordMap = new HashMap<>();
    private Map<Integer, List<DetailTools.ChartStat>> chartStatsMap;

    private UiTheme.PageShell shell;
    private Model.Song song;

    private final List<String> chartTypes = new ArrayList<>();
    private final Map<String, List<Model.Sheet>> sheetsByType = new LinkedHashMap<>();
    private int selectedTypeIdx = 0;
    private int selectedSheetIdx = 0;
    private String preferredChartType = null;
    private int preferredDiffIdx = -1;
    private float swipeDownX = 0f, swipeDownY = 0f;
    private boolean swipeTracking = false;

    private LinearLayout typeSwitchHost;
    private LinearLayout diffTabsHost;
    private LinearLayout workbenchHost;
    private LinearLayout multiverCardHost;

    private boolean aliasesExpanded = false;
    private boolean multiverExpanded = false;

    private int dp(float v) { return UiTheme.dp(this, v); }

    private GradientDrawable round(int fill, int radius, int stroke) {
        return UiTheme.round(this, fill, radius, stroke);
    }

    private int parseColor(String c) {
        try { return Color.parseColor(c); } catch (Exception e) { return 0xFF8695B8; }
    }

    @Override public void onBackPressed() {
        if (shell != null && shell.handleBack(this)) return;
        super.onBackPressed();
    }

    @Override protected void onResume() {
        super.onResume();
        if (shell != null) shell.recreateIfThemeChanged(this);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent ev) {
        if (workbenchHost != null && ev != null) {
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                Rect rect = new Rect();
                if (workbenchHost.getGlobalVisibleRect(rect)
                        && rect.contains((int) ev.getRawX(), (int) ev.getRawY())) {
                    swipeTracking = true;
                    swipeDownX = ev.getRawX();
                    swipeDownY = ev.getRawY();
                } else {
                    swipeTracking = false;
                }
            } else if (action == MotionEvent.ACTION_UP && swipeTracking) {
                swipeTracking = false;
                float dx = ev.getRawX() - swipeDownX;
                float dy = ev.getRawY() - swipeDownY;
                if (Math.abs(dx) > dp(56) && Math.abs(dx) > Math.abs(dy) * 1.8f) {
                    List<Model.Sheet> list = currentTypeSheets();
                    if (list.size() > 1) {
                        int next = selectedSheetIdx + (dx < 0 ? 1 : -1);
                        if (next >= 0 && next < list.size()) {
                            MotionEvent cancelEv = MotionEvent.obtain(ev);
                            cancelEv.setAction(MotionEvent.ACTION_CANCEL);
                            super.dispatchTouchEvent(cancelEv);
                            cancelEv.recycle();
                            selectedSheetIdx = next;
                            multiverExpanded = false;
                            renderDifficultyTabs();
                            renderActiveSheet();
                            return true;
                        }
                    }
                }
            } else if (action == MotionEvent.ACTION_CANCEL) {
                swipeTracking = false;
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Model.ensureLoaded(this);
        Map<String, ProberRecord> warm = ProberPrefs.getWarmRecordMap();
        if (warm != null) {
            userRecordMap.clear();
            userRecordMap.putAll(warm);
        }

        String id = getIntent().getStringExtra("songId");
        preferredChartType = getIntent().getStringExtra("chartType");
        preferredDiffIdx = getIntent().getIntExtra("diffIdx", -1);
        song = Model.byId(id);

        String sub = song == null ? "" : (song.category + " · " + song.version);
        shell = new UiTheme.PageShell(this, "歌曲详情", sub);

        if (song == null) {
            TextView err = new TextView(this);
            err.setText("歌曲不存在");
            err.setTextColor(UiTheme.ON_SURFACE);
            err.setPadding(dp(8), dp(24), dp(8), dp(24));
            shell.root.addView(err);
            setContentView(shell.frame);
            return;
        }

        // TopBar quick action pills (Collections + Bilibili)
        LinearLayout topActs = new LinearLayout(this);
        topActs.setOrientation(LinearLayout.HORIZONTAL);
        topActs.setGravity(Gravity.CENTER_VERTICAL);

        TextView colTopBtn = new TextView(this);
        colTopBtn.setText("收藏品");
        colTopBtn.setTextSize(11.5f);
        colTopBtn.setTypeface(Typeface.DEFAULT_BOLD);
        colTopBtn.setTextColor(UiTheme.PRIMARY);
        colTopBtn.setBackground(round(UiTheme.SURFACE_HIGH, 17, UiTheme.OUTLINE_VARIANT));
        colTopBtn.setPadding(dp(11), dp(6), dp(11), dp(6));
        colTopBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { DetailTools.showCollectionDialog(DetailActivity.this, song); }
        });
        topActs.addView(colTopBtn);

        TextView biliTopBtn = new TextView(this);
        biliTopBtn.setText("▶ B站");
        biliTopBtn.setTextSize(11.5f);
        biliTopBtn.setTypeface(Typeface.DEFAULT_BOLD);
        biliTopBtn.setTextColor(UiTheme.ON_PRIMARY);
        biliTopBtn.setBackground(UiTheme.primaryBtnBg(this, 17));
        biliTopBtn.setElevation(dp(2));
        biliTopBtn.setPadding(dp(12), dp(6), dp(12), dp(6));
        biliTopBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { DetailTools.openBilibiliSearch(DetailActivity.this, song.title); }
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.leftMargin = dp(6);
        topActs.addView(biliTopBtn, blp);

        LinearLayout.LayoutParams talp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        talp.leftMargin = dp(6);
        shell.headerRow.addView(topActs, talp);

        final ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        shell.setOnTitleDoubleTap(new Runnable() {
            public void run() { sv.smoothScrollTo(0, 0); }
        });
        final LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, dp(10), 0, dp(28));
        sv.addView(content);
        shell.root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 1) Cover-tinted immersive Hero Card
        content.addView(buildHeroCard(song));

        // Group sheets by type (e.g. STD / DX / 宴 / BUDDY)
        groupSheets(song);

        // 2) Optional Type Switcher (only shown if >1 chart types exist)
        typeSwitchHost = new LinearLayout(this);
        typeSwitchHost.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tslp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tslp.topMargin = dp(10);
        content.addView(typeSwitchHost, tslp);

        // 3) Difficulty Tab Strip
        diffTabsHost = new LinearLayout(this);
        diffTabsHost.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams dtlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dtlp.topMargin = dp(10);
        content.addView(diffTabsHost, dtlp);

        // 4) Single-Sheet Focused Workbench
        workbenchHost = new LinearLayout(this);
        workbenchHost.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wlp.topMargin = dp(10);
        content.addView(workbenchHost, wlp);

        // 5) Collapsible Aliases Card
        final LinearLayout aliasHost = buildAliasesCard(song);
        LinearLayout.LayoutParams alip = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alip.topMargin = dp(10);
        content.addView(aliasHost, alip);

        // 6) Collapsible Multiver Constant History Card (bound per selected sheet)
        multiverCardHost = new LinearLayout(this);
        multiverCardHost.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams mvlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mvlp.topMargin = dp(8);
        content.addView(multiverCardHost, mvlp);

        pickDefaultSelection();
        renderTypeSwitcher();
        renderDifficultyTabs();
        renderActiveSheet();

        setContentView(shell.frame);

        // Async Diving-Fish chart_stats
        DetailTools.fetchChartStatsAsync(this, new DetailTools.ChartStatsCallback() {
            public void onReady(Map<Integer, List<DetailTools.ChartStat>> map) {
                if (isFinishing() || isDestroyed() || map == null) return;
                chartStatsMap = map;
                renderActiveSheet();
            }
        });

        // Async warm personal records if not yet loaded
        if (warm == null) {
            ProberPrefs.loadCachedRecordMapAsync(this, new ProberPrefs.RecordMapCallback() {
                public void onReady(Map<String, ProberRecord> bestByChartKey) {
                    if (isFinishing() || isDestroyed() || bestByChartKey == null || bestByChartKey.isEmpty()) return;
                    userRecordMap.clear();
                    userRecordMap.putAll(bestByChartKey);
                    renderDifficultyTabs();
                    renderActiveSheet();
                }
            });
        }
    }

    private View buildHeroCard(final Model.Song s) {
        FrameLayout heroFrame = new FrameLayout(this);
        heroFrame.setBackground(round(UiTheme.SURFACE, 22, UiTheme.DIALOG_BORDER));
        heroFrame.setElevation(dp(3));
        if (Build.VERSION.SDK_INT >= 21) {
            heroFrame.setClipToOutline(true);
            heroFrame.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        }

        final ImageView tintBg = new ImageView(this);
        tintBg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        tintBg.setAlpha(0.22f);
        heroFrame.addView(tintBg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View veil = new View(this);
        GradientDrawable veilGrad = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                UiTheme.isCurrentlyDark()
                        ? new int[]{0xBA141830, 0xAC181D3A, 0xC6161A32}
                        : new int[]{0xC8FAF8FF, 0xB8F4F1FC, 0xD2FAF8FF});
        veil.setBackground(veilGrad);
        heroFrame.addView(veil, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.HORIZONTAL);
        hero.setGravity(Gravity.CENTER_VERTICAL);
        hero.setPadding(dp(14), dp(14), dp(14), dp(14));

        FrameLayout coverBox = new FrameLayout(this);
        coverBox.setBackground(round(MainActivity.coverColor(s.title), 16, UiTheme.DIALOG_BORDER));
        coverBox.setElevation(dp(4));
        if (Build.VERSION.SDK_INT >= 21) {
            coverBox.setClipToOutline(true);
            coverBox.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        }

        final ImageView cov = new ImageView(this);
        cov.setScaleType(ImageView.ScaleType.CENTER_CROP);
        coverBox.addView(cov, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView covIni = new TextView(this);
        covIni.setGravity(Gravity.CENTER);
        covIni.setTextColor(0xFFFFFFFF);
        covIni.setTypeface(Typeface.DEFAULT_BOLD);
        covIni.setTextSize(34f);
        covIni.setText(MainActivity.initial(s.title));
        coverBox.addView(covIni, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        Covers.loadInto(this, s.id, dp(110), cov, covIni, null);
        // Also populate soft blurred tint from cover asynchronously using low-res sample
        loadBlurredCoverTint(s.id, tintBg);

        hero.addView(coverBox, new LinearLayout.LayoutParams(dp(94), dp(94)));

        LinearLayout hcol = new LinearLayout(this);
        hcol.setOrientation(LinearLayout.VERTICAL);
        hcol.setPadding(dp(13), 0, 0, 0);
        hero.addView(hcol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = new TextView(this);
        title.setText(s.title);
        title.setTextColor(UiTheme.ON_SURFACE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextSize(16.5f);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { copyText("曲名", s.title); }
        });
        hcol.addView(title);

        TextView artist = new TextView(this);
        artist.setText(s.artist);
        artist.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        artist.setTextSize(12f);
        artist.setMaxLines(1);
        artist.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        al.topMargin = dp(3);
        hcol.addView(artist, al);

        if (s.reading != null && !s.reading.isEmpty()) {
            TextView rd = new TextView(this);
            rd.setText("读音：" + s.reading);
            rd.setTextColor(UiTheme.ON_SURFACE_VARIANT);
            rd.setTextSize(11f);
            rd.setMaxLines(1);
            rd.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rl.topMargin = dp(2);
            hcol.addView(rd, rl);
        }

        FlowLayout metaChips = new FlowLayout(this, dp(5), dp(5));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = dp(7);

        Map<Integer, String> idTypeMap = new LinkedHashMap<>();
        for (Model.Sheet sh : s.sheets) {
            if (sh.id > 0 && !idTypeMap.containsKey(sh.id)) {
                idTypeMap.put(sh.id, sh.type == null ? "" : sh.type);
            }
        }
        for (final Map.Entry<Integer, String> en : idTypeMap.entrySet()) {
            final String numStr = String.valueOf(en.getKey());
            String lbl = (idTypeMap.size() > 1 && !en.getValue().isEmpty())
                    ? (en.getValue() + " ID " + numStr)
                    : ("ID " + numStr);
            TextView idChip = makeHeroChip(lbl, true);
            idChip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { copyText("歌曲 ID", numStr); }
            });
            metaChips.addView(idChip);
        }
        if (s.bpm != null) {
            metaChips.addView(makeHeroChip("BPM " + fmt(s.bpm), true));
        }
        if (s.version != null && !s.version.isEmpty()) {
            metaChips.addView(makeHeroChip(s.version, true));
        }
        if (s.isNew) metaChips.addView(makeHeroChip("NEW", true));
        if (s.isLocked) metaChips.addView(makeHeroChip("🔒 未解禁", false));

        hcol.addView(metaChips, mlp);
        heroFrame.addView(hero, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return heroFrame;
    }

    private void loadBlurredCoverTint(final String songId, final ImageView target) {
        if (songId == null || target == null) return;
        final Context appCtx = getApplicationContext();
        final java.lang.ref.WeakReference<ImageView> ref = new java.lang.ref.WeakReference<>(target);
        final int req = dp(64);
        new Thread(new Runnable() {
            public void run() {
                try {
                    Bitmap raw = Covers.get(appCtx, songId, req);
                    if (raw == null) return;
                    final Bitmap tiny = Bitmap.createScaledBitmap(raw, 16, 16, true);
                    final ImageView iv = ref.get();
                    if (iv == null) return;
                    iv.post(new Runnable() {
                        public void run() {
                            ImageView cur = ref.get();
                            if (cur != null && !isFinishing() && !isDestroyed()) {
                                cur.setImageBitmap(tiny);
                            }
                        }
                    });
                } catch (Exception ignore) {}
            }
        }).start();
    }

    private TextView makeHeroChip(String text, boolean tonal) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(10.5f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(tonal ? UiTheme.ON_SECONDARY_CONTAINER : UiTheme.ON_SURFACE_VARIANT);
        t.setBackground(tonal
                ? round(UiTheme.SECONDARY_CONTAINER, 9, 0)
                : round(UiTheme.isCurrentlyDark() ? 0x26FFFFFF : 0xB8FFFFFF, 9, UiTheme.OUTLINE_VARIANT));
        t.setPadding(dp(8), dp(3), dp(8), dp(3));
        return t;
    }

    private void groupSheets(Model.Song s) {
        chartTypes.clear();
        sheetsByType.clear();
        for (Model.Sheet sh : s.sheets) {
            if (sh == null) continue;
            String tp = (sh.type == null || sh.type.trim().isEmpty()) ? "STD" : sh.type.trim();
            List<Model.Sheet> list = sheetsByType.get(tp);
            if (list == null) {
                list = new ArrayList<>();
                sheetsByType.put(tp, list);
                chartTypes.add(tp);
            }
            list.add(sh);
        }
        if (chartTypes.isEmpty()) {
            chartTypes.add("STD");
            sheetsByType.put("STD", new ArrayList<Model.Sheet>());
        }
    }

    private void pickDefaultSelection() {
        // First honor explicit chartType/diffIdx intent extras (e.g. from ProberActivity or PushAdvice)
        if ((preferredChartType != null && !preferredChartType.isEmpty()) || preferredDiffIdx >= 0) {
            int matchType = -1, matchSheet = -1;
            int bestExtraScore = -1;
            for (int ti = 0; ti < chartTypes.size(); ti++) {
                String tp = chartTypes.get(ti);
                boolean typeOk = (preferredChartType == null || preferredChartType.isEmpty())
                        || tp.equalsIgnoreCase(preferredChartType)
                        || ("STD".equalsIgnoreCase(preferredChartType) && "SD".equalsIgnoreCase(tp));
                List<Model.Sheet> list = sheetsByType.get(tp);
                if (list == null) continue;
                for (int si = 0; si < list.size(); si++) {
                    int dIdx = diffIndexOf(list.get(si).diff);
                    boolean diffOk = (preferredDiffIdx < 0) || (dIdx == preferredDiffIdx);
                    int sc = (typeOk ? 4 : 0) + (diffOk ? 8 : 0);
                    if (typeOk && diffOk && sc > bestExtraScore) {
                        bestExtraScore = sc;
                        matchType = ti;
                        matchSheet = si;
                    } else if (diffOk && bestExtraScore < 8 && sc > bestExtraScore) {
                        bestExtraScore = sc;
                        matchType = ti;
                        matchSheet = si;
                    }
                }
            }
            if (matchType >= 0 && matchSheet >= 0) {
                selectedTypeIdx = matchType;
                selectedSheetIdx = matchSheet;
                return;
            }
        }
        // Prefer type & chart where user has a score or highest MASTER/Re:MASTER
        int bestType = 0;
        int bestSheet = 0;
        int bestRank = -1;
        for (int ti = 0; ti < chartTypes.size(); ti++) {
            List<Model.Sheet> list = sheetsByType.get(chartTypes.get(ti));
            if (list == null) continue;
            for (int si = 0; si < list.size(); si++) {
                Model.Sheet sh = list.get(si);
                int dIdx = diffIndexOf(sh.diff);
                int scoreBonus = (sh.id > 0 && dIdx >= 0 && userRecordMap.containsKey(sh.id + ":" + dIdx)) ? 20 : 0;
                int diffPri = (dIdx == 3) ? 12 : (dIdx == 4 ? 11 : (dIdx >= 0 ? dIdx * 2 : 5));
                int totalPri = scoreBonus + diffPri;
                if (totalPri > bestRank) {
                    bestRank = totalPri;
                    bestType = ti;
                    bestSheet = si;
                }
            }
        }
        selectedTypeIdx = bestType;
        selectedSheetIdx = bestSheet;
    }

    private List<Model.Sheet> currentTypeSheets() {
        if (chartTypes.isEmpty()) return new ArrayList<>();
        String tp = chartTypes.get(Math.max(0, Math.min(selectedTypeIdx, chartTypes.size() - 1)));
        List<Model.Sheet> l = sheetsByType.get(tp);
        return l != null ? l : new ArrayList<Model.Sheet>();
    }

    private Model.Sheet currentSheet() {
        List<Model.Sheet> l = currentTypeSheets();
        if (l.isEmpty()) return null;
        if (selectedSheetIdx < 0 || selectedSheetIdx >= l.size()) {
            selectedSheetIdx = l.size() - 1;
        }
        return l.get(selectedSheetIdx);
    }

    private void renderTypeSwitcher() {
        typeSwitchHost.removeAllViews();
        if (chartTypes.size() <= 1) {
            typeSwitchHost.setVisibility(View.GONE);
            return;
        }
        typeSwitchHost.setVisibility(View.VISIBLE);
        final int[] activeRef = new int[]{selectedTypeIdx};
        String[] labels = new String[chartTypes.size()];
        for (int i = 0; i < chartTypes.size(); i++) {
            String t = chartTypes.get(i);
            labels[i] = "STD".equalsIgnoreCase(t) ? "标准谱 (STD)"
                    : ("DX".equalsIgnoreCase(t) ? "DX 谱面" : t);
        }
        UiTheme.buildSegmentedBar(this, typeSwitchHost, labels, activeRef, new UiTheme.OnSegmentSelected() {
            public void onSelect(int idx) {
                selectedTypeIdx = idx;
                List<Model.Sheet> list = currentTypeSheets();
                int pick = Math.max(0, list.size() - 1);
                for (int i = 0; i < list.size(); i++) {
                    if (diffIndexOf(list.get(i).diff) == 3) { pick = i; break; }
                }
                selectedSheetIdx = pick;
                multiverExpanded = false;
                renderDifficultyTabs();
                renderActiveSheet();
            }
        });
    }

    private void renderDifficultyTabs() {
        diffTabsHost.removeAllViews();
        List<Model.Sheet> list = currentTypeSheets();
        if (list.isEmpty()) return;

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        boolean scrollable = list.size() > 5;

        for (int i = 0; i < list.size(); i++) {
            final int idx = i;
            Model.Sheet sh = list.get(i);
            boolean active = (i == selectedSheetIdx);
            int dIdx = diffIndexOf(sh.diff);
            int accentColor = accentColorForSheet(sh, dIdx);

            LinearLayout tab = new LinearLayout(this);
            tab.setOrientation(LinearLayout.VERTICAL);
            tab.setGravity(Gravity.CENTER);
            tab.setPadding(dp(4), dp(7), dp(4), dp(7));

            if (active) {
                int base = UiTheme.SURFACE_HIGH;
                float t = UiTheme.isCurrentlyDark() ? 0.24f : 0.16f;
                int a = Color.alpha(base);
                int r = Math.round(Color.red(base) * (1f - t) + Color.red(accentColor) * t);
                int g = Math.round(Color.green(base) * (1f - t) + Color.green(accentColor) * t);
                int b = Math.round(Color.blue(base) * (1f - t) + Color.blue(accentColor) * t);
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.argb(a, r, g, b));
                bg.setCornerRadius(dp(14));
                bg.setStroke(dp(1.5f), accentColor);
                tab.setBackground(bg);
                tab.setElevation(dp(2));
            } else {
                tab.setBackground(round(UiTheme.SURFACE, 14, UiTheme.OUTLINE_VARIANT));
            }

            int inactiveCol = tabInactiveTextColor(sh, dIdx);

            TextView nameTv = new TextView(this);
            nameTv.setText(shortDiffTabLabel(sh.diff));
            nameTv.setGravity(Gravity.CENTER);
            nameTv.setTextSize(9.5f);
            nameTv.setTypeface(Typeface.DEFAULT_BOLD);
            nameTv.setSingleLine(true);
            nameTv.setTextColor(active ? UiTheme.ON_SURFACE : inactiveCol);
            tab.addView(nameTv);

            TextView lvTv = new TextView(this);
            String lvTxt = (sh.level == null || sh.level.isEmpty()) ? "-" : ("Lv " + sh.level);
            lvTv.setText(lvTxt);
            lvTv.setGravity(Gravity.CENTER);
            lvTv.setTextSize(13.5f);
            lvTv.setTypeface(Typeface.DEFAULT_BOLD);
            lvTv.setSingleLine(true);
            lvTv.setTextColor(active ? UiTheme.ON_SURFACE : inactiveCol);
            tab.addView(lvTv);

            TextView dsTv = new TextView(this);
            boolean hasScore = (sh.id > 0 && dIdx >= 0 && userRecordMap.containsKey(sh.id + ":" + dIdx));
            String dsTxt = (sh.hasInternal && sh.internal > 0)
                    ? String.format(Locale.US, "%.1f", sh.internal) : "—";
            dsTv.setText(hasScore ? (dsTxt + " ★") : dsTxt);
            dsTv.setGravity(Gravity.CENTER);
            dsTv.setTextSize(9.5f);
            dsTv.setSingleLine(true);
            dsTv.setTextColor(active
                    ? (hasScore ? UiTheme.PRIMARY : UiTheme.ON_SURFACE_VARIANT)
                    : (hasScore ? UiTheme.PRIMARY : UiTheme.ON_SURFACE_VARIANT));
            tab.addView(dsTv);

            tab.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (selectedSheetIdx == idx) return;
                    selectedSheetIdx = idx;
                    multiverExpanded = false;
                    renderDifficultyTabs();
                    renderActiveSheet();
                }
            });

            LinearLayout.LayoutParams tlp = scrollable
                    ? new LinearLayout.LayoutParams(dp(74), ViewGroup.LayoutParams.WRAP_CONTENT)
                    : new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) tlp.leftMargin = dp(6);
            row.addView(tab, tlp);
        }

        if (scrollable) {
            HorizontalScrollView hsv = new HorizontalScrollView(this);
            hsv.setHorizontalScrollBarEnabled(false);
            hsv.addView(row);
            diffTabsHost.addView(hsv);
        } else {
            diffTabsHost.addView(row);
        }
    }

    private void renderActiveSheet() {
        workbenchHost.removeAllViews();
        final Model.Sheet sh = currentSheet();
        if (sh == null) return;
        final int dIdx = diffIndexOf(sh.diff);

        // Main Workbench Card
        LinearLayout wb = new LinearLayout(this);
        wb.setOrientation(LinearLayout.VERTICAL);
        wb.setBackground(round(UiTheme.SURFACE, 22, UiTheme.OUTLINE_VARIANT));
        wb.setElevation(dp(2));
        wb.setPadding(dp(14), dp(13), dp(14), dp(14));

        // 1) Header Row: Official Type Icon (DX / STD) + Diff/Lv/Constant + Compact Fit Diff Pill
        LinearLayout headRow = new LinearLayout(this);
        headRow.setOrientation(LinearLayout.HORIZONTAL);
        headRow.setGravity(Gravity.CENTER_VERTICAL);

        String tpStr = (sh.type == null || sh.type.isEmpty()) ? "STD" : sh.type;
        String typeAsset = "DX".equalsIgnoreCase(tpStr) ? "union_b50/DX.png"
                : ("STD".equalsIgnoreCase(tpStr) ? "union_b50/SD.png" : null);
        Bitmap typeBmp = (typeAsset != null) ? Covers.loadAssetCached(this, typeAsset) : null;
        if (typeBmp != null) {
            ImageView typeIv = new ImageView(this);
            typeIv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            typeIv.setImageBitmap(typeBmp);
            headRow.addView(typeIv, new LinearLayout.LayoutParams(dp(48), dp(18)));
        } else {
            TextView typeBadge = new TextView(this);
            typeBadge.setText(tpStr);
            typeBadge.setTextColor(0xFFFFFFFF);
            typeBadge.setTextSize(10f);
            typeBadge.setTypeface(Typeface.DEFAULT_BOLD);
            int typeCol = "DX".equalsIgnoreCase(tpStr) ? 0xFFF97316
                    : (("宴".equals(tpStr) || "BUDDY".equalsIgnoreCase(tpStr)) ? 0xFFEC4899 : 0xFF3B82F6);
            typeBadge.setBackground(round(typeCol, 7, 0));
            typeBadge.setPadding(dp(8), dp(3), dp(8), dp(3));
            headRow.addView(typeBadge);
        }

        LinearLayout titleWrap = new LinearLayout(this);
        titleWrap.setOrientation(LinearLayout.HORIZONTAL);
        titleWrap.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams twlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        twlp.leftMargin = dp(6);

        TextView dsBig = new TextView(this);
        String dLbl = (sh.diff != null && !sh.diff.isEmpty()) ? shortDiffTabLabel(sh.diff) : "";
        if (sh.hasInternal && sh.internal > 0) {
            String dsNum = String.format(Locale.US, "%.1f", sh.internal);
            dsBig.setText(dLbl.isEmpty() ? dsNum : (dLbl + " " + dsNum));
        } else if (sh.level != null && !sh.level.isEmpty()) {
            dsBig.setText(dLbl.isEmpty() ? ("Lv " + sh.level) : (dLbl + " Lv " + sh.level));
        } else {
            dsBig.setText(dLbl.isEmpty() ? "-" : dLbl);
        }
        dsBig.setTextColor(UiTheme.ON_SURFACE);
        dsBig.setTextSize(14.5f);
        dsBig.setTypeface(Typeface.DEFAULT_BOLD);
        dsBig.setSingleLine(true);
        titleWrap.addView(dsBig, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (sh.special) {
            TextView sp = new TextView(this);
            sp.setText("特殊");
            sp.setTextColor(UiTheme.ON_TERTIARY_CONTAINER);
            sp.setTextSize(10f);
            sp.setTypeface(Typeface.DEFAULT_BOLD);
            sp.setBackground(round(UiTheme.TERTIARY_CONTAINER, 7, 0));
            sp.setPadding(dp(6), dp(2), dp(6), dp(2));
            LinearLayout.LayoutParams splp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            splp.leftMargin = dp(5);
            titleWrap.addView(sp, splp);
        }
        headRow.addView(titleWrap, twlp);

        LinearLayout rightSlot = new LinearLayout(this);
        rightSlot.setOrientation(LinearLayout.HORIZONTAL);
        rightSlot.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rSlotLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rSlotLp.leftMargin = dp(6);

        final DetailTools.ChartStat cs = findChartStat(sh, dIdx);
        if (cs != null && (cs.hasFitDiff || cs.avg > 0)) {
            TextView fitPill = new TextView(this);
            StringBuilder fb = new StringBuilder();
            if (cs.hasFitDiff) {
                fb.append(String.format(Locale.US, "拟合 %.2f", cs.fitDiff));
                if (sh.hasInternal && sh.internal > 0) {
                    double delta = cs.fitDiff - sh.internal;
                    if (delta <= -0.15) fb.append(String.format(Locale.US, " (%.2f 偏易)", delta));
                    else if (delta >= 0.15) fb.append(String.format(Locale.US, " (+%.2f 偏难)", delta));
                }
            }
            if (cs.avg > 0) {
                if (fb.length() > 0) fb.append(" · ");
                fb.append(String.format(Locale.US, "均分 %.1f%%", cs.avg));
            }
            fitPill.setText(fb.toString());
            fitPill.setTextColor(UiTheme.ON_PRIMARY_CONTAINER);
            fitPill.setTextSize(9.5f);
            fitPill.setTypeface(Typeface.DEFAULT_BOLD);
            fitPill.setBackground(UiTheme.primaryContainerBg(this, 10));
            fitPill.setPadding(dp(7), dp(3.5f), dp(7), dp(3.5f));
            fitPill.setMaxLines(1);
            fitPill.setEllipsize(TextUtils.TruncateAt.END);
            fitPill.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { DetailTools.showChartStatsDialog(DetailActivity.this, song, sh, cs); }
            });
            rightSlot.addView(fitPill, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        headRow.addView(rightSlot, rSlotLp);
        wb.addView(headRow);

        // 2) Personal Best Score Card (with real Rank / FC / FS icons)
        ProberRecord myRec = (sh.id > 0 && dIdx >= 0) ? userRecordMap.get(sh.id + ":" + dIdx) : null;
        if (myRec != null) {
            LinearLayout scoreBox = new LinearLayout(this);
            scoreBox.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable sbg = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    UiTheme.isCurrentlyDark()
                            ? new int[]{0x55555CCC, 0x449E45E2}
                            : new int[]{0xEBE0E0FF, 0xEBF5E8FF});
            sbg.setCornerRadius(dp(14));
            scoreBox.setBackground(sbg);
            scoreBox.setPadding(dp(11), dp(8), dp(11), dp(8));
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = dp(10);

            LinearLayout scoreTop = new LinearLayout(this);
            scoreTop.setOrientation(LinearLayout.HORIZONTAL);
            scoreTop.setGravity(Gravity.CENTER_VERTICAL);

            Bitmap rankBmp = Covers.loadAssetCached(this, myRec.getRankAsset());
            if (rankBmp != null) {
                ImageView rIv = new ImageView(this);
                rIv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                rIv.setImageBitmap(rankBmp);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(dp(48), dp(21));
                rlp.rightMargin = dp(6);
                scoreTop.addView(rIv, rlp);
            }

            if (myRec.fc != null && !myRec.fc.isEmpty()) {
                String fcAsset = myRec.getFcAsset();
                if (fcAsset != null && !fcAsset.endsWith("_stub.png")) {
                    Bitmap fcBmp = Covers.loadAssetCached(this, fcAsset);
                    if (fcBmp != null) {
                        ImageView fcIv = new ImageView(this);
                        fcIv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                        fcIv.setImageBitmap(fcBmp);
                        LinearLayout.LayoutParams fclp = new LinearLayout.LayoutParams(dp(22), dp(22));
                        fclp.rightMargin = dp(4);
                        scoreTop.addView(fcIv, fclp);
                    }
                }
            }
            if (myRec.fs != null && !myRec.fs.isEmpty()) {
                String fsAsset = myRec.getFsAsset();
                if (fsAsset != null && !fsAsset.endsWith("_stub.png")) {
                    Bitmap fsBmp = Covers.loadAssetCached(this, fsAsset);
                    if (fsBmp != null) {
                        ImageView fsIv = new ImageView(this);
                        fsIv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                        fsIv.setImageBitmap(fsBmp);
                        LinearLayout.LayoutParams fslp = new LinearLayout.LayoutParams(dp(22), dp(22));
                        fslp.rightMargin = dp(6);
                        scoreTop.addView(fsIv, fslp);
                    }
                }
            }

            LinearLayout midScore = new LinearLayout(this);
            midScore.setOrientation(LinearLayout.VERTICAL);
            TextView pctTv = new TextView(this);
            pctTv.setText(String.format(Locale.US, "%.4f%%", myRec.achievements));
            pctTv.setTextColor(UiTheme.ON_PRIMARY_CONTAINER);
            pctTv.setTextSize(15f);
            pctTv.setTypeface(Typeface.DEFAULT_BOLD);
            midScore.addView(pctTv);

            TextView subTv = new TextView(this);
            StringBuilder sSub = new StringBuilder("我的最佳成绩");
            String rLbl = rankLabel(myRec.rate, myRec.achievements);
            if (rankBmp == null && !rLbl.isEmpty()) sSub.append(" · ").append(rLbl);
            if (myRec.dxScore > 0) sSub.append(" · DX ").append(myRec.dxScore);
            subTv.setText(sSub.toString());
            subTv.setTextColor(UiTheme.isCurrentlyDark() ? 0xFFD4DAFA : 0xFF3D417A);
            subTv.setTextSize(10.5f);
            midScore.addView(subTv);
            scoreTop.addView(midScore, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView raPill = new TextView(this);
            raPill.setText("Ra " + myRec.computedRating());
            raPill.setTextColor(UiTheme.ON_PRIMARY);
            raPill.setTextSize(11.5f);
            raPill.setTypeface(Typeface.DEFAULT_BOLD);
            raPill.setBackground(UiTheme.primaryBtnBg(this, 10));
            raPill.setPadding(dp(9), dp(5), dp(9), dp(5));
            scoreTop.addView(raPill);
            scoreBox.addView(scoreTop);

            if (sh.hasInternal && sh.internal > 0) {
                int lx10 = (int) Math.round(sh.internal * 10.0);
                int ax = (int) Math.round(myRec.achievements * 10000.0);
                int curRa = myRec.computedRating();
                boolean isAp = myRec.isAp();
                int[] mAchis = {970000, 990000, 995000, 1000000, 1005000};
                String[] mTags = {"S", "SS", "SS+", "SSS", "SSS+"};
                int nextIdx = -1;
                for (int i = 0; i < mAchis.length; i++) {
                    if (ax < mAchis[i]) { nextIdx = i; break; }
                }
                boolean darkScore = UiTheme.isCurrentlyDark();
                TextView deltaTv = new TextView(this);
                if (nextIdx >= 0) {
                    double gapNext = (mAchis[nextIdx] - ax) / 10000.0;
                    int nextRa = RatingCalc.achievementToRating(lx10, mAchis[nextIdx]) + (isAp ? 1 : 0);
                    int gainNext = Math.max(0, nextRa - curRa);
                    StringBuilder db = new StringBuilder();
                    db.append("距 ").append(mTags[nextIdx]).append(String.format(Locale.US, " 差 %.4f%%", gapNext));
                    if (gainNext > 0) db.append("（+").append(gainNext).append(" Ra）");
                    if (nextIdx < 4) {
                        double gapTop = (1005000 - ax) / 10000.0;
                        int topRa = RatingCalc.achievementToRating(lx10, 1005000) + (isAp ? 1 : 0);
                        int topGain = Math.max(0, topRa - curRa);
                        db.append(" · 距 SSS+ ").append(String.format(Locale.US, "%.4f%%", gapTop));
                        if (topGain > 0) db.append("（+").append(topGain).append("）");
                    }
                    deltaTv.setText(db.toString());
                    deltaTv.setTextColor(darkScore ? 0xFFFDE68A : 0xFF8A4B00);
                    deltaTv.setBackground(round(
                            darkScore ? 0x33FDBA4D : 0xB8FFF3C4, 8,
                            darkScore ? 0x55FDBA4D : 0x55D98A1A));
                } else if (isAp) {
                    deltaTv.setText("已达成 SSS+ AP · 最高单曲 Rating（MAX+）");
                    deltaTv.setTextColor(darkScore ? 0xFF86EFAC : 0xFF166534);
                    deltaTv.setBackground(round(
                            darkScore ? 0x3322BB5B : 0xB8DCFCE7, 8,
                            darkScore ? 0x5522BB5B : 0x5516A34A));
                } else {
                    deltaTv.setText("已达成 SSS+ · 达成 AP 可再 +1 Ra（MAX+）");
                    deltaTv.setTextColor(darkScore ? 0xFFFDE68A : 0xFF8A4B00);
                    deltaTv.setBackground(round(
                            darkScore ? 0x33FDBA4D : 0xB8FFF3C4, 8,
                            darkScore ? 0x55FDBA4D : 0x55D98A1A));
                }
                deltaTv.setTextSize(10.5f);
                deltaTv.setTypeface(Typeface.DEFAULT_BOLD);
                deltaTv.setGravity(Gravity.CENTER);
                deltaTv.setPadding(dp(8), dp(4.5f), dp(8), dp(4.5f));
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                dlp.topMargin = dp(7);
                scoreBox.addView(deltaTv, dlp);
            }

            wb.addView(scoreBox, slp);
        }

        // 3) Proportional Note Breakdown + Inline SSS+ Tolerance Quick Bar
        final int[] noteCounts = DetailTools.parseNoteCounts(sh.notes);
        if (noteCounts != null) {
            wb.addView(buildNoteSection(sh, noteCounts));
        } else if (sh.notes != null && !sh.notes.isEmpty() && !"—".equals(sh.notes.trim())) {
            wb.addView(kvText("音符", sh.notes));
        }

        // 4) Meta 2-Column Bento (Designer + Version/Date)
        LinearLayout metaRow = new LinearLayout(this);
        metaRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams mrlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mrlp.topMargin = dp(9);

        String verStr = (sh.version == null || sh.version.isEmpty() ? "-" : sh.version)
                + (sh.date == null || sh.date.isEmpty() ? "" : " · " + sh.date);
        metaRow.addView(makeMetaBox("谱师", emptyDash(sh.designer)),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        LinearLayout.LayoutParams vblp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.15f);
        vblp.leftMargin = dp(6);
        metaRow.addView(makeMetaBox("登场版本", verStr), vblp);
        wb.addView(metaRow, mrlp);

        // 5) Horizontal 5-Tier Rating Strip (S / SS / SS+ / SSS / SSS+)
        if (sh.hasInternal && sh.internal > 0) {
            int lx10 = (int) Math.round(sh.internal * 10.0);
            int[] achis = {970000, 990000, 995000, 1000000, 1005000};
            String[] tags = {"S", "SS", "SS+", "SSS", "SSS+"};
            int curTierIdx = -1;
            if (myRec != null) {
                int ax = (int) Math.round(myRec.achievements * 10000.0);
                for (int i = 0; i < achis.length; i++) {
                    if (ax >= achis[i]) curTierIdx = i;
                }
            }
            int targetTierIdx = (myRec != null && curTierIdx < 4) ? (curTierIdx + 1) : -1;
            boolean darkStrip = UiTheme.isCurrentlyDark();

            LinearLayout raStrip = new LinearLayout(this);
            raStrip.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rslp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rslp.topMargin = dp(9);

            for (int i = 0; i < achis.length; i++) {
                boolean isCur = (i == curTierIdx);
                boolean isTarget = (i == targetTierIdx);
                boolean isDone = (curTierIdx >= 0 && i < curTierIdx);
                boolean hi = (i >= 3);
                int ra = RatingCalc.achievementToRating(lx10, achis[i])
                        + (isCur && myRec != null && myRec.isAp() ? 1 : 0);

                LinearLayout cell = new LinearLayout(this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER);
                if (isCur) {
                    GradientDrawable cbg = new GradientDrawable(
                            GradientDrawable.Orientation.TL_BR,
                            new int[]{UiTheme.PRIMARY_BTN, 0xFF8B5CF6});
                    cbg.setCornerRadius(dp(9));
                    cell.setBackground(cbg);
                    cell.setElevation(dp(3));
                } else if (isTarget) {
                    cell.setBackground(round(
                            darkStrip ? 0xDC2A3268 : 0xFFFFF7E0, 9,
                            darkStrip ? 0x99FDBA4D : 0xAAD98A1A));
                } else {
                    cell.setBackground(round(hi ? UiTheme.PRIMARY_CONTAINER : UiTheme.SURFACE_HIGH, 9, 0));
                    if (isDone) cell.setAlpha(0.55f);
                }
                cell.setPadding(dp(2), dp(5), dp(2), dp(5));

                TextView t1 = new TextView(this);
                String tLbl = tags[i] + (isCur ? " 当前" : (isTarget ? " 目标" : ""));
                t1.setText(tLbl);
                t1.setTextSize(isCur || isTarget ? 8.8f : 10f);
                t1.setSingleLine(true);
                t1.setEllipsize(TextUtils.TruncateAt.END);
                t1.setGravity(Gravity.CENTER);
                t1.setTextColor(isCur ? 0xFFFFFFFF
                        : (isTarget ? (darkStrip ? 0xFFFDE68A : 0xFF9A5B00)
                        : (hi ? UiTheme.ON_PRIMARY_CONTAINER : UiTheme.ON_SURFACE_VARIANT)));
                if (hi || isCur || isTarget) t1.setTypeface(Typeface.DEFAULT_BOLD);
                cell.addView(t1);

                TextView t2 = new TextView(this);
                t2.setText(String.valueOf(ra));
                t2.setGravity(Gravity.CENTER);
                t2.setTextSize(12.5f);
                t2.setTypeface(Typeface.DEFAULT_BOLD);
                if (Build.VERSION.SDK_INT >= 21) t2.setFontFeatureSettings("tnum");
                t2.setTextColor(isCur ? 0xFFFFFFFF
                        : (isTarget ? (darkStrip ? 0xFFFEF3C7 : 0xFF6B3E00)
                        : (hi ? UiTheme.ON_PRIMARY_CONTAINER : UiTheme.ON_SURFACE)));
                cell.addView(t2);

                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (i > 0) clp.leftMargin = dp(5);
                raStrip.addView(cell, clp);
            }
            wb.addView(raStrip, rslp);
        }

        // 6) Comment & Sheet Tags
        if (sh.comment != null && !sh.comment.isEmpty()) {
            TextView c = new TextView(this);
            c.setText(sh.comment);
            c.setTextColor(UiTheme.ON_SURFACE_VARIANT);
            c.setTextSize(11.5f);
            c.setTypeface(Typeface.defaultFromStyle(Typeface.ITALIC));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.topMargin = dp(8);
            wb.addView(c, clp);
        }

        if (!sh.tags.isEmpty()) {
            FlowLayout tags = new FlowLayout(this, dp(5), dp(5));
            LinearLayout.LayoutParams tglp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tglp.topMargin = dp(8);
            for (Model.Tag tg : sh.tags) {
                TextView t = new TextView(this);
                t.setText(tg.name);
                t.setTextColor(UiTheme.ON_SURFACE);
                t.setTextSize(10.5f);
                t.setTypeface(Typeface.DEFAULT_BOLD);
                t.setPadding(dp(8), dp(2), dp(8), dp(2));
                t.setBackground(round(UiTheme.isCurrentlyDark() ? 0x28FFFFFF : 0xFFFFFFFF, 8, parseColor(tg.color)));
                tags.addView(t);
            }
            wb.addView(tags, tglp);
        }

        // 7) 4-Column Interactive Tool Grid
        boolean hasNotes = (noteCounts != null);
        boolean hasDs = (sh.hasInternal && sh.internal > 0);
        boolean hasChartId = (sh.id > 0 && dIdx >= 0);
        if (hasNotes || hasDs || hasChartId) {
            LinearLayout toolGrid = new LinearLayout(this);
            toolGrid.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams tglp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tglp.topMargin = dp(10);

            List<View> pills = new ArrayList<>();
            if (hasNotes) {
                TextView btnLoss = makeToolPill("容错计算");
                btnLoss.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        DetailTools.showLossCalculatorDialog(DetailActivity.this, song, sh, noteCounts);
                    }
                });
                pills.add(btnLoss);
            }
            if (hasDs) {
                TextView btnRa = makeToolPill("Ra 分布");
                btnRa.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        DetailTools.showRatingDistDialog(DetailActivity.this, song, sh);
                    }
                });
                pills.add(btnRa);
            }
            if (hasChartId) {
                TextView btnStats = makeToolPill("谱面统计");
                btnStats.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        DetailTools.ChartStat cur = findChartStat(sh, dIdx);
                        if (cur != null) {
                            DetailTools.showChartStatsDialog(DetailActivity.this, song, sh, cur);
                        } else {
                            Toast.makeText(DetailActivity.this, "正在获取全服谱面统计，请稍候...", Toast.LENGTH_SHORT).show();
                            DetailTools.fetchChartStatsAsync(DetailActivity.this, new DetailTools.ChartStatsCallback() {
                                public void onReady(Map<Integer, List<DetailTools.ChartStat>> map) {
                                    if (isFinishing() || isDestroyed() || map == null) return;
                                    chartStatsMap = map;
                                    renderActiveSheet();
                                    DetailTools.ChartStat loaded = findChartStat(sh, dIdx);
                                    DetailTools.showChartStatsDialog(DetailActivity.this, song, sh, loaded);
                                }
                            });
                        }
                    }
                });
                pills.add(btnStats);

                TextView btnPreview = makeToolPill("预览 ↗");
                btnPreview.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        DetailTools.openChartPreview(DetailActivity.this, sh.id, dIdx);
                    }
                });
                pills.add(btnPreview);
            }
            for (int i = 0; i < pills.size(); i++) {
                LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (i > 0) plp.leftMargin = dp(6);
                toolGrid.addView(pills.get(i), plp);
            }
            wb.addView(toolGrid, tglp);
        }

        workbenchHost.addView(wb);

        // Update Multiver collapsible card for current sheet
        renderMultiverCard(sh);
    }

    private LinearLayout buildNoteSection(final Model.Sheet sh, final int[] notes) {
        LinearLayout sec = new LinearLayout(this);
        sec.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(10);
        sec.setLayoutParams(slp);

        int total = notes[0] + notes[1] + notes[2] + notes[3] + notes[4];
        int totalWeight = notes[0] + 2 * notes[1] + 3 * notes[2] + notes[3] + 5 * notes[4];
        if (total <= 0 || totalWeight <= 0) return sec;

        // Find notable secondary/dominant non-TAP ratio (Slide if >=12%, else Touch, else Tap)
        String ratioHint;
        double slidePct = notes[2] * 100.0 / total;
        double touchPct = notes[3] * 100.0 / total;
        if (slidePct >= 12.0) {
            ratioHint = String.format(Locale.US, "Slide 占比 %.1f%%", slidePct);
        } else if (touchPct >= 12.0) {
            ratioHint = String.format(Locale.US, "Touch 占比 %.1f%%", touchPct);
        } else {
            ratioHint = String.format(Locale.US, "Tap 占比 %.1f%%", notes[0] * 100.0 / total);
        }

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        TextView hLeft = new TextView(this);
        hLeft.setText("物量构成 · 总计 " + total + " Notes");
        hLeft.setTextColor(UiTheme.ON_SURFACE);
        hLeft.setTextSize(11.5f);
        hLeft.setTypeface(Typeface.DEFAULT_BOLD);
        hdr.addView(hLeft, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView hRight = new TextView(this);
        hRight.setText(ratioHint);
        hRight.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        hRight.setTextSize(11f);
        hdr.addView(hRight);
        sec.addView(hdr);

        // Multi-segment proportional bar
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackground(round(UiTheme.DIVIDER, 4, 0));
        if (Build.VERSION.SDK_INT >= 21) {
            bar.setClipToOutline(true);
            bar.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        }
        int[] barCols = {0xFFEC4899, 0xFFF59E0B, 0xFF0EA5E9, 0xFF8B5CF6, 0xFFEF4444};
        boolean firstSeg = true;
        for (int i = 0; i < 5; i++) {
            if (notes[i] <= 0) continue;
            View seg = new View(this);
            seg.setBackgroundColor(barCols[i]);
            float w = Math.max(1.2f, (float) notes[i] * 100f / total);
            LinearLayout.LayoutParams bplp = new LinearLayout.LayoutParams(0, dp(8), w);
            if (!firstSeg) bplp.leftMargin = dp(1);
            firstSeg = false;
            bar.addView(seg, bplp);
        }
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(8));
        blp.topMargin = dp(5);
        sec.addView(bar, blp);

        // 4 or 5 Note Cells
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.topMargin = dp(6);

        String[] names = {"TAP", "HOLD", "SLIDE", "TOUCH", "BREAK"};
        int[] labelCols = UiTheme.isCurrentlyDark()
                ? new int[]{0xFFF472B6, 0xFFFBBF24, 0xFF38BDF8, 0xFFA78BFA, 0xFFF87171}
                : new int[]{0xFFDB2777, 0xFFD97706, 0xFF0284C7, 0xFF7C3AED, 0xFFDC2626};
        boolean includeTouch = notes[3] > 0;
        boolean firstCell = true;
        for (int i = 0; i < 5; i++) {
            if (i == 3 && !includeTouch) continue;
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            cell.setBackground(round(UiTheme.SURFACE_HIGH, 10, 0));
            cell.setPadding(dp(2), dp(5), dp(2), dp(5));

            TextView kTv = new TextView(this);
            kTv.setText(names[i]);
            kTv.setGravity(Gravity.CENTER);
            kTv.setTextSize(9.5f);
            kTv.setTypeface(Typeface.DEFAULT_BOLD);
            kTv.setTextColor(labelCols[i]);
            cell.addView(kTv);

            TextView vTv = new TextView(this);
            vTv.setText(String.valueOf(notes[i]));
            vTv.setGravity(Gravity.CENTER);
            vTv.setTextSize(13f);
            vTv.setTypeface(Typeface.DEFAULT_BOLD);
            if (Build.VERSION.SDK_INT >= 21) vTv.setFontFeatureSettings("tnum");
            vTv.setTextColor(UiTheme.ON_SURFACE);
            cell.addView(vTv);

            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (!firstCell) clp.leftMargin = dp(5);
            firstCell = false;
            grid.addView(cell, clp);
        }
        sec.addView(grid, glp);

        // Inline SSS+ (0.5%) Tolerance Quick Bar (Option C signature feature styled in Option A light MD3)
        int refIdx = notes[0] > 0 ? 0 : (notes[2] > 0 ? 2 : (notes[1] > 0 ? 1 : (notes[3] > 0 ? 3 : 4)));
        int[] weights = {1, 2, 3, 1, 5};
        int refWeight = weights[refIdx];
        double greatLossPct = (refIdx == 4)
                ? ((double) refWeight / totalWeight) * 0.5 * 100.0 + (notes[4] > 0 ? (0.6 * 5.0 / (5.0 * notes[4])) : 0.0)
                : ((double) refWeight / totalWeight) * 0.2 * 100.0;
        double missLossPct = (refIdx == 4)
                ? ((double) refWeight / totalWeight) * 100.0 + (notes[4] > 0 ? (5.0 / (5.0 * notes[4])) : 0.0)
                : ((double) refWeight / totalWeight) * 100.0;
        int greatAllow = greatLossPct > 0 ? (int) Math.floor(0.5 / greatLossPct + 1e-9) : 0;
        int missAllow = missLossPct > 0 ? (int) Math.floor(0.5 / missLossPct + 1e-9) : 0;

        String refLabel = (refIdx == 0 ? "Tap" : (refIdx == 2 ? "Slide" : (refIdx == 1 ? "Hold" : (refIdx == 3 ? "Touch" : "Break"))));

        LinearLayout tolBar = new LinearLayout(this);
        tolBar.setOrientation(LinearLayout.HORIZONTAL);
        tolBar.setGravity(Gravity.CENTER_VERTICAL);
        tolBar.setBackground(round(UiTheme.SECONDARY_CONTAINER, 11, UiTheme.OUTLINE_VARIANT));
        tolBar.setPadding(dp(10), dp(6), dp(10), dp(6));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(8);

        TextView tolTv = new TextView(this);
        tolTv.setText(String.format(Locale.US,
                "SSS+ (0.5%%) 容错：约 %d %s Great · %d Miss",
                greatAllow, refLabel, missAllow));
        tolTv.setTextColor(UiTheme.ON_SECONDARY_CONTAINER);
        tolTv.setTextSize(11f);
        tolTv.setTypeface(Typeface.DEFAULT_BOLD);
        tolBar.addView(tolTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tolMore = new TextView(this);
        tolMore.setText("详情 ›");
        tolMore.setTextColor(UiTheme.PRIMARY);
        tolMore.setTextSize(10.5f);
        tolMore.setTypeface(Typeface.DEFAULT_BOLD);
        tolBar.addView(tolMore);

        tolBar.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                DetailTools.showLossCalculatorDialog(DetailActivity.this, song, sh, notes);
            }
        });
        sec.addView(tolBar, tlp);

        return sec;
    }

    private LinearLayout makeMetaBox(String label, String value) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(round(UiTheme.SURFACE_HIGH, 10, 0));
        box.setPadding(dp(10), dp(7), dp(10), dp(7));

        TextView kTv = new TextView(this);
        kTv.setText(label);
        kTv.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        kTv.setTextSize(10f);
        box.addView(kTv);

        TextView vTv = new TextView(this);
        vTv.setText(value);
        vTv.setTextColor(UiTheme.ON_SURFACE);
        vTv.setTextSize(11.5f);
        vTv.setTypeface(Typeface.DEFAULT_BOLD);
        vTv.setPadding(0, dp(1), 0, 0);
        box.addView(vTv);
        return box;
    }

    private LinearLayout buildAliasesCard(final Model.Song s) {
        final List<String> aliases = new ArrayList<>(s.aliases);
        for (String a : s.acronyms) {
            if (!aliases.contains(a)) aliases.add(a);
        }

        final LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(UiTheme.SURFACE, 16, UiTheme.OUTLINE_VARIANT));
        card.setPadding(dp(13), dp(10), dp(13), dp(10));

        final LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        final TextView summaryTv = new TextView(this);
        summaryTv.setTextColor(UiTheme.ON_SURFACE);
        summaryTv.setTextSize(11.5f);
        summaryTv.setMaxLines(1);
        summaryTv.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(summaryTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView toggleTv = new TextView(this);
        toggleTv.setTextColor(UiTheme.PRIMARY);
        toggleTv.setTextSize(11f);
        toggleTv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tglp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tglp.leftMargin = dp(8);
        header.addView(toggleTv, tglp);
        card.addView(header);

        final FlowLayout flow = new FlowLayout(this, dp(6), dp(6));
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = dp(8);
        card.addView(flow, flp);

        final Runnable refreshAliasesUi = new Runnable() {
            public void run() {
                if (aliases.isEmpty()) {
                    card.setVisibility(View.GONE);
                    return;
                }
                card.setVisibility(View.VISIBLE);
                StringBuilder preview = new StringBuilder();
                int take = Math.min(3, aliases.size());
                for (int i = 0; i < take; i++) {
                    if (i > 0) preview.append("、");
                    preview.append(aliases.get(i));
                }
                summaryTv.setText("别名 / 搜索词 · " + preview
                        + (aliases.size() > take ? " 等 " + aliases.size() + " 个" : "（共 " + aliases.size() + " 个）"));
                toggleTv.setText(aliasesExpanded ? "收起 ▴" : "展开 ▾");
                flow.setVisibility(aliasesExpanded ? View.VISIBLE : View.GONE);
            }
        };

        for (final String alStr : aliases) {
            TextView chip = makeChip(alStr, true);
            chip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { copyText("别名", alStr); }
            });
            flow.addView(chip);
        }
        refreshAliasesUi.run();

        header.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                aliasesExpanded = !aliasesExpanded;
                refreshAliasesUi.run();
            }
        });

        List<Integer> dfIds = new ArrayList<>();
        for (Model.Sheet sh : s.sheets) {
            if (sh.id > 0 && !dfIds.contains(sh.id)) dfIds.add(sh.id);
        }
        if (!dfIds.isEmpty()) {
            UnionApi.fetchAliasesForSongAsync(dfIds, new UnionApi.AliasesCallback() {
                public void onResult(List<String> online) {
                    if (isFinishing() || isDestroyed() || online == null || online.isEmpty()) return;
                    Model.addOnlineAliases(DetailActivity.this, s, online);
                    boolean added = false;
                    for (final String alStr : online) {
                        if (alStr == null || alStr.isEmpty() || aliases.contains(alStr)) continue;
                        aliases.add(alStr);
                        TextView chip = makeChip("在线 · " + alStr, false);
                        chip.setOnClickListener(new View.OnClickListener() {
                            public void onClick(View v) { copyText("别名", alStr); }
                        });
                        flow.addView(chip);
                        added = true;
                    }
                    if (added) refreshAliasesUi.run();
                }
            });
        }
        return card;
    }

    private void renderMultiverCard(Model.Sheet sh) {
        multiverCardHost.removeAllViews();
        if (sh == null || sh.multiver.isEmpty()) {
            multiverCardHost.setVisibility(View.GONE);
            return;
        }
        multiverCardHost.setVisibility(View.VISIBLE);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(UiTheme.SURFACE, 16, UiTheme.OUTLINE_VARIANT));
        card.setPadding(dp(13), dp(10), dp(13), dp(10));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        String first = sh.multiver.get(0);
        String last = sh.multiver.get(sh.multiver.size() - 1);
        String summary = sh.multiver.size() == 1
                ? first
                : (compactVerItem(first) + " → " + compactVerItem(last) + "（" + sh.multiver.size() + " 个版本）");

        TextView sumTv = new TextView(this);
        sumTv.setText("历代定数变化 · " + summary);
        sumTv.setTextColor(UiTheme.ON_SURFACE);
        sumTv.setTextSize(11.5f);
        sumTv.setMaxLines(1);
        sumTv.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(sumTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView toggleTv = new TextView(this);
        toggleTv.setText(multiverExpanded ? "收起 ▴" : "展开 ▾");
        toggleTv.setTextColor(UiTheme.PRIMARY);
        toggleTv.setTextSize(11f);
        toggleTv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tglp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tglp.leftMargin = dp(8);
        header.addView(toggleTv, tglp);
        card.addView(header);

        final FlowLayout fl = new FlowLayout(this, dp(6), dp(6));
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = dp(8);
        for (String item : sh.multiver) {
            TextView t = new TextView(this);
            t.setText(item);
            t.setTextSize(11f);
            t.setTextColor(UiTheme.ON_SURFACE);
            t.setPadding(dp(8), dp(3), dp(8), dp(3));
            t.setBackground(UiTheme.chipBg(this, false));
            fl.addView(t);
        }
        fl.setVisibility(multiverExpanded ? View.VISIBLE : View.GONE);
        card.addView(fl, flp);

        header.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                multiverExpanded = !multiverExpanded;
                toggleTv.setText(multiverExpanded ? "收起 ▴" : "展开 ▾");
                fl.setVisibility(multiverExpanded ? View.VISIBLE : View.GONE);
            }
        });

        multiverCardHost.addView(card);
    }

    private static String compactVerItem(String item) {
        if (item == null) return "";
        int parenOpen = item.indexOf('(');
        int parenClose = item.indexOf(')');
        if (parenOpen >= 0 && parenClose > parenOpen) {
            String inner = item.substring(parenOpen + 1, parenClose).trim();
            String tail = item.substring(parenClose + 1).trim();
            return inner + (tail.isEmpty() ? "" : " " + tail);
        }
        return item;
    }

    private TextView makeChip(String text, boolean tonal) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(11f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(tonal ? UiTheme.ON_SECONDARY_CONTAINER : UiTheme.ON_SURFACE_VARIANT);
        t.setBackground(UiTheme.chipBg(this, tonal));
        t.setPadding(dp(9), dp(4), dp(9), dp(4));
        return t;
    }

    private void copyText(String label, String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText(label, text));
        Toast.makeText(this, "已复制" + label + "：" + text, Toast.LENGTH_SHORT).show();
    }

    private TextView makeToolPill(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setGravity(Gravity.CENTER);
        t.setTextSize(11f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(UiTheme.PRIMARY);
        t.setBackground(round(UiTheme.SURFACE_HIGH, 11, UiTheme.OUTLINE_VARIANT));
        t.setPadding(dp(4), dp(7), dp(4), dp(7));
        return t;
    }

    private DetailTools.ChartStat findChartStat(Model.Sheet sh, int dIdx) {
        if (chartStatsMap == null || sh == null || sh.id <= 0 || dIdx < 0) return null;
        List<DetailTools.ChartStat> list = chartStatsMap.get(sh.id);
        if (list == null || list.isEmpty()) return null;
        if (dIdx < list.size() && list.get(dIdx) != null) return list.get(dIdx);
        for (DetailTools.ChartStat cs : list) {
            if (cs != null && sh.level != null && sh.level.equals(cs.diff)) return cs;
        }
        return null;
    }

    private TextView kvText(String k, String v) {
        TextView t = new TextView(this);
        t.setText(k + "：" + (v == null ? "" : v));
        t.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        t.setTextSize(12f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        t.setLayoutParams(lp);
        return t;
    }

    private int accentColorForSheet(Model.Sheet sh, int dIdx) {
        switch (dIdx) {
            case 0: return 0xFF22BB5B;
            case 1: return 0xFFFB9C2D;
            case 2: return 0xFFF64861;
            case 3: return 0xFF9E45E2;
            case 4: return 0xFFB87CF0;
            default:
                int parsed = parseColor(sh.color);
                return parsed == 0xFF8695B8 ? UiTheme.PRIMARY : parsed;
        }
    }

    private int tabInactiveTextColor(Model.Sheet sh, int dIdx) {
        boolean dark = UiTheme.isCurrentlyDark();
        switch (dIdx) {
            case 0: return dark ? 0xFF5BE38A : 0xFF167A3B;
            case 1: return dark ? 0xFFFDBA4D : 0xFFB86600;
            case 2: return dark ? 0xFFFF788B : 0xFFC02138;
            case 3: return dark ? 0xFFD8B4FE : 0xFF7E22CE;
            case 4: return dark ? 0xFFE9D5FF : 0xFF8C3AD6;
            default:
                int c = accentColorForSheet(sh, dIdx);
                return dark ? lightenColor(c, 0.35f) : darkenColor(c, 0.72f);
        }
    }

    private static int lightenColor(int color, float amount) {
        int a = (color >>> 24) & 0xFF;
        int r = Math.min(255, Math.round(((color >>> 16) & 0xFF) * (1f - amount) + 255f * amount));
        int g = Math.min(255, Math.round(((color >>> 8) & 0xFF) * (1f - amount) + 255f * amount));
        int b = Math.min(255, Math.round((color & 0xFF) * (1f - amount) + 255f * amount));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static int darkenColor(int color, float factor) {
        int a = (color >>> 24) & 0xFF;
        int r = Math.max(0, Math.min(255, Math.round(((color >>> 16) & 0xFF) * factor)));
        int g = Math.max(0, Math.min(255, Math.round(((color >>> 8) & 0xFF) * factor)));
        int b = Math.max(0, Math.min(255, Math.round((color & 0xFF) * factor)));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static boolean isLightDiffColor(int color) {
        int r = (color >>> 16) & 0xFF;
        int g = (color >>> 8) & 0xFF;
        int b = color & 0xFF;
        double luma = 0.299 * r + 0.587 * g + 0.114 * b;
        return luma > 205.0;
    }

    private static String shortDiffTabLabel(String diff) {
        if (diff == null) return "-";
        if ("ADVANCED".equalsIgnoreCase(diff)) return "ADV";
        if ("Re:MASTER".equalsIgnoreCase(diff)) return "Re:MAS";
        return diff;
    }

    private static int diffIndexOf(String diff) {
        if (diff == null) return -1;
        if ("BASIC".equalsIgnoreCase(diff)) return 0;
        if ("ADVANCED".equalsIgnoreCase(diff)) return 1;
        if ("EXPERT".equalsIgnoreCase(diff)) return 2;
        if ("MASTER".equalsIgnoreCase(diff)) return 3;
        if ("Re:MASTER".equalsIgnoreCase(diff)) return 4;
        return -1;
    }

    private static String rankLabel(String rate, double achi) {
        if (rate != null && !rate.isEmpty()) {
            return rate.toUpperCase(Locale.ROOT).replace("P", "+");
        }
        if (achi >= 100.5) return "SSS+";
        if (achi >= 100.0) return "SSS";
        if (achi >= 99.5) return "SS+";
        if (achi >= 99.0) return "SS";
        if (achi >= 97.0) return "S";
        if (achi >= 94.0) return "AAA";
        return "";
    }

    private static String emptyDash(String s) { return (s == null || s.isEmpty()) ? "-" : s; }

    static String fmt(double d) {
        if (d == Math.rint(d)) return String.valueOf((long) d);
        return String.valueOf(d);
    }
}
