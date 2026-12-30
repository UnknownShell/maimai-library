package com.maimai.library;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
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
import java.util.Map;

/** Diving-Fish Prober B35 / B15 list + Best50 image export. */
public class ProberActivity extends Activity {

    private static final int REQ_STORAGE = 4201;

    private UiTheme.PageShell shell;
    private TextView tabOld, tabNew, statusView, saveBtn, themeBtn;
    private View refreshBtn;
    private View refreshIconView;
    private android.animation.ObjectAnimator refreshSpinAnim;
    private TextView totalRatingTv, b35ChipTv, b15ChipTv, floorChipTv, scopeTv;
    private ProgressBar loadingBar;
    private ListView listView;

    private final List<ProberRecord> allRecords = new ArrayList<>();
    private final List<ProberRecord> oldList = new ArrayList<>();
    private final List<ProberRecord> newList = new ArrayList<>();
    private final List<ProberRecord> b35 = new ArrayList<>();
    private final List<ProberRecord> b15 = new ArrayList<>();
    private int currentTab = 0; // 0 = old(B35), 1 = new(B15)
    private float swipeDownX = 0f, swipeDownY = 0f;
    private boolean swipeTracking = false;
    private RecordAdapter adapter;
    private boolean unmatchedShown = false;

    private int dp(float v) { return UiTheme.dp(this, v); }

    private void setLoadingActive(boolean active) {
        if (loadingBar != null) loadingBar.setVisibility(active ? View.VISIBLE : View.GONE);
        if (refreshIconView == null) return;
        if (active) {
            if (refreshSpinAnim == null) {
                refreshSpinAnim = android.animation.ObjectAnimator.ofFloat(refreshIconView, "rotation", 0f, 360f);
                refreshSpinAnim.setDuration(900L);
                refreshSpinAnim.setRepeatCount(android.animation.ValueAnimator.INFINITE);
                refreshSpinAnim.setInterpolator(new android.view.animation.LinearInterpolator());
            }
            if (!refreshSpinAnim.isStarted()) refreshSpinAnim.start();
        } else {
            if (refreshSpinAnim != null && refreshSpinAnim.isRunning()) refreshSpinAnim.cancel();
            refreshIconView.setRotation(0f);
        }
    }

    @Override protected void onDestroy() {
        if (refreshSpinAnim != null) {
            refreshSpinAnim.cancel();
            refreshSpinAnim = null;
        }
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (shell != null && shell.handleBack(this)) return;
        super.onBackPressed();
    }

