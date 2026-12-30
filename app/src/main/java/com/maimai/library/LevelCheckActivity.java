package com.maimai.library;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Level completion checklist matching MaimaiData's LevelCheckActivity. */
public class LevelCheckActivity extends Activity {

    private static final String[] LEVELS = {
            "1", "2", "3", "4", "5", "6", "7", "7+", "8", "8+", "9", "9+",
            "10", "10+", "11", "11+", "12", "12+", "13", "13+", "14", "14+", "15"
    };

    private static final PorterDuffColorFilter DIM_FILTER =
            new PorterDuffColorFilter(Color.argb(135, 110, 110, 110), PorterDuff.Mode.SRC_ATOP);

    private static class ChartItem {
        final Model.Song song;
        final Model.Sheet sheet;
        final int diffIdx;
        ChartItem(Model.Song s, Model.Sheet sh, int diffIdx) {
            this.song = s; this.sheet = sh; this.diffIdx = diffIdx;
        }
    }

    private static class FlatRow {
        final String header;
        final ChartItem[] items;
        final int count;
        FlatRow(String header) { this.header = header; this.items = null; this.count = 0; }
        FlatRow(ChartItem[] items, int count) { this.header = null; this.items = items; this.count = count; }
    }

    private static class TileHolder {
        FrameLayout box;
        ImageView iv, dxBadge, mark;
        String lastSongId = "";
        int lastDiffIdx = -1;
        ChartItem boundChart;
        ProberRecord boundRecord;
    }

    private final int[] displayModeRef = new int[]{0}; // 0=rank, 1=fc, 2=fs
    private int levelIdx = 18;   // default "13"
    private final Map<String, ProberRecord> recordMap = new HashMap<>(); // key: songId + ":" + levelIndex

    private UiTheme.PageShell shell;
    private TextView levelText, btnLeft, btnRight;
    private TextView sumSss, sumFc, sumAp, sumFsd;
    private SeekBar slider;
    private ListView listView;
    private GridAdapter gridAdapter;
    private int cols = 4, tileSize = 160;
    private final List<FlatRow> flatRows = new ArrayList<>();
    private final List<ProgressImageExporter.TileGroup> lastExportGroups = new ArrayList<>();
    private String lastSummaryLine = "";
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Runnable debouncedRender = new Runnable() {
        public void run() { renderChecklist(); }
    };

    private int dp(float v) { return UiTheme.dp(this, v); }

    @Override public void onBackPressed() {
        if (shell != null && shell.handleBack(this)) return;
        super.onBackPressed();
    }

