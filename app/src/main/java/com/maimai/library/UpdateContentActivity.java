package com.maimai.library;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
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
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * LXNS Update Calendar powered by GET https://maimai.lxns.net/api/v0/maimai/song/list?all=true.
 * Virtualized with ListView + ViewHolder recycling and background JSON parsing so tab/scene switching never stutters.
 */
public class UpdateContentActivity extends Activity {

    private static final String URL_LXNS_SONGS = "https://maimai.lxns.net/api/v0/maimai/song/list?all=true";
    private static final String CACHE_FILE = "cache_lxns_song_list.json";

    private static final int[] DIFF_BG = {0xFFE7F5E8, 0xFFFFF4DC, 0xFFFEE5EA, 0xFFF2E6FA, 0xFFF6EBFF};
    private static final int[] DIFF_FG = {0xFF1F6E32, 0xFF9A5B00, 0xFFAF1D3B, 0xFF6B219B, 0xFF7D3C98};
    private static final String[] DIFF_SHORT = {"BAS", "ADV", "EXP", "MAS", "Re:MAS"};

    private static final LruCache<Integer, Bitmap> REMOTE_COVERS = new LruCache<>(64);
    private static final Map<ImageView, Integer> REMOTE_TARGETS =
            Collections.synchronizedMap(new WeakHashMap<ImageView, Integer>());
    private static final ExecutorService IO_EXEC = Executors.newSingleThreadExecutor();
    private static final ExecutorService COVER_EXEC = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static class ChartBrief {
        String type = "";
        int diffIdx;
        String level = "";
        double levelValue;
        String designer = "";
        String versionName = "";
    }

    private static class CalendarEntry {
        String date = "";
        int songId;
        String title = "";
        String artist = "";
        String genre = "";
        int bpm;
        String versionName = "";
        boolean locked;
        boolean isChartAddition;
        String addBadge = "";
        String searchHay = "";
        final List<ChartBrief> charts = new ArrayList<>();
    }

    private static class DateSection {
        final String date;
        final List<CalendarEntry> entries = new ArrayList<>();
        DateSection(String date) { this.date = date; }
    }

    private static class RowItem {
        static final int TYPE_HEADER = 0;
        static final int TYPE_ENTRY = 1;
        static final int TYPE_MORE = 2;
        static final int TYPE_EMPTY = 3;

        final int type;
        final String text;
        final CalendarEntry entry;

        RowItem(int type, String text, CalendarEntry entry) {
            this.type = type;
            this.text = text;
            this.entry = entry;
        }
    }

    private static class EntryHolder {
        ImageView cover;
        TextView titleTv, artistTv, metaTv;
        FlowLayout chartsFl;
    }

    private UiTheme.PageShell shell;
    private TextView versionTitle, versionSub, refreshBtn;
    private ProgressBar loadingBar;
    private ListView listView;
    private CalendarAdapter adapter;
    private EditText searchBox;
    private int currentTab = 0; // 0=最新日历, 1=未来预告, 2=全部日期
    private int maxDateSections = 18;

    private final List<DateSection> allSections = new ArrayList<>();
    private final List<RowItem> flatRows = new ArrayList<>();
    private String searchQuery = "";
    private int totalSongCount = 0;
    private int totalShownDates = 0;
    private int totalMatchedDates = 0;

