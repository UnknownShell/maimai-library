package com.maimai.library;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.TextWatcher;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

public class MainActivity extends Activity {

    static final int BG = 0xFF0E1119, CARD = 0xFF1A2138, LINE = 0xFF2B3554,
            TEXT = 0xFFE8ECF7, MUTED = 0xFF93A0C0, ACCENT = 0xFFFF5FA2, DIM = 0xFF68738F;
    static final String VERSION_NAME = "1.2.2-pre.5";
    private static final int REQ_BACKUP_EXPORT = 4301;
    private static final int REQ_BACKUP_IMPORT = 4302;

    private EditText search;
    private TextView clearSearchBtn, resetFilterBtn;
    private Spinner spCat, spVer, spType, spSort;
    private TextView tagBtn;
    private EditText levelInput;
    private int selTagId = -1, selGroup = -1;
    private LinearLayout contentRoot;
    private DynamicBgView mainBgView;
    private boolean builtInDark = false;
    private int lastBottomInset = 0;
    private final Map<String, ProberRecord> userRecordMap = new HashMap<>();
    private boolean uiHidden = false;
    private long lastTitleTapMs = 0L;
    private TextView statsView, countView, emptyView;
    private ListView list;
    private final List<Model.Song> filtered = new ArrayList<>();
    private SongAdapter adapter;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Runnable debouncedRefilter = new Runnable() {
        public void run() { refilter(); }
    };
    private final Runnable debouncedOnlineAliasSearch = new Runnable() {
        public void run() {
            final String q = search == null ? "" : search.getText().toString().trim();
            if (q.isEmpty()) return;
            UnionApi.searchOnlineAliasesAsync(MainActivity.this, q, new UnionApi.AliasSearchCallback() {
                public void onFinished(String query, boolean updatedAny) {
                    if (isFinishing() || !updatedAny || search == null) return;
                    if (search.getText().toString().trim().equalsIgnoreCase(query)) {
                        refilter();
                    }
                }
            });
        }
    };

