package com.maimai.library;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Material Design 3 Song Detail screen with expanded clickable alias chips & left accent chart cards. */
public class DetailActivity extends Activity {

    private final Map<String, ProberRecord> userRecordMap = new HashMap<>();
    private Map<Integer, List<DetailTools.ChartStat>> chartStatsMap;
    private final List<Runnable> statBinders = new ArrayList<>();

    private int dp(float v) { return UiTheme.dp(this, v); }

    private GradientDrawable round(int fill, int radius, int stroke) {
        return UiTheme.round(this, fill, radius, stroke);
    }

    private int parseColor(String c) {
        try { return Color.parseColor(c); } catch (Exception e) { return 0xFF8695B8; }
    }

    private UiTheme.PageShell shell;

    @Override public void onBackPressed() {
        if (shell != null && shell.handleBack(this)) return;
        super.onBackPressed();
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
        final Model.Song s = Model.byId(id);

        String sub = s == null ? "" : (s.category + " · " + s.version);
        shell = new UiTheme.PageShell(this, "歌曲详情", sub);

        if (s == null) {
            TextView err = new TextView(this);
            err.setText("歌曲不存在");
            err.setTextColor(UiTheme.ON_SURFACE);
            err.setPadding(dp(8), dp(24), dp(8), dp(24));
            shell.root.addView(err);
            setContentView(shell.frame);
            return;
        }

        ScrollView sv = new ScrollView(this);
        final LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, dp(10), 0, dp(28));
        sv.addView(content);
        shell.root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 1) MD3 24dp Hero Card
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.HORIZONTAL);
        hero.setBackground(UiTheme.glass(this, 24));
        hero.setElevation(dp(2));
        hero.setPadding(dp(14), dp(14), dp(14), dp(14));

        FrameLayout coverBox = new FrameLayout(this);
        coverBox.setBackground(round(0xFF0B0E16, 16, 0));
        ImageView cov = new ImageView(this);
        cov.setScaleType(ImageView.ScaleType.CENTER_CROP);
        coverBox.addView(cov, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        TextView covIni = new TextView(this);
        covIni.setGravity(Gravity.CENTER);
        covIni.setTextColor(0xFFFFFFFF);
        covIni.setTypeface(Typeface.DEFAULT_BOLD);
        covIni.setTextSize(36);
        coverBox.addView(covIni, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        covIni.setText(MainActivity.initial(s.title));
        coverBox.setBackground(round(MainActivity.coverColor(s.title), 16, 0));
        Covers.loadInto(this, s.id, dp(110), cov, covIni, null);
        hero.addView(coverBox, new LinearLayout.LayoutParams(dp(106), dp(106)));

        LinearLayout hcol = new LinearLayout(this);
        hcol.setOrientation(LinearLayout.VERTICAL);
        hcol.setPadding(dp(14), 0, 0, 0);
        hero.addView(hcol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = new TextView(this);
        title.setText(s.title);
        title.setTextColor(UiTheme.ON_SURFACE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextSize(18f);
        title.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { copyText("曲名", s.title); }
        });
        hcol.addView(title);

        TextView artist = new TextView(this);
        artist.setText(s.artist);
        artist.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        artist.setTextSize(12.5f);
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        al.topMargin = dp(4);
        hcol.addView(artist, al);

        if (s.reading != null && !s.reading.isEmpty()) {
            TextView rd = new TextView(this);
            rd.setText("读音：" + s.reading);
            rd.setTextColor(UiTheme.ON_SURFACE_VARIANT);
            rd.setTextSize(11.5f);
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rl.topMargin = dp(4);
            hcol.addView(rd, rl);
        }

        // MD3 AssistChips row for metadata (including song / arcade numeric IDs & dxdata ID)
        FlowLayout metaChips = new FlowLayout(this, dp(6), dp(6));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = dp(8);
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
            TextView idChip = makeChip(lbl, true);
            idChip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { copyText("歌曲 ID", numStr); }
            });
            metaChips.addView(idChip);
        }
        if (s.id != null && !s.id.isEmpty()) {
            TextView dxIdChip = makeChip("曲库ID " + s.id, false);
            dxIdChip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { copyText("曲库 ID", s.id); }
            });
            metaChips.addView(dxIdChip);
        }
        if (s.bpm != null) metaChips.addView(makeChip("BPM " + fmt(s.bpm), true));
        metaChips.addView(makeChip(s.version, false));
        if (s.isNew) metaChips.addView(makeChip("NEW", true));
        if (s.isLocked) metaChips.addView(makeChip("🔒 未解禁", false));
        hcol.addView(metaChips, mlp);

        content.addView(hero, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 1.5) Quick Tools bar (Bilibili Video Search + LXNS Collections)
        LinearLayout toolsRow = new LinearLayout(this);
        toolsRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams trlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trlp.topMargin = dp(10);

        TextView biliBtn = UiTheme.makeBtn(this, "▶ 跳转 B站 查看视频", true);
        biliBtn.setTextSize(12.5f);
        biliBtn.setPadding(dp(12), dp(10), dp(12), dp(10));
        biliBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { DetailTools.openBilibiliSearch(DetailActivity.this, s.title); }
        });

        TextView colBtn = UiTheme.makeOutlinedBtn(this, "查看曲目收藏品");
        colBtn.setTextSize(12.5f);
        colBtn.setPadding(dp(12), dp(10), dp(12), dp(10));
        colBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { DetailTools.showCollectionDialog(DetailActivity.this, s); }
        });

        LinearLayout.LayoutParams tbl1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f);
        LinearLayout.LayoutParams tbl2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.85f);
        tbl2.leftMargin = dp(8);
        toolsRow.addView(biliBtn, tbl1);
        toolsRow.addView(colBtn, tbl2);
        content.addView(toolsRow, trlp);

        // 2) Aliases section (directly expanded MD3 card with clickable AssistChips + ReiUnion online aliases)
        final List<String> aliases = new ArrayList<>(s.aliases);
        for (String a : s.acronyms) if (!aliases.contains(a)) aliases.add(a);

        final LinearLayout aliasCard = new LinearLayout(this);
        aliasCard.setOrientation(LinearLayout.VERTICAL);
        aliasCard.setBackground(UiTheme.glass(this, 20));
        aliasCard.setElevation(dp(2));
        aliasCard.setPadding(dp(14), dp(12), dp(14), dp(14));
        LinearLayout.LayoutParams aclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        aclp.topMargin = dp(12);

        TextView ah = new TextView(this);
        ah.setText("别名 / 搜索词（点击可复制 · 含 Union 在线补充）");
        ah.setTextColor(UiTheme.PRIMARY);
        ah.setTypeface(Typeface.DEFAULT_BOLD);
        ah.setTextSize(12.5f);
        aliasCard.addView(ah);

        final FlowLayout afl = new FlowLayout(this, dp(6), dp(6));
        LinearLayout.LayoutParams aflp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        aflp.topMargin = dp(8);
        for (final String alStr : aliases) {
            TextView chip = makeChip(alStr, true);
            chip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { copyText("别名", alStr); }
            });
            afl.addView(chip);
        }
        aliasCard.addView(afl, aflp);
        aliasCard.setVisibility(aliases.isEmpty() ? View.GONE : View.VISIBLE);
        content.addView(aliasCard, aclp);

        List<Integer> dfIds = new ArrayList<>();
        for (Model.Sheet sh : s.sheets) {
            if (sh.id > 0 && !dfIds.contains(sh.id)) dfIds.add(sh.id);
        }
        if (!dfIds.isEmpty()) {
            UnionApi.fetchAliasesForSongAsync(dfIds, new UnionApi.AliasesCallback() {
                public void onResult(List<String> online) {
                    if (isFinishing() || online == null || online.isEmpty()) return;
                    Model.addOnlineAliases(DetailActivity.this, s, online);
                    boolean added = false;
                    for (final String alStr : online) {
                        if (alStr == null || alStr.isEmpty() || aliases.contains(alStr)) continue;
                        aliases.add(alStr);
                        TextView chip = makeChip("在线 · " + alStr, false);
                        chip.setOnClickListener(new View.OnClickListener() {
                            public void onClick(View v) { copyText("别名", alStr); }
                        });
                        afl.addView(chip);
                        added = true;
                    }
                    if (added) aliasCard.setVisibility(View.VISIBLE);
                }
            });
        }

        // 3) Sheets section
        final TextView shHdr = new TextView(this);
        shHdr.setText("谱面信息（共 " + s.sheets.size() + " 个）");
        shHdr.setTextColor(UiTheme.ON_SURFACE);
        shHdr.setTypeface(Typeface.DEFAULT_BOLD);
        shHdr.setTextSize(14f);
        LinearLayout.LayoutParams shlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        shlp.topMargin = dp(16);
        shlp.bottomMargin = dp(4);
        content.addView(shHdr, shlp);

        for (Model.Sheet sh : s.sheets) {
            content.addView(sheetCard(s, sh));
        }

        setContentView(shell.frame);

        DetailTools.fetchChartStatsAsync(this, new DetailTools.ChartStatsCallback() {
            public void onReady(Map<Integer, List<DetailTools.ChartStat>> map) {
                if (isFinishing() || isDestroyed() || map == null) return;
                chartStatsMap = map;
                for (Runnable r : statBinders) r.run();
            }
        });

        if (warm == null) {
            ProberPrefs.loadCachedRecordMapAsync(this, new ProberPrefs.RecordMapCallback() {
                public void onReady(Map<String, ProberRecord> bestByChartKey) {
                    if (isFinishing() || bestByChartKey == null || bestByChartKey.isEmpty()) return;
                    userRecordMap.clear();
                    userRecordMap.putAll(bestByChartKey);
                    statBinders.clear();
                    int shIdx = content.indexOfChild(shHdr);
                    if (shIdx >= 0) {
                        while (content.getChildCount() > shIdx + 1) {
                            content.removeViewAt(content.getChildCount() - 1);
                        }
                        for (Model.Sheet sh : s.sheets) {
                            content.addView(sheetCard(s, sh));
                        }
                    }
                }
            });
        }
    }

    private TextView makeChip(String text, boolean tonal) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(11.5f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(tonal ? UiTheme.ON_SECONDARY_CONTAINER : UiTheme.ON_SURFACE_VARIANT);
        t.setBackground(UiTheme.chipBg(this, tonal));
        t.setPadding(dp(10), dp(4), dp(10), dp(4));
        return t;
    }

    private void copyText(String label, String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText(label, text));
        Toast.makeText(this, "已复制" + label + "：" + text, Toast.LENGTH_SHORT).show();
    }

    private LinearLayout sheetCard(final Model.Song song, final Model.Sheet sh) {
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.HORIZONTAL);
        outer.setBackground(UiTheme.glass(this, 18));
        outer.setElevation(dp(2));
        outer.setPadding(dp(10), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(10);
        outer.setLayoutParams(clp);

        int diffColor = parseColor(sh.color);

        // Left MD3 colored accent bar
        View bar = new View(this);
        bar.setBackground(round(diffColor, 3, 0));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(5), ViewGroup.LayoutParams.MATCH_PARENT);
        blp.rightMargin = dp(10);
        outer.addView(bar, blp);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        outer.addView(card, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Top row: difficulty pill + internal constant pill
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView diff = new TextView(this);
        String lvStr = sh.level == null ? "" : sh.level;
        diff.setText(sh.type + " " + sh.diff + (lvStr.isEmpty() ? "" : "  Lv " + lvStr));
        diff.setTextColor(0xFF10121C);
        diff.setTypeface(Typeface.DEFAULT_BOLD);
        diff.setTextSize(12f);
        diff.setPadding(dp(10), dp(4), dp(10), dp(4));
        diff.setBackground(round(diffColor, 10, 0));
        top.addView(diff);

        if (sh.special) {
            TextView sp = new TextView(this);
            sp.setText("特殊");
            sp.setTextColor(UiTheme.ON_TERTIARY_CONTAINER);
            sp.setTextSize(11f);
            sp.setTypeface(Typeface.DEFAULT_BOLD);
            sp.setBackground(round(UiTheme.TERTIARY_CONTAINER, 8, 0));
            sp.setPadding(dp(7), dp(3), dp(7), dp(3));
            LinearLayout.LayoutParams splp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            splp.leftMargin = dp(6);
            top.addView(sp, splp);
        }

        top.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

        if (sh.hasInternal) {
            TextView iv = new TextView(this);
            iv.setText("定数 " + fmt(sh.internal));
            iv.setTextColor(UiTheme.ON_PRIMARY_CONTAINER);
            iv.setTypeface(Typeface.DEFAULT_BOLD);
            iv.setTextSize(12f);
            iv.setBackground(UiTheme.primaryContainerBg(this, 10));
            iv.setPadding(dp(10), dp(4), dp(10), dp(4));
            top.addView(iv);
        }
        card.addView(top);

        card.addView(kvText("谱师", emptyDash(sh.designer)));
        card.addView(kvText("音符", sh.notes));
        String verStr = sh.version
                + (sh.date == null || sh.date.isEmpty() ? "" : "  ·  发布 " + sh.date)
                + (sh.id > 0 ? "  ·  ID " + sh.id : "");
        card.addView(kvText("版本", verStr));

        final int dIdx = diffIndexOf(sh.diff);

        // Async Diving-Fish chart_stats summary banner (fit_diff + global avg)
        final TextView statBanner = new TextView(this);
        statBanner.setTextColor(UiTheme.ON_SECONDARY_CONTAINER);
        statBanner.setTextSize(11.5f);
        statBanner.setTypeface(Typeface.DEFAULT_BOLD);
        statBanner.setBackground(UiTheme.round(this, UiTheme.SECONDARY_CONTAINER, 10, 0));
        statBanner.setPadding(dp(10), dp(5), dp(10), dp(5));
        statBanner.setVisibility(View.GONE);
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stlp.topMargin = dp(7);
        card.addView(statBanner, stlp);

        Runnable bindStat = new Runnable() {
            public void run() {
                DetailTools.ChartStat cs = findChartStat(sh, dIdx);
                if (cs == null || (!cs.hasFitDiff && cs.avg <= 0)) {
                    statBanner.setVisibility(View.GONE);
                    return;
                }
                StringBuilder sb = new StringBuilder();
                if (cs.hasFitDiff) sb.append(String.format(Locale.US, "拟合定数 %.2f", cs.fitDiff));
                if (cs.avg > 0) {
                    if (sb.length() > 0) sb.append("  ·  ");
                    sb.append(String.format(Locale.US, "全服均分 %.2f%%", cs.avg));
                }
                if (cs.cnt > 0) {
                    sb.append(String.format(Locale.US, "  ·  %.0f 人", cs.cnt));
                }
                statBanner.setText(sb.toString());
                statBanner.setVisibility(View.VISIBLE);
                final DetailTools.ChartStat fcs = cs;
                statBanner.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        DetailTools.showChartStatsDialog(DetailActivity.this, song, sh, fcs);
                    }
                });
            }
        };
        statBinders.add(bindStat);
        if (chartStatsMap != null) bindStat.run();

        ProberRecord myRec = (sh.id > 0 && dIdx >= 0) ? userRecordMap.get(sh.id + ":" + dIdx) : null;
        if (myRec != null) {
            StringBuilder sb = new StringBuilder();
            sb.append(String.format(Locale.US, "我的成绩：%.4f%%", myRec.achievements));
            String rLbl = rankLabel(myRec.rate, myRec.achievements);
            if (!rLbl.isEmpty()) sb.append(" · ").append(rLbl);
            if (myRec.fc != null && !myRec.fc.isEmpty()) sb.append(" · ").append(myRec.fc.toUpperCase(Locale.ROOT).replace("P", "+"));
            if (myRec.fs != null && !myRec.fs.isEmpty()) sb.append(" · ").append(myRec.fs.toUpperCase(Locale.ROOT).replace("P", "+"));
            if (myRec.dxScore > 0) sb.append(" · DX ").append(myRec.dxScore);
            sb.append(" · 单曲Ra ").append(myRec.computedRating());

            TextView scoreBanner = new TextView(this);
            scoreBanner.setText(sb.toString());
            scoreBanner.setTextColor(UiTheme.ON_PRIMARY_CONTAINER);
            scoreBanner.setTextSize(11.5f);
            scoreBanner.setTypeface(Typeface.DEFAULT_BOLD);
            scoreBanner.setBackground(UiTheme.primaryContainerBg(this, 10));
            scoreBanner.setPadding(dp(10), dp(6), dp(10), dp(6));
            LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sblp.topMargin = dp(7);
            card.addView(scoreBanner, sblp);
        }

        if (sh.hasInternal && sh.internal > 0) {
            int lx10 = (int) Math.round(sh.internal * 10.0);
            int[] achis = {970000, 990000, 995000, 1000000, 1005000};
            String[] tags = {"S", "SS", "SS+", "SSS", "SSS+"};
            FlowLayout raFl = new FlowLayout(this, dp(5), dp(5));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = dp(6);
            for (int i = 0; i < achis.length; i++) {
                int ra = RatingCalc.achievementToRating(lx10, achis[i]);
                TextView rc = new TextView(this);
                rc.setText(tags[i] + " → " + ra);
                rc.setTextSize(10.5f);
                rc.setTextColor(UiTheme.ON_SURFACE);
                rc.setTypeface(i == achis.length - 1 ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                rc.setPadding(dp(7), dp(2), dp(7), dp(2));
                rc.setBackground(UiTheme.chipBg(this, i >= 3));
                raFl.addView(rc);
            }
            card.addView(raFl, rlp);
        }

        if (!sh.multiver.isEmpty()) {
            TextView lbl = new TextView(this);
            lbl.setText("版本定数变化");
            lbl.setTextColor(UiTheme.ON_SURFACE_VARIANT);
            lbl.setTextSize(11.5f);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            llp.topMargin = dp(7);
            card.addView(lbl, llp);

            FlowLayout fl = new FlowLayout(this, dp(6), dp(6));
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            flp.topMargin = dp(4);
            fl.setLayoutParams(flp);
            for (String item : sh.multiver) {
                TextView t = new TextView(this);
                t.setText(item);
                t.setTextSize(11f);
                t.setTextColor(UiTheme.ON_SURFACE);
                t.setPadding(dp(8), dp(3), dp(8), dp(3));
                t.setBackground(UiTheme.chipBg(this, false));
                fl.addView(t);
            }
            card.addView(fl);
        }

        if (sh.comment != null && !sh.comment.isEmpty()) {
            TextView c = new TextView(this);
            c.setText(sh.comment);
            c.setTextColor(UiTheme.ON_SURFACE_VARIANT);
            c.setTextSize(11.5f);
            c.setTypeface(Typeface.defaultFromStyle(Typeface.ITALIC));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(5);
            card.addView(c, lp);
        }

        if (!sh.tags.isEmpty()) {
            FlowLayout tags = new FlowLayout(this, dp(6), dp(6));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = dp(7);
            tags.setLayoutParams(tlp);
            for (Model.Tag tg : sh.tags) {
                TextView t = new TextView(this);
                t.setText(tg.name);
                t.setTextColor(UiTheme.ON_SURFACE);
                t.setTextSize(11f);
                t.setPadding(dp(9), dp(3), dp(9), dp(3));
                t.setBackground(round(UiTheme.SURFACE, 8, parseColor(tg.color)));
                tags.addView(t);
            }
            card.addView(tags);
        }

        // Per-chart interactive tool pills (Loss Calculator / Rating Dist / Chart Stats / Preview)
        final int[] noteCounts = DetailTools.parseNoteCounts(sh.notes);
        if (noteCounts != null || (sh.hasInternal && sh.internal > 0) || (sh.id > 0 && dIdx >= 0)) {
            FlowLayout toolFl = new FlowLayout(this, dp(6), dp(6));
            LinearLayout.LayoutParams tflp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tflp.topMargin = dp(8);
            if (noteCounts != null) {
                TextView btnLoss = makeToolPill("容错计算");
                btnLoss.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        DetailTools.showLossCalculatorDialog(DetailActivity.this, song, sh, noteCounts);
                    }
                });
                toolFl.addView(btnLoss);
            }
            if (sh.hasInternal && sh.internal > 0) {
                TextView btnRa = makeToolPill("Rating 分布");
                btnRa.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        DetailTools.showRatingDistDialog(DetailActivity.this, song, sh);
                    }
                });
                toolFl.addView(btnRa);
            }
            if (sh.id > 0 && dIdx >= 0) {
                TextView btnStats = makeToolPill("谱面统计");
                btnStats.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        DetailTools.ChartStat cs = findChartStat(sh, dIdx);
                        if (cs != null) {
                            DetailTools.showChartStatsDialog(DetailActivity.this, song, sh, cs);
                        } else {
                            Toast.makeText(DetailActivity.this, "正在获取全服谱面统计，请稍候...", Toast.LENGTH_SHORT).show();
                            DetailTools.fetchChartStatsAsync(DetailActivity.this, new DetailTools.ChartStatsCallback() {
                                public void onReady(Map<Integer, List<DetailTools.ChartStat>> map) {
                                    if (isFinishing() || isDestroyed() || map == null) return;
                                    chartStatsMap = map;
                                    for (Runnable r : statBinders) r.run();
                                    DetailTools.ChartStat loaded = findChartStat(sh, dIdx);
                                    DetailTools.showChartStatsDialog(DetailActivity.this, song, sh, loaded);
                                }
                            });
                        }
                    }
                });
                toolFl.addView(btnStats);

                TextView btnPreview = makeToolPill("谱面预览 ↗");
                btnPreview.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        DetailTools.openChartPreview(DetailActivity.this, sh.id, dIdx);
                    }
                });
                toolFl.addView(btnPreview);
            }
            card.addView(toolFl, tflp);
        }
        return outer;
    }

    private TextView makeToolPill(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(11.5f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(UiTheme.PRIMARY);
        t.setBackground(round(UiTheme.SURFACE_HIGH, 10, UiTheme.OUTLINE_VARIANT));
        t.setPadding(dp(10), dp(5), dp(10), dp(5));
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
        t.setTextSize(12.5f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(5);
        t.setLayoutParams(lp);
        return t;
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
