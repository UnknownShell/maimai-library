package com.maimai.library;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Version plate completion checklist matching MaimaiData's VersionCheckActivity. */
public class VersionCheckActivity extends Activity {

    private static class VersionDef {
        final String label, cnFrom, logoAsset;
        final String[] dxAbbrs;
        VersionDef(String label, String cnFrom, String logoAsset, String... dxAbbrs) {
            this.label = label;
            this.cnFrom = cnFrom;
            this.logoAsset = logoAsset;
            this.dxAbbrs = dxAbbrs;
        }
    }

    private static final VersionDef[] VERSIONS = {
            new VersionDef("maimai", "maimai", "prober/maimai.png", "maimai (真)"),
            new VersionDef("maimai PLUS", "maimai PLUS", "prober/maimai_plus.png", "maimai+ (真)"),
            new VersionDef("maimai GreeN", "maimai GreeN", "prober/maimai_green.png", "GreeN (超)"),
            new VersionDef("maimai GreeN PLUS", "maimai GreeN PLUS", "prober/maimai_green_plus.png", "GreeN+ (檄)"),
            new VersionDef("maimai ORANGE", "maimai ORANGE", "prober/maimai_orange.png", "ORANGE (橙)"),
            new VersionDef("maimai ORANGE PLUS", "maimai ORANGE PLUS", "prober/maimai_orange_plus.png", "ORANGE+ (暁)"),
            new VersionDef("maimai PiNK", "maimai PiNK", "prober/maimai_pink.png", "PiNK (桃)"),
            new VersionDef("maimai PiNK PLUS", "maimai PiNK PLUS", "prober/maimai_pink_plus.png", "PiNK+ (櫻)"),
            new VersionDef("maimai MURASAKi", "maimai MURASAKi", "prober/maimai_murasaki.png", "MURASAKi (紫)"),
            new VersionDef("maimai MURASAKi PLUS", "maimai MURASAKi PLUS", "prober/maimai_murasaki_plus.png", "MURASAKi+ (菫)"),
            new VersionDef("maimai MiLK", "maimai MiLK", "prober/maimai_milk.png", "MiLK (白)"),
            new VersionDef("maimai MiLK PLUS", "MiLK PLUS", "prober/maimai_milk_plus.png", "MiLK+ (雪)"),
            new VersionDef("maimai FiNALE", "maimai FiNALE", "prober/maimai_finale.png", "FiNALE (輝)"),
            new VersionDef("舞萌DX", "maimai でらっくす", "prober/maimaidx_cn.png", "でらっくす (熊)", "でらっくす+ (華)"),
            new VersionDef("舞萌DX 2021", "maimai でらっくす Splash", "prober/maimaidx_2021.png", "Splash (爽)", "Splash+ (煌)"),
            new VersionDef("舞萌DX 2022", "maimai でらっくす UNiVERSE", "prober/maimaidx_2022.png", "UNiVERSE (宙)", "UNiVERSE+ (星)"),
            new VersionDef("舞萌DX 2023", "maimai でらっくす FESTiVAL", "prober/maimaidx_2023.png", "FESTiVAL (祭)", "FESTiVAL+ (祝)"),
            new VersionDef("舞萌DX 2024", "maimai でらっくす BUDDiES", "prober/maimaidx_2024.png", "BUDDiES (双)", "BUDDiES+ (宴)"),
            new VersionDef("舞萌DX 2025", "maimai でらっくす PRiSM", "prober/maimaidx_2025.png", "PRiSM (鏡)"),
            new VersionDef("舞萌DX 2026", "maimai でらっくす PRiSM PLUS", "prober/maimaidx_2026.png", "PRiSM+ (彩)"),
            new VersionDef("舞萌DX 2027", "舞萌DX 2027", "union_b50/circle_logo.png", "CiRCLE (丸)", "CiRCLE+", "MAGiCAL")
    };

    private static final PorterDuffColorFilter DIM_FILTER =
            new PorterDuffColorFilter(Color.argb(135, 110, 110, 110), PorterDuff.Mode.SRC_ATOP);

    private static class MasterChart {
        final Model.Song song;
        final Model.Sheet sheet;
        MasterChart(Model.Song s, Model.Sheet sh) { this.song = s; this.sheet = sh; }
    }

    private static class FlatRow {
        final String header;
        final MasterChart[] items;
        final int count;
        FlatRow(String header) { this.header = header; this.items = null; this.count = 0; }
        FlatRow(MasterChart[] items, int count) { this.header = null; this.items = items; this.count = count; }
    }