    private int dp(float v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()); }

    private GradientDrawable round(int fill, int radius, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radius));
        if (stroke != 0) g.setStroke(dp(1), stroke);
        return g;
    }

    private GradientDrawable glass(int radius) {
        return UiTheme.glass(this, radius);
    }

    private LinearLayout.LayoutParams gridParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(38), 1f);
        lp.leftMargin = dp(4);
        lp.rightMargin = dp(4);
        return lp;
    }

    private void setupImmersive() {
        Window w = getWindow();
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) {
            try { w.setNavigationBarDividerColor(Color.TRANSPARENT); } catch (Throwable ignore) {}
            try { w.setNavigationBarContrastEnforced(false); } catch (Throwable ignore) {}
        }
        boolean dark = UiTheme.isCurrentlyDark();
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
            try {
                WindowInsetsController c = w.getInsetsController();
                int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                c.setSystemBarsAppearance(dark ? 0 : light, light);
            } catch (Throwable ignore) {}
        } else {
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
            if (!dark) {
                if (Build.VERSION.SDK_INT >= 23) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                if (Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            w.getDecorView().setSystemUiVisibility(flags);
        }
    }

    private void applyInsets(final FrameLayout frame, final LinearLayout root, final int baseL, final int baseT, final int baseR) {
        frame.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                int top, bottom;
                if (Build.VERSION.SDK_INT >= 30) {
                    android.graphics.Insets i = insets.getInsets(WindowInsets.Type.systemBars());
                    top = i.top; bottom = i.bottom;
                } else {
                    top = insets.getSystemWindowInsetTop();
                    bottom = insets.getSystemWindowInsetBottom();
                }
                lastBottomInset = bottom;
                root.setPadding(baseL, baseT + top, baseR, 0);
                if (list != null) {
                    list.setPadding(0, 0, 0, dp(14) + bottom);
                }
                return insets;
            }
        });
    }

    private void hideAllUi() {
        uiHidden = true;
        if (contentRoot != null) contentRoot.setVisibility(View.GONE);
        setSystemBarsHidden(true);
    }

    private void exitImmersive() {
        uiHidden = false;
        if (contentRoot != null) contentRoot.setVisibility(View.VISIBLE);
        setSystemBarsHidden(false);
    }

    private void setSystemBarsHidden(boolean hide) {
        Window w = getWindow();
        boolean dark = UiTheme.isCurrentlyDark();
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = w.getInsetsController();
            if (c != null) {
                if (hide) {
                    c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                    c.hide(WindowInsets.Type.systemBars());
                } else {
                    c.show(WindowInsets.Type.systemBars());
                    int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    c.setSystemBarsAppearance(dark ? 0 : light, light);
                }
            }
        } else {
            int flags;
            if (hide) {
                flags = View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
            } else {
                flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
                if (!dark) {
                    if (Build.VERSION.SDK_INT >= 23) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                    if (Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                }
            }
            w.getDecorView().setSystemUiVisibility(flags);
        }
    }

    @Override public void onBackPressed() {
        if (uiHidden) {
            exitImmersive();
            return;
        }
        super.onBackPressed();
    }

    @Override protected void onResume() {
        super.onResume();
        if (UiTheme.isDark(this) != builtInDark) {
            UiTheme.applyTheme(this);
            recreate();
            return;
        }
        if (mainBgView != null) mainBgView.notifyThemeChanged();
        refreshWarmRecordsAsync();
    }

    private void refreshWarmRecordsAsync() {
        Map<String, ProberRecord> warm = ProberPrefs.getWarmRecordMap();
        if (warm != null && !warm.isEmpty()) {
            if (warm.size() != userRecordMap.size()) {
                userRecordMap.clear();
                userRecordMap.putAll(warm);
                if (adapter != null) adapter.notifyDataSetChanged();
            }
            return;
        }
        ProberPrefs.loadCachedRecordMapAsync(this, new ProberPrefs.RecordMapCallback() {
            public void onReady(Map<String, ProberRecord> bestByChartKey) {
                if (isFinishing() || isDestroyed() || bestByChartKey == null || bestByChartKey.isEmpty()) return;
                userRecordMap.clear();
                userRecordMap.putAll(bestByChartKey);
                if (adapter != null) adapter.notifyDataSetChanged();
            }
        });
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Model.ensureLoaded(this);
        UiTheme.applyTheme(this);
        builtInDark = UiTheme.isCurrentlyDark();
        setupImmersive();

        FrameLayout frame = new FrameLayout(this);
        mainBgView = new DynamicBgView(this);
        frame.addView(mainBgView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        mainBgView.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { if (uiHidden) exitImmersive(); }
        });

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.TRANSPARENT);
        root.setPadding(dp(14), dp(12), dp(14), 0);
        applyInsets(frame, root, dp(14), dp(12), dp(14));

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText("maimai library");
        title.setTextColor(UiTheme.ON_SURFACE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextSize(18.5f);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleCol.addView(title);

        statsView = new TextView(this);
        statsView.setText(Model.SONGS.size() + " 首 · " + Model.sheetCount + " 谱面 · v" + VERSION_NAME);
        statsView.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        statsView.setTextSize(11);
        titleCol.addView(statsView);

        // 连点两次主页标题 "maimai library" 进入鉴赏背景模式
        titleCol.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                long now = android.os.SystemClock.uptimeMillis();
                if (now - lastTitleTapMs <= 420L) {
                    lastTitleTapMs = 0L;
                    hideAllUi();
                    Toast.makeText(MainActivity.this, "已进入背景鉴赏，点击背景或按返回退出", Toast.LENGTH_SHORT).show();
                } else {
                    lastTitleTapMs = now;
                }
            }
        });
        titleRow.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView colBtn = new TextView(this);
        colBtn.setText("收藏品");
        colBtn.setTextColor(UiTheme.ON_PRIMARY_CONTAINER);
        colBtn.setTextSize(12f);
        colBtn.setTypeface(Typeface.DEFAULT_BOLD);
        colBtn.setBackground(UiTheme.round(this, UiTheme.PRIMARY_CONTAINER, 19, UiTheme.OUTLINE_VARIANT));
        colBtn.setElevation(dp(2));
        colBtn.setPadding(dp(11), dp(7.5f), dp(11), dp(7.5f));
        colBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, CollectiblesActivity.class));
            }
        });
        LinearLayout.LayoutParams cbp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cbp.rightMargin = dp(6);
        titleRow.addView(colBtn, cbp);

        TextView ratingBtn = new TextView(this);
        ratingBtn.setText("★ Rating");
        ratingBtn.setTextColor(UiTheme.ON_PRIMARY_CONTAINER);
        ratingBtn.setTextSize(12f);
        ratingBtn.setTypeface(Typeface.DEFAULT_BOLD);
        ratingBtn.setBackground(UiTheme.round(this, UiTheme.PRIMARY_CONTAINER, 19, UiTheme.OUTLINE_VARIANT));
        ratingBtn.setElevation(dp(2));
        ratingBtn.setPadding(dp(11), dp(7.5f), dp(11), dp(7.5f));
        ratingBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, RatingActivity.class));
            }
        });
        LinearLayout.LayoutParams rbp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rbp.rightMargin = dp(6);
        titleRow.addView(ratingBtn, rbp);

        // 右上角 Material Design 3 实心圆角齿轮图标
        View gearBtn = new View(this) {
            final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            final android.graphics.Path path = new android.graphics.Path();
            {
                p.setStyle(android.graphics.Paint.Style.FILL);
                p.setColor(UiTheme.ON_PRIMARY_CONTAINER);
                path.setFillType(android.graphics.Path.FillType.EVEN_ODD);
            }
            @Override protected void onDraw(android.graphics.Canvas c) {
                float cx = getWidth() / 2f, cy = getHeight() / 2f;
                float rOuter = dp(9.5f), rValley = dp(6.8f), rHole = dp(3.1f);
                int teeth = 6;
                path.reset();
                double step = 2.0 * Math.PI / teeth;
                for (int i = 0; i < teeth; i++) {
                    double base = i * step - Math.PI / 2.0;
                    double a0 = base - step * 0.22;
                    double a1 = base - step * 0.14;
                    double a2 = base + step * 0.14;
                    double a3 = base + step * 0.22;
                    double a4 = base + step * 0.36;
                    double a5 = base + step * 0.64;
                    float x0 = cx + (float) (rValley * Math.cos(a0)), y0 = cy + (float) (rValley * Math.sin(a0));
                    float x1 = cx + (float) (rOuter * Math.cos(a1)), y1 = cy + (float) (rOuter * Math.sin(a1));
                    float x2 = cx + (float) (rOuter * Math.cos(a2)), y2 = cy + (float) (rOuter * Math.sin(a2));
                    float x3 = cx + (float) (rValley * Math.cos(a3)), y3 = cy + (float) (rValley * Math.sin(a3));
                    float x4 = cx + (float) (rValley * Math.cos(a4)), y4 = cy + (float) (rValley * Math.sin(a4));
                    float x5 = cx + (float) (rValley * Math.cos(a5)), y5 = cy + (float) (rValley * Math.sin(a5));
                    if (i == 0) path.moveTo(x0, y0);
                    else path.lineTo(x0, y0);
                    path.lineTo(x1, y1);
                    path.quadTo(
                            cx + (float) (rOuter * 1.06f * Math.cos(base)),
                            cy + (float) (rOuter * 1.06f * Math.sin(base)),
                            x2, y2);
                    path.lineTo(x3, y3);
                    path.quadTo(x4, y4, x5, y5);
                }
                path.close();
                path.addCircle(cx, cy, rHole, android.graphics.Path.Direction.CW);
                c.drawPath(path, p);
            }
        };
        gearBtn.setContentDescription("设置");
        gearBtn.setBackground(UiTheme.round(this, UiTheme.PRIMARY_CONTAINER, 19, UiTheme.OUTLINE_VARIANT));
        gearBtn.setElevation(dp(2));
        gearBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showSettingsDialog(); }
        });
        titleRow.addView(gearBtn, new LinearLayout.LayoutParams(dp(38), dp(38)));
        root.addView(titleRow);

        // MD3 SearchBar (pill 24dp, Surface High, vector lens icon + clear button)
        LinearLayout searchBar = new LinearLayout(this);
        searchBar.setOrientation(LinearLayout.HORIZONTAL);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        searchBar.setBackground(UiTheme.surfaceHigh(this, 24));
        searchBar.setElevation(dp(2));
        searchBar.setPadding(dp(14), dp(4), dp(10), dp(4));
        View lens = new View(this) {
            final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            { p.setStyle(android.graphics.Paint.Style.STROKE); p.setColor(UiTheme.ON_SURFACE_VARIANT); p.setStrokeCap(android.graphics.Paint.Cap.ROUND); }
            @Override protected void onDraw(android.graphics.Canvas c) {
                p.setStrokeWidth(dp(1.8f));
                float cx = getWidth() * 0.42f, cy = getHeight() * 0.42f, r = dp(5.5f);
                c.drawCircle(cx, cy, r, p);
                c.drawLine(cx + r * 0.72f, cy + r * 0.72f, cx + dp(9), cy + dp(9), p);
            }
        };
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(dp(22), dp(22));
        llp.rightMargin = dp(8);
        searchBar.addView(lens, llp);

        search = new EditText(this);
        search.setHint("搜索歌名 / 别名 / 读音 / 曲师 / 谱师");
        search.setHintTextColor(UiTheme.ON_SURFACE_VARIANT);
        search.setTextColor(UiTheme.ON_SURFACE);
        search.setTextSize(14f);
        search.setSingleLine(true);
        search.setBackground(null);
        search.setPadding(0, dp(8), 0, dp(8));
        searchBar.addView(search, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        clearSearchBtn = new TextView(this);
        clearSearchBtn.setText("✕");
        clearSearchBtn.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        clearSearchBtn.setTextSize(14f);
        clearSearchBtn.setGravity(Gravity.CENTER);
        clearSearchBtn.setPadding(dp(8), dp(4), dp(8), dp(4));
        clearSearchBtn.setVisibility(View.GONE);
        clearSearchBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { search.setText(""); }
        });
        searchBar.addView(clearSearchBtn);

        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(10);
        root.addView(searchBar, slp);

        // ---- filters: two rows so labels are not truncated ----
        List<String> catOptions = new ArrayList<>();
        catOptions.add("全部分类");
        catOptions.addAll(Model.CATEGORIES);
        spCat = makeSpinner(catOptions);

        List<String> verOptions = new ArrayList<>();
        verOptions.add("全部版本");
        for (int i = Model.VERSIONS.size() - 1; i >= 0; i--) verOptions.add(Model.VERSIONS.get(i));
        spVer = makeSpinner(verOptions);

        List<String> typeOptions = new ArrayList<>();
        typeOptions.add("全部类型");
        typeOptions.add("DX");
        typeOptions.add("STD");
        typeOptions.add("BUDDY");
        spType = makeSpinner(typeOptions);

        List<String> sortOptions = new ArrayList<>();
        sortOptions.add("名称");
        sortOptions.add("相关度");
        sortOptions.add("版本");
        sortOptions.add("BPM");
        spSort = makeSpinner(sortOptions);

        // 标签（二级菜单按钮） + 定数（输入）控件
        tagBtn = new TextView(this);
        tagBtn.setText("标签");
        tagBtn.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        tagBtn.setTextSize(12.5f);
        tagBtn.setGravity(Gravity.CENTER);
        tagBtn.setSingleLine(true);
        tagBtn.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tagBtn.setBackground(UiTheme.chipBg(this, false));
        tagBtn.setPadding(dp(4), dp(7), dp(4), dp(7));
        tagBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { showTagDialog(); } });

        levelInput = new EditText(this);
        levelInput.setHint("定数 (如13+)");
        levelInput.setHintTextColor(UiTheme.ON_SURFACE_VARIANT);
        levelInput.setTextColor(UiTheme.ON_SURFACE);
        levelInput.setTextSize(12.5f);
        levelInput.setSingleLine(true);
        levelInput.setGravity(Gravity.CENTER);
        levelInput.setInputType(InputType.TYPE_CLASS_TEXT);
        levelInput.setBackground(UiTheme.chipBg(this, false));
        levelInput.setPadding(dp(4), dp(6), dp(4), dp(6));

        // 六个筛选：3 列 × 2 行，等距居中
        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams r1lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r1lp.topMargin = dp(10);
        root.addView(row1, r1lp);
        row1.addView(spCat, gridParams());
        row1.addView(spVer, gridParams());
        row1.addView(spType, gridParams());

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams r2lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r2lp.topMargin = dp(6);
        root.addView(row2, r2lp);
        row2.addView(spSort, gridParams());
        row2.addView(tagBtn, gridParams());
        row2.addView(levelInput, gridParams());

        LinearLayout metaRow = new LinearLayout(this);
        metaRow.setOrientation(LinearLayout.HORIZONTAL);
        metaRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(8); clp.bottomMargin = dp(4);

        countView = new TextView(this);
        countView.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        countView.setTextSize(12);
        metaRow.addView(countView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView randomBtn = new TextView(this);
        randomBtn.setText("🎲 抽歌");
        randomBtn.setTextColor(UiTheme.ON_SECONDARY_CONTAINER);
        randomBtn.setTextSize(11.5f);
        randomBtn.setTypeface(Typeface.DEFAULT_BOLD);
        randomBtn.setBackground(UiTheme.chipBg(this, true));
        randomBtn.setPadding(dp(10), dp(3), dp(10), dp(3));
        randomBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showRandomSongDialog(); }
        });
        LinearLayout.LayoutParams rblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rblp.rightMargin = dp(6);
        metaRow.addView(randomBtn, rblp);

        resetFilterBtn = new TextView(this);
        resetFilterBtn.setText("重置筛选");
        resetFilterBtn.setTextColor(UiTheme.PRIMARY);
        resetFilterBtn.setTextSize(11.5f);
        resetFilterBtn.setTypeface(Typeface.DEFAULT_BOLD);
        resetFilterBtn.setBackground(UiTheme.round(this, UiTheme.SURFACE, 10, UiTheme.OUTLINE_VARIANT));
        resetFilterBtn.setPadding(dp(9), dp(3), dp(9), dp(3));
        resetFilterBtn.setVisibility(View.GONE);
        resetFilterBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { resetAllFilters(); }
        });
        metaRow.addView(resetFilterBtn);
        root.addView(metaRow, clp);

        list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight(dp(8));
        list.setClipToPadding(false);
        list.setPadding(0, 0, 0, dp(14));
        adapter = new SongAdapter();
        list.setAdapter(adapter);

        emptyView = new TextView(this);
        emptyView.setText("没有找到匹配的歌曲\n试试更短的关键词或别名");
        emptyView.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setPadding(0, dp(60), 0, 0);
        emptyView.setVisibility(View.GONE);

        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(emptyView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        contentRoot = root;
        frame.addView(root, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(frame);

        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                clearSearchBtn.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
                uiHandler.removeCallbacks(debouncedRefilter);
                uiHandler.postDelayed(debouncedRefilter, 100);
                uiHandler.removeCallbacks(debouncedOnlineAliasSearch);
                if (s != null && s.toString().trim().length() >= 1) {
                    uiHandler.postDelayed(debouncedOnlineAliasSearch, 320);
                }
            }
            public void afterTextChanged(Editable s) {}
        });
        AdapterView.OnItemSelectedListener sel = new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) { refilter(); }
            public void onNothingSelected(AdapterView<?> p) {}
        };
        spCat.setOnItemSelectedListener(sel);
        spVer.setOnItemSelectedListener(sel);
        spType.setOnItemSelectedListener(sel);
        spSort.setOnItemSelectedListener(sel);
        levelInput.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                uiHandler.removeCallbacks(debouncedRefilter);
                uiHandler.postDelayed(debouncedRefilter, 100);
            }
            public void afterTextChanged(Editable s) {}
        });

        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                Model.Song s = filtered.get(pos);
                Intent it = new Intent(MainActivity.this, DetailActivity.class);
                it.putExtra("songId", s.id);
                startActivity(it);
            }
        });

        refilter();
        refreshWarmRecordsAsync();

        DataSourceManager.checkDueOnStartup(this, new DataSourceManager.UpdateCallback() {
            public void onDone(boolean ok, String message) {
                if (ok) {
                    refreshLibraryStatsAndList();
                    Toast.makeText(MainActivity.this, "定时数据源更新完成\n" + message, Toast.LENGTH_LONG).show();
                }
            }
        });
        DataSourceManager.checkAppUpdateSilentlyOnStartup(this);
    }

    private void refreshLibraryStatsAndList() {
        if (statsView != null) {
            statsView.setText(Model.SONGS.size() + " 首 · " + Model.sheetCount + " 谱面 · v" + VERSION_NAME);
        }
        if (spCat != null) {
            List<String> catOptions = new ArrayList<>();
            catOptions.add("全部分类");
            catOptions.addAll(Model.CATEGORIES);
            updateSpinnerAdapter(spCat, catOptions);
        }
        if (spVer != null) {
            List<String> verOptions = new ArrayList<>();
            verOptions.add("全部版本");
            for (int i = Model.VERSIONS.size() - 1; i >= 0; i--) verOptions.add(Model.VERSIONS.get(i));
            updateSpinnerAdapter(spVer, verOptions);
        }
        refilter();
    }

    @SuppressWarnings("unchecked")
    private void updateSpinnerAdapter(Spinner sp, List<String> newItems) {
        if (sp.getAdapter() instanceof ArrayAdapter) {
            ArrayAdapter<String> ad = (ArrayAdapter<String>) sp.getAdapter();
            Object prev = sp.getSelectedItem();
            ad.clear();
            ad.addAll(newItems);
            ad.notifyDataSetChanged();
            int idx = prev == null ? -1 : newItems.indexOf(prev.toString());
            sp.setSelection(idx >= 0 ? idx : 0, false);
        }
    }

    private void showSettingsDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        final List<String> dayLabels = new ArrayList<>();
        dayLabels.add("关闭自动检查");
        for (int d = 1; d <= 28; d++) dayLabels.add("每月 " + d + " 号");

        // --- Card 1: 曲库数据源 (dxdata) ---
        LinearLayout libCard = new LinearLayout(this);
        libCard.setOrientation(LinearLayout.VERTICAL);
        libCard.setBackground(UiTheme.glass(this, 16));
        libCard.setPadding(dp(12), dp(10), dp(12), dp(10));

        TextView libTitle = new TextView(this);
        libTitle.setText("曲库数据源（dxdata）");
        libTitle.setTextColor(UiTheme.ON_SURFACE);
        libTitle.setTextSize(14f);
        libTitle.setTypeface(Typeface.DEFAULT_BOLD);
        libCard.addView(libTitle);

        final TextView libInfo = new TextView(this);
        libInfo.setText("源: miruku.dxrating.net/api/v1/dxdata\n当前: "
                + Model.SONGS.size() + " 首 · 上次更新: " + DataSourceManager.getLibraryLastTime(this));
        libInfo.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        libInfo.setTextSize(11.5f);
        libInfo.setPadding(0, dp(3), 0, dp(8));
        libCard.addView(libInfo);

        LinearLayout libCtrlRow = new LinearLayout(this);
        libCtrlRow.setOrientation(LinearLayout.HORIZONTAL);
        libCtrlRow.setGravity(Gravity.CENTER_VERTICAL);

        final String[] dayArr = dayLabels.toArray(new String[0]);

        final TextView libDayBtn = new TextView(this);
        int curLibDay = DataSourceManager.getLibraryCheckDay(this);
        libDayBtn.setText(dayArr[Math.min(curLibDay, dayArr.length - 1)] + "  ▾");
        libDayBtn.setTextColor(UiTheme.ON_SURFACE);
        libDayBtn.setTextSize(12.5f);
        libDayBtn.setTypeface(Typeface.DEFAULT_BOLD);
        libDayBtn.setGravity(Gravity.CENTER);
        libDayBtn.setBackground(UiTheme.chipBg(this, false));
        libDayBtn.setPadding(dp(10), dp(8), dp(10), dp(8));
        libDayBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                showGlassList("曲库每月检查日期", dayArr, DataSourceManager.getLibraryCheckDay(MainActivity.this),
                        new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int which) {
                                DataSourceManager.setLibraryCheckDay(MainActivity.this, which);
                                libDayBtn.setText(dayArr[which] + "  ▾");
                            }
                        });
            }
        });
        LinearLayout.LayoutParams s1lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f);
        libCtrlRow.addView(libDayBtn, s1lp);

        final TextView libUpdateBtn = UiTheme.makeBtn(this, "立即更新", true);
        libUpdateBtn.setTextSize(12f);
        libUpdateBtn.setPadding(dp(12), dp(7), dp(12), dp(7));
        LinearLayout.LayoutParams u1lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.85f);
        u1lp.leftMargin = dp(8);
        libCtrlRow.addView(libUpdateBtn, u1lp);
        libCard.addView(libCtrlRow);

        libUpdateBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                libUpdateBtn.setEnabled(false);
                libUpdateBtn.setText("更新中...");
                DataSourceManager.updateLibraryAsync(MainActivity.this, new DataSourceManager.UpdateCallback() {
                    public void onDone(boolean ok, String msg) {
                        libUpdateBtn.setEnabled(true);
                        libUpdateBtn.setText("立即更新");
                        if (ok) {
                            refreshLibraryStatsAndList();
                            libInfo.setText("源: miruku.dxrating.net/api/v1/dxdata\n当前: "
                                    + Model.SONGS.size() + " 首 · 上次更新: " + DataSourceManager.getLibraryLastTime(MainActivity.this));
                            Toast.makeText(MainActivity.this, msg, Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(MainActivity.this, "曲库更新失败: " + msg, Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        });
        box.addView(libCard);

        // --- Card 2: Rating / 查分数据源 (CrazyKidCN 国服数据库) ---
        LinearLayout b50Card = new LinearLayout(this);
        b50Card.setOrientation(LinearLayout.VERTICAL);
        b50Card.setBackground(UiTheme.glass(this, 16));
        b50Card.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams b50Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        b50Lp.topMargin = dp(10);

        TextView b50Title = new TextView(this);
        b50Title.setText("Rating / 查分数据源（CrazyKidCN）");
        b50Title.setTextColor(UiTheme.ON_SURFACE);
        b50Title.setTextSize(14f);
        b50Title.setTypeface(Typeface.DEFAULT_BOLD);
        b50Card.addView(b50Title);

        final TextView b50Info = new TextView(this);
        b50Info.setText("源: CrazyKidCN/maimaiDX-CN-songs-database\n版本: "
                + DataSourceManager.getB50DataVersion(this) + " · 上次检查: " + DataSourceManager.getB50LastTime(this));
        b50Info.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        b50Info.setTextSize(11.5f);
        b50Info.setPadding(0, dp(3), 0, dp(8));
        b50Card.addView(b50Info);

        LinearLayout b50CtrlRow = new LinearLayout(this);
        b50CtrlRow.setOrientation(LinearLayout.HORIZONTAL);
        b50CtrlRow.setGravity(Gravity.CENTER_VERTICAL);

        final TextView b50DayBtn = new TextView(this);
        int curB50Day = DataSourceManager.getB50CheckDay(this);
        b50DayBtn.setText(dayArr[Math.min(curB50Day, dayArr.length - 1)] + "  ▾");
        b50DayBtn.setTextColor(UiTheme.ON_SURFACE);
        b50DayBtn.setTextSize(12.5f);
        b50DayBtn.setTypeface(Typeface.DEFAULT_BOLD);
        b50DayBtn.setGravity(Gravity.CENTER);
        b50DayBtn.setBackground(UiTheme.chipBg(this, false));
        b50DayBtn.setPadding(dp(10), dp(8), dp(10), dp(8));
        b50DayBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                showGlassList("B50 数据源每月检查日期", dayArr, DataSourceManager.getB50CheckDay(MainActivity.this),
                        new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int which) {
                                DataSourceManager.setB50CheckDay(MainActivity.this, which);
                                b50DayBtn.setText(dayArr[which] + "  ▾");
                            }
                        });
            }
        });
        LinearLayout.LayoutParams s2lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f);
        b50CtrlRow.addView(b50DayBtn, s2lp);

        final TextView b50UpdateBtn = UiTheme.makeBtn(this, "立即检查", true);
        b50UpdateBtn.setTextSize(12f);
        b50UpdateBtn.setPadding(dp(12), dp(7), dp(12), dp(7));
        LinearLayout.LayoutParams u2lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.85f);
        u2lp.leftMargin = dp(8);
        b50CtrlRow.addView(b50UpdateBtn, u2lp);
        b50Card.addView(b50CtrlRow);

        b50UpdateBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                b50UpdateBtn.setEnabled(false);
                b50UpdateBtn.setText("检查中...");
                DataSourceManager.updateB50SourceAsync(MainActivity.this, new DataSourceManager.UpdateCallback() {
                    public void onDone(boolean ok, String msg) {
                        b50UpdateBtn.setEnabled(true);
                        b50UpdateBtn.setText("立即检查");
                        if (ok) {
                            b50Info.setText("源: CrazyKidCN/maimaiDX-CN-songs-database\n版本: "
                                    + DataSourceManager.getB50DataVersion(MainActivity.this)
                                    + " · 上次检查: " + DataSourceManager.getB50LastTime(MainActivity.this));
                            Toast.makeText(MainActivity.this, msg, Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(MainActivity.this, "Rating 数据源更新失败: " + msg, Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        });
        box.addView(b50Card, b50Lp);

        // --- Card 3: 维护工具与手势说明 ---
        LinearLayout utilCard = new LinearLayout(this);
        utilCard.setOrientation(LinearLayout.VERTICAL);
        utilCard.setBackground(UiTheme.glass(this, 16));
        utilCard.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ulp.topMargin = dp(10);

        TextView utilTitle = new TextView(this);
        utilTitle.setText("实用操作");
        utilTitle.setTextColor(UiTheme.ON_SURFACE);
        utilTitle.setTextSize(13.5f);
        utilTitle.setTypeface(Typeface.DEFAULT_BOLD);
        utilCard.addView(utilTitle);

        LinearLayout utilBtns = new LinearLayout(this);
        utilBtns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams ublp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ublp.topMargin = dp(8);

        TextView resetLibBtn = UiTheme.makeOutlinedBtn(this, "恢复默认曲库");
        resetLibBtn.setTextSize(11.5f);
        resetLibBtn.setPadding(dp(10), dp(7), dp(10), dp(7));
        resetLibBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                DataSourceManager.resetLibraryToBundled(MainActivity.this);
                refreshLibraryStatsAndList();
                libInfo.setText("源: miruku.dxrating.net/api/v1/dxdata\n当前: "
                        + Model.SONGS.size() + " 首 · 上次更新: 内置默认库");
                Toast.makeText(MainActivity.this, "已恢复内置曲库", Toast.LENGTH_SHORT).show();
            }
        });

        TextView clearCovBtn = UiTheme.makeOutlinedBtn(this, "清理封面/收藏品缓存");
        clearCovBtn.setTextSize(11f);
        clearCovBtn.setPadding(dp(8), dp(7), dp(8), dp(7));
        clearCovBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                DataSourceManager.clearCoverCache(MainActivity.this);
                DetailTools.clearCollectiblesCache(MainActivity.this);
                Toast.makeText(MainActivity.this, "在线封面与收藏品缓存已清理", Toast.LENGTH_SHORT).show();
            }
        });

        LinearLayout.LayoutParams ub1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams ub2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ub2.leftMargin = dp(8);
        utilBtns.addView(resetLibBtn, ub1);
        utilBtns.addView(clearCovBtn, ub2);
        utilCard.addView(utilBtns, ublp);

        final android.app.Dialog[] dlgRef = new android.app.Dialog[1];

        // Background mode selector (Card inside Settings)
        LinearLayout bgRow = new LinearLayout(this);
        bgRow.setOrientation(LinearLayout.HORIZONTAL);
        bgRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams bgrlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bgrlp.topMargin = dp(8);

        TextView bgLbl = new TextView(this);
        bgLbl.setText("动态背景模式");
        bgLbl.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        bgLbl.setTextSize(12f);
        bgRow.addView(bgLbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.9f));

        final String[] bgModes = {"流畅动态 (60fps)", "省电低帧 (30fps)", "静态纯背景 (零动画)"};
        final TextView bgModeBtn = new TextView(this);
        bgModeBtn.setText(bgModes[DynamicBgView.getBgMode(this)] + "  ▾");
        bgModeBtn.setTextColor(UiTheme.ON_SURFACE);
        bgModeBtn.setTextSize(12f);
        bgModeBtn.setGravity(Gravity.CENTER);
        bgModeBtn.setBackground(UiTheme.round(this, UiTheme.SURFACE, 12, UiTheme.OUTLINE_VARIANT));
        bgModeBtn.setPadding(dp(10), dp(7), dp(10), dp(7));
        bgModeBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                showGlassList("选择背景显示模式", bgModes, DynamicBgView.getBgMode(MainActivity.this),
                        new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int idx) {
                                DynamicBgView.setBgMode(MainActivity.this, idx);
                                bgModeBtn.setText(bgModes[idx] + "  ▾");
                                Toast.makeText(MainActivity.this, "已切换：" + bgModes[idx], Toast.LENGTH_SHORT).show();
                            }
                        });
            }
        });
        bgRow.addView(bgModeBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.25f));
        utilCard.addView(bgRow, bgrlp);

        // Theme appearance selector (System / Light / Dark)
        LinearLayout themeRow = new LinearLayout(this);
        themeRow.setOrientation(LinearLayout.HORIZONTAL);
        themeRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams thrlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        thrlp.topMargin = dp(8);

        TextView themeLbl = new TextView(this);
        themeLbl.setText("主题外观模式");
        themeLbl.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        themeLbl.setTextSize(12f);
        themeRow.addView(themeLbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.9f));

        final String[] themeModes = {"跟随系统", "浅色模式", "深色模式"};
        final TextView themeModeBtn = new TextView(this);
        themeModeBtn.setText(themeModes[UiTheme.getThemeMode(this)] + "  ▾");
        themeModeBtn.setTextColor(UiTheme.ON_SURFACE);
        themeModeBtn.setTextSize(12f);
        themeModeBtn.setGravity(Gravity.CENTER);
        themeModeBtn.setBackground(UiTheme.round(this, UiTheme.SURFACE, 12, UiTheme.OUTLINE_VARIANT));
        themeModeBtn.setPadding(dp(10), dp(7), dp(10), dp(7));
        themeModeBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                showGlassList("选择主题外观模式", themeModes, UiTheme.getThemeMode(MainActivity.this),
                        new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int idx) {
                                UiTheme.setThemeMode(MainActivity.this, idx);
                                if (dlgRef[0] != null) dlgRef[0].dismiss();
                                Toast.makeText(MainActivity.this, "已切换：" + themeModes[idx], Toast.LENGTH_SHORT).show();
                                recreate();
                            }
                        });
            }
        });
        themeRow.addView(themeModeBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.25f));
        utilCard.addView(themeRow, thrlp);

        // Local Backup Export / Import row
        LinearLayout bkRow = new LinearLayout(this);
        bkRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams bkrlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bkrlp.topMargin = dp(8);

        TextView expBtn = UiTheme.makeOutlinedBtn(this, "导出数据备份");
        expBtn.setTextSize(11.5f);
        expBtn.setPadding(dp(10), dp(7), dp(10), dp(7));
        expBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Intent it = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                it.addCategory(Intent.CATEGORY_OPENABLE);
                it.setType("application/json");
                String stamp = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.CHINA).format(new java.util.Date());
                it.putExtra(Intent.EXTRA_TITLE, "maimai_library_backup_" + stamp + ".json");
                startActivityForResult(it, REQ_BACKUP_EXPORT);
            }
        });

        TextView impBtn = UiTheme.makeOutlinedBtn(this, "导入恢复备份");
        impBtn.setTextSize(11.5f);
        impBtn.setPadding(dp(10), dp(7), dp(10), dp(7));
        impBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                it.addCategory(Intent.CATEGORY_OPENABLE);
                it.setType("*/*");
                startActivityForResult(it, REQ_BACKUP_IMPORT);
            }
        });
        LinearLayout.LayoutParams bk1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams bk2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        bk2.leftMargin = dp(8);
        bkRow.addView(expBtn, bk1);
        bkRow.addView(impBtn, bk2);
        utilCard.addView(bkRow, bkrlp);

        TextView hintTv = new TextView(this);
        hintTv.setText("提示：双击主页左上角标题「maimai library」可隐藏界面进入背景鉴赏模式；点击任意背景或按返回键恢复。\n版本：maimai library v" + VERSION_NAME);
        hintTv.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        hintTv.setTextSize(11f);
        hintTv.setPadding(0, dp(8), 0, 0);
        utilCard.addView(hintTv);
        box.addView(utilCard, ulp);

        // --- Card 4: 版本更新与关于 ---
        LinearLayout aboutCard = new LinearLayout(this);
        aboutCard.setOrientation(LinearLayout.HORIZONTAL);
        aboutCard.setBackground(UiTheme.glass(this, 16));
        aboutCard.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams abLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        abLp.topMargin = dp(10);

        final TextView checkAppBtn = UiTheme.makeOutlinedBtn(this, "检查更新");
        checkAppBtn.setTextSize(12f);
        checkAppBtn.setPadding(dp(10), dp(8), dp(10), dp(8));
        checkAppBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                DataSourceManager.checkAndShowAppUpdate(MainActivity.this, checkAppBtn);
            }
        });

        TextView aboutBtn = UiTheme.makeBtn(this, "关于与致谢", false);
        aboutBtn.setTextSize(12f);
        aboutBtn.setPadding(dp(10), dp(8), dp(10), dp(8));
        aboutBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (dlgRef[0] != null) dlgRef[0].dismiss();
                startActivity(new Intent(MainActivity.this, AboutActivity.class));
            }
        });

        LinearLayout.LayoutParams ab1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams ab2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ab2.leftMargin = dp(8);
        aboutCard.addView(checkAppBtn, ab1);
        aboutCard.addView(aboutBtn, ab2);
        box.addView(aboutCard, abLp);

        dlgRef[0] = UiTheme.showGlassDialog(this, "应用设置", box, "关闭", null, null);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        final android.net.Uri uri = data.getData();
        if (requestCode == REQ_BACKUP_EXPORT) {
            Toast.makeText(this, "正在导出数据备份...", Toast.LENGTH_SHORT).show();
            new Thread(new Runnable() {
                public void run() {
                    try {
                        BackupManager.writeBackupToUri(MainActivity.this, uri);
                        uiHandler.post(new Runnable() {
                            public void run() {
                                if (!isFinishing()) Toast.makeText(MainActivity.this, "数据备份导出成功", Toast.LENGTH_LONG).show();
                            }
                        });
                    } catch (final Exception e) {
                        uiHandler.post(new Runnable() {
                            public void run() {
                                if (!isFinishing()) Toast.makeText(MainActivity.this, "导出失败: " + e.getMessage(), Toast.LENGTH_LONG).show();
                            }
                        });
                    }
                }
            }).start();
        } else if (requestCode == REQ_BACKUP_IMPORT) {
            Toast.makeText(this, "正在恢复备份...", Toast.LENGTH_SHORT).show();
            new Thread(new Runnable() {
                public void run() {
                    try {
                        final String msg = BackupManager.restoreBackupFromUri(MainActivity.this, uri);
                        uiHandler.post(new Runnable() {
                            public void run() {
                                if (!isFinishing()) {
                                    UiTheme.applyTheme(MainActivity.this);
                                    refreshLibraryStatsAndList();
                                    Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show();
                                    if (UiTheme.isCurrentlyDark() != builtInDark) {
                                        recreate();
                                    } else if (mainBgView != null) {
                                        mainBgView.notifyThemeChanged();
                                    }
                                }
                            }
                        });
                    } catch (final Exception e) {
                        uiHandler.post(new Runnable() {
                            public void run() {
                                if (!isFinishing()) Toast.makeText(MainActivity.this, "恢复失败: " + e.getMessage(), Toast.LENGTH_LONG).show();
                            }
                        });
                    }
                }
            }).start();
        }
    }

    private Spinner makeSpinner(List<String> items) {
        Spinner sp = new Spinner(this);
        ArrayAdapter<String> ad = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, items) {
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getView(position, convertView, parent);
                tv.setTextColor(position > 0 ? UiTheme.ON_SECONDARY_CONTAINER : UiTheme.ON_SURFACE_VARIANT);
                tv.setTypeface(position > 0 ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                tv.setTextSize(12.5f);
                tv.setGravity(Gravity.CENTER);
                tv.setSingleLine(true);
                tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
                return tv;
            }
            @Override public View getDropDownView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getDropDownView(position, convertView, parent);
                tv.setTextColor(UiTheme.ON_SURFACE);
                tv.setTextSize(14f);
                tv.setPadding(dp(16), dp(11), dp(16), dp(11));
                return tv;
            }
        };
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sp.setAdapter(ad);
        sp.setBackground(UiTheme.chipBg(this, false));
        sp.setMinimumWidth(dp(96));
        sp.setPadding(dp(10), dp(4), dp(10), dp(4));
        sp.setPopupBackgroundDrawable(UiTheme.round(this, UiTheme.DIALOG_SURFACE, 18, UiTheme.OUTLINE_VARIANT));
        return sp;
    }

    private static String[] tokens(String q) {
        q = q.trim().toLowerCase();
        if (q.isEmpty()) return new String[0];
        return q.split("\\s+");
    }

    private int score(Model.Song s, String q, String[] toks) {
        for (String t : toks) if (!s.hay.contains(t)) return -1;
        if (q.isEmpty()) return 0;
        String tl = s.title.toLowerCase();
        int sc = 0;
        if (tl.equals(q)) sc = 1000;
        else if (tl.startsWith(q)) sc = 820;
        else if (tl.contains(q)) sc = 620;
        if (sc == 0) {
            if (lowerJoin(s.aliases).contains(q)) sc = Math.max(sc, 660);
            if (lowerJoin(s.acronyms).contains(q)) sc = Math.max(sc, 470);
            if (s.reading.toLowerCase().contains(q)) sc = Math.max(sc, 450);
            if (s.artist.toLowerCase().contains(q)) sc = Math.max(sc, 300);
            if (sc == 0) sc = 150;
        }
        boolean allTitle = true;
        for (String t : toks) if (!tl.contains(t)) { allTitle = false; break; }
        if (allTitle) sc += 40;
        return sc;
    }

    private static String lowerJoin(List<String> l) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < l.size(); i++) { if (i > 0) b.append(' '); b.append(l.get(i)); }
        return b.toString().toLowerCase();
    }

    private void resetAllFilters() {
        uiHandler.removeCallbacks(debouncedRefilter);
        search.setText("");
        spCat.setSelection(0);
        spVer.setSelection(0);
        spType.setSelection(0);
        spSort.setSelection(0);
        selTagId = -1;
        selGroup = -1;
        tagBtn.setText("标签");
        levelInput.setText("");
        refilter();
    }

    private void showRandomSongDialog() {
        final List<Model.Song> pool = filtered.isEmpty() ? Model.SONGS : filtered;
        if (pool.isEmpty()) {
            Toast.makeText(this, "当前曲库为空", Toast.LENGTH_SHORT).show();
            return;
        }
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        final TextView subTv = new TextView(this);
        subTv.setText("从当前列表（共 " + pool.size() + " 首）随机抽取最多 4 首：");
        subTv.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        subTv.setTextSize(12f);
        subTv.setPadding(0, 0, 0, dp(8));
        box.addView(subTv);

        final LinearLayout listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        box.addView(listBox);

        final Random rng = new Random();
        final Runnable roll = new Runnable() {
            public void run() {
                listBox.removeAllViews();
                List<Integer> picked = new ArrayList<>();
                int target = Math.min(4, pool.size());
                int guard = 0;
                while (picked.size() < target && guard < 40) {
                    guard++;
                    int idx = rng.nextInt(pool.size());
                    if (!picked.contains(idx)) picked.add(idx);
                }
                for (int i = 0; i < picked.size(); i++) {
                    final Model.Song s = pool.get(picked.get(i));
                    LinearLayout row = new LinearLayout(MainActivity.this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setBackground(UiTheme.glass(MainActivity.this, 14));
                    row.setPadding(dp(10), dp(8), dp(10), dp(8));
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    if (i > 0) rlp.topMargin = dp(8);

                    ImageView iv = new ImageView(MainActivity.this);
                    iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    iv.setBackground(round(coverColor(s.title), 10, 0));
                    Covers.loadInto(MainActivity.this, s.id, dp(52), iv);
                    row.addView(iv, new LinearLayout.LayoutParams(dp(50), dp(50)));

                    LinearLayout col = new LinearLayout(MainActivity.this);
                    col.setOrientation(LinearLayout.VERTICAL);
                    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    clp.leftMargin = dp(10);

                    TextView t = new TextView(MainActivity.this);
                    t.setText(s.title);
                    t.setTextColor(UiTheme.ON_SURFACE);
                    t.setTextSize(13.5f);
                    t.setTypeface(Typeface.DEFAULT_BOLD);
                    t.setMaxLines(1);
                    t.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    col.addView(t);

                    StringBuilder lvSb = new StringBuilder();
                    for (Model.Sheet sh : s.sheets) {
                        if (lvSb.length() > 0) lvSb.append(" / ");
                        lvSb.append(sh.type).append(" ").append(sh.level);
                    }
                    TextView sub = new TextView(MainActivity.this);
                    sub.setText(s.category + " · " + lvSb);
                    sub.setTextColor(UiTheme.ON_SURFACE_VARIANT);
                    sub.setTextSize(11f);
                    sub.setMaxLines(1);
                    sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    col.addView(sub);

                    row.addView(col, clp);
                    row.setOnClickListener(new View.OnClickListener() {
                        public void onClick(View v) {
                            Intent it = new Intent(MainActivity.this, DetailActivity.class);
                            it.putExtra("songId", s.id);
                            startActivity(it);
                        }
                    });
                    listBox.addView(row, rlp);
                }
            }
        };
        roll.run();

        TextView rerollBtn = UiTheme.makeBtn(this, "🎲 换一批", true);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(12);
        rerollBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { roll.run(); }
        });
        box.addView(rerollBtn, blp);
        UiTheme.showGlassDialog(this, "随机选曲（抽歌签）", box, "关闭", null, null);
    }

    private void showTagDialog() {
        final List<Model.TagGroup> groups = Model.TAG_GROUPS;
        final String[] items = new String[groups.size() + 1];
        items[0] = "全部标签";
        for (int i = 0; i < groups.size(); i++) items[i + 1] = groups.get(i).name;
        showGlassList("选择标签分组", items, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int which) {
                if (which == 0) { selTagId = -1; selGroup = -1; tagBtn.setText("标签"); refilter(); }
                else showTagItems(groups.get(which - 1));
            }
        });
    }

    private void showTagItems(final Model.TagGroup g) {
        final List<Model.TagInfo> tags = new ArrayList<>();
        for (Model.TagInfo t : Model.TAGS) if (t.group == g.id) tags.add(t);
        final String[] items = new String[tags.size() + 1];
        items[0] = "全部（" + g.name + "）";
        for (int i = 0; i < tags.size(); i++) items[i + 1] = tags.get(i).name;
        showGlassList(g.name, items, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int which) {
                if (which == 0) { selGroup = g.id; selTagId = -1; tagBtn.setText(g.name); }
                else { Model.TagInfo t = tags.get(which - 1); selTagId = t.id; selGroup = -1; tagBtn.setText(t.name); }
                refilter();
            }
        });
    }

    /** MD3 28dp tonal list dialog matching the home page material. */
    private void showGlassList(String titleText, final String[] items, final DialogInterface.OnClickListener onPick) {
        showGlassList(titleText, items, -1, onPick);
    }

    private void showGlassList(String titleText, final String[] items, int selectedIdx, final DialogInterface.OnClickListener onPick) {
        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(UiTheme.round(this, UiTheme.DIALOG_SURFACE, 28, UiTheme.DIALOG_BORDER));
        panel.setElevation(dp(6));
        panel.setPadding(dp(20), dp(18), dp(20), dp(14));

        TextView title = new TextView(this);
        title.setText(titleText);
        title.setTextColor(UiTheme.ON_SURFACE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextSize(17.5f);
        panel.addView(title);

        View sep0 = new View(this);
        sep0.setBackgroundColor(UiTheme.DIVIDER);
        LinearLayout.LayoutParams s0lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        s0lp.topMargin = dp(10);
        panel.addView(sep0, s0lp);

        LinearLayout listCol = new LinearLayout(this);
        listCol.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            boolean isSel = (i == selectedIdx);
            TextView row = new TextView(this);
            row.setText((isSel ? "✓  " : "") + items[i]);
            row.setTextColor(isSel ? UiTheme.PRIMARY : UiTheme.ON_SURFACE);
            row.setTypeface(isSel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            if (isSel) row.setBackground(UiTheme.primaryContainerBg(this, 10));
            row.setTextSize(14.5f);
            row.setPadding(dp(12), dp(12), dp(12), dp(12));
            row.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { dialog.dismiss(); onPick.onClick(dialog, idx); }
            });
            listCol.addView(row);
            if (i != items.length - 1) {
                View dv = new View(this);
                dv.setBackgroundColor(UiTheme.DIVIDER);
                listCol.addView(dv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
            }
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(listCol);
        panel.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                items.length > 10 ? Math.round(getResources().getDisplayMetrics().heightPixels * 0.54f)
                        : ViewGroup.LayoutParams.WRAP_CONTENT));

        dialog.setContentView(panel);
        Window win = dialog.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            WindowManager.LayoutParams lp = win.getAttributes();
            lp.width = (int) (getResources().getDisplayMetrics().widthPixels * 0.84);
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            lp.dimAmount = 0.42f;
            win.setAttributes(lp);
            win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        dialog.show();
    }

    private static float[] parseLevel(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.isEmpty()) return null;
        boolean plus = s.endsWith("+");
        String num = plus ? s.substring(0, s.length() - 1).trim() : s;
        if (num.isEmpty()) return null;
        double v;
        try { v = Double.parseDouble(num); } catch (Exception e) { return null; }
        if (plus) return new float[]{(float) (Math.floor(v) + 0.6), (float) (Math.floor(v) + 0.9)};
        if (num.contains(".")) return new float[]{(float) v, (float) v};
        return new float[]{(float) v, (float) (v + 0.5)};
    }

    private void refilter() {
        final String q = search.getText().toString().trim().toLowerCase();
        final String[] toks = tokens(q);
        final String cat = spCat.getSelectedItemPosition() <= 0 ? null : (String) spCat.getSelectedItem();
        final String ver = spVer.getSelectedItemPosition() <= 0 ? null : (String) spVer.getSelectedItem();
        final String typ = spType.getSelectedItemPosition() <= 0 ? null : (String) spType.getSelectedItem();
        final int sort = spSort.getSelectedItemPosition();
        final int tagId = selTagId, grp = selGroup;
        final float[] lvRange = parseLevel(levelInput.getText().toString());

        spCat.setBackground(UiTheme.chipBg(this, cat != null));
        spVer.setBackground(UiTheme.chipBg(this, ver != null));
        spType.setBackground(UiTheme.chipBg(this, typ != null));
        spSort.setBackground(UiTheme.chipBg(this, sort > 0));
        boolean tagActive = (tagId >= 0 || grp >= 0);
        tagBtn.setBackground(UiTheme.chipBg(this, tagActive));
        tagBtn.setTextColor(tagActive ? UiTheme.ON_SECONDARY_CONTAINER : UiTheme.ON_SURFACE_VARIANT);
        tagBtn.setTypeface(tagActive ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        boolean lvActive = lvRange != null;
        levelInput.setBackground(UiTheme.chipBg(this, lvActive));
        levelInput.setTextColor(lvActive ? UiTheme.ON_SECONDARY_CONTAINER : UiTheme.ON_SURFACE);
        boolean anyFilter = !q.isEmpty() || cat != null || ver != null || typ != null || sort > 0 || tagActive || lvActive;
        resetFilterBtn.setVisibility(anyFilter ? View.VISIBLE : View.GONE);

        List<Model.Song> res = new ArrayList<>();
        for (Model.Song s : Model.SONGS) {
            if (cat != null && !s.category.equals(cat)) continue;
            if (ver != null && !ver.equals(s.version)) continue;
            if (typ != null) {
                if ("BUDDY".equals(typ)) {
                    if (s.title == null || (!s.title.startsWith("[協]") && !s.title.startsWith("[协]"))) continue;
                } else {
                    boolean has = false;
                    for (Model.Sheet sh : s.sheets) if (typ.equals(sh.type)) { has = true; break; }
                    if (!has) continue;
                }
            }
            if (tagId >= 0) {
                if (!s.tagIds.contains(tagId)) continue;
            } else if (grp >= 0) {
                boolean has = false;
                for (int id : s.tagIds) if (Model.tagGroupOf(id) == grp) { has = true; break; }
                if (!has) continue;
            }
            if (lvRange != null) {
                boolean any = false;
                for (Model.Sheet sh : s.sheets) {
                    double v = sh.internal;
                    if (v >= lvRange[0] - 0.0001 && v <= lvRange[1] + 0.0001) { any = true; break; }
                }
                if (!any) continue;
            }
            if (score(s, q, toks) < 0) continue;
            res.add(s);
        }

        final String[] qa = toks;
        Comparator<Model.Song> cmp;
        if (sort == 1 && !q.isEmpty()) {
            cmp = new Comparator<Model.Song>() {
                public int compare(Model.Song a, Model.Song b) {
                    int sa = score(a, q, qa), sb = score(b, q, qa);
                    if (sa != sb) return sb - sa;
                    return a.title.compareToIgnoreCase(b.title);
                }
            };
        } else if (sort == 2) {
            cmp = new Comparator<Model.Song>() {
                public int compare(Model.Song a, Model.Song b) {
                    int ia = Model.VERSIONS.indexOf(a.version), ib = Model.VERSIONS.indexOf(b.version);
                    if (ia != ib) return ib - ia;
                    return a.title.compareToIgnoreCase(b.title);
                }
            };
        } else if (sort == 3) {
            cmp = new Comparator<Model.Song>() {
                public int compare(Model.Song a, Model.Song b) {
                    double ba = a.bpm == null ? 0 : a.bpm, bb = b.bpm == null ? 0 : b.bpm;
                    if (ba != bb) return Double.compare(bb, ba);
                    return a.title.compareToIgnoreCase(b.title);
                }
            };
        } else {
            cmp = new Comparator<Model.Song>() {
                public int compare(Model.Song a, Model.Song b) { return a.title.compareToIgnoreCase(b.title); }
            };
        }
        Collections.sort(res, cmp);

        filtered.clear();
        filtered.addAll(res);
        adapter.notifyDataSetChanged();
        countView.setText("共 " + filtered.size() + " 条结果");
        boolean empty = filtered.isEmpty();
        list.setVisibility(empty ? View.GONE : View.VISIBLE);
        emptyView.setVisibility(empty ? View.VISIBLE : View.GONE);
        list.setSelection(0);
    }

    private int parseColor(String c) {
        try { return Color.parseColor(c); } catch (Exception e) { return 0xFF8695B8; }
    }

    private static final int[] COVER_COLORS = {
            0xFF3E5C8A, 0xFF6A3E8A, 0xFF8A3E5C, 0xFF3E8A6A, 0xFF8A6A3E, 0xFF4A4A7A
    };

    static String initial(String t) {
        if (t == null || t.isEmpty()) return "♪";
        int i = 0;
        String skip = "\"'#[](){}<>+-_*!?/ .·・\u3000";
        while (i < t.length() && skip.indexOf(t.charAt(i)) >= 0) i++;
        if (i >= t.length()) i = 0;
        if (i + 1 < t.length() && Character.isHighSurrogate(t.charAt(i))) return t.substring(i, i + 2);
        return t.substring(i, i + 1);
    }

    static int coverColor(String t) {
        int h = t == null ? 0 : Math.abs(t.hashCode());
        return COVER_COLORS[h % COVER_COLORS.length];
    }

    private class SongAdapter extends BaseAdapter {
        public int getCount() { return filtered.size(); }
        public Object getItem(int i) { return filtered.get(i); }
        public long getItemId(int i) { return i; }

        public View getView(int pos, View convert, ViewGroup parent) {
            LinearLayout row;
            if (convert == null) {
                row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setBackground(glass(18));
                row.setElevation(dp(2));
                row.setPadding(dp(12), dp(11), dp(12), dp(11));

                FrameLayout coverBox = new FrameLayout(MainActivity.this);
                coverBox.setBackground(round(0xFF0B0E16, 12, 0));
                if (Build.VERSION.SDK_INT >= 21) {
                    coverBox.setClipToOutline(true);
                    coverBox.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
                }
                coverBox.setTag("coverBox");
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(66), dp(66));
                row.addView(coverBox, ilp);

                ImageView iv = new ImageView(MainActivity.this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setTag("coverImg");
                coverBox.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                TextView ini = new TextView(MainActivity.this);
                ini.setGravity(Gravity.CENTER);
                ini.setTextColor(0xFFFFFFFF);
                ini.setTypeface(Typeface.DEFAULT_BOLD);
                ini.setTextSize(22);
                ini.setTag("coverTxt");
                coverBox.addView(ini, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                LinearLayout col = new LinearLayout(MainActivity.this);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setPadding(dp(11), 0, 0, 0);
                row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                LinearLayout titleRow = new LinearLayout(MainActivity.this);
                titleRow.setOrientation(LinearLayout.HORIZONTAL);
                titleRow.setGravity(Gravity.CENTER_VERTICAL);

                TextView t = new TextView(MainActivity.this); t.setTag("title");
                t.setTextColor(UiTheme.ON_SURFACE); t.setTypeface(Typeface.DEFAULT_BOLD); t.setTextSize(15f); t.setMaxLines(2);
                t.setEllipsize(android.text.TextUtils.TruncateAt.END);
                titleRow.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView scoreBadge = new TextView(MainActivity.this);
                scoreBadge.setTag("scoreBadge");
                scoreBadge.setTextSize(9.5f);
                scoreBadge.setTypeface(Typeface.DEFAULT_BOLD);
                scoreBadge.setPadding(dp(6), dp(2), dp(6), dp(2));
                scoreBadge.setSingleLine(true);
                LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                sblp.leftMargin = dp(6);
                titleRow.addView(scoreBadge, sblp);
                col.addView(titleRow);

                TextView a = new TextView(MainActivity.this); a.setTag("artist");
                a.setTextColor(UiTheme.ON_SURFACE_VARIANT); a.setTextSize(12); a.setMaxLines(1);
                col.addView(a);
                TextView m = new TextView(MainActivity.this); m.setTag("meta");
                m.setTextColor(UiTheme.ON_SURFACE_VARIANT); m.setTextSize(11); m.setMaxLines(1);
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                mlp.topMargin = dp(3);
                col.addView(m, mlp);
                FlowLayout ch = new FlowLayout(MainActivity.this, dp(5), dp(5));
                ch.setTag("chips");
                LinearLayout.LayoutParams chlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                chlp.topMargin = dp(5);
                col.addView(ch, chlp);
            } else {
                row = (LinearLayout) convert;
            }
            Model.Song s = filtered.get(pos);
            TextView title = (TextView) row.findViewWithTag("title");
            TextView scoreBadge = (TextView) row.findViewWithTag("scoreBadge");
            TextView artist = (TextView) row.findViewWithTag("artist");
            TextView meta = (TextView) row.findViewWithTag("meta");
            FlowLayout chips = (FlowLayout) row.findViewWithTag("chips");
            ImageView cover = (ImageView) row.findViewWithTag("coverImg");
            TextView ini = (TextView) row.findViewWithTag("coverTxt");
            FrameLayout coverBox = (FrameLayout) row.findViewWithTag("coverBox");

            title.setText(s.title);
            ProberRecord best = findBestRecordForSong(s);
            if (best != null && best.achievements > 0) {
                String lbl = compactScoreBadge(best);
                boolean dark = UiTheme.isCurrentlyDark();
                scoreBadge.setText(lbl);
                scoreBadge.setTextColor(best.achievements >= 100.0
                        ? (dark ? 0xFFFDE68A : 0xFF9A5B00)
                        : (dark ? 0xFF5BE38A : 0xFF167A3B));
                scoreBadge.setBackground(round(
                        best.achievements >= 100.0
                                ? (dark ? 0x33FDBA4D : 0xFFFFF3C4)
                                : (dark ? 0x2E22BB5B : 0xFFE7F5E8),
                        7,
                        best.achievements >= 100.0
                                ? (dark ? 0x66FDBA4D : 0x66D97706)
                                : (dark ? 0x6622BB5B : 0x55167A3B)));
                scoreBadge.setVisibility(View.VISIBLE);
            } else {
                scoreBadge.setVisibility(View.GONE);
            }

            artist.setText(s.artist);
            StringBuilder mb = new StringBuilder();
            mb.append(s.category).append(" · ").append(s.version);
            if (s.bpm != null) mb.append(" · BPM ").append(fmt(s.bpm));
            if (s.isNew) mb.append(" · NEW");
            if (s.isLocked) mb.append(" · 🔒");
            meta.setText(mb.toString());

            chips.removeAllViews();
            for (Model.Sheet sh : s.sheets) {
                TextView chip = new TextView(MainActivity.this);
                chip.setText(sh.type + " " + (sh.level == null ? "" : sh.level));
                chip.setTextSize(11);
                chip.setTypeface(Typeface.DEFAULT_BOLD);
                chip.setTextColor(0xFF0B0E16);
                chip.setPadding(dp(7), dp(1), dp(7), dp(1));
                chip.setBackground(round(parseColor(sh.color), 8, 0));
                chips.addView(chip);
            }

            // async cover + fallback initial
            coverBox.setBackground(round(0xFF0B0E16, 12, 0));
            final String titleStr = s.title;
            final TextView iniRef = ini;
            final FrameLayout boxRef = coverBox;
            Covers.loadInto(MainActivity.this, s.id, dp(70), cover, ini, new Runnable() {
                public void run() {
                    iniRef.setText(initial(titleStr));
                    boxRef.setBackground(round(coverColor(titleStr), 12, 0));
                }
            });
            return row;
        }
    }

    private ProberRecord findBestRecordForSong(Model.Song s) {
        if (s == null || userRecordMap.isEmpty()) return null;
        ProberRecord best = null;
        for (Model.Sheet sh : s.sheets) {
            if (sh == null || sh.id <= 0) continue;
            int dIdx = diffIndexOfSheet(sh.diff);
            if (dIdx < 0) continue;
            ProberRecord rec = userRecordMap.get(sh.id + ":" + dIdx);
            if (rec == null) continue;
            if (best == null || rec.computedRating() > best.computedRating()
                    || (rec.computedRating() == best.computedRating() && rec.achievements > best.achievements)) {
                best = rec;
            }
        }
        return best;
    }

    private static int diffIndexOfSheet(String diff) {
        if (diff == null) return -1;
        if ("BASIC".equalsIgnoreCase(diff)) return 0;
        if ("ADVANCED".equalsIgnoreCase(diff)) return 1;
        if ("EXPERT".equalsIgnoreCase(diff)) return 2;
        if ("MASTER".equalsIgnoreCase(diff)) return 3;
        if ("Re:MASTER".equalsIgnoreCase(diff)) return 4;
        return -1;
    }

    private static String compactScoreBadge(ProberRecord rec) {
        String rk = rec.rate == null ? "" : rec.rate.toUpperCase(Locale.ROOT).replace("P", "+");
        if (rk.isEmpty()) {
            double a = rec.achievements;
            if (a >= 100.5) rk = "SSS+";
            else if (a >= 100.0) rk = "SSS";
            else if (a >= 99.5) rk = "SS+";
            else if (a >= 99.0) rk = "SS";
            else if (a >= 98.0) rk = "S+";
            else if (a >= 97.0) rk = "S";
        }
        String fc = rec.fc == null ? "" : rec.fc.toUpperCase(Locale.ROOT).replace("P", "+");
        if (!fc.isEmpty() && !rk.isEmpty()) return rk + " " + fc;
        if (!rk.isEmpty()) return rk + String.format(Locale.US, " %.1f%%", rec.achievements);
        return String.format(Locale.US, "%.1f%%", rec.achievements);
    }

    static String fmt(double d) {
        if (d == Math.rint(d)) return String.valueOf((long) d);
        return String.valueOf(d);
    }
}