    @Override public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
        if (listView != null && ev != null) {
            int action = ev.getActionMasked();
            if (action == android.view.MotionEvent.ACTION_DOWN) {
                android.graphics.Rect rect = new android.graphics.Rect();
                swipeTracking = listView.getGlobalVisibleRect(rect)
                        && rect.contains((int) ev.getRawX(), (int) ev.getRawY());
                swipeDownX = ev.getRawX();
                swipeDownY = ev.getRawY();
            } else if (action == android.view.MotionEvent.ACTION_UP && swipeTracking) {
                swipeTracking = false;
                float dx = ev.getRawX() - swipeDownX;
                float dy = ev.getRawY() - swipeDownY;
                if (Math.abs(dx) > dp(64) && Math.abs(dx) > Math.abs(dy) * 1.8f) {
                    int next = dx < 0 ? 1 : 0;
                    if (next != currentTab) {
                        android.view.MotionEvent cancelEv = android.view.MotionEvent.obtain(ev);
                        cancelEv.setAction(android.view.MotionEvent.ACTION_CANCEL);
                        super.dispatchTouchEvent(cancelEv);
                        cancelEv.recycle();
                        switchTab(next);
                        return true;
                    }
                }
            } else if (action == android.view.MotionEvent.ACTION_CANCEL) {
                swipeTracking = false;
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override protected void onResume() {
        super.onResume();
        if (shell != null) shell.recreateIfThemeChanged(this);
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Model.ensureLoaded(this);

        shell = new UiTheme.PageShell(this, "舞萌DX查分器", "B35 + B15 成绩与导出");

        // Circular refresh icon button in TopAppBar (custom Canvas vector for exact centering)
        FrameLayout refreshWrap = new FrameLayout(this);
        refreshWrap.setContentDescription("刷新成绩");
        refreshWrap.setBackground(UiTheme.round(this, UiTheme.SURFACE_HIGH, 20, UiTheme.OUTLINE_VARIANT));
        refreshWrap.setElevation(dp(2));
        final int iconColor = UiTheme.ON_SURFACE;
        View refreshIcon = new View(this) {
            private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.RectF oval = new android.graphics.RectF();
            private final android.graphics.Path arrow = new android.graphics.Path();
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                super.onDraw(canvas);
                float size = Math.min(getWidth(), getHeight());
                float cx = getWidth() / 2f;
                float cy = getHeight() / 2f;
                float r = size * 0.168f;
                float sw = size * 0.052f;
                p.setColor(iconColor);
                p.setStyle(android.graphics.Paint.Style.STROKE);
                p.setStrokeWidth(sw);
                p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                p.setStrokeJoin(android.graphics.Paint.Join.ROUND);
                oval.set(cx - r, cy - r, cx + r, cy + r);
                canvas.drawArc(oval, 22f, 286f, false, p);

                double th = Math.toRadians(308.0);
                float ex = (float) (cx + r * Math.cos(th));
                float ey = (float) (cy + r * Math.sin(th));
                float tx = (float) (-Math.sin(th));
                float ty = (float) (Math.cos(th));
                float nx = (float) (Math.cos(th));
                float ny = (float) (Math.sin(th));
                float tipLen = size * 0.098f;
                float halfBase = size * 0.074f;
                arrow.reset();
                arrow.moveTo(ex + tx * tipLen * 0.78f, ey + ty * tipLen * 0.78f);
                arrow.lineTo(ex - tx * tipLen * 0.18f + nx * halfBase, ey - ty * tipLen * 0.18f + ny * halfBase);
                arrow.lineTo(ex - tx * tipLen * 0.18f - nx * halfBase, ey - ty * tipLen * 0.18f - ny * halfBase);
                arrow.close();
                p.setStyle(android.graphics.Paint.Style.FILL);
                canvas.drawPath(arrow, p);
            }
        };
        refreshIconView = refreshIcon;
        refreshWrap.addView(refreshIcon, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        refreshBtn = refreshWrap;
        LinearLayout.LayoutParams rblp = new LinearLayout.LayoutParams(dp(40), dp(40));
        rblp.leftMargin = dp(8);
        shell.headerRow.addView(refreshWrap, rblp);
        shell.setOnTitleDoubleTap(new Runnable() {
            public void run() { if (listView != null) listView.smoothScrollToPosition(0); }
        });

        // B50 Summary Dashboard Card (MD3 translucent tonal glass over DynamicBgView)
        boolean dark = UiTheme.isCurrentlyDark();
        LinearLayout heroCard = new LinearLayout(this);
        heroCard.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable heroGrad = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                dark ? new int[]{0xC81E2448, 0xBC2E1D4D} : new int[]{0xDCE6E8FF, 0xDCF2E8FC});
        heroGrad.setCornerRadius(dp(20));
        heroGrad.setStroke(dp(1), UiTheme.OUTLINE_VARIANT);
        heroCard.setBackground(heroGrad);
        heroCard.setElevation(dp(2));
        heroCard.setPadding(dp(14), dp(13), dp(14), dp(13));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = dp(10);

        // Top meta row: source/counts left + compact single-line B15 scope pill right
        LinearLayout heroMetaRow = new LinearLayout(this);
        heroMetaRow.setOrientation(LinearLayout.HORIZONTAL);
        heroMetaRow.setGravity(Gravity.CENTER_VERTICAL);

        statusView = new TextView(this);
        statusView.setText("正在加载查分数据...");
        statusView.setTextColor(dark ? 0xFFC7CEFF : 0xFF3E4582);
        statusView.setTextSize(10.5f);
        statusView.setTypeface(Typeface.DEFAULT_BOLD);
        statusView.setSingleLine(true);
        statusView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        heroMetaRow.addView(statusView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        scopeTv = new TextView(this);
        scopeTv.setText("B15 --");
        scopeTv.setTextColor(dark ? 0xFFDCE1FF : 0xFF282D78);
        scopeTv.setTextSize(10f);
        scopeTv.setTypeface(Typeface.DEFAULT_BOLD);
        scopeTv.setSingleLine(true);
        scopeTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        scopeTv.setBackground(UiTheme.round(this, dark ? 0x26FFFFFF : 0x99FFFFFF, 8, dark ? 0x33A5B4FC : 0x40636DF2));
        scopeTv.setPadding(dp(7), dp(2), dp(7), dp(2));
        LinearLayout.LayoutParams sclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sclp.leftMargin = dp(8);
        heroMetaRow.addView(scopeTv, sclp);
        heroCard.addView(heroMetaRow);

        totalRatingTv = new TextView(this);
        totalRatingTv.setText("--");
        totalRatingTv.setTextColor(dark ? 0xFFFFFFFF : 0xFF151866);
        totalRatingTv.setTextSize(29f);
        totalRatingTv.setTypeface(Typeface.DEFAULT_BOLD);
        totalRatingTv.setIncludeFontPadding(false);
        LinearLayout.LayoutParams trlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trlp.topMargin = dp(3);
        heroCard.addView(totalRatingTv, trlp);

        LinearLayout pillRow = new LinearLayout(this);
        pillRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams prlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prlp.topMargin = dp(6);

        b35ChipTv = makeHeroStatPill("B35 --", dark);
        b15ChipTv = makeHeroStatPill("B15 --", dark);
        floorChipTv = makeHeroStatPill("地板 --", dark);
        LinearLayout.LayoutParams p2lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p2lp.leftMargin = dp(6);
        LinearLayout.LayoutParams p3lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p3lp.leftMargin = dp(6);
        pillRow.addView(b35ChipTv);
        pillRow.addView(b15ChipTv, p2lp);
        pillRow.addView(floorChipTv, p3lp);
        heroCard.addView(pillRow, prlp);

        // Action row inside dashboard card (生成 B50 + 推分建议 + 模板)
        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams arp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        arp.topMargin = dp(10);

        saveBtn = UiTheme.makeBtn(this, "生成 B50", false);
        saveBtn.setTextSize(12f);
        saveBtn.setTextColor(UiTheme.ON_PRIMARY_CONTAINER);
        saveBtn.setBackground(UiTheme.round(this, UiTheme.PRIMARY_CONTAINER, 14, UiTheme.OUTLINE_VARIANT));
        saveBtn.setPadding(dp(8), dp(8), dp(8), dp(8));

        TextView adviceBtn = new TextView(this);
        adviceBtn.setText("💡 推分建议");
        adviceBtn.setGravity(Gravity.CENTER);
        adviceBtn.setTextSize(12f);
        adviceBtn.setTypeface(Typeface.DEFAULT_BOLD);
        adviceBtn.setTextColor(dark ? 0xFFFDE68A : 0xFF8A4B00);
        adviceBtn.setBackground(UiTheme.round(this,
                dark ? 0x26FFD882 : 0xCCFDF0CC, 14,
                dark ? 0x66FDBA4D : 0x66D98A1A));
        adviceBtn.setPadding(dp(8), dp(8), dp(8), dp(8));
        adviceBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showPushAdviceDialog(); }
        });