    @Override protected void onResume() {
        super.onResume();
        if (shell != null) shell.recreateIfThemeChanged(this);
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Model.ensureLoaded(this);

        shell = new UiTheme.PageShell(this, "等级进度", "全谱面按定数完成进度");

        // Top control card (MD3 20dp surface card + SegmentedButton)
        LinearLayout ctrlCard = new LinearLayout(this);
        ctrlCard.setOrientation(LinearLayout.VERTICAL);
        ctrlCard.setBackground(UiTheme.glass(this, 20));
        ctrlCard.setElevation(dp(2));
        ctrlCard.setPadding(dp(12), dp(12), dp(12), dp(12));
        LinearLayout.LayoutParams cclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cclp.topMargin = dp(10);

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        btnLeft = UiTheme.makeBtn(this, "◀", false);
        levelText = new TextView(this);
        levelText.setTextColor(UiTheme.ON_SURFACE);
        levelText.setTextSize(15.5f);
        levelText.setTypeface(Typeface.DEFAULT_BOLD);
        levelText.setGravity(Gravity.CENTER);
        btnRight = UiTheme.makeBtn(this, "▶", false);

        topRow.addView(btnLeft, new LinearLayout.LayoutParams(dp(42), ViewGroup.LayoutParams.WRAP_CONTENT));
        topRow.addView(levelText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        topRow.addView(btnRight, new LinearLayout.LayoutParams(dp(42), ViewGroup.LayoutParams.WRAP_CONTENT));
        ctrlCard.addView(topRow);

        levelIdx = Math.max(0, Math.min(LEVELS.length - 1, ProberPrefs.getLastQueryLevelIndex(this)));
        slider = new SeekBar(this);
        slider.setMax(LEVELS.length - 1);
        slider.setProgress(levelIdx);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(8);
        ctrlCard.addView(slider, slp);

        LinearLayout segRow = new LinearLayout(this);
        segRow.setOrientation(LinearLayout.HORIZONTAL);
        segRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout segBar = new LinearLayout(this);
        UiTheme.buildSegmentedBar(this, segBar, new String[]{"评级", "FC / AP", "FS / FDX"}, displayModeRef,
                new UiTheme.OnSegmentSelected() {
                    public void onSelect(int idx) {
                        if (gridAdapter != null && !flatRows.isEmpty()) {
                            gridAdapter.notifyDataSetChanged();
                        } else {
                            renderChecklist();
                        }
                    }
                });
        segRow.addView(segBar, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView exportBtn = UiTheme.makeBtn(this, "导出图", true);
        exportBtn.setTextSize(12f);
        exportBtn.setPadding(dp(12), dp(9), dp(12), dp(9));
        exportBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                ProgressImageExporter.exportProgressAsync(LevelCheckActivity.this,
                        "LEVEL " + LEVELS[levelIdx] + " 等级进度", lastSummaryLine,
                        lastExportGroups, displayModeRef[0], "lv_" + LEVELS[levelIdx].replace("+", "p"));
            }
        });
        LinearLayout.LayoutParams eblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        eblp.leftMargin = dp(8);
        segRow.addView(exportBtn, eblp);

        LinearLayout.LayoutParams segLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        segLp.topMargin = dp(8);
        ctrlCard.addView(segRow, segLp);

        shell.root.addView(ctrlCard, cclp);

        // Summary bar
        LinearLayout sumCard = new LinearLayout(this);
        sumCard.setOrientation(LinearLayout.HORIZONTAL);
        sumCard.setBackground(UiTheme.glass(this, 16));
        sumCard.setElevation(dp(1));
        sumCard.setPadding(dp(8), dp(8), dp(8), dp(8));
        LinearLayout.LayoutParams sclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sclp.topMargin = dp(8);

        sumSss = makeStatCol(sumCard, "SSS (100%+)");
        sumFc = makeStatCol(sumCard, "FC");
        sumAp = makeStatCol(sumCard, "AP");
        sumFsd = makeStatCol(sumCard, "FSD");
        shell.root.addView(sumCard, sclp);

        int screenW = getResources().getDisplayMetrics().widthPixels - dp(16) * 2;
        cols = Math.max(4, screenW / dp(74));
        tileSize = (screenW - dp(6) * (cols - 1)) / cols;

