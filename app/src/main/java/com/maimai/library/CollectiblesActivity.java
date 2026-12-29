package com.maimai.library;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 收藏品查询页：支持「称号」「姓名框」「背景」「头像」四大板块浏览、关键词检索、解锁条件与关联曲目查看。
 */
public class CollectiblesActivity extends Activity {

    private static final String[] TYPES = {"trophy", "plate", "frame", "icon"};
    private static final String[] TAB_LABELS = {"称号", "姓名框", "背景", "头像"};
    private static final String[] LIST_KEYS = {"trophies", "plates", "frames", "icons"};
    private static final long CACHE_TTL_MS = 24L * 3600L * 1000L;

    private static final ExecutorService EXEC = Executors.newCachedThreadPool();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Map<String, List<ColItem>> MEM_CACHE = new ConcurrentHashMap<>();

    private static class ColItem {
        int id;
        String type = "";
        String name = "";
        String desc = "";
        String genre = "";
        String color = "";
        String releaseDate = "";
        String searchHay = "";
        JSONObject rawObj;
    }

    public static void clearMemoryCache() {
        MEM_CACHE.clear();
    }

    private UiTheme.PageShell shell;
    private EditText searchEt;
    private TextView clearBtn, statusTv, refreshBtn, cacheImgsBtn;
    private ProgressBar loadingBar;
    private ListView listView;
    private ColAdapter adapter;

    private final int[] tabRef = new int[]{0};
    private volatile boolean prefetchCancel = false;
    private volatile boolean prefetchRunning = false;
    private final List<ColItem> currentAll = new ArrayList<>();
    private final List<ColItem> currentFiltered = new ArrayList<>();
    private final Runnable debouncedFilter = new Runnable() {
        public void run() { applyFilter(); }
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
        prefetchCancel = true;
        super.onDestroy();
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        shell = new UiTheme.PageShell(this, "收藏品查询", "称号 · 姓名框 · 背景 · 头像（落雪图鉴）");

        LinearLayout tabRow = new LinearLayout(this);
        UiTheme.buildSegmentedBar(this, tabRow, TAB_LABELS, tabRef, new UiTheme.OnSegmentSelected() {
            public void onSelect(int idx) {
                loadCategory(idx, false);
            }
        });
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(10);
        shell.root.addView(tabRow, tlp);

        // Search card
        LinearLayout searchCard = new LinearLayout(this);
        searchCard.setOrientation(LinearLayout.HORIZONTAL);
        searchCard.setGravity(Gravity.CENTER_VERTICAL);
        searchCard.setBackground(UiTheme.surfaceHigh(this, 22));
        searchCard.setElevation(dp(2));
        searchCard.setPadding(dp(12), dp(3), dp(8), dp(3));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(8);

        searchEt = new EditText(this);
        searchEt.setHint("搜索名称 / 描述 / 分类 / #ID");
        searchEt.setHintTextColor(UiTheme.ON_SURFACE_VARIANT);
        searchEt.setTextColor(UiTheme.ON_SURFACE);
        searchEt.setTextSize(13.5f);
        searchEt.setSingleLine(true);
        searchEt.setBackground(null);
        searchEt.setPadding(dp(4), dp(8), dp(4), dp(8));
        searchCard.addView(searchEt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        clearBtn = new TextView(this);
        clearBtn.setText("×");
        clearBtn.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        clearBtn.setTextSize(18f);
        clearBtn.setGravity(Gravity.CENTER);
        clearBtn.setPadding(dp(8), dp(4), dp(8), dp(4));
        clearBtn.setVisibility(View.GONE);
        clearBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { searchEt.setText(""); }
        });
        searchCard.addView(clearBtn);