    private static class TileHolder {
        FrameLayout box;
        ImageView iv, mark;
        String lastSongId = "";
        MasterChart boundChart;
        ProberRecord boundRecord;
    }

    private final int[] displayModeRef = new int[]{0}; // 0=rank, 1=fc, 2=fs
    private int selectedVerIdx = 0;
    private final Map<Integer, ProberRecord> masterRecords = new HashMap<>();

    private UiTheme.PageShell shell;
    private ImageView selectedLogo;
    private TextView selectedLabel, sumSss, sumFc, sumAp, sumFsd;
    private ListView listView;
    private GridAdapter gridAdapter;
    private int cols = 4, tileSize = 160;
    private final List<FlatRow> flatRows = new ArrayList<>();
    private final List<ProgressImageExporter.TileGroup> lastExportGroups = new ArrayList<>();
    private String lastSummaryLine = "";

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

        shell = new UiTheme.PageShell(this, "版本进度", "MASTER 牌子完成进度");

        // MD3 Exposed Dropdown Anchor
        LinearLayout pickerBtn = new LinearLayout(this);
        pickerBtn.setOrientation(LinearLayout.HORIZONTAL);
        pickerBtn.setGravity(Gravity.CENTER_VERTICAL);
        pickerBtn.setBackground(UiTheme.surfaceHigh(this, 16));
        pickerBtn.setElevation(dp(2));
        pickerBtn.setPadding(dp(12), dp(8), dp(14), dp(8));

        selectedLogo = new ImageView(this);
        selectedLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        pickerBtn.addView(selectedLogo, new LinearLayout.LayoutParams(dp(58), dp(26)));

        selectedLabel = new TextView(this);
        selectedLabel.setTextColor(UiTheme.ON_SURFACE);
        selectedLabel.setTextSize(13.5f);
        selectedLabel.setTypeface(Typeface.DEFAULT_BOLD);
        selectedLabel.setSingleLine(true);
        selectedLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams sllp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sllp.leftMargin = dp(8);
        pickerBtn.addView(selectedLabel, sllp);

        TextView arrow = new TextView(this);
        arrow.setText("▼");
        arrow.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        arrow.setTextSize(11f);
        pickerBtn.addView(arrow);

