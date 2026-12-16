package com.maimai.library;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * Nearby/city arcade finder & favorites powered by ReiUnion FindMaimai API (/api/v0/site/...).
 */
public class ArcadeActivity extends Activity {

    private static final String BASE = "https://union.godserver.cn";
    private static final String PREF_FAV = "arcade_favorites";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static class SiteItem {
        String id = "";
        String placeName = "";
        String regionName = "";
        String cityName = "";
        String detailName = "";
        int totalCabs = 0;
        int onlineCabs = 0;
    }

    private UiTheme.PageShell shell;
    private EditText queryEt;
    private ProgressBar loadingBar;
    private TextView statusTv;
    private ListView listView;
    private SiteAdapter adapter;

    private final int[] tabRef = new int[]{0}; // 0=搜索, 1=收藏
    private int searchFieldMode = 0; // 0=cityName, 1=name, 2=regionName
    private final List<SiteItem> searchResults = new ArrayList<>();
    private final List<SiteItem> favResults = new ArrayList<>();

    private int dp(float v) { return UiTheme.dp(this, v); }

    @Override public void onBackPressed() {
        if (shell != null && shell.handleBack(this)) return;
        super.onBackPressed();
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        shell = new UiTheme.PageShell(this, "机厅查询 / 收藏", "FindMaimai 全国舞萌机厅");

        // Segmented tabs: 搜索机厅 | 我的收藏
        LinearLayout tabRow = new LinearLayout(this);
        UiTheme.buildSegmentedBar(this, tabRow, new String[]{"搜索机厅", "我的收藏"}, tabRef,
                new UiTheme.OnSegmentSelected() {
                    public void onSelect(int idx) { refreshViewList(); }
                });
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(10);
        shell.root.addView(tabRow, tlp);

        // Search input + mode selector + search button
        LinearLayout searchCard = new LinearLayout(this);
        searchCard.setOrientation(LinearLayout.VERTICAL);
        searchCard.setBackground(UiTheme.glass(this, 18));
        searchCard.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams sclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sclp.topMargin = dp(8);

        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);