    private final Runnable debouncedRender = new Runnable() {
        public void run() { rebuildFlatRows(false); }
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

    @Override protected void onDestroy() {
        MAIN.removeCallbacks(debouncedRender);
        super.onDestroy();
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Model.ensureLoaded(this);

        shell = new UiTheme.PageShell(this, "更新日历", "LXNS 新曲与追加谱面配信时间轴");

        // Header card
        LinearLayout headerCard = new LinearLayout(this);
        headerCard.setOrientation(LinearLayout.HORIZONTAL);
        headerCard.setGravity(Gravity.CENTER_VERTICAL);
        headerCard.setBackground(UiTheme.round(this, UiTheme.SURFACE_HIGH, 18, UiTheme.OUTLINE_VARIANT));
        headerCard.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = dp(10);

        LinearLayout vCol = new LinearLayout(this);
        vCol.setOrientation(LinearLayout.VERTICAL);
        versionTitle = new TextView(this);
        versionTitle.setText("正在读取 LXNS 更新日历...");
        versionTitle.setTextColor(UiTheme.ON_SURFACE);
        versionTitle.setTextSize(15f);
        versionTitle.setTypeface(Typeface.DEFAULT_BOLD);
        vCol.addView(versionTitle);

        versionSub = new TextView(this);
        versionSub.setText("数据源: maimai.lxns.net/api/v0/maimai/song/list");
        versionSub.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        versionSub.setTextSize(11.5f);
        versionSub.setPadding(0, dp(2), 0, 0);
        vCol.addView(versionSub);

        refreshBtn = UiTheme.makeBtn(this, "刷新日历", true);
        headerCard.addView(vCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.leftMargin = dp(8);
        headerCard.addView(refreshBtn, rlp);
        shell.root.addView(headerCard, hlp);

        // Segmented tabs
        LinearLayout tabsRow = new LinearLayout(this);
        final int[] tabRef = new int[]{0};
        UiTheme.buildSegmentedBar(this, tabsRow,
                new String[]{"最新日历", "未来预告", "全部日期"},
                tabRef, new UiTheme.OnSegmentSelected() {
                    public void onSelect(int index) {
                        currentTab = index;
                        maxDateSections = (index == 2) ? 35 : 18;
                        rebuildFlatRows(true);
                    }
                });
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(10);
        shell.root.addView(tabsRow, tlp);

        // Search input
        searchBox = new EditText(this);
        searchBox.setHint("搜索歌名 / 曲师 / ID / 日期 (如 2026-12)");
        searchBox.setHintTextColor(UiTheme.ON_SURFACE_VARIANT);
        searchBox.setTextColor(UiTheme.ON_SURFACE);
        searchBox.setTextSize(13f);
        searchBox.setSingleLine(true);
        searchBox.setPadding(dp(12), dp(8), dp(12), dp(8));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(8);
        shell.root.addView(UiTheme.wrapOutlinedField(this, "搜索日历", searchBox), slp);

        loadingBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        loadingBar.setIndeterminate(true);
        shell.root.addView(loadingBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(5)));

        // Virtualized ListView (recycles visible rows cleanly without freezing UI or DynamicBgView)
        listView = new ListView(this);
        listView.setVerticalScrollBarEnabled(false);
        shell.setOnTitleDoubleTap(new Runnable() {
            public void run() { if (listView != null) listView.smoothScrollToPosition(0); }
        });
        listView.setDivider(null);
        listView.setDividerHeight(dp(7));
        listView.setClipToPadding(false);
        listView.setPadding(0, dp(4), 0, dp(24));
        adapter = new CalendarAdapter();
        listView.setAdapter(adapter);
        shell.root.addView(listView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(shell.frame);

        refreshBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { fetchRemote(true); }
        });

        searchBox.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable s) {
                searchQuery = s == null ? "" : s.toString().trim().toLowerCase(Locale.ROOT);
                MAIN.removeCallbacks(debouncedRender);
                MAIN.postDelayed(debouncedRender, 90);
            }
        });

        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View view, int pos, long id) {
                RowItem item = adapter.getItem(pos);
                if (item == null) return;
                if (item.type == RowItem.TYPE_MORE) {
                    maxDateSections += 25;
                    rebuildFlatRows(false);
                } else if (item.type == RowItem.TYPE_ENTRY && item.entry != null) {
                    onEntryClicked(item.entry);
                }
            }
        });

        loadCachedAsyncThenFetch();
    }

    private void loadCachedAsyncThenFetch() {
        IO_EXEC.execute(new Runnable() {
            public void run() {
                try {
                    String raw = readCacheFile(CACHE_FILE);
                    if (!raw.isEmpty()) {
                        final int[] countOut = new int[1];
                        final List<DateSection> parsed = buildSectionsFromJson(raw, countOut);
                        MAIN.post(new Runnable() {
                            public void run() {
                                if (isFinishing()) return;
                                totalSongCount = countOut[0];
                                allSections.clear();
                                allSections.addAll(parsed);
                                updateHeaderSummary();
                                rebuildFlatRows(true);
                            }
                        });
                    }
                } catch (Exception ignore) {}
                fetchRemoteSync(false);
            }
        });
    }

    private void fetchRemote(final boolean showToast) {
        loadingBar.setVisibility(View.VISIBLE);
        refreshBtn.setEnabled(false);
        IO_EXEC.execute(new Runnable() {
            public void run() {
                fetchRemoteSync(showToast);
            }
        });
    }

    private void fetchRemoteSync(final boolean showToast) {
        String err = null;
        try {
            String raw = httpGet(URL_LXNS_SONGS);
            final int[] countOut = new int[1];
            final List<DateSection> parsed = buildSectionsFromJson(raw, countOut);
            writeCacheFile(CACHE_FILE, raw);
            MAIN.post(new Runnable() {
                public void run() {
                    if (isFinishing()) return;
                    totalSongCount = countOut[0];
                    allSections.clear();
                    allSections.addAll(parsed);
                    loadingBar.setVisibility(View.GONE);
                    refreshBtn.setEnabled(true);
                    updateHeaderSummary();
                    rebuildFlatRows(false);
                    if (showToast) {
                        Toast.makeText(UpdateContentActivity.this, "更新日历已同步", Toast.LENGTH_SHORT).show();
                    }
                }
            });
            return;
        } catch (Exception e) {
            err = e.getMessage();
        }

        final String finalErr = err;
        MAIN.post(new Runnable() {
            public void run() {
                if (isFinishing()) return;
                loadingBar.setVisibility(View.GONE);
                refreshBtn.setEnabled(true);
                if (allSections.isEmpty()) {
                    versionTitle.setText("读取失败");
                    flatRows.clear();
                    flatRows.add(new RowItem(RowItem.TYPE_EMPTY, "获取 LXNS 更新日历失败：" + finalErr, null));
                    adapter.notifyDataSetChanged();
                }
                if (showToast || allSections.isEmpty()) {
                    Toast.makeText(UpdateContentActivity.this,
                            "获取失败: " + finalErr, Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    private List<DateSection> buildSectionsFromJson(String raw, int[] countOut) throws Exception {
        JSONObject root = new JSONObject(raw);
        Map<Integer, String> localVerNames = new HashMap<>();
        JSONArray verArr = root.optJSONArray("versions");
        if (verArr != null) {
            for (int i = 0; i < verArr.length(); i++) {
                JSONObject v = verArr.optJSONObject(i);
                if (v != null) {
                    localVerNames.put(v.optInt("version", 0), v.optString("title", ""));
                }
            }
        }

        JSONArray songs = root.optJSONArray("songs");
        if (songs == null || songs.length() == 0) throw new Exception("曲目列表为空");
        countOut[0] = songs.length();

        Map<String, DateSection> byDate = new HashMap<>();

        for (int i = 0; i < songs.length(); i++) {
            JSONObject s = songs.optJSONObject(i);
            if (s == null || s.optBoolean("disabled", false)) continue;

            int id = s.optInt("id", 0);
            String title = s.optString("title", "");
            String artist = s.optString("artist", "");
            String genre = s.optString("genre", "");
            int bpm = s.optInt("bpm", 0);
            int verCode = s.optInt("version", 0);
            String verTitle = localVerNames.containsKey(verCode) ? localVerNames.get(verCode) : ("Ver." + verCode);
            boolean locked = s.optBoolean("locked", false);
            String songDate = optStr(s, "release_date");

            JSONObject diffs = s.optJSONObject("difficulties");
            List<ChartBrief> initialCharts = new ArrayList<>();
            Map<String, List<ChartBrief>> laterByDate = new LinkedHashMap<>();

            if (diffs != null) {
                for (String key : new String[]{"standard", "dx", "utage"}) {
                    JSONArray arr = diffs.optJSONArray(key);
                    if (arr == null) continue;
                    String tLabel = "dx".equals(key) ? "DX" : ("standard".equals(key) ? "STD" : "宴");
                    for (int k = 0; k < arr.length(); k++) {
                        JSONObject ch = arr.optJSONObject(k);
                        if (ch == null) continue;
                        ChartBrief cb = new ChartBrief();
                        cb.type = tLabel;
                        cb.diffIdx = ch.optInt("difficulty", 3);
                        cb.level = optStr(ch, "level");
                        cb.levelValue = ch.optDouble("level_value", 0);
                        cb.designer = optStr(ch, "note_designer");
                        int cVer = ch.optInt("version", verCode);
                        cb.versionName = localVerNames.containsKey(cVer) ? localVerNames.get(cVer) : verTitle;

                        String cDate = optStr(ch, "release_date");
                        if (!cDate.isEmpty() && !songDate.isEmpty() && cDate.compareTo(songDate) > 0) {
                            List<ChartBrief> bucket = laterByDate.get(cDate);
                            if (bucket == null) { bucket = new ArrayList<>(); laterByDate.put(cDate, bucket); }
                            bucket.add(cb);
                        } else {
                            initialCharts.add(cb);
                            if (songDate.isEmpty() && !cDate.isEmpty()) songDate = cDate;
                        }
                    }
                }
            }

            if (!songDate.isEmpty()) {
                CalendarEntry main = new CalendarEntry();
                main.date = songDate;
                main.songId = id;
                main.title = title;
                main.artist = artist;
                main.genre = genre;
                main.bpm = bpm;
                main.versionName = verTitle;
                main.locked = locked;
                main.isChartAddition = false;
                main.charts.addAll(initialCharts);
                main.searchHay = (songDate + " " + title + " " + artist + " " + genre
                        + " " + verTitle + " " + id).toLowerCase(Locale.ROOT);
                DateSection sec = byDate.get(songDate);
                if (sec == null) { sec = new DateSection(songDate); byDate.put(songDate, sec); }
                sec.entries.add(main);
            }

            for (Map.Entry<String, List<ChartBrief>> en : laterByDate.entrySet()) {
                String ld = en.getKey();
                List<ChartBrief> added = en.getValue();
                if (added.isEmpty()) continue;
                CalendarEntry ce = new CalendarEntry();
                ce.date = ld;
                ce.songId = id;
                ce.title = title;
                ce.artist = artist;
                ce.genre = genre;
                ce.bpm = bpm;
                ChartBrief first = added.get(0);
                ce.versionName = !first.versionName.isEmpty() ? first.versionName : verTitle;
                ce.locked = locked;
                ce.isChartAddition = true;
                ce.addBadge = (added.size() == 1 && first.diffIdx == 4)
                        ? ("追加 " + first.type + " Re:MAS")
                        : ("追加 " + first.type + " 谱面");
                ce.charts.addAll(added);
                ce.searchHay = (ld + " " + title + " " + artist + " " + genre
                        + " " + ce.versionName + " " + id + " " + ce.addBadge).toLowerCase(Locale.ROOT);
                DateSection sec = byDate.get(ld);
                if (sec == null) { sec = new DateSection(ld); byDate.put(ld, sec); }
                sec.entries.add(ce);
            }
        }

        List<DateSection> list = new ArrayList<>(byDate.values());
        Collections.sort(list, new Comparator<DateSection>() {
            public int compare(DateSection a, DateSection b) {
                return b.date.compareTo(a.date);
            }
        });
        return list;
    }

    private void updateHeaderSummary() {
        if (allSections.isEmpty()) {
            versionTitle.setText("暂无日历缓存");
            versionSub.setText("点击右侧按钮联网获取 LXNS 更新日历");
            return;
        }
        String newest = allSections.get(0).date;
        int newestCnt = allSections.get(0).entries.size();
        versionTitle.setText("最新配信 " + newest + "（" + newestCnt + " 项）");
        versionSub.setText("收录 " + totalSongCount + " 首 · " + allSections.size() + " 个更新日 · 来源 LXNS");
    }

    private void rebuildFlatRows(boolean resetScroll) {
        flatRows.clear();
        if (allSections.isEmpty()) {
            flatRows.add(new RowItem(RowItem.TYPE_EMPTY, "尚未加载更新日历数据", null));
            adapter.notifyDataSetChanged();
            return;
        }

        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        List<DateSection> matched = new ArrayList<>();

        for (DateSection sec : allSections) {
            if (currentTab == 1 && sec.date.compareTo(today) <= 0) continue;
            if (searchQuery.isEmpty()) {
                if (!sec.entries.isEmpty()) matched.add(sec);
            } else {
                DateSection copy = new DateSection(sec.date);
                for (CalendarEntry e : sec.entries) {
                    if (e.searchHay.contains(searchQuery)) copy.entries.add(e);
                }
                if (!copy.entries.isEmpty()) matched.add(copy);
            }
        }

        if (matched.isEmpty()) {
            flatRows.add(new RowItem(RowItem.TYPE_EMPTY,
                    currentTab == 1 ? "近期暂无尚未实装的未来预告曲目" : "无匹配日历条目", null));
            adapter.notifyDataSetChanged();
            return;
        }

        totalMatchedDates = matched.size();
        totalShownDates = searchQuery.isEmpty()
                ? Math.min(matched.size(), maxDateSections)
                : Math.min(matched.size(), 40);

        for (int i = 0; i < totalShownDates; i++) {
            DateSection sec = matched.get(i);
            String tag = sec.date.compareTo(today) > 0 ? "（即将上线）" : (sec.date.equals(today) ? "（今日更新）" : "");
            flatRows.add(new RowItem(RowItem.TYPE_HEADER,
                    "📅 " + sec.date + tag + "  ·  " + sec.entries.size() + " 项", null));
            for (CalendarEntry e : sec.entries) {
                flatRows.add(new RowItem(RowItem.TYPE_ENTRY, null, e));
            }
        }

        if (searchQuery.isEmpty() && totalShownDates < totalMatchedDates) {
            flatRows.add(new RowItem(RowItem.TYPE_MORE,
                    "加载更早更新日期（已显示 " + totalShownDates + " / " + totalMatchedDates + " 天）", null));
        }

        adapter.notifyDataSetChanged();
        if (resetScroll && !flatRows.isEmpty()) {
            listView.setSelection(0);
        }
    }

    private void onEntryClicked(CalendarEntry e) {
        Model.Song local = Model.findByUnionSong(e.songId, e.title);
        if (local != null) {
            Intent it = new Intent(this, DetailActivity.class);
            it.putExtra("songId", local.id);
            startActivity(it);
        } else {
            StringBuilder info = new StringBuilder();
            info.append("曲名：").append(e.title)
                    .append("\n曲师：").append(e.artist)
                    .append("\n配信日期：").append(e.date)
                    .append("\n版本：").append(e.versionName)
                    .append(" · ID ").append(e.songId);
            if (!e.charts.isEmpty()) {
                info.append("\n\n谱面与谱师：");
                for (ChartBrief cb : e.charts) {
                    int idx = Math.max(0, Math.min(4, cb.diffIdx));
                    info.append("\n• ").append(cb.type).append(" ").append(DIFF_SHORT[idx])
                            .append(" ").append(cb.levelValue > 0 ? cb.levelValue : cb.level);
                    if (!cb.designer.isEmpty() && !"-".equals(cb.designer)) {
                        info.append("  (").append(cb.designer).append(")");
                    }
                }
            }
            UiTheme.showGlassMessage(this, "曲目详情（尚未收录本地库）", info.toString(), "知道了");
        }
    }

    private class CalendarAdapter extends BaseAdapter {
        public int getCount() { return flatRows.size(); }
        public RowItem getItem(int pos) {
            return (pos >= 0 && pos < flatRows.size()) ? flatRows.get(pos) : null;
        }
        public long getItemId(int pos) { return pos; }
        public int getViewTypeCount() { return 4; }
        public int getItemViewType(int pos) {
            RowItem r = getItem(pos);
            return r != null ? r.type : RowItem.TYPE_EMPTY;
        }

        public View getView(int pos, View convert, ViewGroup parent) {
            RowItem item = getItem(pos);
            if (item == null) return new View(UpdateContentActivity.this);

            if (item.type == RowItem.TYPE_HEADER) {
                TextView tv = (convert instanceof TextView) ? (TextView) convert : new TextView(UpdateContentActivity.this);
                tv.setText(item.text);
                tv.setTextColor(UiTheme.PRIMARY);
                tv.setTextSize(13f);
                tv.setTypeface(Typeface.DEFAULT_BOLD);
                tv.setPadding(dp(4), dp(10), dp(4), dp(2));
                return tv;
            }
            if (item.type == RowItem.TYPE_MORE) {
                TextView btn = (convert instanceof TextView) ? (TextView) convert : UiTheme.makeOutlinedBtn(UpdateContentActivity.this, item.text);
                btn.setText(item.text);
                btn.setTextSize(12.5f);
                return btn;
            }
            if (item.type == RowItem.TYPE_EMPTY) {
                TextView tv = (convert instanceof TextView) ? (TextView) convert : new TextView(UpdateContentActivity.this);
                tv.setText(item.text);
                tv.setTextColor(UiTheme.ON_SURFACE_VARIANT);
                tv.setTextSize(13f);
                tv.setGravity(Gravity.CENTER);
                tv.setPadding(dp(16), dp(28), dp(16), dp(28));
                return tv;
            }

            LinearLayout card;
            EntryHolder h;
            if (convert == null || !(convert.getTag() instanceof EntryHolder)) {
                card = new LinearLayout(UpdateContentActivity.this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackground(UiTheme.glass(UpdateContentActivity.this, 16));
                card.setPadding(dp(12), dp(11), dp(12), dp(11));

                LinearLayout topRow = new LinearLayout(UpdateContentActivity.this);
                topRow.setOrientation(LinearLayout.HORIZONTAL);
                topRow.setGravity(Gravity.CENTER_VERTICAL);

                h = new EntryHolder();
                h.cover = new ImageView(UpdateContentActivity.this);
                h.cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
                h.cover.setBackground(UiTheme.round(UpdateContentActivity.this, UiTheme.SURFACE_HIGH, 10, 0));
                topRow.addView(h.cover, new LinearLayout.LayoutParams(dp(58), dp(58)));

                LinearLayout meta = new LinearLayout(UpdateContentActivity.this);
                meta.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                mlp.leftMargin = dp(10);

                h.titleTv = new TextView(UpdateContentActivity.this);
                h.titleTv.setTextColor(UiTheme.ON_SURFACE);
                h.titleTv.setTextSize(14.5f);
                h.titleTv.setTypeface(Typeface.DEFAULT_BOLD);
                h.titleTv.setMaxLines(2);
                meta.addView(h.titleTv);

                h.artistTv = new TextView(UpdateContentActivity.this);
                h.artistTv.setTextColor(UiTheme.ON_SURFACE_VARIANT);
                h.artistTv.setTextSize(11.5f);
                h.artistTv.setMaxLines(1);
                meta.addView(h.artistTv);

                h.metaTv = new TextView(UpdateContentActivity.this);
                h.metaTv.setTextSize(11f);
                h.metaTv.setMaxLines(2);
                h.metaTv.setPadding(0, dp(2), 0, 0);
                meta.addView(h.metaTv);

                topRow.addView(meta, mlp);
                card.addView(topRow);

                h.chartsFl = new FlowLayout(UpdateContentActivity.this, dp(5), dp(5));
                LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                flp.topMargin = dp(8);
                card.addView(h.chartsFl, flp);

                card.setTag(h);
            } else {
                card = (LinearLayout) convert;
                h = (EntryHolder) card.getTag();
            }

            CalendarEntry e = item.entry;
            h.titleTv.setText(e.title + (e.locked ? " 🔒" : ""));
            h.artistTv.setText(e.artist + (e.bpm > 0 ? "  ·  BPM " + e.bpm : ""));
            h.metaTv.setText("ID " + e.songId + "  ·  " + e.genre + "  ·  " + e.versionName
                    + (e.isChartAddition ? "  [" + e.addBadge + "]" : ""));
            h.metaTv.setTextColor(e.isChartAddition
                    ? (UiTheme.isCurrentlyDark() ? 0xFFF472B6 : 0xFFB83B5E)
                    : UiTheme.PRIMARY);
            h.metaTv.setTypeface(e.isChartAddition ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);

            loadLxnsCover(e.songId, e.charts, e.title, h.cover);

            h.chartsFl.removeAllViews();
            if (e.charts.isEmpty()) {
                h.chartsFl.setVisibility(View.GONE);
            } else {
                h.chartsFl.setVisibility(View.VISIBLE);
                for (ChartBrief cb : e.charts) {
                    int idx = Math.max(0, Math.min(4, cb.diffIdx));
                    TextView pill = new TextView(UpdateContentActivity.this);
                    String valStr = cb.levelValue > 0 ? String.valueOf(cb.levelValue) : cb.level;
                    pill.setText((cb.type.isEmpty() ? "" : cb.type + " ") + DIFF_SHORT[idx] + " " + valStr);
                    pill.setTextSize(11f);
                    pill.setTypeface(Typeface.DEFAULT_BOLD);
                    pill.setTextColor(DIFF_FG[idx]);
                    pill.setBackground(UiTheme.round(UpdateContentActivity.this, DIFF_BG[idx], 8, 0));
                    pill.setPadding(dp(7), dp(3), dp(7), dp(3));
                    h.chartsFl.addView(pill);
                }
            }
            return card;
        }
    }

    private void loadLxnsCover(final int songId, List<ChartBrief> charts, String title, final ImageView iv) {
        Model.Song local = Model.findByUnionSong(songId, title);
        if (local != null) {
            REMOTE_TARGETS.remove(iv);
            Covers.loadInto(this, local.id, dp(58), iv);
            return;
        }
        Covers.loadInto(this, null, dp(58), iv);
        REMOTE_TARGETS.put(iv, songId);

        Bitmap cached = REMOTE_COVERS.get(songId);
        if (cached != null) {
            iv.setImageBitmap(cached);
            return;
        }
        final int dfId = (songId > 0 && songId < 10000 && !charts.isEmpty() && "DX".equals(charts.get(0).type))
                ? (songId + 10000) : songId;
        iv.setImageDrawable(null);
        final File jacketDir = new File(getCacheDir(), "lxns_jackets");
        COVER_EXEC.execute(new Runnable() {
            public void run() {
                if (!Integer.valueOf(songId).equals(REMOTE_TARGETS.get(iv))) return;
                final Bitmap finalBmp = fetchCoverBitmap(jacketDir, songId, dfId);
                if (finalBmp != null) {
                    REMOTE_COVERS.put(songId, finalBmp);
                    MAIN.post(new Runnable() {
                        public void run() {
                            if (Integer.valueOf(songId).equals(REMOTE_TARGETS.get(iv))) {
                                iv.setImageBitmap(finalBmp);
                            }
                        }
                    });
                }
            }
        });
    }

    private static Bitmap fetchCoverBitmap(File jacketDir, int lxId, int dfId) {
        if (lxId <= 0) return null;
        int jacketId = lxId >= 100000 ? lxId : (lxId % 10000);
        File diskFile = new File(jacketDir, jacketId + ".png");
        if (diskFile.exists() && diskFile.length() > 100) {
            try {
                Bitmap cached = BitmapFactory.decodeFile(diskFile.getAbsolutePath());
                if (cached != null) return cached;
            } catch (Exception ignore) {}
        }
        String[] urls = {
                String.format(Locale.US, "https://assets2.lxns.net/maimai/jacket/%d.png", jacketId),
                String.format(Locale.US, "https://www.diving-fish.com/covers/%05d.png", dfId)
        };
        for (String u : urls) {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(u).openConnection();
                conn.setRequestProperty("User-Agent", "maimai-library/1.2.1");
                conn.setConnectTimeout(6000);
                conn.setReadTimeout(8000);
                if (conn.getResponseCode() != 200) continue;
                try (InputStream is = conn.getInputStream();
                     ByteArrayOutputStream bo = new ByteArrayOutputStream(16384)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
                    byte[] raw = bo.toByteArray();
                    Bitmap b = BitmapFactory.decodeByteArray(raw, 0, raw.length);
                    if (b != null) {
                        if (!jacketDir.exists()) jacketDir.mkdirs();
                        try (FileOutputStream fos = new FileOutputStream(diskFile)) {
                            fos.write(raw);
                        } catch (Exception ignore) {}
                        return b;
                    }
                }
            } catch (Exception ignore) {
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        return null;
    }

    private static String optStr(JSONObject o, String k) {
        if (o == null || o.isNull(k)) return "";
        String v = o.optString(k, "").trim();
        return "null".equals(v) ? "" : v;
    }

    private String httpGet(String urlStr) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod("GET");
        conn.setRequestProperty("User-Agent", "maimai-library/1.2.1 (LXNS-Calendar)");
        conn.setConnectTimeout(12000);
        conn.setReadTimeout(20000);
        try {
            int code = conn.getResponseCode();
            InputStream is = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream(32768);
            byte[] buf = new byte[8192];
            int n;
            while (is != null && (n = is.read(buf)) > 0) bo.write(buf, 0, n);
            if (code >= 400) throw new Exception("HTTP " + code);
            return bo.toString("UTF-8");
        } finally {
            conn.disconnect();
        }
    }

    private void writeCacheFile(String name, String data) {
        if (data == null) return;
        try (FileOutputStream fos = new FileOutputStream(new File(getFilesDir(), name))) {
            fos.write(data.getBytes("UTF-8"));
        } catch (Exception ignore) {}
    }

    private String readCacheFile(String name) {
        File f = new File(getFilesDir(), name);
        if (!f.exists()) return "";
        try (FileInputStream fis = new FileInputStream(f); ByteArrayOutputStream bo = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = fis.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toString("UTF-8");
        } catch (Exception e) {
            return "";
        }
    }
}
