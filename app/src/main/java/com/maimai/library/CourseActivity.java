package com.maimai.library;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 段位认定查询页（数据源：LXNS /api/v0/maimai/course/list + 本地官方 DaniPlate 素材）。
 * 支持「段位认定（初段～十段）」「真段位认定（真初段～里皆传）」「随机段位」查看课题曲、血量与判定扣血规则。
 */
public class CourseActivity extends Activity {

    private static final String URL_COURSES = "https://maimai.lxns.net/api/v0/maimai/course/list";
    private static final String[] CAT_TABS = {"段位认定", "真段位认定", "随机段位"};
    private static final String[] CAT_MATCHES = {"段位认定", "真段位认定", "随机段位认定"};
    private static final long CACHE_TTL_MS = 24L * 3600L * 1000L;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static class TrackItem {
        int rawId;
        int dfId;
        String title = "";
        String type = "";
        int difficulty = 3;
        Model.Song song;
        Model.Sheet sheet;
    }

    private static class CourseItem {
        int id;
        String name = "";
        String category = "";
        int courseRank = 0;
        int life = 0;
        int recover = 0;
        int dmgPerfect = 0, dmgGreat = 0, dmgGood = 0, dmgMiss = 0;
        final List<TrackItem> tracks = new ArrayList<>();
    }

    private UiTheme.PageShell shell;
    private ProgressBar loadingBar;
    private TextView statusTv;
    private ListView listView;
    private CourseAdapter adapter;

    private final int[] tabRef = new int[]{0};
    private final List<CourseItem> allCourses = new ArrayList<>();
    private final List<CourseItem> shownCourses = new ArrayList<>();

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
        shell = new UiTheme.PageShell(this, "段位认定查询", "初段～十段 · 真段位～里皆传 · 课题曲与血量规则");

        LinearLayout tabRow = new LinearLayout(this);
        UiTheme.buildSegmentedBar(this, tabRow, CAT_TABS, tabRef, new UiTheme.OnSegmentSelected() {
            public void onSelect(int idx) { applyTabFilter(); }
        });
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(10);
        shell.root.addView(tabRow, tlp);

        LinearLayout metaRow = new LinearLayout(this);
        metaRow.setOrientation(LinearLayout.HORIZONTAL);
        metaRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = dp(8);
        mlp.bottomMargin = dp(4);

        loadingBar = new ProgressBar(this);
        loadingBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(dp(18), dp(18));
        pblp.rightMargin = dp(6);
        metaRow.addView(loadingBar, pblp);