        refreshBtn = UiTheme.makeOutlinedBtn(this, "刷新");
        refreshBtn.setTextSize(11.5f);
        refreshBtn.setPadding(dp(10), dp(6), dp(10), dp(6));
        refreshBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { loadCategory(tabRef[0], true); }
        });
        searchCard.addView(refreshBtn);

        cacheImgsBtn = UiTheme.makeBtn(this, "缓存本类图", false);
        cacheImgsBtn.setTextSize(11f);
        cacheImgsBtn.setPadding(dp(9), dp(6), dp(9), dp(6));
        cacheImgsBtn.setVisibility(View.GONE);
        cacheImgsBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { togglePrefetchImages(); }
        });
        LinearLayout.LayoutParams cilp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cilp.leftMargin = dp(6);
        searchCard.addView(cacheImgsBtn, cilp);
        shell.root.addView(searchCard, slp);

        LinearLayout metaRow = new LinearLayout(this);
        metaRow.setOrientation(LinearLayout.HORIZONTAL);
        metaRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = dp(6);
        mlp.bottomMargin = dp(4);

        loadingBar = new ProgressBar(this);
        loadingBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(dp(18), dp(18));
        pblp.rightMargin = dp(6);
        metaRow.addView(loadingBar, pblp);

        statusTv = new TextView(this);
        statusTv.setText("正在加载收藏品...");
        statusTv.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        statusTv.setTextSize(12f);
        metaRow.addView(statusTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        shell.root.addView(metaRow, mlp);

        listView = new ListView(this);
        listView.setVerticalScrollBarEnabled(false);
        listView.setDivider(null);
        listView.setDividerHeight(dp(8));
        listView.setClipToPadding(false);
        listView.setPadding(0, 0, 0, dp(16));
        adapter = new ColAdapter();
        listView.setAdapter(adapter);
        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                if (pos < 0 || pos >= currentFiltered.size()) return;
                ColItem item = currentFiltered.get(pos);
                if (item.rawObj != null) {
                    DetailTools.cacheCollectionDetail(item.type, item.id, item.rawObj);
                }
                DetailTools.showCollectionDetailDialog(
                        CollectiblesActivity.this, item.type, item.id, item.name, item.desc, item.color);
            }
        });
        shell.root.addView(listView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        searchEt.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                clearBtn.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
                MAIN.removeCallbacks(debouncedFilter);
                MAIN.postDelayed(debouncedFilter, 120);
            }
            public void afterTextChanged(Editable s) {}
        });

        setContentView(shell.frame);
        loadCategory(0, false);
    }

    private void loadCategory(final int tabIdx, final boolean forceRefresh) {
        final String type = TYPES[tabIdx];
        final String listKey = LIST_KEYS[tabIdx];
        final String tabTitle = TAB_LABELS[tabIdx];
        updateCacheBtnVisibility(tabIdx);

        if (!forceRefresh) {
            List<ColItem> mem = MEM_CACHE.get(type);
            if (mem != null && !mem.isEmpty()) {
                currentAll.clear();
                currentAll.addAll(mem);
                applyFilter();
                loadingBar.setVisibility(View.GONE);
                return;
            }
        }

        loadingBar.setVisibility(View.VISIBLE);
        statusTv.setText("正在加载" + tabTitle + "列表...");

        EXEC.execute(new Runnable() {
            public void run() {
                try {
                    File colDir = new File(getApplicationContext().getFilesDir(), "lxns_collections");
                    if (!colDir.exists()) colDir.mkdirs();
                    File cacheFile = new File(colDir, "col_" + type + ".json");
                    String raw = null;
                    if (!forceRefresh && cacheFile.exists()
                            && System.currentTimeMillis() - cacheFile.lastModified() < CACHE_TTL_MS) {
                        raw = readFileQuiet(cacheFile);
                    }
                    if (raw == null || raw.isEmpty()) {
                        try {
                            String fetched = httpGet("https://maimai.lxns.net/api/v0/maimai/" + type + "/list?required=true");
                            if (fetched != null && fetched.length() > 50) {
                                raw = fetched;
                                writeFileQuiet(cacheFile, raw);
                            }
                        } catch (Exception netErr) {
                            if (cacheFile.exists() && cacheFile.length() > 50) {
                                raw = readFileQuiet(cacheFile);
                            }
                            if (raw == null || raw.isEmpty()) throw netErr;
                        }
                    }

                    JSONObject root = new JSONObject(raw);
                    JSONArray arr = root.optJSONArray(listKey);
                    final List<ColItem> parsed = new ArrayList<>(arr != null ? arr.length() : 0);
                    if (arr != null) {
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject o = arr.optJSONObject(i);
                            if (o == null) continue;
                            ColItem it = new ColItem();
                            it.id = o.optInt("id", 0);
                            it.type = type;
                            it.name = o.optString("name", "");
                            it.desc = o.optString("description", "");
                            it.genre = o.optString("genre", "");
                            it.color = o.optString("color", "");
                            it.releaseDate = o.optString("release_date", "");
                            it.rawObj = o;
                            it.searchHay = (it.name + " " + it.desc + " " + it.genre + " #" + it.id + " " + it.id)
                                    .toLowerCase(Locale.ROOT);
                            parsed.add(it);
                            DetailTools.cacheCollectionDetail(type, it.id, o);
                        }
                    }
                    MEM_CACHE.put(type, parsed);

                    MAIN.post(new Runnable() {
                        public void run() {
                            if (isFinishing() || isDestroyed()) return;
                            loadingBar.setVisibility(View.GONE);
                            if (tabRef[0] == tabIdx) {
                                currentAll.clear();
                                currentAll.addAll(parsed);
                                applyFilter();
                            }
                        }
                    });
                } catch (final Exception e) {
                    MAIN.post(new Runnable() {
                        public void run() {
                            if (isFinishing() || isDestroyed()) return;
                            loadingBar.setVisibility(View.GONE);
                            if (tabRef[0] == tabIdx) {
                                statusTv.setText(tabTitle + "加载失败：" + (e.getMessage() == null ? "网络异常" : e.getMessage()));
                                Toast.makeText(CollectiblesActivity.this, "加载失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                            }
                        }
                    });
                }
            }
        });
    }

    private void applyFilter() {
        String q = searchEt.getText().toString().trim().toLowerCase(Locale.ROOT);
        currentFiltered.clear();
        if (q.isEmpty()) {
            currentFiltered.addAll(currentAll);
        } else {
            String[] toks = q.split("\\s+");
            for (ColItem item : currentAll) {
                boolean ok = true;
                for (String tk : toks) {
                    if (!item.searchHay.contains(tk)) { ok = false; break; }
                }
                if (ok) currentFiltered.add(item);
            }
        }
        adapter.notifyDataSetChanged();
        String label = TAB_LABELS[tabRef[0]];
        statusTv.setText(label + "共 " + currentFiltered.size() + " 项（点击任意项查看条件与大图）");
    }

    private void updateCacheBtnVisibility(int tabIdx) {
        if (cacheImgsBtn == null) return;
        cacheImgsBtn.setVisibility(tabIdx == 0 ? View.GONE : View.VISIBLE);
    }

    private void togglePrefetchImages() {
        if (prefetchRunning) {
            prefetchCancel = true;
            cacheImgsBtn.setText("取消中...");
            return;
        }
        final int tabIdx = tabRef[0];
        if (tabIdx == 0 || currentAll.isEmpty()) {
            Toast.makeText(this, "当前分类无需缓存图片", Toast.LENGTH_SHORT).show();
            return;
        }
        final List<ColItem> targets = new ArrayList<>(currentFiltered.isEmpty() ? currentAll : currentFiltered);
        final int total = targets.size();
        prefetchRunning = true;
        prefetchCancel = false;
        cacheImgsBtn.setText("0/" + total + " 取消");
        Toast.makeText(this, "开始离线缓存 " + TAB_LABELS[tabIdx] + " 图片（共 " + total + " 张，可随时点击取消）", Toast.LENGTH_SHORT).show();

        EXEC.execute(new Runnable() {
            public void run() {
                int done = 0;
                int okCnt = 0;
                for (ColItem item : targets) {
                    if (prefetchCancel || isFinishing() || isDestroyed()) break;
                    String url = DetailTools.URL_LXNS_ASSET + item.type + "/" + item.id + ".png";
                    if (DetailTools.cacheRemoteAssetSync(CollectiblesActivity.this, url)) okCnt++;
                    done++;
                    if (done % 10 == 0 || done == total) {
                        final int d = done;
                        MAIN.post(new Runnable() {
                            public void run() {
                                if (!isFinishing() && prefetchRunning) {
                                    cacheImgsBtn.setText(d + "/" + total + " 取消");
                                }
                            }
                        });
                    }
                }
                final boolean cancelled = prefetchCancel;
                final int saved = okCnt;
                MAIN.post(new Runnable() {
                    public void run() {
                        prefetchRunning = false;
                        prefetchCancel = false;
                        if (!isFinishing()) {
                            cacheImgsBtn.setText("缓存本类图");
                            Toast.makeText(CollectiblesActivity.this,
                                    (cancelled ? "已停止缓存，" : "离线图片缓存完成，") + "已就绪 " + saved + " / " + total + " 张",
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        });
    }

    private static class ColHolder {
        ImageView img;
        TextView trophy, nameTv, descTv, metaTv;
    }

    private class ColAdapter extends BaseAdapter {
        public int getCount() { return currentFiltered.size(); }
        public Object getItem(int pos) { return currentFiltered.get(pos); }
        public long getItemId(int pos) { return pos; }

        public View getView(int pos, View convertView, ViewGroup parent) {
            LinearLayout card;
            ColHolder holder;
            if (convertView == null) {
                card = new LinearLayout(CollectiblesActivity.this);
                card.setOrientation(LinearLayout.HORIZONTAL);
                card.setGravity(Gravity.CENTER_VERTICAL);
                card.setBackground(UiTheme.glass(CollectiblesActivity.this, 16));
                card.setElevation(dp(1.5f));
                card.setPadding(dp(12), dp(10), dp(12), dp(10));

                holder = new ColHolder();

                holder.img = new ImageView(CollectiblesActivity.this);
                holder.img.setScaleType(ImageView.ScaleType.FIT_CENTER);
                card.addView(holder.img);

                holder.trophy = new TextView(CollectiblesActivity.this);
                holder.trophy.setTextSize(11.5f);
                holder.trophy.setTypeface(Typeface.DEFAULT_BOLD);
                holder.trophy.setTextColor(0xFF1C1B22);
                holder.trophy.setGravity(Gravity.CENTER);
                holder.trophy.setMaxLines(2);
                holder.trophy.setEllipsize(android.text.TextUtils.TruncateAt.END);
                holder.trophy.setPadding(dp(10), dp(6), dp(10), dp(6));
                card.addView(holder.trophy);

                LinearLayout col = new LinearLayout(CollectiblesActivity.this);
                col.setOrientation(LinearLayout.VERTICAL);

                holder.nameTv = new TextView(CollectiblesActivity.this);
                holder.nameTv.setTextColor(UiTheme.ON_SURFACE);
                holder.nameTv.setTextSize(14f);
                holder.nameTv.setTypeface(Typeface.DEFAULT_BOLD);
                holder.nameTv.setMaxLines(2);
                holder.nameTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
                col.addView(holder.nameTv);

                holder.descTv = new TextView(CollectiblesActivity.this);
                holder.descTv.setTextColor(UiTheme.ON_SURFACE_VARIANT);
                holder.descTv.setTextSize(11.5f);
                holder.descTv.setMaxLines(2);
                holder.descTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
                holder.descTv.setPadding(0, dp(2), 0, 0);
                col.addView(holder.descTv);

                holder.metaTv = new TextView(CollectiblesActivity.this);
                holder.metaTv.setTextColor(UiTheme.PRIMARY);
                holder.metaTv.setTextSize(10.5f);
                holder.metaTv.setPadding(0, dp(3), 0, 0);
                col.addView(holder.metaTv);

                card.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView arrow = new TextView(CollectiblesActivity.this);
                arrow.setText("›");
                arrow.setTextColor(UiTheme.PRIMARY);
                arrow.setTextSize(18f);
                arrow.setTypeface(Typeface.DEFAULT_BOLD);
                arrow.setPadding(dp(6), 0, 0, 0);
                card.addView(arrow);

                card.setTag(holder);
            } else {
                card = (LinearLayout) convertView;
                holder = (ColHolder) card.getTag();
            }

            ColItem item = currentFiltered.get(pos);
            if ("trophy".equals(item.type)) {
                holder.img.setVisibility(View.GONE);
                holder.img.setTag(null);
                holder.img.setImageDrawable(null);
                holder.trophy.setVisibility(View.VISIBLE);
                holder.trophy.setText(item.name);
                holder.trophy.setBackground(UiTheme.round(CollectiblesActivity.this, DetailTools.trophyColor(item.color), 10, 0x331C1B22));
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(dp(128), ViewGroup.LayoutParams.WRAP_CONTENT);
                tlp.rightMargin = dp(10);
                holder.trophy.setLayoutParams(tlp);
            } else {
                holder.trophy.setVisibility(View.GONE);
                holder.img.setVisibility(View.VISIBLE);
                int pw = "icon".equals(item.type) ? dp(56) : ("plate".equals(item.type) ? dp(136) : dp(108));
                int ph = "frame".equals(item.type) ? dp(62) : dp(56);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(pw, ph);
                ilp.rightMargin = dp(10);
                holder.img.setLayoutParams(ilp);
                DetailTools.loadRemoteAssetInto(CollectiblesActivity.this,
                        DetailTools.URL_LXNS_ASSET + item.type + "/" + item.id + ".png", holder.img);
            }

            holder.nameTv.setText(item.name);
            if (!item.desc.isEmpty()) {
                holder.descTv.setVisibility(View.VISIBLE);
                holder.descTv.setText(item.desc);
            } else {
                holder.descTv.setVisibility(View.GONE);
            }
            StringBuilder mb = new StringBuilder("#").append(item.id);
            if (!item.genre.isEmpty()) mb.append(" · ").append(item.genre);
            if (!item.releaseDate.isEmpty()) mb.append(" · ").append(item.releaseDate);
            holder.metaTv.setText(mb.toString());

            return card;
        }
    }

    private static String httpGet(String urlStr) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod("GET");
        conn.setRequestProperty("User-Agent", "maimai-library/" + MainActivity.VERSION_NAME);
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(20000);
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