        listView = new ListView(this);
        listView.setVerticalScrollBarEnabled(false);
        shell.setOnTitleDoubleTap(new Runnable() {
            public void run() { if (listView != null) listView.smoothScrollToPosition(0); }
        });
        listView.setDivider(null);
        listView.setDividerHeight(0);
        listView.setSelector(android.R.color.transparent);
        listView.setCacheColorHint(0);
        listView.setVerticalScrollBarEnabled(false);
        listView.setPadding(0, dp(8), 0, dp(24));
        listView.setClipToPadding(false);
        gridAdapter = new GridAdapter();
        listView.setAdapter(gridAdapter);
        shell.root.addView(listView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(shell.frame);

        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                levelIdx = progress;
                ProberPrefs.saveLastQueryLevelIndex(LevelCheckActivity.this, levelIdx);
                updateLevelHeader();
                uiHandler.removeCallbacks(debouncedRender);
                uiHandler.postDelayed(debouncedRender, fromUser ? 120 : 0);
            }
            public void onStartTrackingTouch(SeekBar sb) {}
            public void onStopTrackingTouch(SeekBar sb) {
                uiHandler.removeCallbacks(debouncedRender);
                renderChecklist();
            }
        });

        btnLeft.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { if (levelIdx > 0) slider.setProgress(levelIdx - 1); }
        });
        btnRight.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { if (levelIdx < LEVELS.length - 1) slider.setProgress(levelIdx + 1); }
        });

        updateLevelHeader();
        loadRecords();
    }

    private void updateLevelHeader() {
        levelText.setText("LEVEL " + LEVELS[levelIdx]);
        btnLeft.setVisibility(levelIdx <= 0 ? View.INVISIBLE : View.VISIBLE);
        btnRight.setVisibility(levelIdx >= LEVELS.length - 1 ? View.INVISIBLE : View.VISIBLE);
    }

    private TextView makeStatCol(LinearLayout parent, String label) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        TextView lbl = new TextView(this);
        lbl.setText(label);
        lbl.setTextColor(UiTheme.MUTED_TEXT);
        lbl.setTextSize(10.5f);
        TextView val = new TextView(this);
        val.setText("0/0");
        val.setTextColor(UiTheme.ON_SURFACE);
        val.setTextSize(13f);
        val.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(lbl);
        col.addView(val);
        parent.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return val;
    }

    private void loadRecords() {
        Map<String, ProberRecord> warm = ProberPrefs.getWarmRecordMap();
        if (warm != null) {
            recordMap.clear();
            recordMap.putAll(warm);
            renderChecklist();
        } else {
            renderChecklist();
            ProberPrefs.loadCachedRecordMapAsync(this, new ProberPrefs.RecordMapCallback() {
                public void onReady(Map<String, ProberRecord> map) {
                    if (isFinishing() || isDestroyed()) return;
                    recordMap.clear();
                    recordMap.putAll(map);
                    renderChecklist();
                }
            });
        }

        String cookie = ProberPrefs.getCookie(this);
        if (!cookie.isEmpty() && !"lxns".equals(ProberPrefs.getActiveProberSource(this))) {
            ProberApi.fetchRecords(this, cookie, new ProberApi.RecordsCallback() {
                public void onSuccess(String rawJson, JSONObject root, boolean fromCache) {
                    if (isFinishing() || isDestroyed()) return;
                    recordMap.clear();
                    for (ProberRecord r : ProberRecord.parseArray(root.optJSONArray("records"))) {
                        recordMap.put(r.songId + ":" + r.levelIndex, r);
                    }
                    renderChecklist();
                }
                public void onError(String message, boolean needRelogin) {}
            });
        }
    }

    private int diffIndexOf(String diff) {
        if ("BASIC".equalsIgnoreCase(diff)) return 0;
        if ("ADVANCED".equalsIgnoreCase(diff)) return 1;
        if ("EXPERT".equalsIgnoreCase(diff)) return 2;
        if ("MASTER".equalsIgnoreCase(diff)) return 3;
        if ("Re:MASTER".equalsIgnoreCase(diff)) return 4;
        return -1;
    }

    private int borderColorOf(int diffIdx) {
        switch (diffIdx) {
            case 0: return 0xFF6FD43D;
            case 1: return 0xFFF8B709;
            case 2: return 0xFFFF818D;
            case 3: return 0xFF9F51DC;
            default: return 0xFFEDD2F1;
        }
    }

    private void renderChecklist() {
        String targetLv = LEVELS[levelIdx];
        List<ChartItem> items = new ArrayList<>();
        for (Model.Song s : Model.SONGS) {
            if ("宴会場".equals(s.category)) continue;
            for (Model.Sheet sh : s.sheets) {
                if (sh.id <= 0) continue;
                if (Model.hasCnDatabase() && !Model.isChartInCn(sh.id)) continue;
                int dIdx = diffIndexOf(sh.diff);
                if (dIdx < 0) continue;
                if (targetLv.equals(sh.level)) {
                    items.add(new ChartItem(s, sh, dIdx));
                }
            }
        }

        Collections.sort(items, new Comparator<ChartItem>() {
            public int compare(ChartItem a, ChartItem b) {
                return Double.compare(b.sheet.internal, a.sheet.internal);
            }
        });

        Map<Double, List<ChartItem>> grouped = new LinkedHashMap<>();
        int cntSss = 0, cntFc = 0, cntAp = 0, cntFsd = 0;
        for (ChartItem ci : items) {
            List<ChartItem> g = grouped.get(ci.sheet.internal);
            if (g == null) { g = new ArrayList<>(); grouped.put(ci.sheet.internal, g); }
            g.add(ci);

            ProberRecord r = recordMap.get(ci.sheet.id + ":" + ci.diffIdx);
            if (r != null) {
                if (r.achievements >= 100.0) cntSss++;
                if (!r.fc.isEmpty()) cntFc++;
                if ("ap".equals(r.fc) || "app".equals(r.fc)) cntAp++;
                if ("fsd".equals(r.fs) || "fsdp".equals(r.fs)) cntFsd++;
            }
        }
        int total = items.size();
        sumSss.setText(cntSss + "/" + total);
        sumFc.setText(cntFc + "/" + total);
        sumAp.setText(cntAp + "/" + total);
        sumFsd.setText(cntFsd + "/" + total);

        lastSummaryLine = "SSS " + cntSss + "/" + total + " · FC " + cntFc + "/" + total
                + " · AP " + cntAp + "/" + total + " · FSD " + cntFsd + "/" + total;
        lastExportGroups.clear();
        flatRows.clear();

        for (Map.Entry<Double, List<ChartItem>> entry : grouped.entrySet()) {
            List<ProgressImageExporter.TileEntry> tes = new ArrayList<>();
            List<ChartItem> list = entry.getValue();
            for (ChartItem ci : list) {
                tes.add(new ProgressImageExporter.TileEntry(ci.song, borderColorOf(ci.diffIdx),
                        recordMap.get(ci.sheet.id + ":" + ci.diffIdx)));
            }
            lastExportGroups.add(new ProgressImageExporter.TileGroup("定数 " + entry.getKey(), tes));

            flatRows.add(new FlatRow(entry.getKey() + "  (" + list.size() + ")"));
            for (int i = 0; i < list.size(); i += cols) {
                ChartItem[] chunk = new ChartItem[cols];
                int n = Math.min(cols, list.size() - i);
                for (int c = 0; c < n; c++) chunk[c] = list.get(i + c);
                flatRows.add(new FlatRow(chunk, n));
            }
        }
        gridAdapter.notifyDataSetChanged();
    }

    private class GridAdapter extends BaseAdapter {
        private static final int TYPE_HEADER = 0;
        private static final int TYPE_ROW = 1;

        @Override public int getCount() { return flatRows.size(); }
        @Override public Object getItem(int position) { return flatRows.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int position) {
            return flatRows.get(position).header != null ? TYPE_HEADER : TYPE_ROW;
        }
        @Override public boolean isEnabled(int position) { return false; }

        @Override public View getView(int position, View convertView, ViewGroup parent) {
            FlatRow fr = flatRows.get(position);
            if (fr.header != null) {
                TextView tv;
                if (convertView instanceof TextView) {
                    tv = (TextView) convertView;
                } else {
                    tv = new TextView(LevelCheckActivity.this);
                    tv.setTextColor(UiTheme.ON_SURFACE);
                    tv.setTextSize(14f);
                    tv.setTypeface(Typeface.DEFAULT_BOLD);
                    tv.setPadding(dp(4), dp(10), dp(4), dp(6));
                }
                tv.setText(fr.header);
                return tv;
            }

            LinearLayout row;
            TileHolder[] holders;
            if (convertView instanceof LinearLayout && convertView.getTag() instanceof TileHolder[]) {
                row = (LinearLayout) convertView;
                holders = (TileHolder[]) convertView.getTag();
            } else {
                row = new LinearLayout(LevelCheckActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_HORIZONTAL);
                row.setPadding(0, 0, 0, dp(6));
                holders = new TileHolder[cols];
                Bitmap dxBmp = Covers.loadAssetCached(LevelCheckActivity.this, "prober/ic_deluxe.png");
                for (int c = 0; c < cols; c++) {
                    final TileHolder th = new TileHolder();
                    th.box = new FrameLayout(LevelCheckActivity.this);
                    th.box.setPadding(dp(3), dp(3), dp(3), dp(3));

                    th.iv = new ImageView(LevelCheckActivity.this);
                    th.iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    th.box.addView(th.iv, new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                    th.dxBadge = new ImageView(LevelCheckActivity.this);
                    if (dxBmp != null) th.dxBadge.setImageBitmap(dxBmp);
                    FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(dp(26), dp(12), Gravity.TOP | Gravity.END);
                    dlp.topMargin = dp(2);
                    dlp.rightMargin = dp(2);
                    th.box.addView(th.dxBadge, dlp);

                    th.mark = new ImageView(LevelCheckActivity.this);
                    th.box.addView(th.mark, new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER));

                    th.box.setOnClickListener(new View.OnClickListener() {
                        public void onClick(View v) {
                            if (th.boundChart != null) {
                                ProgressImageExporter.showTileDetailDialog(
                                        LevelCheckActivity.this, th.boundChart.song,
                                        th.boundChart.sheet.type, th.boundChart.diffIdx,
                                        th.boundChart.sheet.diff, th.boundChart.sheet.internal, th.boundRecord);
                            }
                        }
                    });

                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(tileSize, tileSize);
                    if (c > 0) lp.leftMargin = dp(6);
                    row.addView(th.box, lp);
                    holders[c] = th;
                }
                row.setTag(holders);
            }

            int dm = displayModeRef[0];
            for (int c = 0; c < cols; c++) {
                TileHolder th = holders[c];
                if (c >= fr.count || fr.items[c] == null) {
                    th.boundChart = null;
                    th.boundRecord = null;
                    th.box.setVisibility(View.INVISIBLE);
                    th.box.setClickable(false);
                    continue;
                }
                ChartItem ci = fr.items[c];
                ProberRecord r = recordMap.get(ci.sheet.id + ":" + ci.diffIdx);
                th.boundChart = ci;
                th.boundRecord = r;
                th.box.setVisibility(View.VISIBLE);
                th.box.setClickable(true);

                if (th.lastDiffIdx != ci.diffIdx) {
                    th.box.setBackground(UiTheme.round(LevelCheckActivity.this, borderColorOf(ci.diffIdx), 8, 0));
                    th.lastDiffIdx = ci.diffIdx;
                }
                if (!ci.song.id.equals(th.lastSongId)) {
                    Covers.loadInto(LevelCheckActivity.this, ci.song.id, tileSize, th.iv);
                    th.lastSongId = ci.song.id;
                }
                th.dxBadge.setVisibility("DX".equalsIgnoreCase(ci.sheet.type) ? View.VISIBLE : View.GONE);

                if (r != null) {
                    th.iv.setColorFilter(DIM_FILTER);
                    String asset = dm == 0 ? r.getRankAsset() : (dm == 1 ? r.getFcAsset() : r.getFsAsset());
                    Bitmap mb = asset != null ? Covers.loadAssetCached(LevelCheckActivity.this, asset) : null;
                    if (mb != null) {
                        th.mark.setImageBitmap(mb);
                        FrameLayout.LayoutParams mlp = (FrameLayout.LayoutParams) th.mark.getLayoutParams();
                        int targetW = dm == 0 ? dp(50) : dp(30);
                        int targetH = dm == 0 ? dp(22) : dp(30);
                        if (mlp.width != targetW || mlp.height != targetH) {
                            mlp.width = targetW;
                            mlp.height = targetH;
                            th.mark.setLayoutParams(mlp);
                        }
                        th.mark.setVisibility(View.VISIBLE);
                    } else {
                        th.mark.setVisibility(View.GONE);
                    }
                } else {
                    th.iv.clearColorFilter();
                    th.mark.setVisibility(View.GONE);
                }
            }
            return row;
        }
    }
}