        themeBtn = new TextView(this);
        themeBtn.setText("🎨 " + resolveThemeLabel(ProberPrefs.getB50Theme(this)));
        themeBtn.setGravity(Gravity.CENTER);
        themeBtn.setTextSize(11.5f);
        themeBtn.setTypeface(Typeface.DEFAULT_BOLD);
        themeBtn.setSingleLine(true);
        themeBtn.setEllipsize(android.text.TextUtils.TruncateAt.END);
        themeBtn.setTextColor(UiTheme.ON_SURFACE);
        themeBtn.setBackground(UiTheme.round(this, UiTheme.SURFACE_HIGH, 14, UiTheme.OUTLINE_VARIANT));
        themeBtn.setPadding(dp(8), dp(8), dp(8), dp(8));

        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        LinearLayout.LayoutParams lpA = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.05f);
        lpA.leftMargin = dp(6);
        LinearLayout.LayoutParams lpT = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.95f);
        lpT.leftMargin = dp(6);
        actionRow.addView(saveBtn, lp1);
        actionRow.addView(adviceBtn, lpA);
        actionRow.addView(themeBtn, lpT);
        heroCard.addView(actionRow, arp);
        shell.root.addView(heroCard, hlp);

        // Old / New tab switcher (unified MD3 tonal segmented bar)
        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setBackground(UiTheme.round(this, UiTheme.SURFACE, 18, UiTheme.OUTLINE));
        tabs.setPadding(dp(2), dp(2), dp(2), dp(2));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(8);

        tabOld = UiTheme.makeBtn(this, "历史版本：0", false);
        tabOld.setTextSize(12f);
        tabOld.setPadding(dp(6), dp(7), dp(6), dp(7));
        tabOld.setBackground(UiTheme.round(this, UiTheme.SECONDARY_CONTAINER, 16, 0));
        tabOld.setTextColor(UiTheme.ON_SECONDARY_CONTAINER);
        tabNew = UiTheme.makeBtn(this, "现行版本：0", false);
        tabNew.setTextSize(12f);
        tabNew.setPadding(dp(6), dp(7), dp(6), dp(7));
        tabNew.setBackground(null);
        tabNew.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        LinearLayout.LayoutParams tl1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams tl2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tabs.addView(tabOld, tl1);
        tabs.addView(tabNew, tl2);
        shell.root.addView(tabs, tlp);

        loadingBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        loadingBar.setIndeterminate(true);
        shell.root.addView(loadingBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(5)));

        listView = new ListView(this);
        listView.setVerticalScrollBarEnabled(false);
        listView.setDivider(null);
        listView.setDividerHeight(dp(8));
        listView.setClipToPadding(false);
        listView.setPadding(0, dp(4), 0, dp(16));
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
                        it.putExtra("chartType", "DX".equalsIgnoreCase(rec.type) ? "DX" : "STD");
                        it.putExtra("diffIdx", rec.levelIndex);
                        startActivity(it);
                    }
                }
            }
        });

        loadRecords();
        DetailTools.fetchChartStatsAsync(this, null);
    }

    private TextView makeHeroStatPill(String text, boolean dark) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(10f);
        tv.setSingleLine(true);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(dark ? 0xFFE4E8FF : 0xFF211E3A);
        tv.setBackground(UiTheme.round(this, dark ? 0x22FFFFFF : 0xA8FFFFFF, 7, 0));
        tv.setPadding(dp(6), dp(2.5f), dp(6), dp(2.5f));
        return tv;
    }

    private static String compactB15Scope(String scope) {
        if (scope == null || scope.trim().isEmpty()) return "B15 --";
        String s = scope.replace("舞萌DX ", "").replace("舞萌 ", "")
                .replaceAll("\\s*\\+\\s*", " / ").trim();
        return "B15 · " + s;
    }

    private void switchTab(int t) {
        currentTab = t;
        tabOld.setBackground(t == 0 ? UiTheme.round(this, UiTheme.SECONDARY_CONTAINER, 16, 0) : null);
        tabOld.setTextColor(t == 0 ? UiTheme.ON_SECONDARY_CONTAINER : UiTheme.ON_SURFACE_VARIANT);
        tabNew.setBackground(t == 1 ? UiTheme.round(this, UiTheme.SECONDARY_CONTAINER, 16, 0) : null);
        tabNew.setTextColor(t == 1 ? UiTheme.ON_SECONDARY_CONTAINER : UiTheme.ON_SURFACE_VARIANT);
        if (floorChipTv != null) {
            List<ProberRecord> pool = (t == 0) ? b35 : b15;
            int fl = pool.isEmpty() ? 0 : pool.get(pool.size() - 1).computedRating();
            floorChipTv.setText(fl > 0 ? ("地板 " + fl) : "地板 --");
        }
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
            setLoadingActive(true);
            statusView.setText(hasCache
                    ? "已加载缓存 · 正在后台同步落雪成绩..."
                    : "正在同步落雪个人 API 成绩...");
            LxnsApi.syncPersonalScoresAsync(this, lxTok, new DataSourceManager.UpdateCallback() {
                public void onDone(boolean ok, String message) {
                    setLoadingActive(false);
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
        setLoadingActive(true);
        statusView.setText(hasCache
                ? "已加载缓存 · 正在后台刷新水鱼成绩..."
                : "正在向水鱼网请求成绩...");
        ProberApi.fetchRecords(this, cookie, new ProberApi.RecordsCallback() {
            public void onSuccess(String rawJson, JSONObject root, boolean fromCache) {
                setLoadingActive(false);
                if (ProberPrefs.getUseDivingFishNickname(ProberActivity.this)) {
                    ProberPrefs.saveDivingFishNickname(ProberActivity.this, root.optString("nickname", ""));
                }
                JSONArray arr = root.optJSONArray("records");
                allRecords.clear();
                allRecords.addAll(ProberRecord.parseArray(arr));
                rebuildLists(fromCache);
            }

            public void onError(String message, boolean needRelogin) {
                setLoadingActive(false);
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
        int totalRa = oldSum + newSum;
        if (totalRatingTv != null) {
            totalRatingTv.setText(String.format(Locale.US, "%,d", totalRa));
        }
        if (b35ChipTv != null) b35ChipTv.setText("B35 " + oldSum);
        if (b15ChipTv != null) b15ChipTv.setText("B15 " + newSum);
        if (floorChipTv != null) {
            List<ProberRecord> pool = (currentTab == 0) ? b35 : b15;
            int fl = pool.isEmpty() ? 0 : pool.get(pool.size() - 1).computedRating();
            floorChipTv.setText(fl > 0 ? ("地板 " + fl) : "地板 --");
        }
        if (scopeTv != null) {
            scopeTv.setText(compactB15Scope(scope));
        }
        statusView.setText((fromCache ? "[缓存] " : srcTag) + "历史 " + oldList.size() + " / 现行 " + newList.size());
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
        setLoadingActive(true);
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
                                setLoadingActive(false);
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
                setLoadingActive(false);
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
                    themeBtn.setText("🎨 " + resolveThemeLabel(key));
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
                lv.setVerticalScrollBarEnabled(false);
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

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        final int[] modeRef = new int[]{currentTab}; // 0=B35, 1=B15
        LinearLayout segRow = new LinearLayout(this);
        final LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        final android.app.Dialog[] dlgRef = new android.app.Dialog[1];
        final boolean[] statsFinished = new boolean[]{DetailTools.getCachedChartStats() != null};

        final Runnable renderBody = new Runnable() {
            public void run() {
                body.removeAllViews();
                boolean isNew = (modeRef[0] == 1);
                Map<Integer, List<DetailTools.ChartStat>> stats = DetailTools.getCachedChartStats();

                List<PushAdviceEngine.RecordItem> b35Items = toRecordItems(b35, stats);
                List<PushAdviceEngine.RecordItem> b15Items = toRecordItems(b15, stats);
                List<PushAdviceEngine.RecordItem> poolPlayed = toRecordItems(isNew ? newList : oldList, stats);
                List<PushAdviceEngine.ChartItem> poolCatalog = buildPoolCatalog(isNew, stats);

                final PushAdviceEngine.AdvicePlan plan = PushAdviceEngine.compute(
                        isNew, b35Items, b15Items, poolPlayed, poolCatalog, 10, 10);

                TextView sum = new TextView(ProberActivity.this);
                String poolName = isNew ? "现行 B15 " : "历史 B35 ";
                if (plan.floorRating > 0) {
                    sum.setText(String.format(Locale.US,
                            "%s地板单曲 Rating：%d · B50 均值定数 %s\n推荐定数区间：%s ~ %s（吃分新曲 %s ~ %s）",
                            poolName, plan.floorRating, fmtDs(plan.b50MedianDs),
                            fmtDs(plan.sweetLowDs), fmtDs(plan.sweetHighDs),
                            fmtDs(plan.catalogLowDs), fmtDs(plan.catalogHighDs)));
                } else {
                    sum.setText(String.format(Locale.US,
                            "%s当前 %d/%d 首（未满编，任意新曲合格成绩即可加总分）\nB50 均值定数 %s · 推荐定数区间：%s ~ %s",
                            poolName, plan.poolCount, plan.poolLimit,
                            fmtDs(plan.b50MedianDs), fmtDs(plan.sweetLowDs), fmtDs(plan.sweetHighDs)));
                }
                sum.setTextColor(UiTheme.ON_SURFACE_VARIANT);
                sum.setTextSize(12f);
                sum.setLineSpacing(dp(2), 1f);
                sum.setPadding(0, dp(8), 0, dp(6));
                body.addView(sum);

                // Target rating quick table (+1 / +2 / +3 / +5)
                int baseRefRa = plan.floorRating > 0 ? plan.floorRating : plan.b50AvgRating;
                if (baseRefRa > 0) {
                    LinearLayout matrixCard = new LinearLayout(ProberActivity.this);
                    matrixCard.setOrientation(LinearLayout.VERTICAL);
                    matrixCard.setBackground(UiTheme.glass(ProberActivity.this, 14));
                    matrixCard.setPadding(dp(12), dp(10), dp(12), dp(10));

                    TextView mh = new TextView(ProberActivity.this);
                    mh.setText(plan.floorRating > 0
                            ? "吃分目标对照（替换地板所需最低定数）"
                            : "参考目标对照（按 B50 均值 Ra " + baseRefRa + " 估算）");
                    mh.setTextColor(UiTheme.PRIMARY);
                    mh.setTextSize(12.5f);
                    mh.setTypeface(Typeface.DEFAULT_BOLD);
                    matrixCard.addView(mh);

                    int[] deltas = {1, 2, 3, 5};
                    for (int d : deltas) {
                        int targetRa = baseRefRa + d;
                        String dsSsp = minDsForTarget(targetRa, 995000);
                        String dsSss = minDsForTarget(targetRa, 1000000);
                        String dsSssp = minDsForTarget(targetRa, 1005000);
                        TextView rowTv = new TextView(ProberActivity.this);
                        rowTv.setText(String.format(Locale.US,
                                "净赚 +%d (Ra %d)：鸟加 %s · 鸟 %s · SS+ %s",
                                d, targetRa, dsSssp, dsSss, dsSsp));
                        rowTv.setTextColor(UiTheme.ON_SURFACE);
                        rowTv.setTextSize(11.5f);
                        rowTv.setPadding(0, dp(4), 0, 0);
                        matrixCard.addView(rowTv);
                    }
                    body.addView(matrixCard);
                }

                // Section 1: Played recommendations (B50-near + genuinely high-scored high-ds)
                TextView ch = new TextView(ProberActivity.this);
                ch.setText("已游玩推分建议（B50 附近 / 高分高定数 Top " + plan.playedList.size() + "）");
                ch.setTextColor(UiTheme.PRIMARY);
                ch.setTextSize(12.5f);
                ch.setTypeface(Typeface.DEFAULT_BOLD);
                ch.setPadding(0, dp(10), 0, dp(2));
                body.addView(ch);

                TextView chSub = new TextView(ProberActivity.this);
                chSub.setText("仅保留符合当前 B50 定数段或已打出高分的高定数曲，过滤低达成率盲目推荐");
                chSub.setTextColor(UiTheme.ON_SURFACE_VARIANT);
                chSub.setTextSize(11f);
                chSub.setPadding(0, 0, 0, dp(6));
                body.addView(chSub);

                if (plan.playedList.isEmpty()) {
                    TextView emp = new TextView(ProberActivity.this);
                    emp.setText("当前分区暂无符合实际的高性价比已游玩推分曲，可参考下方 B50 附近新曲！");
                    emp.setTextColor(UiTheme.ON_SURFACE_VARIANT);
                    emp.setTextSize(12f);
                    emp.setPadding(0, dp(2), 0, dp(6));
                    body.addView(emp);
                } else {
                    for (int i = 0; i < plan.playedList.size(); i++) {
                        final PushAdviceEngine.PlayedAdvice pa = plan.playedList.get(i);
                        final PushAdviceEngine.RecordItem r = pa.record;

                        LinearLayout row = new LinearLayout(ProberActivity.this);
                        row.setOrientation(LinearLayout.VERTICAL);
                        row.setBackground(UiTheme.glass(ProberActivity.this, 12));
                        row.setPadding(dp(10), dp(8), dp(10), dp(8));
                        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        if (i > 0) rlp.topMargin = dp(6);

                        LinearLayout topLine = new LinearLayout(ProberActivity.this);
                        topLine.setOrientation(LinearLayout.HORIZONTAL);
                        topLine.setGravity(Gravity.CENTER_VERTICAL);

                        TextView tTv = new TextView(ProberActivity.this);
                        tTv.setText(r.diffLabel + " " + fmtDs(r.ds) + " · " + r.title);
                        tTv.setTextColor(UiTheme.ON_SURFACE);
                        tTv.setTextSize(12.5f);
                        tTv.setTypeface(Typeface.DEFAULT_BOLD);
                        tTv.setMaxLines(1);
                        tTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
                        topLine.addView(tTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                        TextView badge = new TextView(ProberActivity.this);
                        if (pa.highScoreHighDs) {
                            badge.setText("高分高定数");
                            badge.setTextColor(UiTheme.ON_TERTIARY_CONTAINER);
                            badge.setBackground(UiTheme.round(ProberActivity.this, UiTheme.TERTIARY_CONTAINER, 8, 0));
                        } else {
                            badge.setText("距" + PushAdviceEngine.milestoneShortName(pa.firstTargetX10000)
                                    + " " + fmtGapPct(pa.firstGapPct));
                            badge.setTextColor(UiTheme.ON_PRIMARY_CONTAINER);
                            badge.setBackground(UiTheme.primaryContainerBg(ProberActivity.this, 8));
                        }
                        badge.setTextSize(10f);
                        badge.setTypeface(Typeface.DEFAULT_BOLD);
                        badge.setPadding(dp(6), dp(2), dp(6), dp(2));
                        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        blp.leftMargin = dp(6);
                        topLine.addView(badge, blp);
                        row.addView(topLine);

                        TextView dTv = new TextView(ProberActivity.this);
                        dTv.setText(formatPlayedAdviceLine(pa));
                        dTv.setTextColor(UiTheme.PRIMARY);
                        dTv.setTextSize(11.5f);
                        dTv.setPadding(0, dp(3), 0, 0);
                        row.addView(dTv);

                        if (r.fitDiff > 0 || r.globalAvg > 0) {
                            TextView mTv = new TextView(ProberActivity.this);
                            mTv.setText(formatStatsSubline(r.ds, r.fitDiff, r.globalAvg, -1.0));
                            mTv.setTextColor(UiTheme.ON_SURFACE_VARIANT);
                            mTv.setTextSize(10.5f);
                            mTv.setPadding(0, dp(2), 0, 0);
                            row.addView(mTv);
                        }

                        row.setOnClickListener(new View.OnClickListener() {
                            public void onClick(View v) {
                                openSongDetail(r.songKey, r.songId, r.title, r.type, r.levelIndex);
                            }
                        });
                        body.addView(row, rlp);
                    }
                }

                // Section 2: Unplayed / unpushed B50-near catalog recommendations
                TextView nh = new TextView(ProberActivity.this);
                nh.setText("B50 附近吃分新曲推荐（未出分 / 待补全 Top " + plan.catalogList.size() + "）");
                nh.setTextColor(UiTheme.PRIMARY);
                nh.setTextSize(12.5f);
                nh.setTypeface(Typeface.DEFAULT_BOLD);
                nh.setPadding(0, dp(12), 0, dp(2));
                body.addView(nh);

                TextView nhSub = new TextView(ProberActivity.this);
                nhSub.setText(stats != null
                        ? "已结合水鱼全服拟合定数，优先推荐同定数内更容易吃分的曲目"
                        : (statsFinished[0]
                            ? "定数区间 " + fmtDs(plan.catalogLowDs) + " ~ " + fmtDs(plan.catalogHighDs) + "（离线模式）"
                            : "定数区间 " + fmtDs(plan.catalogLowDs) + " ~ " + fmtDs(plan.catalogHighDs) + "（正在加载全服拟合定数...）"));
                nhSub.setTextColor(UiTheme.ON_SURFACE_VARIANT);
                nhSub.setTextSize(11f);
                nhSub.setPadding(0, 0, 0, dp(6));
                body.addView(nhSub);

                if (plan.catalogList.isEmpty()) {
                    TextView emp2 = new TextView(ProberActivity.this);
                    emp2.setText("当前定数区间暂无更多待补全曲目");
                    emp2.setTextColor(UiTheme.ON_SURFACE_VARIANT);
                    emp2.setTextSize(12f);
                    body.addView(emp2);
                } else {
                    for (int i = 0; i < plan.catalogList.size(); i++) {
                        final PushAdviceEngine.CatalogAdvice ca = plan.catalogList.get(i);
                        final PushAdviceEngine.ChartItem chItem = ca.chart;

                        LinearLayout row = new LinearLayout(ProberActivity.this);
                        row.setOrientation(LinearLayout.VERTICAL);
                        row.setBackground(UiTheme.glass(ProberActivity.this, 12));
                        row.setPadding(dp(10), dp(8), dp(10), dp(8));
                        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        if (i > 0) rlp.topMargin = dp(6);

                        LinearLayout topLine = new LinearLayout(ProberActivity.this);
                        topLine.setOrientation(LinearLayout.HORIZONTAL);
                        topLine.setGravity(Gravity.CENTER_VERTICAL);

                        TextView tTv = new TextView(ProberActivity.this);
                        tTv.setText(chItem.diffLabel + " " + fmtDs(chItem.ds) + " · " + chItem.title);
                        tTv.setTextColor(UiTheme.ON_SURFACE);
                        tTv.setTextSize(12.5f);
                        tTv.setTypeface(Typeface.DEFAULT_BOLD);
                        tTv.setMaxLines(1);
                        tTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
                        topLine.addView(tTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                        TextView badge = new TextView(ProberActivity.this);
                        if (chItem.fitDiff > 0 && chItem.ds - chItem.fitDiff >= 0.15) {
                            badge.setText(String.format(Locale.US, "拟合 %.2f 偏易", chItem.fitDiff));
                            badge.setTextColor(UiTheme.ON_PRIMARY_CONTAINER);
                            badge.setBackground(UiTheme.primaryContainerBg(ProberActivity.this, 8));
                        } else if (chItem.fitDiff > 0) {
                            badge.setText(String.format(Locale.US, "拟合 %.2f", chItem.fitDiff));
                            badge.setTextColor(UiTheme.ON_SURFACE_VARIANT);
                            badge.setBackground(UiTheme.chipBg(ProberActivity.this, false));
                        } else if (ca.prevAchievements >= 0) {
                            badge.setText(String.format(Locale.US, "曾打 %.1f%%", ca.prevAchievements));
                            badge.setTextColor(UiTheme.ON_SURFACE_VARIANT);
                            badge.setBackground(UiTheme.chipBg(ProberActivity.this, false));
                        } else {
                            badge.setText("未游玩");
                            badge.setTextColor(UiTheme.ON_SURFACE_VARIANT);
                            badge.setBackground(UiTheme.chipBg(ProberActivity.this, false));
                        }
                        badge.setTextSize(10f);
                        badge.setTypeface(Typeface.DEFAULT_BOLD);
                        badge.setPadding(dp(6), dp(2), dp(6), dp(2));
                        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        blp.leftMargin = dp(6);
                        topLine.addView(badge, blp);
                        row.addView(topLine);

                        TextView dTv = new TextView(ProberActivity.this);
                        dTv.setText(formatCatalogAdviceLine(plan.floorRating, ca));
                        dTv.setTextColor(UiTheme.PRIMARY);
                        dTv.setTextSize(11.5f);
                        dTv.setPadding(0, dp(3), 0, 0);
                        row.addView(dTv);

                        if (chItem.fitDiff > 0 || chItem.globalAvg > 0 || chItem.sssRate >= 0) {
                            TextView mTv = new TextView(ProberActivity.this);
                            mTv.setText(formatStatsSubline(chItem.ds, chItem.fitDiff, chItem.globalAvg, chItem.sssRate));
                            mTv.setTextColor(UiTheme.ON_SURFACE_VARIANT);
                            mTv.setTextSize(10.5f);
                            mTv.setPadding(0, dp(2), 0, 0);
                            row.addView(mTv);
                        }

                        row.setOnClickListener(new View.OnClickListener() {
                            public void onClick(View v) {
                                openSongDetail(chItem.songKey, chItem.songId, chItem.title, chItem.type, chItem.levelIndex);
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
        dlgRef[0] = UiTheme.showGlassDialog(this, "推分建议计算", root, "关闭", null, null);

        if (DetailTools.getCachedChartStats() == null) {
            DetailTools.fetchChartStatsAsync(this, new DetailTools.ChartStatsCallback() {
                public void onReady(Map<Integer, List<DetailTools.ChartStat>> map) {
                    statsFinished[0] = true;
                    if (!isFinishing() && !isDestroyed()
                            && dlgRef[0] != null && dlgRef[0].isShowing()) {
                        renderBody.run();
                    }
                }
            });
        }
    }

    private void openSongDetail(String songKey, int dfId, String title, String chartType, int diffIdx) {
        Model.Song s = (songKey != null && !songKey.isEmpty()) ? Model.byId(songKey) : null;
        if (s == null && dfId > 0) s = Model.byDfId(dfId);
        if (s == null) s = Model.findByUnionSong(dfId, title);
        if (s != null) {
            Intent it = new Intent(ProberActivity.this, DetailActivity.class);
            it.putExtra("songId", s.id);
            if (chartType != null && !chartType.isEmpty()) {
                it.putExtra("chartType", "DX".equalsIgnoreCase(chartType) ? "DX" : "STD");
            }
            if (diffIdx >= 0) {
                it.putExtra("diffIdx", diffIdx);
            }
            startActivity(it);
        }
    }

    private List<PushAdviceEngine.RecordItem> toRecordItems(
            List<ProberRecord> src,
            Map<Integer, List<DetailTools.ChartStat>> stats) {
        List<PushAdviceEngine.RecordItem> out = new ArrayList<>();
        if (src == null) return out;
        for (ProberRecord r : src) {
            if (r == null || r.songId >= 100000 || r.levelIndex < 0 || r.levelIndex > 4) continue;
            if (r.title != null && r.title.trim().startsWith("[")) continue;
            Model.Song s = Model.byDfId(r.songId);
            if (s == null) s = Model.findByUnionSong(r.songId, r.title);
            double ds = resolveRecordDs(r, s);
            if (ds <= 0) continue;

            PushAdviceEngine.RecordItem item = new PushAdviceEngine.RecordItem();
            item.songId = r.songId;
            item.songKey = (s != null && s.id != null) ? s.id : "";
            item.title = r.title;
            item.type = r.type;
            item.levelIndex = r.levelIndex;
            item.diffLabel = r.diffShortLabel();
            item.ds = ds;
            item.achievements = r.achievements;
            int baseRa = RatingCalc.achievementToRating(
                    (int) Math.round(ds * 10.0),
                    (int) Math.round(r.achievements * 10000.0));
            item.rating = baseRa + (r.isAp() && baseRa > 0 ? 1 : 0);
            DetailTools.ChartStat cs = DetailTools.findChartStat(stats, r.songId, r.levelIndex, r.level);
            if (cs != null) {
                item.fitDiff = cs.hasFitDiff ? cs.fitDiff : 0.0;
                item.globalAvg = cs.avg;
                item.statCnt = cs.cnt;
            }
            out.add(item);
        }
        return out;
    }

    private List<PushAdviceEngine.ChartItem> buildPoolCatalog(
            boolean isNew,
            Map<Integer, List<DetailTools.ChartStat>> stats) {
        List<PushAdviceEngine.ChartItem> out = new ArrayList<>();
        for (Model.Song s : Model.SONGS) {
            if (s == null || "宴会場".equals(s.category)) continue;
            for (Model.Sheet sh : s.sheets) {
                if (sh == null || sh.id <= 0 || sh.id >= 100000) continue;
                if ("宴".equals(sh.type) || "BUDDY".equals(sh.type)) continue;
                int dIdx = diffIndexOf(sh.diff);
                if (dIdx < 0 || dIdx > 4) continue;
                if (!isChartAvailableInCn(sh)) continue;
                if (Model.isCnNew(sh.id) != isNew) continue;
                double ds = (sh.hasInternal && sh.internal > 0)
                        ? sh.internal
                        : Model.getLxnsChartDs(sh.id, dIdx);
                if (ds <= 0) continue;

                PushAdviceEngine.ChartItem ci = new PushAdviceEngine.ChartItem();
                ci.songId = sh.id;
                ci.songKey = s.id != null ? s.id : "";
                ci.title = s.title != null ? s.title : "";
                ci.type = sh.type != null ? sh.type : "";
                ci.levelIndex = dIdx;
                ci.diffLabel = diffLabelOf(dIdx);
                ci.ds = ds;
                DetailTools.ChartStat cs = DetailTools.findChartStat(stats, sh.id, dIdx, sh.level);
                if (cs != null) {
                    ci.fitDiff = cs.hasFitDiff ? cs.fitDiff : 0.0;
                    ci.globalAvg = cs.avg;
                    ci.statCnt = cs.cnt;
                    int totalDist = 0;
                    for (int v : cs.dist) totalDist += v;
                    if (totalDist > 0) {
                        ci.sssRate = (cs.dist[12] + cs.dist[13]) / (double) totalDist;
                    }
                }
                out.add(ci);
            }
        }
        return out;
    }

    private static double resolveRecordDs(ProberRecord r, Model.Song s) {
        if (r.ds > 0) return r.ds;
        if (s != null) {
            boolean wantDx = "DX".equalsIgnoreCase(r.type);
            for (Model.Sheet sh : s.sheets) {
                if (diffIndexOf(sh.diff) != r.levelIndex) continue;
                boolean isDxSh = "DX".equalsIgnoreCase(sh.type);
                boolean isStdSh = "STD".equalsIgnoreCase(sh.type) || "SD".equalsIgnoreCase(sh.type);
                if ((wantDx && isDxSh) || (!wantDx && isStdSh) || sh.id == r.songId) {
                    if (sh.hasInternal && sh.internal > 0) return sh.internal;
                }
            }
        }
        return Model.getLxnsChartDs(r.songId, r.levelIndex);
    }

    private static boolean isChartAvailableInCn(Model.Sheet sh) {
        if (Model.hasCnDatabase()) return Model.isChartInCn(sh.id);
        if (Model.cnFromStrict(sh.id) != null) return true;
        if (sh.servers != null && !sh.servers.isEmpty()) {
            for (String sv : sh.servers) {
                if (sv != null && ("cn".equalsIgnoreCase(sv) || sv.contains("中国版"))) {
                    return true;
                }
            }
            return false;
        }
        return true;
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

    private static String diffLabelOf(int idx) {
        switch (idx) {
            case 0: return "BASIC";
            case 1: return "ADVANCED";
            case 2: return "EXPERT";
            case 3: return "MASTER";
            default: return "Re:MASTER";
        }
    }

    private static String fmtDs(double ds) {
        return String.format(Locale.US, "%.1f", ds);
    }

    private static String fmtGapPct(double gap) {
        if (gap <= 0) return "0.00%";
        if (gap < 0.01) return String.format(Locale.US, "%.4f%%", gap);
        return String.format(Locale.US, "%.2f%%", gap);
    }

    private static String formatPlayedAdviceLine(PushAdviceEngine.PlayedAdvice pa) {
        PushAdviceEngine.RecordItem r = pa.record;
        String head = String.format(Locale.US, "当前 %.4f%% (Ra %d) → ", r.achievements, r.rating);
        if (r.achievements >= 100.0) {
            return head + String.format(Locale.US, "鸟加 +%d (Ra %d · 差%s)",
                    pa.ssspGain, pa.ssspRating, fmtGapPct(Math.max(0.0, 100.5 - r.achievements)));
        }
        if (pa.firstTargetX10000 < 1000000) {
            String firstLbl = PushAdviceEngine.milestoneShortName(pa.firstTargetX10000) + "+" + pa.firstGain;
            if (pa.sssGain > pa.firstGain) {
                return head + firstLbl + String.format(Locale.US, " / 鸟+%d / 鸟加+%d", pa.sssGain, pa.ssspGain);
            }
            return head + firstLbl + String.format(Locale.US, " / 鸟加+%d", pa.ssspGain);
        }
        if (pa.sssGain > 0) {
            return head + String.format(Locale.US, "鸟+%d (%d) / 鸟加+%d (%d)",
                    pa.sssGain, pa.sssRating, pa.ssspGain, pa.ssspRating);
        }
        return head + String.format(Locale.US, "鸟加 +%d (目标 Ra %d · 差%s)",
                pa.ssspGain, pa.ssspRating, fmtGapPct(Math.max(0.0, 100.5 - r.achievements)));
    }

    private static String formatCatalogAdviceLine(int floorRating, PushAdviceEngine.CatalogAdvice ca) {
        String prefix = ca.prevAchievements < 0
                ? "未游玩"
                : String.format(Locale.US, "当前 %.2f%%", ca.prevAchievements);
        if (floorRating <= 0) {
            return prefix + String.format(Locale.US, " · 鸟 Ra %d / 鸟加 Ra %d（空位加分）",
                    ca.sssRating, ca.ssspRating);
        }
        if (ca.sssGain > 0) {
            return prefix + String.format(Locale.US, " · 鸟+%d (%d) / 鸟加+%d (%d)",
                    ca.sssGain, ca.sssRating, ca.ssspGain, ca.ssspRating);
        }
        return prefix + String.format(Locale.US, " · 鸟加 +%d (目标 Ra %d)",
                ca.ssspGain, ca.ssspRating);
    }

    private static String formatStatsSubline(double ds, double fitDiff, double globalAvg, double sssRate) {
        StringBuilder sb = new StringBuilder();
        if (fitDiff > 0) {
            double delta = fitDiff - ds;
            if (delta <= -0.15) {
                sb.append(String.format(Locale.US, "拟合 %.2f (%.2f 偏易)", fitDiff, delta));
            } else if (delta >= 0.15) {
                sb.append(String.format(Locale.US, "拟合 %.2f (+%.2f 偏难)", fitDiff, delta));
            } else {
                sb.append(String.format(Locale.US, "拟合 %.2f", fitDiff));
            }
        }
        if (globalAvg > 0) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(String.format(Locale.US, "全服均分 %.2f%%", globalAvg));
        }
        if (sssRate >= 0) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(String.format(Locale.US, "鸟率 %.1f%%", sssRate * 100.0));
        }
        return sb.toString();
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
                List<ProberRecord> pool = currentTab == 0 ? b35 : b15;
                int fl = pool.isEmpty() ? 0 : pool.get(pool.size() - 1).computedRating();
                String flTxt = fl > 0 ? ("（地板 Ra " + fl + "）") : "";
                div.setText(currentTab == 0
                        ? ("───── best 35 分界线" + flTxt + " ─────")
                        : ("───── best 15 分界线" + flTxt + " ─────"));
                div.setTextColor(UiTheme.PRIMARY);
                div.setTextSize(11.5f);
                div.setTypeface(Typeface.DEFAULT_BOLD);
                div.setGravity(Gravity.CENTER);
                div.setBackground(UiTheme.glass(ProberActivity.this, 12));
                div.setPadding(dp(8), dp(7), dp(8), dp(7));
                return div;
            }

            LinearLayout outer;
            if (convert == null || convert instanceof TextView) {
                outer = new LinearLayout(ProberActivity.this);
                outer.setOrientation(LinearLayout.HORIZONTAL);
                outer.setGravity(Gravity.CENTER_VERTICAL);
                outer.setPadding(dp(7), dp(7), dp(8), dp(7));

                View diffBar = new View(ProberActivity.this);
                diffBar.setTag("diffBar");
                LinearLayout.LayoutParams dbarLp = new LinearLayout.LayoutParams(dp(3.5f), dp(54));
                dbarLp.rightMargin = dp(7);
                outer.addView(diffBar, dbarLp);

                FrameLayout jacketBox = new FrameLayout(ProberActivity.this);
                jacketBox.setTag("jacketBox");
                if (Build.VERSION.SDK_INT >= 21) {
                    jacketBox.setClipToOutline(true);
                    jacketBox.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
                }
                ImageView iv = new ImageView(ProberActivity.this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setTag("cover");
                jacketBox.addView(iv, new FrameLayout.LayoutParams(dp(64), dp(64)));

                TextView rankCorner = new TextView(ProberActivity.this);
                rankCorner.setTag("rankCorner");
                rankCorner.setTextSize(9f);
                rankCorner.setTypeface(Typeface.DEFAULT_BOLD);
                rankCorner.setPadding(dp(4.5f), dp(1), dp(4.5f), dp(1));
                rankCorner.setBackground(UiTheme.round(ProberActivity.this, 0xCC0C0F1E, 5, 0));
                FrameLayout.LayoutParams rclp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP | Gravity.START);
                rclp.leftMargin = dp(3);
                rclp.topMargin = dp(3);
                jacketBox.addView(rankCorner, rclp);

                outer.addView(jacketBox, new LinearLayout.LayoutParams(dp(64), dp(64)));

                LinearLayout mid = new LinearLayout(ProberActivity.this);
                mid.setOrientation(LinearLayout.VERTICAL);
                mid.setPadding(dp(9), dp(1), dp(6), dp(1));

                LinearLayout top = new LinearLayout(ProberActivity.this);
                top.setOrientation(LinearLayout.HORIZONTAL);
                top.setGravity(Gravity.CENTER_VERTICAL);
                TextView diffBadge = new TextView(ProberActivity.this);
                diffBadge.setTag("diffBadge");
                diffBadge.setTextColor(0xFFFFFFFF);
                diffBadge.setTextSize(10.5f);
                diffBadge.setTypeface(Typeface.DEFAULT_BOLD);
                diffBadge.setPadding(dp(6), dp(1.5f), dp(6), dp(1.5f));
                top.addView(diffBadge);

                TextView title = new TextView(ProberActivity.this);
                title.setTag("title");
                title.setTextColor(UiTheme.ON_SURFACE);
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
                srp.topMargin = dp(4);

                TextView acc = new TextView(ProberActivity.this);
                acc.setTag("acc");
                acc.setTextColor(UiTheme.ON_SURFACE);
                acc.setTextSize(13.5f);
                acc.setTypeface(Typeface.DEFAULT_BOLD);
                statsRow.addView(acc);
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
                LinearLayout.LayoutParams fcp = new LinearLayout.LayoutParams(dp(22), dp(22)); fcp.leftMargin = dp(4);
                iconsRow.addView(fcIv, fcp);
                LinearLayout.LayoutParams fsp = new LinearLayout.LayoutParams(dp(22), dp(22)); fsp.leftMargin = dp(3);
                iconsRow.addView(fsIv, fsp);
                LinearLayout.LayoutParams typ = new LinearLayout.LayoutParams(dp(50), dp(16)); typ.leftMargin = dp(5);
                iconsRow.addView(typeIv, typ);

                mid.addView(iconsRow, irp);
                outer.addView(mid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                LinearLayout raCol = new LinearLayout(ProberActivity.this);
                raCol.setOrientation(LinearLayout.VERTICAL);
                raCol.setGravity(Gravity.CENTER);
                raCol.setMinimumWidth(dp(50));
                raCol.setPadding(dp(4), 0, dp(3), 0);

                TextView raBig = new TextView(ProberActivity.this);
                raBig.setTag("raBig");
                raBig.setTextSize(19.5f);
                raBig.setTypeface(Typeface.DEFAULT_BOLD);
                raBig.setIncludeFontPadding(false);
                raBig.setSingleLine(true);
                raCol.addView(raBig);

                TextView raSub = new TextView(ProberActivity.this);
                raSub.setTag("raSub");
                raSub.setTextSize(9f);
                raSub.setTypeface(Typeface.DEFAULT_BOLD);
                raSub.setSingleLine(true);
                LinearLayout.LayoutParams rslp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rslp.topMargin = dp(1.5f);
                raCol.addView(raSub, rslp);

                LinearLayout.LayoutParams rcl = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
                outer.addView(raCol, rcl);
            } else {
                outer = (LinearLayout) convert;
            }

            List<ProberRecord> activeList = active();
            int sp = splitAt();
            int rankNum = (activeList.size() > sp && pos > sp) ? pos : (pos + 1);
            boolean inBest = rankNum <= sp;

            ProberRecord r = (ProberRecord) getItem(pos);
            int mainCol = r.getMainColor();
            int shCol = r.getShadowColor();
            boolean darkCard = UiTheme.isCurrentlyDark();
            boolean isReMaster = (r.levelIndex == 4);
            int accentCol = isReMaster
                    ? (darkCard ? 0xFFF1E6FF : 0xFFFFFFFF)
                    : (r.levelIndex == 1 && !darkCard ? 0xFFD97706 : mainCol);
            int cardStroke = isReMaster
                    ? (darkCard ? 0x99EAD8FF : 0xAA8B5CF6)
                    : ((accentCol & 0x00FFFFFF) | (darkCard ? 0x66000000 : 0x77000000));
            outer.setBackground(UiTheme.round(ProberActivity.this, UiTheme.SURFACE, 18, cardStroke));
            outer.setElevation(dp(1.5f));
            outer.setAlpha(inBest ? 1f : 0.84f);

            View diffBar = outer.findViewWithTag("diffBar");
            if (diffBar != null) {
                int barStroke = (isReMaster && !darkCard) ? 0xFF7E22CE : 0;
                diffBar.setBackground(UiTheme.round(ProberActivity.this, accentCol, 3, barStroke));
            }

            FrameLayout jacketBox = (FrameLayout) outer.findViewWithTag("jacketBox");
            jacketBox.setBackground(UiTheme.round(ProberActivity.this, UiTheme.SURFACE_HIGH, 11, cardStroke));

            TextView rankCorner = (TextView) outer.findViewWithTag("rankCorner");
            rankCorner.setText("#" + rankNum);
            rankCorner.setTextColor(inBest ? 0xFFFDE68A : 0xFFE2E8F0);

            TextView diffBadge = (TextView) outer.findViewWithTag("diffBadge");
            diffBadge.setText(r.diffShortLabel() + " " + r.ds);
            if (isReMaster) {
                diffBadge.setTextColor(0xFF6B21A8);
                diffBadge.setBackground(UiTheme.round(ProberActivity.this, 0xFFF6EEFF, 7, 0xFF9333EA));
            } else {
                diffBadge.setTextColor(0xFFFFFFFF);
                diffBadge.setBackground(UiTheme.round(ProberActivity.this, shCol, 7, 0));
            }

            TextView title = (TextView) outer.findViewWithTag("title");
            title.setText(r.title);
            title.setTextColor(UiTheme.ON_SURFACE);

            TextView acc = (TextView) outer.findViewWithTag("acc");
            acc.setText(String.format(Locale.getDefault(), "%.4f%%", r.achievements));
            acc.setTextColor(UiTheme.ON_SURFACE);

            int calcRa = r.computedRating();
            int baseMaxRa = r.ds > 0
                    ? RatingCalc.achievementToRating((int) Math.round(r.ds * 10.0), 1005000)
                    : Math.max(calcRa, r.ra);
            int apMaxRa = baseMaxRa + 1;
            boolean isAp = r.isAp();
            boolean isSssPlus = r.achievements >= 100.5;
            int dispRa = calcRa;

            TextView raBig = (TextView) outer.findViewWithTag("raBig");
            TextView raSub = (TextView) outer.findViewWithTag("raSub");
            raBig.setText(String.valueOf(dispRa));
            raBig.setTextColor(UiTheme.ON_SURFACE);
            if (isSssPlus && isAp) {
                raSub.setText("MAX+");
                raSub.setTextColor(darkCard ? 0xFFFDE68A : 0xFF9A5B00);
            } else if (isSssPlus) {
                raSub.setText("MAX /" + apMaxRa);
                raSub.setTextColor(darkCard ? 0xFFFDE68A : 0xFF8A4B00);
            } else {
                raSub.setText("/" + apMaxRa);
                raSub.setTextColor(UiTheme.ON_SURFACE_VARIANT);
            }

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

            ImageView fcIv = (ImageView) outer.findViewWithTag("fc");
            String fcAsset = r.getFcAsset();
            if (fcAsset != null && !fcAsset.endsWith("_stub.png")) {
                Bitmap fcBmp = Covers.loadAssetCached(ProberActivity.this, fcAsset);
                if (fcBmp != null) {
                    fcIv.setImageBitmap(fcBmp);
                    fcIv.setVisibility(View.VISIBLE);
                } else {
                    fcIv.setVisibility(View.GONE);
                }
            } else {
                fcIv.setVisibility(View.GONE);
            }

            ImageView fsIv = (ImageView) outer.findViewWithTag("fs");
            String fsAsset = r.getFsAsset();
            if (fsAsset != null && !fsAsset.endsWith("_stub.png")) {
                Bitmap fsBmp = Covers.loadAssetCached(ProberActivity.this, fsAsset);
                if (fsBmp != null) {
                    fsIv.setImageBitmap(fsBmp);
                    fsIv.setVisibility(View.VISIBLE);
                } else {
                    fsIv.setVisibility(View.GONE);
                }
            } else {
                fsIv.setVisibility(View.GONE);
            }

            ((ImageView) outer.findViewWithTag("type")).setImageBitmap(Covers.loadAssetCached(ProberActivity.this, r.getTypeAsset()));

            return outer;
        }
    }
}