        LinearLayout topPickRow = new LinearLayout(this);
        topPickRow.setOrientation(LinearLayout.HORIZONTAL);
        topPickRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pblp.topMargin = dp(10);
        topPickRow.addView(pickerBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView exportBtn = UiTheme.makeBtn(this, "导出图", true);
        exportBtn.setTextSize(12.5f);
        exportBtn.setPadding(dp(14), dp(10), dp(14), dp(10));
        exportBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                VersionDef vd = VERSIONS[selectedVerIdx];
                ProgressImageExporter.exportProgressAsync(VersionCheckActivity.this,
                        vd.label + " 版本进度", lastSummaryLine,
                        lastExportGroups, displayModeRef[0], "ver_" + vd.label.replaceAll("[^a-zA-Z0-9]", "_"));
            }
        });
        LinearLayout.LayoutParams eblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        eblp.leftMargin = dp(8);
        topPickRow.addView(exportBtn, eblp);
        shell.root.addView(topPickRow, pblp);

        // MD3 SegmentedButton (评级 | FC / AP | FS / FDX)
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
        LinearLayout.LayoutParams segLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        segLp.topMargin = dp(8);
        shell.root.addView(segBar, segLp);

        selectedVerIdx = Math.max(0, Math.min(VERSIONS.length - 1, ProberPrefs.getLastQueryVersion(this)));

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

        pickerBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showVersionPickerDialog(); }
        });

        updatePickerHeader();
        loadRecords();
    }

    private void updatePickerHeader() {
        VersionDef vd = VERSIONS[selectedVerIdx];
        Bitmap lb = Covers.loadAssetCached(this, vd.logoAsset);
        if (lb != null) selectedLogo.setImageBitmap(lb);
        selectedLabel.setText(vd.label);
    }

    /** MD3 28dp modal dialog matching preview ②. */
    private void showVersionPickerDialog() {
        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(UiTheme.round(this, UiTheme.DIALOG_SURFACE, 28, UiTheme.DIALOG_BORDER));
        panel.setElevation(dp(6));
        panel.setPadding(dp(20), dp(18), dp(20), dp(16));

        TextView title = new TextView(this);
        title.setText("选择版本");
        title.setTextColor(UiTheme.ON_SURFACE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextSize(17.5f);
        panel.addView(title);

        View sep0 = new View(this);
        sep0.setBackgroundColor(UiTheme.DIVIDER);
        LinearLayout.LayoutParams s0lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        s0lp.topMargin = dp(10);
        s0lp.bottomMargin = dp(6);
        panel.addView(sep0, s0lp);

        LinearLayout listCol = new LinearLayout(this);
        listCol.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < VERSIONS.length; i++) {
            final int idx = i;
            VersionDef vd = VERSIONS[i];

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(9), dp(10), dp(9));
            if (i == selectedVerIdx) {
                row.setBackground(UiTheme.round(this, UiTheme.SECONDARY_CONTAINER, 14, 0));
            }

            ImageView logo = new ImageView(this);
            logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            Bitmap lb = Covers.loadAssetCached(this, vd.logoAsset);
            if (lb != null) logo.setImageBitmap(lb);
            row.addView(logo, new LinearLayout.LayoutParams(dp(64), dp(28)));

            TextView name = new TextView(this);
            name.setText(vd.label);
            name.setTextColor(i == selectedVerIdx ? UiTheme.ON_SECONDARY_CONTAINER : UiTheme.ON_SURFACE);
            name.setTextSize(14f);
            if (i == selectedVerIdx) name.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            nlp.leftMargin = dp(10);
            row.addView(name, nlp);

            row.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    dialog.dismiss();
                    selectedVerIdx = idx;
                    ProberPrefs.saveLastQueryVersion(VersionCheckActivity.this, idx);
                    updatePickerHeader();
                    renderChecklist();
                }
            });
            listCol.addView(row);

            if (i != VERSIONS.length - 1) {
                View dv = new View(this);
                dv.setBackgroundColor(UiTheme.DIVIDER);
                listCol.addView(dv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
            }
        }

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(listCol);
        LinearLayout.LayoutParams svlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (int) (getResources().getDisplayMetrics().heightPixels * 0.58));
        panel.addView(sv, svlp);

        dialog.setContentView(panel);
        Window win = dialog.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            WindowManager.LayoutParams lp = win.getAttributes();
            lp.width = (int) (getResources().getDisplayMetrics().widthPixels * 0.86);
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            lp.dimAmount = 0.42f;
            win.setAttributes(lp);
            win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        dialog.show();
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
            extractMasterRecords(warm);
            renderChecklist();
        } else {
            renderChecklist();
            ProberPrefs.loadCachedRecordMapAsync(this, new ProberPrefs.RecordMapCallback() {
                public void onReady(Map<String, ProberRecord> map) {
                    if (isFinishing() || isDestroyed()) return;
                    extractMasterRecords(map);
                    renderChecklist();
                }
            });
        }

        String cookie = ProberPrefs.getCookie(this);
        if (!cookie.isEmpty() && !"lxns".equals(ProberPrefs.getActiveProberSource(this))) {
            ProberApi.fetchRecords(this, cookie, new ProberApi.RecordsCallback() {
                public void onSuccess(String rawJson, JSONObject root, boolean fromCache) {
                    if (isFinishing() || isDestroyed()) return;
                    ingestRecords(root);
                    renderChecklist();
                }
                public void onError(String message, boolean needRelogin) {}
            });
        }
    }

    private void extractMasterRecords(Map<String, ProberRecord> map) {
        masterRecords.clear();
        for (ProberRecord r : map.values()) {
            if (r.levelIndex == 3) {
                masterRecords.put(r.songId, r);
            }
        }
    }

    private void ingestRecords(JSONObject root) {
        masterRecords.clear();
        List<ProberRecord> list = ProberRecord.parseArray(root.optJSONArray("records"));
        for (ProberRecord r : list) {
            if (r.levelIndex == 3) {
                masterRecords.put(r.songId, r);
            }
        }
    }

    private boolean matchesVersion(Model.Song s, Model.Sheet master, VersionDef vd) {
        if (Model.hasCnDatabase()) {
            String cf = Model.cnFromStrict(master.id);
            if (cf == null || cf.isEmpty()) return false;
            return cf.equals(vd.label) || cf.equals(vd.cnFrom) || ("maimai " + cf).equals(vd.label);
        }
        String cf = Model.cnFrom(master.id);
        if (cf != null && !cf.isEmpty()) {
            return cf.equals(vd.cnFrom) || cf.equals(vd.label) || ("maimai " + cf).equals(vd.label);
        }
        boolean hasStdSheet = false;
        for (Model.Sheet sh : s.sheets) {
            if ("STD".equalsIgnoreCase(sh.type) || "SD".equalsIgnoreCase(sh.type)) {
                hasStdSheet = true;
                break;
            }
        }
        if (hasStdSheet && "DX".equalsIgnoreCase(master.type)) {
            return false;
        }
        for (String abbr : vd.dxAbbrs) {
            if (abbr.equals(s.version)) return true;
        }
        return false;
    }

    private void renderChecklist() {
        VersionDef vd = VERSIONS[selectedVerIdx];
        List<MasterChart> items = new ArrayList<>();
        for (Model.Song s : Model.SONGS) {
            if ("宴会場".equals(s.category)) continue;
            for (Model.Sheet sh : s.sheets) {
                if (!"MASTER".equalsIgnoreCase(sh.diff) || sh.id <= 0) continue;
                if (matchesVersion(s, sh, vd)) {
                    items.add(new MasterChart(s, sh));
                }
            }
        }

        Collections.sort(items, new Comparator<MasterChart>() {
            public int compare(MasterChart a, MasterChart b) {
                return Double.compare(b.sheet.internal, a.sheet.internal);
            }
        });

        Map<String, List<MasterChart>> grouped = new LinkedHashMap<>();
        int cntSss = 0, cntFc = 0, cntAp = 0, cntFsd = 0;
        for (MasterChart mc : items) {
            String lv = mc.sheet.level == null ? "?" : mc.sheet.level;
            List<MasterChart> g = grouped.get(lv);
            if (g == null) { g = new ArrayList<>(); grouped.put(lv, g); }
            g.add(mc);

            ProberRecord r = masterRecords.get(mc.sheet.id);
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

        for (Map.Entry<String, List<MasterChart>> entry : grouped.entrySet()) {
            List<ProgressImageExporter.TileEntry> tes = new ArrayList<>();
            List<MasterChart> list = entry.getValue();
            for (MasterChart mc : list) {
                tes.add(new ProgressImageExporter.TileEntry(mc.song, 0xFF9F51DC, masterRecords.get(mc.sheet.id)));
            }
            lastExportGroups.add(new ProgressImageExporter.TileGroup("Level " + entry.getKey(), tes));

            flatRows.add(new FlatRow("Level " + entry.getKey() + "  (" + list.size() + ")"));
            for (int i = 0; i < list.size(); i += cols) {
                MasterChart[] chunk = new MasterChart[cols];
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
                    tv = new TextView(VersionCheckActivity.this);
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
                row = new LinearLayout(VersionCheckActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_HORIZONTAL);
                row.setPadding(0, 0, 0, dp(6));
                holders = new TileHolder[cols];
                for (int c = 0; c < cols; c++) {
                    final TileHolder th = new TileHolder();
                    th.box = new FrameLayout(VersionCheckActivity.this);
                    th.box.setBackground(UiTheme.round(VersionCheckActivity.this, 0xFF9F51DC, 8, 0));
                    th.box.setPadding(dp(3), dp(3), dp(3), dp(3));

                    th.iv = new ImageView(VersionCheckActivity.this);
                    th.iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    th.box.addView(th.iv, new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                    th.mark = new ImageView(VersionCheckActivity.this);
                    th.box.addView(th.mark, new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER));

                    th.box.setOnClickListener(new View.OnClickListener() {
                        public void onClick(View v) {
                            if (th.boundChart != null) {
                                ProgressImageExporter.showTileDetailDialog(
                                        VersionCheckActivity.this, th.boundChart.song,
                                        th.boundChart.sheet.type, 3,
                                        "MASTER", th.boundChart.sheet.internal, th.boundRecord);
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
                MasterChart mc = fr.items[c];
                ProberRecord r = masterRecords.get(mc.sheet.id);
                th.boundChart = mc;
                th.boundRecord = r;
                th.box.setVisibility(View.VISIBLE);
                th.box.setClickable(true);

                if (!mc.song.id.equals(th.lastSongId)) {
                    Covers.loadInto(VersionCheckActivity.this, mc.song.id, tileSize, th.iv);
                    th.lastSongId = mc.song.id;
                }

                if (r != null) {
                    th.iv.setColorFilter(DIM_FILTER);
                    String asset = dm == 0 ? r.getRankAsset() : (dm == 1 ? r.getFcAsset() : r.getFsAsset());
                    Bitmap mb = asset != null ? Covers.loadAssetCached(VersionCheckActivity.this, asset) : null;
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