        statusTv = new TextView(this);
        statusTv.setText("正在加载段位列表...");
        statusTv.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        statusTv.setTextSize(12f);
        metaRow.addView(statusTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView refreshBtn = UiTheme.makeOutlinedBtn(this, "刷新");
        refreshBtn.setTextSize(11.5f);
        refreshBtn.setPadding(dp(10), dp(5), dp(10), dp(5));
        refreshBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { loadCourses(true); }
        });
        metaRow.addView(refreshBtn);
        shell.root.addView(metaRow, mlp);

        listView = new ListView(this);
        listView.setVerticalScrollBarEnabled(false);
        shell.setOnTitleDoubleTap(new Runnable() {
            public void run() { if (listView != null) listView.smoothScrollToPosition(0); }
        });
        listView.setDivider(null);
        listView.setDividerHeight(dp(8));
        listView.setClipToPadding(false);
        listView.setPadding(0, 0, 0, dp(16));
        adapter = new CourseAdapter();
        listView.setAdapter(adapter);
        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                if (pos >= 0 && pos < shownCourses.size()) {
                    showCourseDetail(shownCourses.get(pos));
                }
            }
        });
        shell.root.addView(listView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(shell.frame);
        loadCourses(false);
    }

    private void loadCourses(final boolean forceRefresh) {
        loadingBar.setVisibility(View.VISIBLE);
        statusTv.setText("正在加载段位数据...");

        new Thread(new Runnable() {
            public void run() {
                try {
                    File file = new File(getApplicationContext().getFilesDir(), "lxns_courses.json");
                    String raw = null;
                    if (!forceRefresh && file.exists()
                            && System.currentTimeMillis() - file.lastModified() < CACHE_TTL_MS) {
                        raw = readFileQuiet(file);
                    }
                    if (raw == null || raw.isEmpty()) {
                        try {
                            String fetched = httpGet(URL_COURSES);
                            if (fetched != null && fetched.length() > 50) {
                                raw = fetched;
                                writeFileQuiet(file, raw);
                            }
                        } catch (Exception netErr) {
                            if (file.exists() && file.length() > 50) {
                                raw = readFileQuiet(file);
                            }
                            if (raw == null || raw.isEmpty()) throw netErr;
                        }
                    }

                    JSONObject root = new JSONObject(raw);
                    JSONArray arr = root.optJSONArray("courses");
                    final List<CourseItem> parsed = new ArrayList<>();
                    if (arr != null) {
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject o = arr.optJSONObject(i);
                            if (o == null) continue;
                            CourseItem c = new CourseItem();
                            c.id = o.optInt("id", 0);
                            c.name = o.optString("name", "");
                            c.category = o.optString("category", "");
                            c.courseRank = o.isNull("course_rank") ? 0 : o.optInt("course_rank", 0);
                            c.life = o.optInt("life", 0);
                            c.recover = o.optInt("recover", 0);
                            JSONObject dmg = o.optJSONObject("damage");
                            if (dmg != null) {
                                c.dmgPerfect = dmg.optInt("perfect", 0);
                                c.dmgGreat = dmg.optInt("great", 0);
                                c.dmgGood = dmg.optInt("good", 0);
                                c.dmgMiss = dmg.optInt("miss", 0);
                            }
                            JSONArray songs = o.optJSONArray("songs");
                            if (songs != null) {
                                for (int k = 0; k < songs.length(); k++) {
                                    JSONObject so = songs.optJSONObject(k);
                                    if (so == null) continue;
                                    TrackItem tr = new TrackItem();
                                    tr.rawId = so.optInt("id", 0);
                                    tr.type = so.optString("type", "dx");
                                    tr.difficulty = so.optInt("difficulty", 3);
                                    tr.title = so.optString("title", "");
                                    tr.dfId = ("dx".equalsIgnoreCase(tr.type) && tr.rawId > 0 && tr.rawId < 10000)
                                            ? (10000 + tr.rawId) : tr.rawId;
                                    Model.Song ms = tr.dfId > 0 ? Model.byDfId(tr.dfId) : null;
                                    if (ms == null && tr.rawId > 0) ms = Model.byDfId(tr.rawId);
                                    if (ms == null) ms = Model.findByUnionSong(tr.dfId, tr.title);
                                    tr.song = ms;
                                    if (ms != null) {
                                        if (tr.title.isEmpty()) tr.title = ms.title;
                                        tr.sheet = matchSheet(ms, tr.type, tr.difficulty);
                                    }
                                    c.tracks.add(tr);
                                }
                            }
                            parsed.add(c);
                        }
                    }

                    MAIN.post(new Runnable() {
                        public void run() {
                            if (isFinishing() || isDestroyed()) return;
                            loadingBar.setVisibility(View.GONE);
                            allCourses.clear();
                            allCourses.addAll(parsed);
                            applyTabFilter();
                        }
                    });
                } catch (final Exception e) {
                    MAIN.post(new Runnable() {
                        public void run() {
                            if (isFinishing() || isDestroyed()) return;
                            loadingBar.setVisibility(View.GONE);
                            statusTv.setText("段位加载失败：" + (e.getMessage() == null ? "网络异常" : e.getMessage()));
                            Toast.makeText(CourseActivity.this, "加载失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                        }
                    });
                }
            }
        }).start();
    }

    private void applyTabFilter() {
        String wantCat = CAT_MATCHES[tabRef[0]];
        shownCourses.clear();
        for (CourseItem c : allCourses) {
            if (wantCat.equals(c.category)) shownCourses.add(c);
        }
        adapter.notifyDataSetChanged();
        statusTv.setText(CAT_TABS[tabRef[0]] + "共 " + shownCourses.size() + " 项（点击查看课题曲与血量规则）");
    }

    private void showCourseDetail(CourseItem c) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        // Header with DaniPlate
        LinearLayout headCard = new LinearLayout(this);
        headCard.setOrientation(LinearLayout.HORIZONTAL);
        headCard.setGravity(Gravity.CENTER_VERTICAL);
        headCard.setBackground(UiTheme.glass(this, 14));
        headCard.setPadding(dp(12), dp(10), dp(12), dp(10));

        if (c.courseRank >= 1 && c.courseRank <= 23) {
            Bitmap plateBmp = loadDaniPlate(c.courseRank);
            if (plateBmp != null) {
                ImageView iv = new ImageView(this);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                iv.setImageBitmap(plateBmp);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(116), dp(48));
                ilp.rightMargin = dp(12);
                headCard.addView(iv, ilp);
            }
        }
        LinearLayout hCol = new LinearLayout(this);
        hCol.setOrientation(LinearLayout.VERTICAL);
        TextView hName = new TextView(this);
        hName.setText(c.name);
        hName.setTextColor(UiTheme.ON_SURFACE);
        hName.setTextSize(16.5f);
        hName.setTypeface(Typeface.DEFAULT_BOLD);
        hCol.addView(hName);

        TextView hCat = new TextView(this);
        hCat.setText(c.category + (c.tracks.isEmpty() ? " · 随机课题曲 4 首" : " · 固定课题曲 " + c.tracks.size() + " 首"));
        hCat.setTextColor(UiTheme.PRIMARY);
        hCat.setTextSize(12f);
        hCat.setPadding(0, dp(2), 0, 0);
        hCol.addView(hCat);
        headCard.addView(hCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        box.addView(headCard);

        // Life & Damage Rules Card
        LinearLayout lifeCard = new LinearLayout(this);
        lifeCard.setOrientation(LinearLayout.VERTICAL);
        lifeCard.setBackground(UiTheme.round(this, UiTheme.PRIMARY_CONTAINER, 14, 0));
        lifeCard.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = dp(10);

        TextView lTitle = new TextView(this);
        lTitle.setText("血量与判定扣血规则");
        lTitle.setTextColor(UiTheme.ON_PRIMARY_CONTAINER);
        lTitle.setTextSize(13f);
        lTitle.setTypeface(Typeface.DEFAULT_BOLD);
        lifeCard.addView(lTitle);

        TextView lMain = new TextView(this);
        lMain.setText(String.format(Locale.CHINA,
                "初始血量 (LIFE)：%d    |    每曲通关回血：+%d",
                c.life, c.recover));
        lMain.setTextColor(UiTheme.ON_PRIMARY_CONTAINER);
        lMain.setTextSize(13f);
        lMain.setTypeface(Typeface.DEFAULT_BOLD);
        lMain.setPadding(0, dp(6), 0, dp(6));
        lifeCard.addView(lMain);

        FlowLayout dmgFl = new FlowLayout(this, dp(6), dp(6));
        dmgFl.addView(makeDmgPill("PERFECT " + fmtDmg(c.dmgPerfect), 0xFFFFF3C4, 0xFF6B4800));
        dmgFl.addView(makeDmgPill("GREAT " + fmtDmg(c.dmgGreat), 0xFFFCE4EC, 0xFF880E4F));
        dmgFl.addView(makeDmgPill("GOOD " + fmtDmg(c.dmgGood), 0xFFD9F7E4, 0xFF13522B));
        dmgFl.addView(makeDmgPill("MISS " + fmtDmg(c.dmgMiss), 0xFFFFE4E4, 0xFF9C1C1C));
        lifeCard.addView(dmgFl);

        TextView lNote = new TextView(this);
        lNote.setText(c.tracks.isEmpty()
                ? "说明：连续挑战 4 首系统随机抽取的对应等级曲目，第 1～3 首通过后各恢复 +" + c.recover + " 血量，血量归零即失败。"
                : "说明：连续游玩下方 4 首课题曲，第 1～3 首通关后各恢复 +" + c.recover + " 血量（不超过初始上限），血量归零即挑战失败。");
        lNote.setTextColor(UiTheme.ON_PRIMARY_CONTAINER);
        lNote.setTextSize(11.5f);
        lNote.setPadding(0, dp(6), 0, 0);
        lifeCard.addView(lNote);
        box.addView(lifeCard, llp);

        // Tracks list
        TextView trHdr = new TextView(this);
        trHdr.setText(c.tracks.isEmpty() ? "课题曲说明" : "课题曲目列表（点击可查看曲目详情）");
        trHdr.setTextColor(UiTheme.PRIMARY);
        trHdr.setTextSize(13.5f);
        trHdr.setTypeface(Typeface.DEFAULT_BOLD);
        trHdr.setPadding(0, dp(12), 0, dp(6));
        box.addView(trHdr);

        if (c.tracks.isEmpty()) {
            TextView randTv = new TextView(this);
            randTv.setText("随机段位不固定指定曲目，游玩时将根据所选难度等级（" + c.name + "）从曲库随机抽选 4 首进行挑战。");
            randTv.setTextColor(UiTheme.ON_SURFACE_VARIANT);
            randTv.setTextSize(12.5f);
            randTv.setBackground(UiTheme.glass(this, 12));
            randTv.setPadding(dp(12), dp(10), dp(12), dp(10));
            box.addView(randTv);
        } else {
            for (int i = 0; i < c.tracks.size(); i++) {
                final TrackItem tr = c.tracks.get(i);
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(UiTheme.glass(this, 14));
                row.setPadding(dp(10), dp(8), dp(10), dp(8));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.bottomMargin = dp(7);

                ImageView cov = new ImageView(this);
                cov.setScaleType(ImageView.ScaleType.CENTER_CROP);
                cov.setBackground(UiTheme.round(this, 0xFF1A1E2B, 8, 0));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(50), dp(50));
                clp.rightMargin = dp(10);
                row.addView(cov, clp);
                if (tr.song != null) {
                    Covers.loadInto(this, tr.song.id, dp(64), cov);
                } else {
                    DetailTools.loadRemoteAssetInto(this, DetailTools.URL_LXNS_ASSET + "jacket/" + tr.rawId + ".png", cov);
                }

                LinearLayout info = new LinearLayout(this);
                info.setOrientation(LinearLayout.VERTICAL);

                TextView tTitle = new TextView(this);
                tTitle.setText("TRACK " + (i + 1) + " · " + tr.title);
                tTitle.setTextColor(UiTheme.ON_SURFACE);
                tTitle.setTextSize(13.5f);
                tTitle.setTypeface(Typeface.DEFAULT_BOLD);
                tTitle.setMaxLines(2);
                tTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
                info.addView(tTitle);

                LinearLayout metaLine = new LinearLayout(this);
                metaLine.setOrientation(LinearLayout.HORIZONTAL);
                metaLine.setGravity(Gravity.CENTER_VERTICAL);
                LinearLayout.LayoutParams mlp2 = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                mlp2.topMargin = dp(4);

                String typeStr = "standard".equalsIgnoreCase(tr.type) ? "STD" : "DX";
                String diffLabel = diffName(tr.difficulty);
                String lvStr = "";
                if (tr.sheet != null) {
                    if (tr.sheet.level != null && !tr.sheet.level.isEmpty()) lvStr += " Lv." + tr.sheet.level;
                    if (tr.sheet.hasInternal) lvStr += String.format(Locale.US, " (%.1f)", tr.sheet.internal);
                }

                TextView badge = new TextView(this);
                badge.setText(typeStr + " " + diffLabel + lvStr);
                badge.setTextSize(11f);
                badge.setTypeface(Typeface.DEFAULT_BOLD);
                badge.setTextColor(0xFF10121C);
                badge.setBackground(UiTheme.round(this, diffColor(tr.difficulty), 8, 0));
                badge.setPadding(dp(8), dp(2), dp(8), dp(2));
                metaLine.addView(badge);

                if (tr.song != null && tr.song.artist != null && !tr.song.artist.isEmpty()) {
                    TextView art = new TextView(this);
                    art.setText("  " + tr.song.artist);
                    art.setTextColor(UiTheme.ON_SURFACE_VARIANT);
                    art.setTextSize(11f);
                    art.setMaxLines(1);
                    art.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    metaLine.addView(art, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                }
                info.addView(metaLine, mlp2);
                row.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                if (tr.song != null) {
                    TextView arr = new TextView(this);
                    arr.setText("›");
                    arr.setTextColor(UiTheme.PRIMARY);
                    arr.setTextSize(18f);
                    arr.setTypeface(Typeface.DEFAULT_BOLD);
                    arr.setPadding(dp(6), 0, 0, 0);
                    row.addView(arr);
                    row.setOnClickListener(new View.OnClickListener() {
                        public void onClick(View v) {
                            Intent it = new Intent(CourseActivity.this, DetailActivity.class);
                            it.putExtra("songId", tr.song.id);
                            startActivity(it);
                        }
                    });
                }
                box.addView(row, rlp);
            }
        }

        UiTheme.showGlassDialog(this, c.name + " · 段位详情", box, "关闭", null, null);
    }

    private TextView makeDmgPill(String text, int bg, int fg) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(11f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(fg);
        tv.setBackground(UiTheme.round(this, bg, 8, 0));
        tv.setPadding(dp(8), dp(4), dp(8), dp(4));
        return tv;
    }

    private static String fmtDmg(int d) {
        return d == 0 ? "0" : ("-" + d);
    }

    private Bitmap loadDaniPlate(int courseRank) {
        if (courseRank < 0 || courseRank > 23) return null;
        String path = String.format(Locale.US, "dani/UI_DNM_DaniPlate_%02d.png", courseRank);
        return Covers.loadAssetCached(this, path);
    }

    private static Model.Sheet matchSheet(Model.Song s, String rawType, int diffIdx) {
        if (s == null || s.sheets == null) return null;
        String wantDiff = diffName(diffIdx);
        boolean wantDx = !"standard".equalsIgnoreCase(rawType);
        for (Model.Sheet sh : s.sheets) {
            boolean isDx = "DX".equalsIgnoreCase(sh.type);
            if (isDx == wantDx && wantDiff.equalsIgnoreCase(sh.diff)) return sh;
        }
        for (Model.Sheet sh : s.sheets) {
            if (wantDiff.equalsIgnoreCase(sh.diff)) return sh;
        }
        return null;
    }

    private static String diffName(int di) {
        switch (di) {
            case 0: return "BASIC";
            case 1: return "ADVANCED";
            case 2: return "EXPERT";
            case 4: return "Re:MASTER";
            default: return "MASTER";
        }
    }

    private static int diffColor(int di) {
        switch (di) {
            case 0: return 0xFF6FD43D;
            case 1: return 0xFFF8B709;
            case 2: return 0xFFFF818D;
            case 4: return 0xFFEDD2F1;
            default: return 0xFF9F51DC;
        }
    }

    private static class CourseHolder {
        ImageView plate;
        TextView badgeFallback, title, life, tracks;
    }

    private class CourseAdapter extends BaseAdapter {
        public int getCount() { return shownCourses.size(); }
        public Object getItem(int pos) { return shownCourses.get(pos); }
        public long getItemId(int pos) { return pos; }

        public View getView(int pos, View convert, ViewGroup parent) {
            LinearLayout card;
            CourseHolder h;
            if (convert == null) {
                card = new LinearLayout(CourseActivity.this);
                card.setOrientation(LinearLayout.HORIZONTAL);
                card.setGravity(Gravity.CENTER_VERTICAL);
                card.setBackground(UiTheme.glass(CourseActivity.this, 16));
                card.setElevation(dp(1.5f));
                card.setPadding(dp(12), dp(10), dp(12), dp(10));

                h = new CourseHolder();
                h.plate = new ImageView(CourseActivity.this);
                h.plate.setScaleType(ImageView.ScaleType.FIT_CENTER);
                LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(96), dp(42));
                plp.rightMargin = dp(10);
                card.addView(h.plate, plp);

                h.badgeFallback = new TextView(CourseActivity.this);
                h.badgeFallback.setTextSize(11.5f);
                h.badgeFallback.setTypeface(Typeface.DEFAULT_BOLD);
                h.badgeFallback.setTextColor(UiTheme.ON_PRIMARY_CONTAINER);
                h.badgeFallback.setBackground(UiTheme.primaryContainerBg(CourseActivity.this, 10));
                h.badgeFallback.setGravity(Gravity.CENTER);
                h.badgeFallback.setPadding(dp(8), dp(6), dp(8), dp(6));
                LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(dp(96), ViewGroup.LayoutParams.WRAP_CONTENT);
                flp.rightMargin = dp(10);
                card.addView(h.badgeFallback, flp);

                LinearLayout col = new LinearLayout(CourseActivity.this);
                col.setOrientation(LinearLayout.VERTICAL);

                h.title = new TextView(CourseActivity.this);
                h.title.setTextColor(UiTheme.ON_SURFACE);
                h.title.setTextSize(15f);
                h.title.setTypeface(Typeface.DEFAULT_BOLD);
                col.addView(h.title);

                h.life = new TextView(CourseActivity.this);
                h.life.setTextColor(UiTheme.PRIMARY);
                h.life.setTextSize(11.5f);
                h.life.setTypeface(Typeface.DEFAULT_BOLD);
                h.life.setPadding(0, dp(2), 0, 0);
                col.addView(h.life);

                h.tracks = new TextView(CourseActivity.this);
                h.tracks.setTextColor(UiTheme.ON_SURFACE_VARIANT);
                h.tracks.setTextSize(11f);
                h.tracks.setMaxLines(2);
                h.tracks.setEllipsize(android.text.TextUtils.TruncateAt.END);
                h.tracks.setPadding(0, dp(2), 0, 0);
                col.addView(h.tracks);

                card.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView arrow = new TextView(CourseActivity.this);
                arrow.setText("›");
                arrow.setTextColor(UiTheme.PRIMARY);
                arrow.setTextSize(18f);
                arrow.setTypeface(Typeface.DEFAULT_BOLD);
                arrow.setPadding(dp(6), 0, 0, 0);
                card.addView(arrow);

                card.setTag(h);
            } else {
                card = (LinearLayout) convert;
                h = (CourseHolder) card.getTag();
            }

            CourseItem item = shownCourses.get(pos);
            Bitmap pb = loadDaniPlate(item.courseRank);
            if (pb != null && item.courseRank > 0) {
                h.plate.setVisibility(View.VISIBLE);
                h.plate.setImageBitmap(pb);
                h.badgeFallback.setVisibility(View.GONE);
            } else {
                h.plate.setVisibility(View.GONE);
                h.badgeFallback.setVisibility(View.VISIBLE);
                h.badgeFallback.setText(item.name.startsWith("MASTER")
                        ? ("MASTER\n" + item.name.substring(6))
                        : (item.name.startsWith("EXPERT") ? ("EXPERT\n" + item.name.substring(6)) : item.name));
            }

            h.title.setText(item.name);
            h.life.setText(String.format(Locale.CHINA,
                    "HP %d (+%d/曲) · GREAT %s / GOOD %s / MISS %s",
                    item.life, item.recover, fmtDmg(item.dmgGreat), fmtDmg(item.dmgGood), fmtDmg(item.dmgMiss)));

            if (item.tracks.isEmpty()) {
                h.tracks.setText("随机抽取 4 首对应难度等级课题曲");
            } else {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < item.tracks.size(); i++) {
                    if (i > 0) sb.append(" · ");
                    sb.append(item.tracks.get(i).title);
                }
                h.tracks.setText(sb.toString());
            }
            return card;
        }
    }

    private static String httpGet(String urlStr) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod("GET");
        conn.setRequestProperty("User-Agent", "maimai-library/" + MainActivity.VERSION_NAME);
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(15000);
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