        queryEt = new EditText(this);
        queryEt.setHint("输入城市 / 店名 / 省份（如 上海）");
        queryEt.setHintTextColor(UiTheme.ON_SURFACE_VARIANT);
        queryEt.setTextColor(UiTheme.ON_SURFACE);
        queryEt.setTextSize(13.5f);
        queryEt.setSingleLine(true);
        queryEt.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        inputRow.addView(UiTheme.wrapOutlinedField(this, "关键词", queryEt),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView searchBtn = UiTheme.makeBtn(this, "查询", true);
        searchBtn.setPadding(dp(16), dp(11), dp(16), dp(11));
        LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sblp.leftMargin = dp(8);
        inputRow.addView(searchBtn, sblp);
        searchCard.addView(inputRow);

        // Mode chips (按城市 / 按店名 / 按省份)
        final LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams mrlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mrlp.topMargin = dp(8);
        rebuildModeChips(modeRow);
        searchCard.addView(modeRow, mrlp);

        // Hot city quick chips
        FlowLayout hotCities = new FlowLayout(this, dp(6), dp(5));
        LinearLayout.LayoutParams hclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hclp.topMargin = dp(8);
        String[] cities = {"上海", "北京", "广州", "深圳", "杭州", "成都", "武汉", "南京"};
        for (final String city : cities) {
            TextView chip = new TextView(this);
            chip.setText(city);
            chip.setTextSize(11.5f);
            chip.setTextColor(UiTheme.ON_SECONDARY_CONTAINER);
            chip.setBackground(UiTheme.chipBg(this, false));
            chip.setPadding(dp(10), dp(4), dp(10), dp(4));
            chip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    searchFieldMode = 0;
                    rebuildModeChips(modeRow);
                    queryEt.setText(city);
                    doQuery();
                }
            });
            hotCities.addView(chip);
        }
        searchCard.addView(hotCities, hclp);
        shell.root.addView(searchCard, sclp);

        statusTv = new TextView(this);
        statusTv.setText("请选择快捷城市或输入店名/城市查询");
        statusTv.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        statusTv.setTextSize(12f);
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stlp.topMargin = dp(6);
        shell.root.addView(statusTv, stlp);

        loadingBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        loadingBar.setIndeterminate(true);
        loadingBar.setVisibility(View.GONE);
        shell.root.addView(loadingBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(5)));

        listView = new ListView(this);
        listView.setDivider(null);
        listView.setDividerHeight(dp(8));
        listView.setClipToPadding(false);
        listView.setPadding(0, dp(4), 0, dp(20));
        adapter = new SiteAdapter();
        listView.setAdapter(adapter);
        shell.root.addView(listView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(shell.frame);

        searchBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { doQuery(); }
        });
        queryEt.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_SEARCH
                        || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                    doQuery();
                    return true;
                }
                return false;
            }
        });
        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                SiteItem s = adapter.getItem(pos);
                if (s != null) openSiteDetail(s);
            }
        });

        loadFavorites();
        refreshViewList();
    }

    private void rebuildModeChips(final LinearLayout row) {
        row.removeAllViews();
        String[] labels = {"按城市", "按店名", "按省份"};
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            boolean sel = (searchFieldMode == idx);
            TextView tv = new TextView(this);
            tv.setText(labels[i]);
            tv.setTextSize(11.5f);
            tv.setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            tv.setTextColor(sel ? UiTheme.ON_PRIMARY_CONTAINER : UiTheme.ON_SURFACE_VARIANT);
            tv.setBackground(sel ? UiTheme.primaryContainerBg(this, 10) : UiTheme.chipBg(this, false));
            tv.setPadding(dp(10), dp(4), dp(10), dp(4));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = dp(6);
            tv.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    searchFieldMode = idx;
                    rebuildModeChips(row);
                }
            });
            row.addView(tv, lp);
        }
    }

    private void doQuery() {
        final String q = queryEt.getText().toString().trim();
        if (q.isEmpty()) {
            Toast.makeText(this, "请输入城市、省份或机厅名称", Toast.LENGTH_SHORT).show();
            return;
        }
        tabRef[0] = 0;
        loadingBar.setVisibility(View.VISIBLE);
        statusTv.setText("正在查询「" + q + "」...");
        final String param = searchFieldMode == 0 ? "cityName" : (searchFieldMode == 1 ? "name" : "regionName");

        new Thread(new Runnable() {
            public void run() {
                try {
                    String u = BASE + "/api/v0/site/query?" + param + "=" + URLEncoder.encode(q, "UTF-8");
                    String raw = httpRequest(u, "GET");
                    JSONObject root = new JSONObject(raw);
                    final List<SiteItem> parsed = new ArrayList<>();
                    Iterator<String> keys = root.keys();
                    while (keys.hasNext()) {
                        String k = keys.next();
                        JSONObject o = root.optJSONObject(k);
                        if (o == null) continue;
                        SiteItem si = parseSite(o);
                        if (!si.id.isEmpty()) parsed.add(si);
                    }
                    MAIN.post(new Runnable() {
                        public void run() {
                            loadingBar.setVisibility(View.GONE);
                            searchResults.clear();
                            searchResults.addAll(parsed);
                            refreshViewList();
                            statusTv.setText("找到 " + parsed.size() + " 家机厅（点击查看详情与在线状态）");
                        }
                    });
                } catch (final Exception e) {
                    MAIN.post(new Runnable() {
                        public void run() {
                            loadingBar.setVisibility(View.GONE);
                            statusTv.setText("查询失败：" + e.getMessage());
                        }
                    });
                }
            }
        }).start();
    }

    private void openSiteDetail(final SiteItem item) {
        loadingBar.setVisibility(View.VISIBLE);
        new Thread(new Runnable() {
            public void run() {
                JSONObject detail = null;
                try {
                    String raw = httpRequest(BASE + "/api/v0/site/" + URLEncoder.encode(item.id, "UTF-8"), "GET");
                    detail = new JSONObject(raw);
                } catch (Exception ignore) {}
                final JSONObject finalDetail = detail;
                MAIN.post(new Runnable() {
                    public void run() {
                        loadingBar.setVisibility(View.GONE);
                        showSiteDetailDialog(item, finalDetail);
                    }
                });
            }
        }).start();
    }

    private void showSiteDetailDialog(final SiteItem item, JSONObject detail) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        final String addr = detail != null ? detail.optString("detailName", "") : item.detailName;
        if (addr != null && !addr.isEmpty()) {
            TextView addrTv = new TextView(this);
            addrTv.setText("📍 " + addr + "（点击复制）");
            addrTv.setTextColor(UiTheme.ON_SURFACE);
            addrTv.setTextSize(13f);
            addrTv.setBackground(UiTheme.glass(this, 12));
            addrTv.setPadding(dp(12), dp(10), dp(12), dp(10));
            addrTv.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("地址", addr));
                    Toast.makeText(ArcadeActivity.this, "已复制地址", Toast.LENGTH_SHORT).show();
                }
            });
            box.addView(addrTv);
            item.detailName = addr;
        }

        int likes = detail != null ? detail.optInt("likes", 0) : 0;
        int dislikes = detail != null ? detail.optInt("dislikes", 0) : 0;
        JSONArray mai = detail != null ? detail.optJSONArray("mai") : null;
        int total = mai != null ? mai.length() : item.totalCabs;
        int online = item.onlineCabs;
        if (mai != null) {
            online = 0;
            for (int i = 0; i < mai.length(); i++) {
                JSONObject m = mai.optJSONObject(i);
                if (m != null && m.optBoolean("isConnect", false)) online++;
            }
        }

        TextView statTv = new TextView(this);
        statTv.setText(String.format(Locale.US,
                "舞萌机台：共 %d 台（在线 %d 台）  ·  赞 %d / 踩 %d",
                total, online, likes, dislikes));
        statTv.setTextColor(UiTheme.PRIMARY);
        statTv.setTextSize(12.5f);
        statTv.setTypeface(Typeface.DEFAULT_BOLD);
        statTv.setPadding(0, dp(10), 0, dp(6));
        box.addView(statTv);

        if (mai != null && mai.length() > 0) {
            for (int i = 0; i < Math.min(mai.length(), 10); i++) {
                JSONObject m = mai.optJSONObject(i);
                if (m == null) continue;
                boolean conn = m.optBoolean("isConnect", false);
                String t = m.optString("lastCheckConnectTime", "").replace("T", " ").replace(".000000", "");
                TextView mTv = new TextView(this);
                mTv.setText("机台 #" + (i + 1) + "：" + (conn ? "🟢 在线" : "⚪ 离线")
                        + (t.isEmpty() ? "" : " · 更新 " + t));
                mTv.setTextColor(UiTheme.ON_SURFACE_VARIANT);
                mTv.setTextSize(11.5f);
                mTv.setPadding(0, dp(2), 0, 0);
                box.addView(mTv);
            }
        }

        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = dp(12);

        final TextView likeBtn = UiTheme.makeOutlinedBtn(this, "👍 点赞");
        likeBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                likeBtn.setEnabled(false);
                new Thread(new Runnable() {
                    public void run() {
                        try {
                            httpRequest(BASE + "/api/v0/site/" + URLEncoder.encode(item.id, "UTF-8") + "/like", "POST");
                            MAIN.post(new Runnable() {
                                public void run() { Toast.makeText(ArcadeActivity.this, "已点赞", Toast.LENGTH_SHORT).show(); }
                            });
                        } catch (final Exception e) {
                            MAIN.post(new Runnable() {
                                public void run() {
                                    likeBtn.setEnabled(true);
                                    Toast.makeText(ArcadeActivity.this, "操作失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                                }
                            });
                        }
                    }
                }).start();
            }
        });

        final TextView favBtn = UiTheme.makeBtn(this, isFav(item.id) ? "★ 已收藏" : "☆ 收藏机厅", true);
        favBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                toggleFav(item);
                favBtn.setText(isFav(item.id) ? "★ 已收藏" : "☆ 收藏机厅");
                refreshViewList();
            }
        });
        actionRow.addView(likeBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams fblp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f);
        fblp.leftMargin = dp(8);
        actionRow.addView(favBtn, fblp);
        box.addView(actionRow, alp);

        UiTheme.showGlassDialog(this, item.placeName, box, "关闭", null, null);
    }

    private void refreshViewList() {
        adapter.notifyDataSetChanged();
        if (tabRef[0] == 1) {
            statusTv.setText("已收藏 " + favResults.size() + " 家机厅");
        } else if (!searchResults.isEmpty()) {
            statusTv.setText("找到 " + searchResults.size() + " 家机厅");
        }
    }

    private boolean isFav(String id) {
        for (SiteItem s : favResults) if (s.id.equals(id)) return true;
        return false;
    }

    private void toggleFav(SiteItem item) {
        for (int i = 0; i < favResults.size(); i++) {
            if (favResults.get(i).id.equals(item.id)) {
                favResults.remove(i);
                saveFavorites();
                Toast.makeText(this, "已取消收藏", Toast.LENGTH_SHORT).show();
                return;
            }
        }
        favResults.add(0, item);
        saveFavorites();
        Toast.makeText(this, "已加入收藏", Toast.LENGTH_SHORT).show();
    }

    private void loadFavorites() {
        favResults.clear();
        SharedPreferences sp = getSharedPreferences(PREF_FAV, MODE_PRIVATE);
        try {
            JSONArray arr = new JSONArray(sp.getString("list", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                SiteItem s = new SiteItem();
                s.id = o.optString("id", "");
                s.placeName = o.optString("placeName", "");
                s.regionName = o.optString("regionName", "");
                s.cityName = o.optString("cityName", "");
                s.detailName = o.optString("detailName", "");
                s.totalCabs = o.optInt("totalCabs", 0);
                s.onlineCabs = o.optInt("onlineCabs", 0);
                if (!s.id.isEmpty()) favResults.add(s);
            }
        } catch (Exception ignore) {}
    }

    private void saveFavorites() {
        JSONArray arr = new JSONArray();
        try {
            for (SiteItem s : favResults) {
                JSONObject o = new JSONObject();
                o.put("id", s.id);
                o.put("placeName", s.placeName);
                o.put("regionName", s.regionName);
                o.put("cityName", s.cityName);
                o.put("detailName", s.detailName);
                o.put("totalCabs", s.totalCabs);
                o.put("onlineCabs", s.onlineCabs);
                arr.put(o);
            }
        } catch (Exception ignore) {}
        getSharedPreferences(PREF_FAV, MODE_PRIVATE).edit().putString("list", arr.toString()).apply();
    }

    private static SiteItem parseSite(JSONObject o) {
        SiteItem s = new SiteItem();
        s.id = o.optString("id", "");
        s.placeName = o.optString("placeName", "");
        s.regionName = o.optString("regionName", "");
        s.cityName = o.optString("cityName", "");
        s.detailName = o.optString("detailName", "");
        JSONArray mai = o.optJSONArray("mai");
        if (mai != null) {
            s.totalCabs = mai.length();
            for (int i = 0; i < mai.length(); i++) {
                JSONObject m = mai.optJSONObject(i);
                if (m != null && m.optBoolean("isConnect", false)) s.onlineCabs++;
            }
        }
        return s;
    }

    private static String httpRequest(String urlStr, String method) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod(method);
        conn.setRequestProperty("User-Agent", "maimai-library/1.0.10");
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(12000);
        if ("POST".equals(method)) {
            conn.setDoOutput(true);
            conn.setFixedLengthStreamingMode(0);
        }
        try {
            int code = conn.getResponseCode();
            InputStream is = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream(16384);
            byte[] buf = new byte[8192];
            int n;
            while (is != null && (n = is.read(buf)) > 0) bo.write(buf, 0, n);
            if (code >= 400) throw new Exception("HTTP " + code);
            return bo.toString("UTF-8");
        } finally {
            conn.disconnect();
        }
    }

    private class SiteAdapter extends BaseAdapter {
        private List<SiteItem> active() { return tabRef[0] == 1 ? favResults : searchResults; }
        public int getCount() { return active().size(); }
        public SiteItem getItem(int p) {
            List<SiteItem> l = active();
            return (p >= 0 && p < l.size()) ? l.get(p) : null;
        }
        public long getItemId(int p) { return p; }
        public View getView(int p, View convert, ViewGroup parent) {
            LinearLayout card;
            if (convert == null) {
                card = new LinearLayout(ArcadeActivity.this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackground(UiTheme.glass(ArcadeActivity.this, 16));
                card.setElevation(dp(1));
                card.setPadding(dp(14), dp(12), dp(14), dp(12));

                TextView title = new TextView(ArcadeActivity.this);
                title.setTag("title");
                title.setTextColor(UiTheme.ON_SURFACE);
                title.setTextSize(14.5f);
                title.setTypeface(Typeface.DEFAULT_BOLD);
                card.addView(title);

                TextView sub = new TextView(ArcadeActivity.this);
                sub.setTag("sub");
                sub.setTextColor(UiTheme.ON_SURFACE_VARIANT);
                sub.setTextSize(12f);
                sub.setPadding(0, dp(4), 0, 0);
                card.addView(sub);
            } else {
                card = (LinearLayout) convert;
            }
            SiteItem s = getItem(p);
            if (s != null) {
                ((TextView) card.findViewWithTag("title")).setText((isFav(s.id) ? "★ " : "") + s.placeName);
                ((TextView) card.findViewWithTag("sub")).setText(
                        s.regionName + " · " + s.cityName + "  |  舞萌机台 " + s.totalCabs + " 台（在线 " + s.onlineCabs + "）");
            }
            return card;
        }
    }
}
