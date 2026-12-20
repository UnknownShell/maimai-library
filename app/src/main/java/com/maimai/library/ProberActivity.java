package com.maimai.library;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Diving-Fish Prober B35 / B15 list + Best50 image export. */
public class ProberActivity extends Activity {

    private static final int REQ_STORAGE = 4201;

    private UiTheme.PageShell shell;
    private TextView tabOld, tabNew, statusView, saveBtn, refreshBtn, themeBtn;
    private ProgressBar loadingBar;
    private ListView listView;

    private final List<ProberRecord> allRecords = new ArrayList<>();
    private final List<ProberRecord> oldList = new ArrayList<>();
    private final List<ProberRecord> newList = new ArrayList<>();
    private final List<ProberRecord> b35 = new ArrayList<>();
    private final List<ProberRecord> b15 = new ArrayList<>();
    private int currentTab = 0; // 0 = old(B35), 1 = new(B15)
    private RecordAdapter adapter;
    private boolean unmatchedShown = false;

    private int dp(float v) { return UiTheme.dp(this, v); }

    @Override public void onBackPressed() {
        if (shell != null && shell.handleBack(this)) return;
        super.onBackPressed();
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Model.ensureLoaded(this);

        shell = new UiTheme.PageShell(this, "舞萌DX查分器", "B35 + B15 成绩与导出");

        // Action row (刷新 + 模板 + 保存B50图片)
        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams arp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        arp.topMargin = dp(10);

        refreshBtn = UiTheme.makeBtn(this, "刷新成绩", false);
        themeBtn = UiTheme.makeOutlinedBtn(this, "模板：" + resolveThemeLabel(ProberPrefs.getB50Theme(this)));
        themeBtn.setSingleLine(true);
        themeBtn.setEllipsize(android.text.TextUtils.TruncateAt.END);
        saveBtn = UiTheme.makeBtn(this, "生成 B50", true);
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.9f);
        LinearLayout.LayoutParams lpT = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f);
        lpT.leftMargin = dp(6);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.05f);
        lp2.leftMargin = dp(6);
        actionRow.addView(refreshBtn, lp1);
        actionRow.addView(themeBtn, lpT);
        actionRow.addView(saveBtn, lp2);
        shell.root.addView(actionRow, arp);

        // Old / New tab switcher
        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(8);

        tabOld = UiTheme.makeBtn(this, "历史版本：0", true);
        tabNew = UiTheme.makeBtn(this, "现行版本：0", false);
        LinearLayout.LayoutParams tl1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams tl2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tl2.leftMargin = dp(8);
        tabs.addView(tabOld, tl1);
        tabs.addView(tabNew, tl2);
        shell.root.addView(tabs, tlp);

        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(6);

        statusView = new TextView(this);
        statusView.setText("正在加载查分数据...");
        statusView.setTextColor(0xFF3C4763);
        statusView.setTextSize(11.5f);
        statusRow.addView(statusView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView adviceBtn = new TextView(this);
        adviceBtn.setText("💡 推分建议");
        adviceBtn.setTextColor(UiTheme.ON_SECONDARY_CONTAINER);
        adviceBtn.setTextSize(11.5f);
        adviceBtn.setTypeface(Typeface.DEFAULT_BOLD);
        adviceBtn.setBackground(UiTheme.chipBg(this, true));
        adviceBtn.setPadding(dp(10), dp(4), dp(10), dp(4));
        adviceBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showPushAdviceDialog(); }
        });
        LinearLayout.LayoutParams ablp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ablp.leftMargin = dp(6);
        statusRow.addView(adviceBtn, ablp);
        shell.root.addView(statusRow, slp);

        loadingBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        loadingBar.setIndeterminate(true);
        shell.root.addView(loadingBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(6)));

        listView = new ListView(this);
        listView.setDivider(null);
        listView.setDividerHeight(dp(8));
        listView.setClipToPadding(false);
        listView.setPadding(0, dp(6), 0, dp(16));
        adapter = new RecordAdapter();
        listView.setAdapter(adapter);
        shell.root.addView(listView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(shell.frame);

        tabOld.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { switchTab(0); }
        });
        tabNew.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { switchTab(1); }
        });
        refreshBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { loadRecords(); }
        });
        themeBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showThemePickerDialog(); }
        });
        saveBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { onSaveBest50(); }
        });

        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View view, int pos, long id) {
                Object item = adapter.getItem(pos);
                if (item instanceof ProberRecord) {
                    ProberRecord rec = (ProberRecord) item;
                    Model.Song s = Model.byDfId(rec.songId);
                    if (s == null) s = Model.findByUnionSong(rec.songId, rec.title);
                    if (s != null) {
                        Intent it = new Intent(ProberActivity.this, DetailActivity.class);
                        it.putExtra("songId", s.id);
                        startActivity(it);
                    }
                }
            }
        });

        loadRecords();
    }

    private void switchTab(int t) {
        currentTab = t;
        tabOld.setBackground(t == 0 ? UiTheme.primaryBtnBg(this, 20) : UiTheme.tonalBtnBg(this, 20));
        tabOld.setTextColor(t == 0 ? UiTheme.ON_PRIMARY : UiTheme.ON_SECONDARY_CONTAINER);
        tabNew.setBackground(t == 1 ? UiTheme.primaryBtnBg(this, 20) : UiTheme.tonalBtnBg(this, 20));
        tabNew.setTextColor(t == 1 ? UiTheme.ON_PRIMARY : UiTheme.ON_SECONDARY_CONTAINER);
        adapter.notifyDataSetChanged();
        listView.setSelection(0);
    }

    private boolean loadCachedRecordsImmediately() {
        String cached = ProberPrefs.getCachedRecords(this);
        if (cached == null || cached.isEmpty()) return false;
        try {
            JSONObject root = new JSONObject(cached);
            allRecords.clear();
            allRecords.addAll(ProberRecord.parseArray(root.optJSONArray("records")));
            if (!allRecords.isEmpty()) {
                rebuildLists(true);
                return true;
            }
        } catch (Exception ignore) {}
        return false;
    }

    private void loadRecords() {
        final String cookie = ProberPrefs.getCookie(this);
        final String lxTok = ProberPrefs.getLxnsToken(this);
        String activeSrc = ProberPrefs.getActiveProberSource(this);
        boolean useLxns = ("lxns".equals(activeSrc) && !lxTok.isEmpty()) || (cookie.isEmpty() && !lxTok.isEmpty());

        final boolean hasCache = loadCachedRecordsImmediately();

        // Refresh LXNS B15 scope and CN music_data concurrently without blocking score fetch
        ProberApi.refreshMetadataAsync(this, new Runnable() {
            public void run() {
                if (!isFinishing() && !isDestroyed() && !allRecords.isEmpty()) {
                    rebuildLists(loadingBar.getVisibility() == View.VISIBLE);
                }
            }
        });

        if (useLxns) {
            loadingBar.setVisibility(View.VISIBLE);
            statusView.setText(hasCache
                    ? "已加载缓存 · 正在后台同步落雪成绩..."
                    : "正在同步落雪个人 API 成绩...");
            LxnsApi.syncPersonalScoresAsync(this, lxTok, new DataSourceManager.UpdateCallback() {
                public void onDone(boolean ok, String message) {
                    loadingBar.setVisibility(View.GONE);
                    if (ok) {
                        try {
                            JSONObject root = new JSONObject(ProberPrefs.getCachedRecords(ProberActivity.this));
                            allRecords.clear();
                            allRecords.addAll(ProberRecord.parseArray(root.optJSONArray("records")));
                            rebuildLists(false);
                            Toast.makeText(ProberActivity.this, message, Toast.LENGTH_SHORT).show();
                        } catch (Exception ignore) {}
                    } else if (allRecords.isEmpty()) {
                        statusView.setText("落雪同步失败：" + message);
                        Toast.makeText(ProberActivity.this, "落雪同步失败: " + message, Toast.LENGTH_SHORT).show();
                    } else {
                        rebuildLists(true);
                        Toast.makeText(ProberActivity.this, "刷新失败，已显示缓存: " + message, Toast.LENGTH_SHORT).show();
                    }
                }
            });
            return;
        }
        if (cookie.isEmpty()) {
            if (hasCache) return;
            Toast.makeText(this, "请先登录查分器账户", Toast.LENGTH_SHORT).show();
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }
        loadingBar.setVisibility(View.VISIBLE);
        statusView.setText(hasCache
                ? "已加载缓存 · 正在后台刷新水鱼成绩..."
                : "正在向水鱼网请求成绩...");
        ProberApi.fetchRecords(this, cookie, new ProberApi.RecordsCallback() {
            public void onSuccess(String rawJson, JSONObject root, boolean fromCache) {
                loadingBar.setVisibility(View.GONE);
                if (ProberPrefs.getUseDivingFishNickname(ProberActivity.this)) {
                    ProberPrefs.saveDivingFishNickname(ProberActivity.this, root.optString("nickname", ""));
                }
                JSONArray arr = root.optJSONArray("records");
                allRecords.clear();
                allRecords.addAll(ProberRecord.parseArray(arr));
                rebuildLists(fromCache);
            }

            public void onError(String message, boolean needRelogin) {
                loadingBar.setVisibility(View.GONE);
                if (allRecords.isEmpty()) {
                    Toast.makeText(ProberActivity.this, message, Toast.LENGTH_SHORT).show();
                    if (needRelogin) {
                        startActivity(new Intent(ProberActivity.this, LoginActivity.class));
                        finish();
                    }
                } else {
                    rebuildLists(true);
                    Toast.makeText(ProberActivity.this, "刷新失败，已显示缓存: " + message, Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    private void rebuildLists(boolean fromCache) {
        oldList.clear();
        newList.clear();
        boolean unmatched = false;
        for (ProberRecord r : allRecords) {
            if (r.title != null && r.title.trim().startsWith("[")) continue;
            Model.Song s = Model.byDfId(r.songId);
            if (s == null) s = Model.findByUnionSong(r.songId, r.title);
            if (s == null) {
                unmatched = true;
                continue;
            }
            if (Model.isCnNew(r.songId)) newList.add(r);
            else oldList.add(r);
        }
        Comparator<ProberRecord> cmp = new Comparator<ProberRecord>() {
            public int compare(ProberRecord a, ProberRecord b) {
                int ra = b.computedRating() - a.computedRating();
                if (ra != 0) return ra;
                return b.ra - a.ra;
            }
        };
        Collections.sort(oldList, cmp);
        Collections.sort(newList, cmp);

        b35.clear();
        b35.addAll(oldList.subList(0, Math.min(35, oldList.size())));
        b15.clear();
        b15.addAll(newList.subList(0, Math.min(15, newList.size())));

        int oldSum = 0, newSum = 0;
        for (ProberRecord r : b35) oldSum += r.computedRating();
        for (ProberRecord r : b15) newSum += r.computedRating();

        tabOld.setText("历史版本：" + oldSum);
        tabNew.setText("现行版本：" + newSum);
        String srcTag = "lxns".equals(ProberPrefs.getActiveProberSource(this)) ? "[落雪] " : "[水鱼] ";
        String scope = Model.getB15ScopeLabel();
        statusView.setText((fromCache ? "[缓存] " : srcTag) + "总 Rating：" + (oldSum + newSum)
                + " · 历史 " + oldList.size() + " / 现行 " + newList.size()
                + (scope.isEmpty() ? "" : "\nB15 范围（跟随落雪）：" + scope));
        adapter.notifyDataSetChanged();

        if (unmatched && !unmatchedShown) {
            unmatchedShown = true;
            UiTheme.showGlassMessage(this,
                    "当前数据库不匹配查分数据",
                    "部分成绩未在本地曲库中找到对应曲目，可能由本地曲库版本较旧导致。",
                    "确定");
        }
    }

    private void onSaveBest50() {
        if (b35.isEmpty() && b15.isEmpty()) {
            Toast.makeText(this, "暂无可生成的成绩数据", Toast.LENGTH_SHORT).show();
            return;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE);
                return;
            }
        }
        doGenerateBest50();
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_STORAGE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                doGenerateBest50();
            } else {
                Toast.makeText(this, "保存失败，没有获取储存权限", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private static String resolveThemeLabel(String key) {
        if ("union_1".equals(key)) return "Union · 拼贴";
        if ("union_2".equals(key)) return "Union · 粉蓝";
        if ("circle_2027".equals(key)) return "CiRCLE";
        return CreateBest50.themeLabel(key);
    }

    private void doGenerateBest50() {
        loadingBar.setVisibility(View.VISIBLE);
        saveBtn.setEnabled(false);
        final String theme = ProberPrefs.getB50Theme(this);
        if ("union_1".equals(theme) || "union_2".equals(theme)) {
            int unionType = "union_2".equals(theme) ? 2 : 1;
            Toast.makeText(this, "正在请求 Union 云端生成 Best50...", Toast.LENGTH_SHORT).show();
            UnionApi.generateServerB50Async(this, b35, b15, unionType,
                    ProberPrefs.getUnionIconId(this),
                    ProberPrefs.getUnionPlateId(this),
                    ProberPrefs.getUnionCharaId(this),
                    new CreateBest50.Callback() {
                        public void onDone(boolean ok, final CreateBest50.SaveResult res, String err) {
                            if (ok && res != null) {
                                loadingBar.setVisibility(View.GONE);
                                saveBtn.setEnabled(true);
                                Toast.makeText(ProberActivity.this, "文件已保存至 " + res.path, Toast.LENGTH_LONG).show();
                                showBest50PreviewDialog(res);
                            } else {
                                Toast.makeText(ProberActivity.this,
                                        "Union 云端生成失败(" + (err == null ? "网络异常" : err) + ")，改用本地生成",
                                        Toast.LENGTH_SHORT).show();
                                generateLocalBest50();
                            }
                        }
                    });
            return;
        }
        generateLocalBest50();
    }

    private void generateLocalBest50() {
        CreateBest50.generateAsync(this, b35, b15, new CreateBest50.Callback() {
            public void onDone(boolean ok, final CreateBest50.SaveResult res, String err) {
                loadingBar.setVisibility(View.GONE);
                saveBtn.setEnabled(true);
                if (ok && res != null) {
                    showBest50PreviewDialog(res);
                }
            }
        });
    }

    private void showThemePickerDialog() {
        String current = ProberPrefs.getB50Theme(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        final android.app.Dialog[] ref = new android.app.Dialog[1];

        String[] keys = new String[CreateBest50.THEMES.length + 2];
        String[] labels = new String[CreateBest50.THEMES.length + 2];
        keys[0] = "union_1"; labels[0] = "Union 云端生成 · Prism 拼贴风 (推荐)";
        keys[1] = "union_2"; labels[1] = "Union 云端生成 · Prism 经典粉蓝";
        for (int i = 0; i < CreateBest50.THEMES.length; i++) {
            keys[i + 2] = CreateBest50.THEMES[i];
            labels[i + 2] = "本地模板 · " + CreateBest50.THEME_LABELS[i]
                    + ("circle_2027".equals(CreateBest50.THEMES[i]) ? " (默认)" : "");
        }

        for (int i = 0; i < keys.length; i++) {
            final String key = keys[i];
            final String label = labels[i];
            boolean sel = key.equals(current);
            TextView row = new TextView(this);
            row.setText((sel ? "✓  " : "    ") + label);
            row.setTextColor(sel ? UiTheme.PRIMARY : UiTheme.ON_SURFACE);
            row.setTextSize(13.5f);
            row.setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            row.setBackground(sel ? UiTheme.primaryContainerBg(this, 12) : UiTheme.glass(this, 12));
            row.setPadding(dp(14), dp(11), dp(14), dp(11));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.topMargin = dp(7);
            row.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    ProberPrefs.setB50Theme(ProberActivity.this, key);
                    themeBtn.setText("模板：" + resolveThemeLabel(key));
                    if (ref[0] != null) ref[0].dismiss();
                    Toast.makeText(ProberActivity.this, "已切换 B50 模板：" + label, Toast.LENGTH_SHORT).show();
                }
            });
            box.addView(row, lp);
        }

        // Union collectibles customization card
        LinearLayout customCard = new LinearLayout(this);
        customCard.setOrientation(LinearLayout.VERTICAL);
        customCard.setBackground(UiTheme.round(this, UiTheme.SURFACE_HIGH, 14, UiTheme.OUTLINE_VARIANT));
        customCard.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(10);

        TextView ch = new TextView(this);
        ch.setText("Union 云端装扮设置（来自 /api/col/all）");
        ch.setTextColor(UiTheme.PRIMARY);
        ch.setTextSize(12.5f);
        ch.setTypeface(Typeface.DEFAULT_BOLD);
        customCard.addView(ch);

        final TextView summaryTv = new TextView(this);
        updateUnionSummaryText(summaryTv);
        summaryTv.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        summaryTv.setTextSize(11.5f);
        summaryTv.setPadding(0, dp(4), 0, dp(8));
        customCard.addView(summaryTv);

        LinearLayout pickRow = new LinearLayout(this);
        pickRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView pIcon = UiTheme.makeOutlinedBtn(this, "选头像");
        TextView pPlate = UiTheme.makeOutlinedBtn(this, "选姓名框");
        TextView pChara = UiTheme.makeOutlinedBtn(this, "选伙伴");
        pIcon.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openUnionColPicker(0, summaryTv); }
        });
        pPlate.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openUnionColPicker(1, summaryTv); }
        });
        pChara.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openUnionColPicker(2, summaryTv); }
        });
        pickRow.addView(pIcon, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams plp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        plp2.leftMargin = dp(6);
        pickRow.addView(pPlate, plp2);
        LinearLayout.LayoutParams plp3 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        plp3.leftMargin = dp(6);
        pickRow.addView(pChara, plp3);
        customCard.addView(pickRow);
        box.addView(customCard, clp);

        ref[0] = UiTheme.showGlassDialog(this, "选择 Best50 模板", box, "关闭", null, null);
    }

    private void updateUnionSummaryText(TextView tv) {
        String in = ProberPrefs.getUnionIconName(this);
        String pn = ProberPrefs.getUnionPlateName(this);
        String cn = ProberPrefs.getUnionCharaName(this);
        tv.setText("头像 #" + ProberPrefs.getUnionIconId(this) + (in.isEmpty() ? "" : "(" + in + ")")
                + " · 姓名框 #" + ProberPrefs.getUnionPlateId(this) + (pn.isEmpty() ? "" : "(" + pn + ")")
                + " · 伙伴 #" + ProberPrefs.getUnionCharaId(this) + (cn.isEmpty() ? "" : "(" + cn + ")"));
    }

    private void openUnionColPicker(final int kind, final TextView summaryTv) {
        final String kindTitle = kind == 0 ? "选择 Union 头像" : (kind == 1 ? "选择 Union 姓名框" : "选择 Union 伙伴");
        Toast.makeText(this, "正在读取藏品列表...", Toast.LENGTH_SHORT).show();
        UnionApi.fetchColAllAsync(this, false, new UnionApi.ColCallback() {
            public void onResult(boolean ok, List<UnionApi.ColItem> icons, List<UnionApi.ColItem> plates,
                                 List<UnionApi.ColItem> charas, String err) {
                if (!ok) {
                    Toast.makeText(ProberActivity.this, "获取藏品失败: " + err, Toast.LENGTH_SHORT).show();
                    return;
                }
                final List<UnionApi.ColItem> source = kind == 0 ? icons : (kind == 1 ? plates : charas);
                final List<UnionApi.ColItem> filtered = new ArrayList<>();
                for (int i = 0; i < Math.min(source.size(), 150); i++) filtered.add(source.get(i));

                LinearLayout root = new LinearLayout(ProberActivity.this);
                root.setOrientation(LinearLayout.VERTICAL);
                final EditText et = new EditText(ProberActivity.this);
                et.setHint("搜索名称或 ID（共 " + source.size() + " 项）");
                et.setHintTextColor(UiTheme.ON_SURFACE_VARIANT);
                et.setTextColor(UiTheme.ON_SURFACE);
                et.setTextSize(13f);
                et.setSingleLine(true);
                root.addView(UiTheme.wrapOutlinedField(ProberActivity.this, "搜索", et));

                final ListView lv = new ListView(ProberActivity.this);
                lv.setDivider(null);
                lv.setDividerHeight(dp(5));
                final BaseAdapter colAd = new BaseAdapter() {
                    public int getCount() { return filtered.size(); }
                    public Object getItem(int p) { return filtered.get(p); }
                    public long getItemId(int p) { return filtered.get(p).id; }
                    public View getView(int p, View c, ViewGroup par) {
                        TextView tv = (c instanceof TextView) ? (TextView) c : new TextView(ProberActivity.this);
                        UnionApi.ColItem it = filtered.get(p);
                        tv.setText("#" + it.id + "  " + it.name);
                        tv.setTextColor(UiTheme.ON_SURFACE);
                        tv.setTextSize(13f);
                        tv.setBackground(UiTheme.glass(ProberActivity.this, 10));
                        tv.setPadding(dp(12), dp(10), dp(12), dp(10));
                        return tv;
                    }
                };
                lv.setAdapter(colAd);
                LinearLayout.LayoutParams lvp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(290));
                lvp.topMargin = dp(8);
                root.addView(lv, lvp);

                et.addTextChangedListener(new TextWatcher() {
                    public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                    public void onTextChanged(CharSequence s, int a, int b, int c) {}
                    public void afterTextChanged(Editable s) {
                        String q = s == null ? "" : s.toString().trim().toLowerCase(Locale.ROOT);
                        filtered.clear();
                        for (UnionApi.ColItem it : source) {
                            if (q.isEmpty() || it.name.toLowerCase(Locale.ROOT).contains(q)
                                    || String.valueOf(it.id).contains(q)) {
                                filtered.add(it);
                                if (filtered.size() >= 150) break;
                            }
                        }
                        colAd.notifyDataSetChanged();
                    }
                });

                final android.app.Dialog[] ref = new android.app.Dialog[1];
                lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
                    public void onItemClick(AdapterView<?> parent, View view, int pos, long id) {
                        UnionApi.ColItem it = filtered.get(pos);
                        if (kind == 0) ProberPrefs.setUnionIconId(ProberActivity.this, String.valueOf(it.id), it.name);
                        else if (kind == 1) ProberPrefs.setUnionPlateId(ProberActivity.this, String.valueOf(it.id), it.name);
                        else ProberPrefs.setUnionCharaId(ProberActivity.this, String.valueOf(it.id), it.name);
                        updateUnionSummaryText(summaryTv);
                        if (ref[0] != null) ref[0].dismiss();
                        Toast.makeText(ProberActivity.this, "已选择：" + it.name, Toast.LENGTH_SHORT).show();
                    }
                });
                ref[0] = UiTheme.showGlassDialog(ProberActivity.this, kindTitle, root, "关闭", null, null);
            }
        });
    }

    private void showBest50PreviewDialog(final CreateBest50.SaveResult res) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        ImageView iv = new ImageView(this);
        iv.setAdjustViewBounds(true);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setImageBitmap(res.preview);
        iv.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                ZoomImageViewer.showPreviewOnly(ProberActivity.this, res.preview, "Best50 大图预览", res.uri);
            }
        });
        box.addView(iv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView pathTv = new TextView(this);
        pathTv.setText("已保存至：" + res.path + "（点击图片可双指放大查看）");
        pathTv.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        pathTv.setTextSize(11.5f);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = dp(8);
        box.addView(pathTv, plp);

        if (res.uri != null) {
            UiTheme.showGlassDialog(this, "Best50 已生成", box, "分享图片", new Runnable() {
                public void run() {
                    ZoomImageViewer.shareSavedResult(ProberActivity.this, res);
                }
            }, "关闭");
        } else {
            UiTheme.showGlassDialog(this, "Best50 已生成", box, "关闭", null, null);
        }
    }

    private void showPushAdviceDialog() {
        if (allRecords.isEmpty()) {
            Toast.makeText(this, "请先等待查分数据加载完成", Toast.LENGTH_SHORT).show();
            return;
        }
        final int b35Floor = b35.size() >= 35 ? b35.get(34).computedRating() : 0;
        final int b15Floor = b15.size() >= 15 ? b15.get(14).computedRating() : 0;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        final int[] modeRef = new int[]{currentTab}; // 0=B35, 1=B15
        LinearLayout segRow = new LinearLayout(this);
        final LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);

        final Runnable renderBody = new Runnable() {
            public void run() {
                body.removeAllViews();
                boolean isNew = (modeRef[0] == 1);
                int floor = isNew ? b15Floor : b35Floor;
                List<ProberRecord> activeTop = isNew ? b15 : b35;
                int limit = isNew ? 15 : 35;

                TextView sum = new TextView(ProberActivity.this);
                sum.setText((isNew ? "现行 B15 " : "历史 B35 ") + "地板单曲 Rating：" + floor
                        + (activeTop.size() < limit ? "（未满 " + limit + " 首，任意合格新成绩即可加分）" : ""));
                sum.setTextColor(UiTheme.ON_SURFACE_VARIANT);
                sum.setTextSize(12f);
                sum.setPadding(0, dp(8), 0, dp(6));
                body.addView(sum);

                // Target rating quick table (+1 / +3 / +5)
                LinearLayout matrixCard = new LinearLayout(ProberActivity.this);
                matrixCard.setOrientation(LinearLayout.VERTICAL);
                matrixCard.setBackground(UiTheme.glass(ProberActivity.this, 14));
                matrixCard.setPadding(dp(12), dp(10), dp(12), dp(10));

                TextView mh = new TextView(ProberActivity.this);
                mh.setText("吃分目标对照（替换地板所需最低定数）");
                mh.setTextColor(UiTheme.PRIMARY);
                mh.setTextSize(12.5f);
                mh.setTypeface(Typeface.DEFAULT_BOLD);
                matrixCard.addView(mh);

                int[] deltas = {1, 2, 3, 5};
                for (int d : deltas) {
                    int targetRa = floor + d;
                    String dsSsp = minDsForTarget(targetRa, 995000);
                    String dsSss = minDsForTarget(targetRa, 1000000);
                    String dsSssp = minDsForTarget(targetRa, 1005000);
                    TextView rowTv = new TextView(ProberActivity.this);
                    rowTv.setText(String.format(Locale.US,
                            "净赚 +%d (目标 Ra %d)：鸟加 %s · 鸟 %s · 99.5%% %s",
                            d, targetRa, dsSssp, dsSss, dsSsp));
                    rowTv.setTextColor(UiTheme.ON_SURFACE);
                    rowTv.setTextSize(11.5f);
                    rowTv.setPadding(0, dp(4), 0, 0);
                    matrixCard.addView(rowTv);
                }
                body.addView(matrixCard);

                // Personal upgradeable candidates (already played in this pool with <100.5%)
                final List<ProberRecord> cands = new ArrayList<>();
                final List<Integer> candGains = new ArrayList<>();
                for (ProberRecord r : allRecords) {
                    if (r.title != null && r.title.trim().startsWith("[")) continue;
                    if (Model.byDfId(r.songId) == null) continue;
                    if (Model.isCnNew(r.songId) != isNew) continue;
                    if (r.achievements >= 100.5) continue;
                    int curRa = r.computedRating();
                    int base = Math.max(curRa, floor);
                    int ssspRa = RatingCalc.achievementToRating((int) Math.round(r.ds * 10.0), 1005000);
                    int gain = ssspRa - base;
                    if (gain > 0) {
                        cands.add(r);
                    }
                }
                Collections.sort(cands, new Comparator<ProberRecord>() {
                    public int compare(ProberRecord a, ProberRecord b) {
                        int baseA = Math.max(a.computedRating(), modeRef[0] == 1 ? b15Floor : b35Floor);
                        int baseB = Math.max(b.computedRating(), modeRef[0] == 1 ? b15Floor : b35Floor);
                        int gainA = RatingCalc.achievementToRating((int) Math.round(a.ds * 10.0), 1005000) - baseA;
                        int gainB = RatingCalc.achievementToRating((int) Math.round(b.ds * 10.0), 1005000) - baseB;
                        // Prioritize songs already close to 100.5% (>=99.0%) with good gain
                        double scoreA = gainA + (a.achievements >= 99.5 ? 6.0 : (a.achievements >= 99.0 ? 3.0 : 0.0));
                        double scoreB = gainB + (b.achievements >= 99.5 ? 6.0 : (b.achievements >= 99.0 ? 3.0 : 0.0));
                        return Double.compare(scoreB, scoreA);
                    }
                });

                TextView ch = new TextView(ProberActivity.this);
                ch.setText("已游玩高收益推分曲（鸟加可涨分 Top " + Math.min(12, cands.size()) + "）");
                ch.setTextColor(UiTheme.PRIMARY);
                ch.setTextSize(12.5f);
                ch.setTypeface(Typeface.DEFAULT_BOLD);
                ch.setPadding(0, dp(10), 0, dp(4));
                body.addView(ch);

                if (cands.isEmpty()) {
                    TextView emp = new TextView(ProberActivity.this);
                    emp.setText("当前分区暂无可再通过已有成绩提升的谱面，可尝试新曲！");
                    emp.setTextColor(UiTheme.ON_SURFACE_VARIANT);
                    emp.setTextSize(12f);
                    body.addView(emp);
                } else {
                    int show = Math.min(12, cands.size());
                    for (int i = 0; i < show; i++) {
                        final ProberRecord r = cands.get(i);
                        int lx10 = (int) Math.round(r.ds * 10.0);
                        int curRa = r.computedRating();
                        int base = Math.max(curRa, floor);
                        int sssRa = RatingCalc.achievementToRating(lx10, 1000000);
                        int ssspRa = RatingCalc.achievementToRating(lx10, 1005000);
                        int gainSss = Math.max(0, sssRa - base);
                        int gainSssp = ssspRa - base;

                        LinearLayout row = new LinearLayout(ProberActivity.this);
                        row.setOrientation(LinearLayout.VERTICAL);
                        row.setBackground(UiTheme.glass(ProberActivity.this, 12));
                        row.setPadding(dp(10), dp(8), dp(10), dp(8));
                        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        if (i > 0) rlp.topMargin = dp(6);

                        TextView tTv = new TextView(ProberActivity.this);
                        tTv.setText(r.diffShortLabel() + " " + r.ds + " · " + r.title);
                        tTv.setTextColor(UiTheme.ON_SURFACE);
                        tTv.setTextSize(12.5f);
                        tTv.setTypeface(Typeface.DEFAULT_BOLD);
                        tTv.setMaxLines(1);
                        tTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
                        row.addView(tTv);

                        TextView dTv = new TextView(ProberActivity.this);
                        dTv.setText(String.format(Locale.US,
                                "当前 %.4f%% (Ra %d) → 鸟+%d / 鸟加+%d",
                                r.achievements, curRa, gainSss, gainSssp));
                        dTv.setTextColor(UiTheme.PRIMARY);
                        dTv.setTextSize(11.5f);
                        row.addView(dTv);

                        row.setOnClickListener(new View.OnClickListener() {
                            public void onClick(View v) {
                                Model.Song s = Model.byDfId(r.songId);
                                if (s != null) {
                                    Intent it = new Intent(ProberActivity.this, DetailActivity.class);
                                    it.putExtra("songId", s.id);
                                    startActivity(it);
                                }
                            }
                        });
                        body.addView(row, rlp);
                    }
                }
            }
        };

        UiTheme.buildSegmentedBar(this, segRow, new String[]{"历史 B35", "现行 B15"}, modeRef,
                new UiTheme.OnSegmentSelected() {
                    public void onSelect(int idx) { renderBody.run(); }
                });
        root.addView(segRow);
        root.addView(body);
        renderBody.run();
        UiTheme.showGlassDialog(this, "推分建议计算", root, "关闭", null, null);
    }

    private static String minDsForTarget(int targetRa, int achiX10000) {
        if (targetRa <= 0) return "任意";
        for (int lx10 = 10; lx10 <= 150; lx10++) {
            if (RatingCalc.achievementToRating(lx10, achiX10000) >= targetRa) {
                return String.format(Locale.US, "%.1f", lx10 / 10.0);
            }
        }
        return "超纲";
    }

    private class RecordAdapter extends BaseAdapter {
        private List<ProberRecord> active() { return currentTab == 0 ? oldList : newList; }
        private int splitAt() { return currentTab == 0 ? 35 : 15; }

        public int getCount() {
            List<ProberRecord> l = active();
            int sp = splitAt();
            return l.size() > sp ? l.size() + 1 : l.size();
        }

        public int getViewTypeCount() { return 2; }

        public int getItemViewType(int pos) {
            List<ProberRecord> l = active();
            int sp = splitAt();
            return (l.size() > sp && pos == sp) ? 1 : 0;
        }

        public Object getItem(int pos) {
            List<ProberRecord> l = active();
            int sp = splitAt();
            if (l.size() > sp && pos == sp) return null;
            int idx = (l.size() > sp && pos > sp) ? pos - 1 : pos;
            return l.get(idx);
        }

        public long getItemId(int pos) { return pos; }

        public View getView(int pos, View convert, ViewGroup parent) {
            if (getItemViewType(pos) == 1) {
                TextView div = (convert instanceof TextView) ? (TextView) convert : new TextView(ProberActivity.this);
                div.setText(currentTab == 0 ? "───── best 35 分界线 ─────" : "───── best 15 分界线 ─────");
                div.setTextColor(0xFF344494);
                div.setTextSize(12f);
                div.setTypeface(Typeface.DEFAULT_BOLD);
                div.setGravity(Gravity.CENTER);
                div.setBackground(UiTheme.glass(ProberActivity.this, 12));
                div.setPadding(dp(8), dp(8), dp(8), dp(8));
                return div;
            }

            LinearLayout outer;
            if (convert == null || convert instanceof TextView) {
                outer = new LinearLayout(ProberActivity.this);
                outer.setOrientation(LinearLayout.HORIZONTAL);
                outer.setPadding(dp(4), dp(4), dp(6), dp(4));

                FrameLayout jacketBox = new FrameLayout(ProberActivity.this);
                jacketBox.setTag("jacketBox");
                jacketBox.setPadding(dp(3), dp(3), dp(3), dp(3));
                ImageView iv = new ImageView(ProberActivity.this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setTag("cover");
                jacketBox.addView(iv, new FrameLayout.LayoutParams(dp(64), dp(64)));
                outer.addView(jacketBox);

                LinearLayout mid = new LinearLayout(ProberActivity.this);
                mid.setOrientation(LinearLayout.VERTICAL);
                mid.setPadding(dp(8), dp(2), dp(6), dp(2));

                LinearLayout top = new LinearLayout(ProberActivity.this);
                top.setOrientation(LinearLayout.HORIZONTAL);
                top.setGravity(Gravity.CENTER_VERTICAL);
                TextView diffBadge = new TextView(ProberActivity.this);
                diffBadge.setTag("diffBadge");
                diffBadge.setTextColor(0xFFFFFFFF);
                diffBadge.setTextSize(10.5f);
                diffBadge.setTypeface(Typeface.DEFAULT_BOLD);
                diffBadge.setPadding(dp(6), dp(1), dp(6), dp(1));
                top.addView(diffBadge);

                TextView title = new TextView(ProberActivity.this);
                title.setTag("title");
                title.setTextColor(0xFF1B2030);
                title.setTextSize(14f);
                title.setTypeface(Typeface.DEFAULT_BOLD);
                title.setMaxLines(1);
                title.setEllipsize(android.text.TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                tlp.leftMargin = dp(6);
                top.addView(title, tlp);
                mid.addView(top);

                LinearLayout statsRow = new LinearLayout(ProberActivity.this);
                statsRow.setOrientation(LinearLayout.HORIZONTAL);
                statsRow.setGravity(Gravity.CENTER_VERTICAL);
                LinearLayout.LayoutParams srp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                srp.topMargin = dp(5);

                TextView acc = new TextView(ProberActivity.this);
                acc.setTag("acc");
                acc.setTextColor(0xFF1B2030);
                acc.setTextSize(13.5f);
                acc.setTypeface(Typeface.DEFAULT_BOLD);
                statsRow.addView(acc);

                TextView ra = new TextView(ProberActivity.this);
                ra.setTag("ra");
                ra.setTextColor(0xFF283556);
                ra.setTextSize(12f);
                ra.setTypeface(Typeface.DEFAULT_BOLD);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.leftMargin = dp(8);
                statsRow.addView(ra, rlp);
                mid.addView(statsRow, srp);

                LinearLayout iconsRow = new LinearLayout(ProberActivity.this);
                iconsRow.setOrientation(LinearLayout.HORIZONTAL);
                iconsRow.setGravity(Gravity.CENTER_VERTICAL);
                LinearLayout.LayoutParams irp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                irp.topMargin = dp(4);

                ImageView rankIv = new ImageView(ProberActivity.this); rankIv.setTag("rank");
                ImageView fcIv = new ImageView(ProberActivity.this); fcIv.setTag("fc");
                ImageView fsIv = new ImageView(ProberActivity.this); fsIv.setTag("fs");
                ImageView typeIv = new ImageView(ProberActivity.this); typeIv.setTag("type");

                iconsRow.addView(rankIv, new LinearLayout.LayoutParams(dp(48), dp(20)));
                LinearLayout.LayoutParams fcp = new LinearLayout.LayoutParams(dp(24), dp(24)); fcp.leftMargin = dp(4);
                iconsRow.addView(fcIv, fcp);
                LinearLayout.LayoutParams fsp = new LinearLayout.LayoutParams(dp(24), dp(24)); fsp.leftMargin = dp(2);
                iconsRow.addView(fsIv, fsp);
                LinearLayout.LayoutParams typ = new LinearLayout.LayoutParams(dp(50), dp(16)); typ.leftMargin = dp(6);
                iconsRow.addView(typeIv, typ);

                mid.addView(iconsRow, irp);
                outer.addView(mid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            } else {
                outer = (LinearLayout) convert;
            }

            ProberRecord r = (ProberRecord) getItem(pos);
            int mainCol = r.getMainColor();
            int shCol = r.getShadowColor();
            outer.setBackground(UiTheme.round(ProberActivity.this, (mainCol & 0x00FFFFFF) | 0xEC000000, 18, shCol));
            outer.setElevation(dp(2));

            FrameLayout jacketBox = (FrameLayout) outer.findViewWithTag("jacketBox");
            jacketBox.setBackground(UiTheme.round(ProberActivity.this, shCol, 10, 0));

            TextView diffBadge = (TextView) outer.findViewWithTag("diffBadge");
            diffBadge.setText(r.diffShortLabel() + " " + r.ds);
            diffBadge.setBackground(UiTheme.round(ProberActivity.this, shCol, 6, 0));

            TextView title = (TextView) outer.findViewWithTag("title");
            title.setText(r.title);

            TextView acc = (TextView) outer.findViewWithTag("acc");
            acc.setText(String.format(Locale.getDefault(), "%.4f%%", r.achievements));

            TextView ra = (TextView) outer.findViewWithTag("ra");
            int calcRa = r.computedRating();
            int maxRa = (int) (r.ds * 22.512);
            ra.setText("Ra " + calcRa + "/" + maxRa);

            ImageView cover = (ImageView) outer.findViewWithTag("cover");
            Model.Song s = Model.byDfId(r.songId);
            if (s != null) {
                Covers.loadInto(ProberActivity.this, s.id, dp(64), cover);
            } else {
                // Keep cover's "cover" view tag intact when clearing async target on recycled rows
                Covers.loadInto(ProberActivity.this, null, dp(64), cover);
                cover.setImageBitmap(Covers.loadAssetCached(ProberActivity.this, "prober/mmd_song_jacket_placeholder.png"));
            }

            ((ImageView) outer.findViewWithTag("rank")).setImageBitmap(Covers.loadAssetCached(ProberActivity.this, r.getRankAsset()));
            ((ImageView) outer.findViewWithTag("fc")).setImageBitmap(Covers.loadAssetCached(ProberActivity.this, r.getFcAsset()));
            ((ImageView) outer.findViewWithTag("fs")).setImageBitmap(Covers.loadAssetCached(ProberActivity.this, r.getFsAsset()));
            ((ImageView) outer.findViewWithTag("type")).setImageBitmap(Covers.loadAssetCached(ProberActivity.this, r.getTypeAsset()));

            return outer;
        }
    }
}
