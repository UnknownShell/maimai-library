package com.maimai.library;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.net.VpnService;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.maimai.library.vpn.CrawlerCaller;
import com.maimai.library.vpn.HttpServerService;
import com.maimai.library.vpn.LocalVpnService;
import com.maimai.library.vpn.RootProxyManager;

import java.text.SimpleDateFormat;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

/** Full Rating & Prober hub matching MaimaiData's RatingFragment. */
public class RatingActivity extends Activity implements
        CrawlerCaller.WechatCrawlerListener,
        LocalVpnService.OnStatusChangedListener {

    private static final int REQ_VPN = 4102;

    private TextView accountText, proberLoginBtn, proberQueryBtn, proberProxyBtn;
    private TextView chuniKeyBadge, chuniProxyBtn, chuniProxySimpleText;
    private CheckBox rootProxyCb, chuniRootProxyCb;
    private LinearLayout proxyStatusGroup, chuniProxyStatusGroup;
    private TextView proxySimpleText;
    private ProgressBar proxyIndicator, chuniProxyIndicator;
    private final StringBuilder proxyLogBuf = new StringBuilder();
    private TextView logDialogTextView;

    private final int[] ratingModeRef = new int[]{0}; // 0=maimai, 1=chunithm
    private LinearLayout modeSegBar;
    private LinearLayout maimaiContainer, chuniContainer;
    private UiTheme.PageShell shell;
    private ScrollView mainScroll;
    private float swipeDownX = 0f, swipeDownY = 0f;
    private boolean swipeTracking = false;
    private EditText targetRatingEdit, inputSongLevel, inputSongAchievement;
    private TextView outputSingleRating;
    private LinearLayout ratingResultContainer;

    private int dp(float v) { return UiTheme.dp(this, v); }

    @Override public void onBackPressed() {
        if (shell != null && shell.handleBack(this)) return;
        super.onBackPressed();
    }

    @Override public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
        if (mainScroll != null && ev != null) {
            int action = ev.getActionMasked();
            if (action == android.view.MotionEvent.ACTION_DOWN) {
                android.graphics.Rect rect = new android.graphics.Rect();
                boolean inScroll = mainScroll.getGlobalVisibleRect(rect)
                        && rect.contains((int) ev.getRawX(), (int) ev.getRawY());
                View focused = getCurrentFocus();
                boolean onEdit = false;
                if (focused instanceof EditText) {
                    android.graphics.Rect er = new android.graphics.Rect();
                    if (focused.getGlobalVisibleRect(er)
                            && er.contains((int) ev.getRawX(), (int) ev.getRawY())) {
                        onEdit = true;
                    }
                }
                swipeTracking = inScroll && !onEdit;
                swipeDownX = ev.getRawX();
                swipeDownY = ev.getRawY();
            } else if (action == android.view.MotionEvent.ACTION_UP && swipeTracking) {
                swipeTracking = false;
                float dx = ev.getRawX() - swipeDownX;
                float dy = ev.getRawY() - swipeDownY;
                if (Math.abs(dx) > dp(64) && Math.abs(dx) > Math.abs(dy) * 1.8f) {
                    int next = dx < 0 ? 1 : 0;
                    if (next != ratingModeRef[0]) {
                        android.view.MotionEvent cancelEv = android.view.MotionEvent.obtain(ev);
                        cancelEv.setAction(android.view.MotionEvent.ACTION_CANCEL);
                        super.dispatchTouchEvent(cancelEv);
                        cancelEv.recycle();
                        ratingModeRef[0] = next;
                        applyRatingMode(next);
                        renderModeSegBar();
                        return true;
                    }
                }
            } else if (action == android.view.MotionEvent.ACTION_CANCEL) {
                swipeTracking = false;
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    private void applyRatingMode(int idx) {
        if (maimaiContainer != null) maimaiContainer.setVisibility(idx == 0 ? View.VISIBLE : View.GONE);
        if (chuniContainer != null) chuniContainer.setVisibility(idx == 1 ? View.VISIBLE : View.GONE);
        if (mainScroll != null) mainScroll.scrollTo(0, 0);
    }

    private void renderModeSegBar() {
        if (modeSegBar == null) return;
        UiTheme.buildSegmentedBar(this, modeSegBar,
                new String[]{"舞萌 DX", "中二节奏 (落雪传分)"}, ratingModeRef,
                new UiTheme.OnSegmentSelected() {
                    public void onSelect(int idx) { applyRatingMode(idx); }
                });
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Model.ensureLoaded(this);

        shell = new UiTheme.PageShell(this, "Rating相关", "舞萌 DX 查分计算 · 中二节奏 落雪传分");

        modeSegBar = new LinearLayout(this);
        LinearLayout.LayoutParams mslp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mslp.topMargin = dp(10);
        mslp.bottomMargin = dp(4);
        shell.root.addView(modeSegBar, mslp);

        mainScroll = new ScrollView(this);
        mainScroll.setVerticalScrollBarEnabled(false);
        mainScroll.setClipToPadding(false);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, dp(8), 0, dp(24));

        maimaiContainer = new LinearLayout(this);
        maimaiContainer.setOrientation(LinearLayout.VERTICAL);
        maimaiContainer.addView(buildProberCard());
        maimaiContainer.addView(buildTargetCard(), topMarginLp(12));
        maimaiContainer.addView(buildSingleCard(), topMarginLp(12));
        maimaiContainer.addView(buildRankTableCard(), topMarginLp(12));
        body.addView(maimaiContainer);

        chuniContainer = new LinearLayout(this);
        chuniContainer.setOrientation(LinearLayout.VERTICAL);
        chuniContainer.addView(buildChuniProberCard());
        chuniContainer.addView(buildChuniInfoCard(), topMarginLp(12));
        chuniContainer.setVisibility(View.GONE);
        body.addView(chuniContainer);

        mainScroll.addView(body);
        shell.root.addView(mainScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(shell.frame);

        renderModeSegBar();
        shell.setOnTitleDoubleTap(new Runnable() {
            public void run() { if (mainScroll != null) mainScroll.smoothScrollTo(0, 0); }
        });

        CrawlerCaller.setListener(this);
        LocalVpnService.addOnStatusChangedListener(this);
    }

    @Override protected void onResume() {
        super.onResume();
        if (shell != null && shell.recreateIfThemeChanged(this)) return;
        refreshAccountState();
        refreshProxyButton(isProxyRunning());
    }

    @Override protected void onDestroy() {
        CrawlerCaller.removeListener();
        LocalVpnService.removeOnStatusChangedListener(this);
        super.onDestroy();
    }

    private LinearLayout.LayoutParams topMarginLp(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(topDp);
        return lp;
    }

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiTheme.glass(this, 24));
        card.setElevation(dp(2));
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        return card;
    }

    private void refreshAccountState() {
        String user = ProberPrefs.getUserName(this);
        boolean hasLx = !ProberPrefs.getLxnsToken(this).isEmpty();
        boolean hasCache = !ProberPrefs.getCachedRecords(this).isEmpty();
        if (user.isEmpty() && !hasLx) {
            accountText.setText("未登录");
            proberQueryBtn.setVisibility(hasCache ? View.VISIBLE : View.GONE);
            proberLoginBtn.setText("登录 / 同步");
        } else {
            String lbl = !user.isEmpty() ? (hasLx ? user + " · 落雪" : user) : "LXNS 落雪";
            accountText.setText(lbl);
            proberQueryBtn.setVisibility(View.VISIBLE);
            proberLoginBtn.setText("账户 / 同步");
        }
        if (chuniKeyBadge != null) {
            if (hasLx) {
                chuniKeyBadge.setText("已配落雪密钥");
                chuniKeyBadge.setTextColor(UiTheme.ON_PRIMARY_CONTAINER);
                chuniKeyBadge.setBackground(UiTheme.primaryContainerBg(this, 12));
            } else {
                chuniKeyBadge.setText("未配密钥");
                chuniKeyBadge.setTextColor(UiTheme.ON_TERTIARY_CONTAINER);
                chuniKeyBadge.setBackground(UiTheme.round(this, UiTheme.TERTIARY_CONTAINER, 12, 0));
            }
        }
        boolean useRoot = ProberPrefs.getUseRootProxy(this);
        if (rootProxyCb != null) rootProxyCb.setChecked(useRoot);
        if (chuniRootProxyCb != null) chuniRootProxyCb.setChecked(useRoot);
    }

    private boolean isProxyRunning() {
        return LocalVpnService.IsRunning || RootProxyManager.IsRunning;
    }

    private CheckBox makeRootModeToggle() {
        final CheckBox cb = new CheckBox(this);
        cb.setText("Root 免 VPN 模式（双开可用）");
        cb.setTextColor(UiTheme.ON_SURFACE);
        cb.setTextSize(12.5f);
        cb.setSingleLine(true);
        cb.setPadding(dp(4), dp(2), dp(4), dp(2));
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            int[][] states = new int[][]{{android.R.attr.state_checked}, {}};
            int[] colors = new int[]{UiTheme.PRIMARY, UiTheme.ON_SURFACE_VARIANT};
            cb.setButtonTintList(new ColorStateList(states, colors));
        }
        cb.setChecked(ProberPrefs.getUseRootProxy(this));
        cb.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                boolean checked = cb.isChecked();
                ProberPrefs.setUseRootProxy(RatingActivity.this, checked);
                if (rootProxyCb != null && rootProxyCb != cb) rootProxyCb.setChecked(checked);
                if (chuniRootProxyCb != null && chuniRootProxyCb != cb) chuniRootProxyCb.setChecked(checked);
            }
        });
        return cb;
    }

    private void refreshProxyButton(boolean running) {
        if (proberProxyBtn != null) {
            proberProxyBtn.setText(running ? "关闭代理" : "开启代理（微信传分）");
        }
        if (chuniProxyBtn != null) {
            chuniProxyBtn.setText(running ? "关闭代理" : "开启代理（中二微信传分 · 落雪）");
        }
    }

    // ---- Card 1: 舞萌DX查分器 ----
    private View buildProberCard() {
        LinearLayout card = makeCard();

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("舞萌DX查分器");
        title.setTextColor(UiTheme.ON_SURFACE);
        title.setTextSize(15.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        topRow.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        accountText = new TextView(this);
        accountText.setTextColor(UiTheme.ON_PRIMARY_CONTAINER);
        accountText.setTextSize(11.5f);
        accountText.setTypeface(Typeface.DEFAULT_BOLD);
        accountText.setBackground(UiTheme.primaryContainerBg(this, 12));
        accountText.setPadding(dp(10), dp(4), dp(10), dp(4));
        LinearLayout.LayoutParams atp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        atp.rightMargin = dp(6);
        topRow.addView(accountText, atp);

        TextView settingsBtn = UiTheme.makeBtn(this, "设置", false);
        settingsBtn.setTextSize(11.5f);
        settingsBtn.setPadding(dp(11), dp(4), dp(11), dp(4));
        settingsBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showProberSettingsDialog(); }
        });
        topRow.addView(settingsBtn);
        card.addView(topRow);

        // Row 1: 更换账户 | 查分(B50)
        LinearLayout r1 = new LinearLayout(this);
        r1.setOrientation(LinearLayout.HORIZONTAL);
        proberLoginBtn = UiTheme.makeBtn(this, "登录", false);
        proberQueryBtn = UiTheme.makeBtn(this, "查分 (B50)", true);
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        b2.leftMargin = dp(8);
        r1.addView(proberLoginBtn, b1);
        r1.addView(proberQueryBtn, b2);
        card.addView(r1, topMarginLp(10));

        proberLoginBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { startActivity(new Intent(RatingActivity.this, LoginActivity.class)); }
        });
        proberQueryBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { startActivity(new Intent(RatingActivity.this, ProberActivity.class)); }
        });

        // Row 2: 版本进度 | 等级进度
        LinearLayout r2 = new LinearLayout(this);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        TextView verBtn = UiTheme.makeBtn(this, "版本进度", false);
        TextView lvBtn = UiTheme.makeBtn(this, "等级进度", false);
        LinearLayout.LayoutParams b3 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams b4 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        b4.leftMargin = dp(8);
        r2.addView(verBtn, b3);
        r2.addView(lvBtn, b4);
        card.addView(r2, topMarginLp(8));

        verBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { startActivity(new Intent(RatingActivity.this, VersionCheckActivity.class)); }
        });
        lvBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { startActivity(new Intent(RatingActivity.this, LevelCheckActivity.class)); }
        });

        // Row 2b: 更新日历 | 机厅查询
        LinearLayout r2b = new LinearLayout(this);
        r2b.setOrientation(LinearLayout.HORIZONTAL);
        TextView updateBtn = UiTheme.makeBtn(this, "更新日历 (LXNS)", false);
        TextView arcadeBtn = UiTheme.makeBtn(this, "附近机厅 / 机台", false);
        LinearLayout.LayoutParams u1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams u2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        u2.leftMargin = dp(8);
        r2b.addView(updateBtn, u1);
        r2b.addView(arcadeBtn, u2);
        card.addView(r2b, topMarginLp(8));
        updateBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { startActivity(new Intent(RatingActivity.this, UpdateContentActivity.class)); }
        });
        arcadeBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { startActivity(new Intent(RatingActivity.this, ArcadeActivity.class)); }
        });

        // Row 3: 段位查询 (LXNS) | DX分数转换
        LinearLayout r3 = new LinearLayout(this);
        r3.setOrientation(LinearLayout.HORIZONTAL);
        TextView courseBtn = UiTheme.makeBtn(this, "段位查询 (LXNS)", false);
        TextView f2dBtn = UiTheme.makeOutlinedBtn(this, "FiNALE → DX");
        LinearLayout.LayoutParams d1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams d2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        d2.leftMargin = dp(8);
        r3.addView(courseBtn, d1);
        r3.addView(f2dBtn, d2);
        card.addView(r3, topMarginLp(8));
        courseBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { startActivity(new Intent(RatingActivity.this, CourseActivity.class)); }
        });
        f2dBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { startActivity(new Intent(RatingActivity.this, FinaleToDxActivity.class)); }
        });

        rootProxyCb = makeRootModeToggle();
        card.addView(rootProxyCb, topMarginLp(6));

        // Row 4: 开启代理 + 日志 + 传分帮助
        LinearLayout r4 = new LinearLayout(this);
        r4.setOrientation(LinearLayout.HORIZONTAL);
        r4.setGravity(Gravity.CENTER_VERTICAL);
        proberProxyBtn = UiTheme.makeBtn(this, "开启代理（微信传分）", true);
        TextView logBtn = UiTheme.makeBtn(this, "日志", false);
        logBtn.setTextSize(12.5f);
        logBtn.setPadding(dp(12), dp(10), dp(12), dp(10));
        TextView helpBtn = new TextView(this);
        helpBtn.setText("?");
        helpBtn.setGravity(Gravity.CENTER);
        helpBtn.setTextSize(14f);
        helpBtn.setTypeface(Typeface.DEFAULT_BOLD);
        helpBtn.setTextColor(UiTheme.ON_PRIMARY_CONTAINER);
        helpBtn.setBackground(UiTheme.primaryContainerBg(this, 20));
        helpBtn.setPadding(dp(10), dp(10), dp(10), dp(10));
        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams pLog = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pLog.leftMargin = dp(6);
        LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(dp(42), ViewGroup.LayoutParams.WRAP_CONTENT);
        p2.leftMargin = dp(6);
        r4.addView(proberProxyBtn, p1);
        r4.addView(logBtn, pLog);
        r4.addView(helpBtn, p2);
        card.addView(r4, topMarginLp(8));

        proberProxyBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { onToggleProxy(); }
        });
        logBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showLogDialog(); }
        });
        helpBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showHelpDialog(); }
        });

        // Proxy status area
        proxyStatusGroup = new LinearLayout(this);
        proxyStatusGroup.setOrientation(LinearLayout.VERTICAL);
        proxyStatusGroup.setVisibility(View.GONE);

        proxySimpleText = new TextView(this);
        proxySimpleText.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        proxySimpleText.setTextSize(11.5f);
        proxySimpleText.setMaxLines(2);
        proxySimpleText.setGravity(Gravity.CENTER);
        proxySimpleText.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showLogDialog(); }
        });
        proxyStatusGroup.addView(proxySimpleText);

        proxyIndicator = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        proxyIndicator.setIndeterminate(true);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
        ilp.topMargin = dp(4);
        proxyStatusGroup.addView(proxyIndicator, ilp);

        card.addView(proxyStatusGroup, topMarginLp(8));
        return card;
    }

    // ---- CHUNITHM Mode Card 1: 落雪传分 ----
    private View buildChuniProberCard() {
        LinearLayout card = makeCard();

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("中二节奏 · 落雪传分");
        title.setTextColor(UiTheme.ON_SURFACE);
        title.setTextSize(15.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        topRow.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        chuniKeyBadge = new TextView(this);
        chuniKeyBadge.setTextSize(11f);
        chuniKeyBadge.setTypeface(Typeface.DEFAULT_BOLD);
        chuniKeyBadge.setPadding(dp(10), dp(4), dp(10), dp(4));
        LinearLayout.LayoutParams ckp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ckp.rightMargin = dp(6);
        topRow.addView(chuniKeyBadge, ckp);

        TextView keyBtn = UiTheme.makeBtn(this, "设置密钥", false);
        keyBtn.setTextSize(11.5f);
        keyBtn.setPadding(dp(11), dp(4), dp(11), dp(4));
        keyBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showLxnsTokenDialog(); }
        });
        topRow.addView(keyBtn);
        card.addView(topRow);

        TextView sub = new TextView(this);
        sub.setText("通过本地代理自动抓取微信中二节奏 NET 成绩并直传至落雪查分器 (maimai.lxns.net)。");
        sub.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        sub.setTextSize(12f);
        sub.setPadding(0, dp(6), 0, 0);
        card.addView(sub);

        TextView scopeHdr = new TextView(this);
        scopeHdr.setText("选择抓取与上传范围（点击切换）");
        scopeHdr.setTextColor(UiTheme.PRIMARY);
        scopeHdr.setTextSize(12f);
        scopeHdr.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(scopeHdr, topMarginLp(10));

        final String[] chuniLabels = {"BASIC", "ADVANCED", "EXPERT", "MASTER", "ULTIMA", "WORLD'S END", "最近游玩"};
        final Set<Integer> selSet = new HashSet<>(ProberPrefs.getChuniUploadDiffs(this));
        FlowLayout chipFlow = new FlowLayout(this, dp(6), dp(6));
        LinearLayout.LayoutParams cflp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cflp.topMargin = dp(6);
        for (int i = 0; i < chuniLabels.length; i++) {
            final int idx = i;
            final TextView chip = new TextView(this);
            boolean active = selSet.contains(idx);
            styleChuniChip(chip, chuniLabels[idx], active);
            chip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (selSet.contains(idx)) {
                        if (selSet.size() <= 1) {
                            Toast.makeText(RatingActivity.this, "至少保留一项抓取内容", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        selSet.remove(idx);
                    } else {
                        selSet.add(idx);
                    }
                    ProberPrefs.setChuniUploadDiffs(RatingActivity.this, selSet);
                    styleChuniChip(chip, chuniLabels[idx], selSet.contains(idx));
                }
            });
            chipFlow.addView(chip);
        }
        card.addView(chipFlow, cflp);

        chuniRootProxyCb = makeRootModeToggle();
        card.addView(chuniRootProxyCb, topMarginLp(6));

        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        actionRow.setGravity(Gravity.CENTER_VERTICAL);
        chuniProxyBtn = UiTheme.makeBtn(this, "开启代理（中二微信传分 · 落雪）", true);
        chuniProxyBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { onToggleChuniProxy(); }
        });

        TextView cLogBtn = UiTheme.makeBtn(this, "日志", false);
        cLogBtn.setTextSize(12.5f);
        cLogBtn.setPadding(dp(12), dp(10), dp(12), dp(10));
        cLogBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showLogDialog(); }
        });

        TextView cHelpBtn = new TextView(this);
        cHelpBtn.setText("?");
        cHelpBtn.setGravity(Gravity.CENTER);
        cHelpBtn.setTextSize(14f);
        cHelpBtn.setTypeface(Typeface.DEFAULT_BOLD);
        cHelpBtn.setTextColor(UiTheme.ON_PRIMARY_CONTAINER);
        cHelpBtn.setBackground(UiTheme.primaryContainerBg(this, 20));
        cHelpBtn.setPadding(dp(10), dp(10), dp(10), dp(10));
        cHelpBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showChuniHelpDialog(); }
        });

        LinearLayout.LayoutParams cp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams cpLog = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cpLog.leftMargin = dp(6);
        LinearLayout.LayoutParams cp2 = new LinearLayout.LayoutParams(dp(42), ViewGroup.LayoutParams.WRAP_CONTENT);
        cp2.leftMargin = dp(6);
        actionRow.addView(chuniProxyBtn, cp1);
        actionRow.addView(cLogBtn, cpLog);
        actionRow.addView(cHelpBtn, cp2);
        card.addView(actionRow, topMarginLp(12));

        chuniProxyStatusGroup = new LinearLayout(this);
        chuniProxyStatusGroup.setOrientation(LinearLayout.VERTICAL);
        chuniProxyStatusGroup.setVisibility(View.GONE);

        chuniProxySimpleText = new TextView(this);
        chuniProxySimpleText.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        chuniProxySimpleText.setTextSize(11.5f);
        chuniProxySimpleText.setMaxLines(2);
        chuniProxySimpleText.setGravity(Gravity.CENTER);
        chuniProxySimpleText.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showLogDialog(); }
        });
        chuniProxyStatusGroup.addView(chuniProxySimpleText);

        chuniProxyIndicator = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        chuniProxyIndicator.setIndeterminate(true);
        LinearLayout.LayoutParams cilp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
        cilp.topMargin = dp(4);
        chuniProxyStatusGroup.addView(chuniProxyIndicator, cilp);

        card.addView(chuniProxyStatusGroup, topMarginLp(8));
        return card;
    }

    private void styleChuniChip(TextView chip, String label, boolean selected) {
        chip.setText((selected ? "✓ " : "") + label);
        chip.setTextSize(11.5f);
        chip.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        chip.setTextColor(selected ? UiTheme.ON_SECONDARY_CONTAINER : UiTheme.ON_SURFACE_VARIANT);
        chip.setBackground(UiTheme.chipBg(this, selected));
        chip.setPadding(dp(10), dp(5), dp(10), dp(5));
    }

    // ---- CHUNITHM Mode Card 2: 说明与加成速查 ----
    private View buildChuniInfoCard() {
        LinearLayout card = makeCard();
        TextView title = new TextView(this);
        title.setText("上传说明与中二 Rating 加成速查");
        title.setTextColor(UiTheme.ON_SURFACE);
        title.setTextSize(14.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(title);

        TextView desc = new TextView(this);
        desc.setText("• 同步目标：落雪咖啡屋查分器 (POST /api/v0/user/chunithm/player/html)\n"
                + "• 每次传分会自动顺带同步「玩家资料页 (home/playerData)」刷新称号、头像与名牌\n"
                + "• 微信中二 NET 筛选需串行请求，全难度抓取约需 8~12 秒，请耐心等待日志提示完成");
        desc.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        desc.setTextSize(12f);
        desc.setLineSpacing(dp(2.5f), 1.0f);
        desc.setPadding(0, dp(6), 0, dp(8));
        card.addView(desc);

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setBackground(UiTheme.primaryContainerBg(this, 10));
        hdr.setPadding(dp(4), dp(7), dp(4), dp(7));
        String[] hcols = {"评级", "分数门槛", "Rating 加成"};
        for (String col : hcols) {
            TextView tv = new TextView(this);
            tv.setText(col);
            tv.setTextColor(UiTheme.ON_PRIMARY_CONTAINER);
            tv.setTextSize(11.5f);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setGravity(Gravity.CENTER);
            hdr.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        card.addView(hdr);

        String[][] rows = {
                {"SSS+", "1,009,000+", "定数 + 2.15"},
                {"SSS", "1,007,500", "定数 + 2.00"},
                {"SS+", "1,005,000", "定数 + 1.50"},
                {"SS", "1,000,000", "定数 + 1.00"},
                {"S+", "990,000", "定数 + 0.60"},
                {"S", "975,000", "定数 + 0.00"},
        };
        for (int i = 0; i < rows.length; i++) {
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setPadding(dp(4), dp(6), dp(4), dp(6));
            if (i % 2 == 1) r.setBackgroundColor(0x14FFFFFF);
            for (int c = 0; c < 3; c++) {
                TextView tv = new TextView(this);
                tv.setText(rows[i][c]);
                tv.setTextColor(c == 0 ? UiTheme.PRIMARY : UiTheme.ON_SURFACE);
                tv.setTextSize(12f);
                if (c == 0) tv.setTypeface(Typeface.DEFAULT_BOLD);
                tv.setGravity(Gravity.CENTER);
                r.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
            card.addView(r);
        }
        return card;
    }

    // ---- Card 2: 目标 Rating 反推 ----
    private View buildTargetCard() {
        LinearLayout card = makeCard();
        TextView title = new TextView(this);
        title.setText("目标 Rating 反推");
        title.setTextColor(UiTheme.ON_SURFACE);
        title.setTextSize(15f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(title);

        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);

        targetRatingEdit = new EditText(this);
        targetRatingEdit.setHint("如 15000");
        targetRatingEdit.setTextSize(14f);
        targetRatingEdit.setSingleLine(true);
        targetRatingEdit.setInputType(InputType.TYPE_CLASS_NUMBER);
        targetRatingEdit.setFilters(new InputFilter[]{new InputFilter.LengthFilter(5)});
        LinearLayout targetBox = UiTheme.wrapOutlinedField(this, "目标 Rating", targetRatingEdit);

        TextView calcBtn = UiTheme.makeBtn(this, "计算", true);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(84), ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = dp(8);
        inputRow.addView(targetBox, elp);
        inputRow.addView(calcBtn, clp);
        card.addView(inputRow, topMarginLp(10));

        // Table Header
        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setBackground(UiTheme.primaryContainerBg(this, 10));
        hdr.setPadding(dp(4), dp(8), dp(4), dp(8));
        String[] cols = {"歌曲定数", "达成率", "单曲rating", "合计rating"};
        for (String col : cols) {
            TextView tv = new TextView(this);
            tv.setText(col);
            tv.setTextColor(UiTheme.ON_PRIMARY_CONTAINER);
            tv.setTextSize(11.5f);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setGravity(Gravity.CENTER);
            hdr.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        card.addView(hdr, topMarginLp(10));

        ratingResultContainer = new LinearLayout(this);
        ratingResultContainer.setOrientation(LinearLayout.VERTICAL);
        TextView tip = new TextView(this);
        tip.setText("输入目标 Rating 后点击「计算」查看各定数所需达成率");
        tip.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        tip.setTextSize(12f);
        tip.setGravity(Gravity.CENTER);
        tip.setPadding(0, dp(12), 0, dp(4));
        ratingResultContainer.addView(tip);
        card.addView(ratingResultContainer, topMarginLp(4));

        calcBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                hideKeyboard(v);
                onCalculateTarget();
            }
        });
        return card;
    }

    private void onCalculateTarget() {
        String raw = targetRatingEdit.getText().toString().trim();
        int target = 0;
        try { target = Integer.parseInt(raw); } catch (Exception ignore) {}
        if (target <= 0) {
            Toast.makeText(this, "请输入内容!", Toast.LENGTH_SHORT).show();
            return;
        }
        List<RatingCalc.Row> rows = RatingCalc.computeTargetTable(target);
        ratingResultContainer.removeAllViews();
        if (rows.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("该目标 Rating 暂不可达");
            empty.setTextColor(UiTheme.MUTED_TEXT);
            empty.setTextSize(12.5f);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(10), 0, dp(4));
            ratingResultContainer.addView(empty);
            return;
        }
        for (int i = 0; i < rows.size(); i++) {
            RatingCalc.Row r = rows.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(dp(4), dp(7), dp(4), dp(7));
            if (i % 2 == 1) row.setBackground(UiTheme.round(this, UiTheme.ROW_ALT, 8, 0));

            String[] vals = {
                    String.valueOf(r.innerLevel),
                    r.achievement,
                    String.valueOf(r.singleRating),
                    String.valueOf(r.totalRating)
            };
            for (int c = 0; c < vals.length; c++) {
                TextView tv = new TextView(this);
                tv.setText(vals[c]);
                tv.setTextColor(UiTheme.ON_SURFACE);
                tv.setTextSize(12.5f);
                if (c == 0) tv.setTypeface(Typeface.DEFAULT_BOLD);
                tv.setGravity(Gravity.CENTER);
                row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
            ratingResultContainer.addView(row);
        }
    }

    // ---- Card 3: Rating 说明 & 计算单曲 Rating ----
    private View buildSingleCard() {
        LinearLayout card = makeCard();

        TextView t1 = new TextView(this);
        t1.setText("Rating 表");
        t1.setTextColor(UiTheme.ON_SURFACE);
        t1.setTextSize(15f);
        t1.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(t1);

        TextView desc = new TextView(this);
        desc.setText("单曲rating = 歌曲定数 x 系数 x 达成率(取整，不计小数)\n歌曲rating = 15个最高单曲rating(舞萌2026分类) + 35个最高单曲rating(舞萌2026以外分类)");
        desc.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        desc.setTextSize(11.5f);
        desc.setLineSpacing(dp(2), 1f);
        card.addView(desc, topMarginLp(6));

        TextView t2 = new TextView(this);
        t2.setText("计算单曲rating");
        t2.setTextColor(UiTheme.ON_SURFACE);
        t2.setTextSize(14.5f);
        t2.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(t2, topMarginLp(12));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        inputSongLevel = new EditText(this);
        inputSongLevel.setHint("14.5");
        inputSongLevel.setTextSize(13.5f);
        inputSongLevel.setSingleLine(true);
        inputSongLevel.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        LinearLayout lvBox = UiTheme.wrapOutlinedField(this, "定数", inputSongLevel);

        inputSongAchievement = new EditText(this);
        inputSongAchievement.setHint("100.5");
        inputSongAchievement.setTextSize(13.5f);
        inputSongAchievement.setSingleLine(true);
        inputSongAchievement.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        LinearLayout acBox = UiTheme.wrapOutlinedField(this, "达成率%", inputSongAchievement);

        outputSingleRating = new TextView(this);
        outputSingleRating.setText("0");
        outputSingleRating.setTextColor(UiTheme.ON_TERTIARY_CONTAINER);
        outputSingleRating.setTextSize(15f);
        outputSingleRating.setTypeface(Typeface.DEFAULT_BOLD);
        outputSingleRating.setGravity(Gravity.CENTER);
        outputSingleRating.setBackground(UiTheme.round(this, UiTheme.TERTIARY_CONTAINER, 12, 0));
        outputSingleRating.setPadding(dp(6), dp(13), dp(6), dp(13));

        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f);
        lp2.leftMargin = dp(8);
        LinearLayout.LayoutParams lp3 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.9f);
        lp3.leftMargin = dp(8);
        row.addView(lvBox, lp1);
        row.addView(acBox, lp2);
        row.addView(outputSingleRating, lp3);
        card.addView(row, topMarginLp(8));

        TextWatcher watcher = new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) { updateSingleRating(); }
        };
        inputSongLevel.addTextChangedListener(watcher);
        inputSongAchievement.addTextChangedListener(watcher);

        return card;
    }

    private void updateSingleRating() {
        String lv = inputSongLevel.getText().toString().trim();
        String ac = inputSongAchievement.getText().toString().trim();
        if (lv.isEmpty() || lv.equals(".") || ac.isEmpty() || ac.equals(".")) {
            outputSingleRating.setText("0");
            return;
        }
        try {
            int lv10 = (int) Math.round(Double.parseDouble(lv) * 10.0);
            int ac10000 = (int) Math.round(Double.parseDouble(ac) * 10000.0);
            outputSingleRating.setText(String.valueOf(RatingCalc.achievementToRating(lv10, ac10000)));
        } catch (Exception e) {
            outputSingleRating.setText("0");
        }
    }

    // ---- Card 4: RANK 系数表 ----
    private View buildRankTableCard() {
        LinearLayout card = makeCard();
        TextView title = new TextView(this);
        title.setText("RANK 系数表");
        title.setTextColor(UiTheme.ON_SURFACE);
        title.setTextSize(15f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(title);

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setBackground(UiTheme.primaryContainerBg(this, 10));
        hdr.setPadding(dp(4), dp(8), dp(4), dp(8));
        String[] hNames = {"RANK", "达成率", "系数", "倍率(达成率*系数)"};
        float[] weights = {2f, 3f, 2.5f, 4.5f};
        for (int i = 0; i < 4; i++) {
            TextView tv = new TextView(this);
            tv.setText(hNames[i]);
            tv.setTextColor(UiTheme.ON_PRIMARY_CONTAINER);
            tv.setTextSize(11f);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setGravity(Gravity.CENTER);
            hdr.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weights[i]));
        }
        card.addView(hdr, topMarginLp(8));

        String[][] rows = {
                {"SSS+", "100.5000%", "22.4", "22.512"},
                {"SSS",  "100.4999%", "22.2", "22.310"},
                {"",     "100.0000%", "21.6", "21.707-21.600"},
                {"SS+",  "99.9999%",  "21.4", "21.399"},
                {"",     "99.5000%",  "21.1", "21.099-20.994"},
                {"SS",   "99.0000%",  "20.8", "20.695-20.592"},
                {"S+",   "98.0000%",  "20.3", "20.096-19.894"},
                {"S",    "97.0000%",  "20.0", "19.599-19.400"}
        };
        for (int r = 0; r < rows.length; r++) {
            LinearLayout tr = new LinearLayout(this);
            tr.setOrientation(LinearLayout.HORIZONTAL);
            tr.setPadding(dp(4), dp(6), dp(4), dp(6));
            if (r % 2 == 1) tr.setBackground(UiTheme.round(this, UiTheme.ROW_ALT, 8, 0));
            for (int c = 0; c < 4; c++) {
                TextView tv = new TextView(this);
                tv.setText(rows[r][c]);
                tv.setTextColor(UiTheme.ON_SURFACE);
                tv.setTextSize(12f);
                if (c == 0 && !rows[r][c].isEmpty()) tv.setTypeface(Typeface.DEFAULT_BOLD);
                tv.setGravity(Gravity.CENTER);
                tr.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weights[c]));
            }
            card.addView(tr);
        }
        return card;
    }

    // ---- Proxy & Wechat Crawler ----
    private boolean hasValidUploadTarget() {
        boolean dfReady = ProberPrefs.getUploadToDivingFish(this)
                && !ProberPrefs.getUserName(this).isEmpty()
                && !ProberPrefs.getPassword(this).isEmpty();
        boolean lxReady = ProberPrefs.getUploadToLxns(this)
                && !ProberPrefs.getLxnsToken(this).isEmpty();
        return dfReady || lxReady;
    }

    private void stopAllProxyServices() {
        LocalVpnService.IsRunning = false;
        RootProxyManager.stop();
        stopService(new Intent(this, HttpServerService.class));
        refreshProxyButton(false);
    }

    private void onToggleProxy() {
        if (!isProxyRunning()) {
            if (!hasValidUploadTarget()) {
                Toast.makeText(this, "请先登录水鱼账号，或在设置中填写落雪密钥并开启上传目标", Toast.LENGTH_LONG).show();
                return;
            }
            CrawlerCaller.setGameMode(CrawlerCaller.GAME_MAIMAI);
            if (ProberPrefs.getUseRootProxy(this)) {
                startRootProxyServices();
                return;
            }
            Intent vpnIntent = VpnService.prepare(this);
            if (vpnIntent == null) {
                startProxyServices();
            } else {
                startActivityForResult(vpnIntent, REQ_VPN);
            }
        } else {
            stopAllProxyServices();
        }
    }

    private void onToggleChuniProxy() {
        if (!isProxyRunning()) {
            String lxTok = ProberPrefs.getLxnsToken(this);
            if (lxTok.isEmpty()) {
                Toast.makeText(this, "请先填写落雪个人 API 密钥", Toast.LENGTH_SHORT).show();
                showLxnsTokenDialog();
                return;
            }
            CrawlerCaller.setGameMode(CrawlerCaller.GAME_CHUNITHM);
            if (ProberPrefs.getUseRootProxy(this)) {
                startRootProxyServices();
                return;
            }
            Intent vpnIntent = VpnService.prepare(this);
            if (vpnIntent == null) {
                startProxyServices();
            } else {
                startActivityForResult(vpnIntent, REQ_VPN);
            }
        } else {
            stopAllProxyServices();
        }
    }

    private void showLxnsTokenDialog() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);

        TextView tip = new TextView(this);
        tip.setText("在 maimai.lxns.net 登录落雪查分器后，前往「账号详情 -> 个人 API 密钥」复制 Token 粘贴到下方即可用于舞萌及中二节奏传分。");
        tip.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        tip.setTextSize(12f);
        panel.addView(tip);

        final EditText et = new EditText(this);
        et.setHint("粘贴落雪个人 API 密钥 (X-User-Token)");
        et.setText(ProberPrefs.getLxnsToken(this));
        et.setSingleLine(true);
        et.setTextSize(13f);
        LinearLayout wrapped = UiTheme.wrapOutlinedField(this, "落雪个人 API 密钥", et);
        panel.addView(wrapped, topMarginLp(10));

        UiTheme.showGlassDialog(this, "设置落雪密钥", panel, "保存", new Runnable() {
            public void run() {
                ProberPrefs.setLxnsToken(RatingActivity.this, et.getText().toString());
                refreshAccountState();
                Toast.makeText(RatingActivity.this, "落雪密钥已保存", Toast.LENGTH_SHORT).show();
            }
        }, "取消");
    }

    private void showChuniHelpDialog() {
        String msg = "【中二节奏传分至 落雪查分器 (LXNS)】\n\n"
                + "准备工作：\n"
                + "• 点击右上角「设置密钥」填写落雪个人 API 密钥（maimai.lxns.net 账号详情内生成）\n"
                + "• 在上方勾选需要抓取上传的难度或记录类型（默认全选）\n\n"
                + "传分步骤：\n"
                + "①. 点击「开启代理（中二微信传分 · 落雪）」，首次使用请允许 VPN 权限；App 会自动复制授权链接并跳转微信\n\n"
                + "②. 在微信任意聊天窗口（如文件传输助手）粘贴发送并点击打开该链接\n\n"
                + "③. 等待网页提示「登录信息已获取」后返回 App，即可自动串行抓取 CHUNITHM-NET 成绩及玩家资料并上传至落雪\n\n"
                + "代理模式说明：\n"
                + "• 未 Root / 原版微信：保持不勾选「Root 免 VPN 模式」，直接点击开启代理走本地 VPN 传分；\n"
                + "• 已 Root / 系统双开微信（澎湃 OS 4 / Android 17）：勾选「Root 免 VPN 模式（双开可用）」并授予 Root 权限，无需开启 VPN 即可传分。";
        UiTheme.showGlassMessage(this, "中二传分帮助", msg, "知道了");
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_VPN && resultCode == RESULT_OK) {
            startProxyServices();
        }
    }

    private void startRootProxyServices() {
        if (proxyStatusGroup != null) proxyStatusGroup.setVisibility(View.VISIBLE);
        if (chuniProxyStatusGroup != null) chuniProxyStatusGroup.setVisibility(View.VISIBLE);
        if (proxyIndicator != null) proxyIndicator.setVisibility(View.INVISIBLE);
        if (chuniProxyIndicator != null) chuniProxyIndicator.setVisibility(View.INVISIBLE);
        startService(new Intent(this, HttpServerService.class));
        RootProxyManager.start(this, new RootProxyManager.StartCallback() {
            @Override
            public void onResult(boolean ok, String message) {
                if (ok) {
                    refreshProxyButton(true);
                    String link = "http://tgk-wcaime.wahlap.com/wc_auth/start?r=" + System.currentTimeMillis();
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("copyText", link));
                    }
                    appendProxyLog("Root 代理已就绪，已复制链接: " + link);
                    Toast.makeText(RatingActivity.this, "Root 免 VPN 代理已开启，已复制授权链接", Toast.LENGTH_LONG).show();
                    openWechat();
                } else {
                    stopService(new Intent(RatingActivity.this, HttpServerService.class));
                    refreshProxyButton(false);
                    Toast.makeText(RatingActivity.this, "Root 代理启动失败：" + (message != null ? message : "请检查 Root 授权"), Toast.LENGTH_LONG).show();
                }
            }
        });
    }

    private void startProxyServices() {
        boolean isChuni = CrawlerCaller.GAME_CHUNITHM.equals(CrawlerCaller.getGameMode());
        if (isChuni) {
            if (ProberPrefs.getLxnsToken(this).isEmpty()) {
                Toast.makeText(this, "请先填写落雪个人 API 密钥", Toast.LENGTH_SHORT).show();
                return;
            }
        } else if (!hasValidUploadTarget()) {
            Toast.makeText(this, "请先配置至少一个查分器上传目标", Toast.LENGTH_SHORT).show();
            return;
        }
        startService(new Intent(this, LocalVpnService.class));
        startService(new Intent(this, HttpServerService.class));
        createLinkUrl();
        openWechat();
    }

    private void createLinkUrl() {
        String chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
        Random rnd = new Random();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 10; i++) sb.append(chars.charAt(rnd.nextInt(chars.length())));
        String link = "http://127.0.0.2:8284/" + sb.toString();

        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("copyText", link));
        }
        if (proxyStatusGroup != null) proxyStatusGroup.setVisibility(View.VISIBLE);
        if (chuniProxyStatusGroup != null) chuniProxyStatusGroup.setVisibility(View.VISIBLE);
        if (proxyIndicator != null) proxyIndicator.setVisibility(View.INVISIBLE);
        if (chuniProxyIndicator != null) chuniProxyIndicator.setVisibility(View.INVISIBLE);
        appendProxyLog("代理已启动，链接已复制: " + link);
        Toast.makeText(this, "已复制链接，请在微信中粘贴并打开", Toast.LENGTH_SHORT).show();
    }

    private void openWechat() {
        try {
            Intent intent = new Intent(Intent.ACTION_MAIN);
            intent.addCategory(Intent.CATEGORY_LAUNCHER);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            intent.setComponent(new ComponentName("com.tencent.mm", "com.tencent.mm.ui.LauncherUI"));
            startActivity(intent);
        } catch (ActivityNotFoundException ignore) {}
    }

    private void appendProxyLog(String msg) {
        String ts = new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(System.currentTimeMillis());
        String line = "[" + ts + "] " + msg;
        if (proxyLogBuf.length() > 30000) {
            proxyLogBuf.delete(0, proxyLogBuf.length() - 15000);
        }
        proxyLogBuf.append(line).append('\n');
        if (logDialogTextView != null) logDialogTextView.setText(proxyLogBuf.toString());
        if (proxySimpleText != null) proxySimpleText.setText(line);
        if (chuniProxySimpleText != null) chuniProxySimpleText.setText(line);
    }

    @Override public void onStatusChanged(String status, Boolean isRunning) {
        refreshProxyButton(isRunning != null && isRunning);
    }

    @Override public void onLogReceived(String logString) {
        if (proxyStatusGroup != null) proxyStatusGroup.setVisibility(View.VISIBLE);
        if (chuniProxyStatusGroup != null) chuniProxyStatusGroup.setVisibility(View.VISIBLE);
        appendProxyLog(logString);
    }

    @Override public void onMessageReceived(String msg) {
        if (proxyStatusGroup != null) proxyStatusGroup.setVisibility(View.VISIBLE);
        if (chuniProxyStatusGroup != null) chuniProxyStatusGroup.setVisibility(View.VISIBLE);
        appendProxyLog(msg);
    }

    @Override public void onStartAuth() {
        if (proxyStatusGroup != null) proxyStatusGroup.setVisibility(View.VISIBLE);
        if (proxyIndicator != null) {
            proxyIndicator.setVisibility(View.VISIBLE);
            proxyIndicator.setIndeterminate(true);
        }
        if (proxySimpleText != null) proxySimpleText.setText("");
        if (chuniProxyStatusGroup != null) chuniProxyStatusGroup.setVisibility(View.VISIBLE);
        if (chuniProxyIndicator != null) {
            chuniProxyIndicator.setVisibility(View.VISIBLE);
            chuniProxyIndicator.setIndeterminate(true);
        }
        if (chuniProxySimpleText != null) chuniProxySimpleText.setText("");
    }

    @Override public void onFinishUpdate() {
        if (proxyIndicator != null) proxyIndicator.setVisibility(View.INVISIBLE);
        if (chuniProxyIndicator != null) chuniProxyIndicator.setVisibility(View.INVISIBLE);
        stopAllProxyServices();
    }

    @Override public void onError(Exception e) {
        appendProxyLog(String.valueOf(e));
        if (proxyIndicator != null) proxyIndicator.setVisibility(View.INVISIBLE);
        if (chuniProxyIndicator != null) chuniProxyIndicator.setVisibility(View.INVISIBLE);
        stopAllProxyServices();
    }

    private void showHelpDialog() {
        String msg = "【支持上传至 水鱼查分器 / 落雪查分器 (LXNS)】\n\n"
                + "准备工作：\n"
                + "• 水鱼：点「登录 / 同步」登录水鱼账号\n"
                + "• 落雪：在「登录 / 同步」或右上角「设置」中填入落雪个人 API 密钥（可在 maimai.lxns.net 账号详情生成），并勾选“上传至落雪查分器”\n\n"
                + "传分步骤：\n"
                + "①. 点击“开启代理”，App会自动开启本地代理（首次使用请同意 VPN 创建请求）、复制微信授权链接并跳转微信\n\n"
                + "②. 在微信中将复制的链接发送至任意聊天窗口（如文件传输助手）\n\n"
                + "③. 点击该链接，等待网页提示“登录信息已获取”后，返回 App 即可\n\n"
                + "④. App 会按设置中勾选的难度与目标平台自动抓取成绩：水鱼端提交至 pageparser，落雪端自动同步玩家信息、最近游玩及各难度页面至 /api/v0/user/maimai/player/html（及 scores 接口）\n\n"
                + "代理模式说明：\n"
                + "• 未 Root / 原版微信：保持不勾选「Root 免 VPN 模式」，直接点击开启代理走本地 VPN 传分；\n"
                + "• 已 Root / 系统双开微信（澎湃 OS 4 / Android 17）：勾选「Root 免 VPN 模式（双开可用）」并授予 Root 权限，无需开启 VPN 即可传分。";
        UiTheme.showGlassMessage(this, "传分帮助", msg, "知道了");
    }

    private void showLogDialog() {
        ScrollView logScroll = new ScrollView(this);
        logScroll.setVerticalScrollBarEnabled(false);
        logDialogTextView = new TextView(this);
        logDialogTextView.setText(proxyLogBuf.length() == 0 ? "暂无日志（点击「开启代理」后将在此实时显示状态）" : proxyLogBuf.toString());
        logDialogTextView.setTextColor(UiTheme.ON_SURFACE);
        logDialogTextView.setTextSize(12f);
        logDialogTextView.setTextIsSelectable(true);
        logDialogTextView.setMinHeight(dp(180));
        logScroll.addView(logDialogTextView);

        UiTheme.showGlassDialog(this, "传分日志", logScroll, "复制全部日志", new Runnable() {
            public void run() {
                String all = proxyLogBuf.length() == 0 ? "暂无日志" : proxyLogBuf.toString();
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("maimaiLog", all));
                }
                Toast.makeText(RatingActivity.this, "已复制全部日志", Toast.LENGTH_SHORT).show();
            }
        }, "关闭");
    }

    private void showProberSettingsDialog() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);

        TextView targetTitle = new TextView(this);
        targetTitle.setText("上传目标查分器");
        targetTitle.setTextColor(UiTheme.ON_SURFACE);
        targetTitle.setTypeface(Typeface.DEFAULT_BOLD);
        targetTitle.setTextSize(14f);
        panel.addView(targetTitle);

        final CheckBox cbDf = new CheckBox(this);
        cbDf.setText("上传至水鱼查分器 (Diving-Fish)");
        cbDf.setTextColor(UiTheme.ON_SURFACE);
        cbDf.setChecked(ProberPrefs.getUploadToDivingFish(this));
        panel.addView(cbDf);

        final CheckBox cbLx = new CheckBox(this);
        cbLx.setText("上传至落雪查分器 (LXNS 个人 API)");
        cbLx.setTextColor(UiTheme.ON_SURFACE);
        cbLx.setChecked(ProberPrefs.getUploadToLxns(this));
        panel.addView(cbLx);

        TextView lxLbl = new TextView(this);
        lxLbl.setText("落雪个人 API 密钥（X-User-Token）");
        lxLbl.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        lxLbl.setTextSize(12f);
        panel.addView(lxLbl, topMarginLp(6));

        final EditText lxTokEt = new EditText(this);
        lxTokEt.setHint("留空则不上传至落雪");
        lxTokEt.setHintTextColor(UiTheme.MUTED_TEXT);
        lxTokEt.setTextColor(UiTheme.ON_SURFACE);
        lxTokEt.setTextSize(13f);
        lxTokEt.setText(ProberPrefs.getLxnsToken(this));
        lxTokEt.setSingleLine(true);
        lxTokEt.setBackground(UiTheme.round(this, UiTheme.FIELD_BG, 10, UiTheme.OUTLINE_VARIANT));
        lxTokEt.setPadding(dp(10), dp(8), dp(10), dp(8));
        panel.addView(lxTokEt, topMarginLp(4));

        TextView diffTitle = new TextView(this);
        diffTitle.setText("选择上传查分器难度");
        diffTitle.setTextColor(UiTheme.ON_SURFACE);
        diffTitle.setTypeface(Typeface.DEFAULT_BOLD);
        diffTitle.setTextSize(14f);
        panel.addView(diffTitle, topMarginLp(12));

        final String[] diffNames = {"BASIC", "ADVANCED", "EXPERT", "MASTER", "RE:MASTER"};
        final Set<Integer> currentDiffs = new HashSet<>(ProberPrefs.getUploadDifficulties(this));
        final CheckBox[] checks = new CheckBox[5];
        for (int i = 0; i < 5; i++) {
            CheckBox cb = new CheckBox(this);
            cb.setText(diffNames[i]);
            cb.setTextColor(UiTheme.ON_SURFACE);
            cb.setChecked(currentDiffs.contains(i));
            checks[i] = cb;
            panel.addView(cb);
        }

        final CheckBox useDfNick = new CheckBox(this);
        useDfNick.setText("使用查分器账号昵称（Best导出）");
        useDfNick.setTextColor(UiTheme.ON_SURFACE);
        useDfNick.setChecked(ProberPrefs.getUseDivingFishNickname(this));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = dp(10);
        panel.addView(useDfNick, nlp);

        TextView nickLbl = new TextView(this);
        nickLbl.setText("全局用户昵称（Best导出时优先显示）");
        nickLbl.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        nickLbl.setTextSize(12.5f);
        panel.addView(nickLbl, topMarginLp(8));

        final EditText nickEt = new EditText(this);
        nickEt.setHint("留空则使用查分器昵称或用户名");
        nickEt.setHintTextColor(UiTheme.MUTED_TEXT);
        nickEt.setTextColor(UiTheme.ON_SURFACE);
        nickEt.setText(ProberPrefs.getCustomNickname(this));
        nickEt.setSingleLine(true);
        nickEt.setBackground(UiTheme.round(this, UiTheme.FIELD_BG, 10, UiTheme.OUTLINE_VARIANT));
        nickEt.setPadding(dp(10), dp(8), dp(10), dp(8));
        panel.addView(nickEt, topMarginLp(6));

        UiTheme.showGlassDialog(this, "查分器设置", panel, "保存", new Runnable() {
            public void run() {
                Set<Integer> sel = new HashSet<>();
                for (int i = 0; i < 5; i++) if (checks[i].isChecked()) sel.add(i);
                ProberPrefs.setUploadDifficulties(RatingActivity.this, sel);
                ProberPrefs.setUploadToDivingFish(RatingActivity.this, cbDf.isChecked());
                ProberPrefs.setUploadToLxns(RatingActivity.this, cbLx.isChecked());
                ProberPrefs.setLxnsToken(RatingActivity.this, lxTokEt.getText().toString());
                ProberPrefs.setUseDivingFishNickname(RatingActivity.this, useDfNick.isChecked());
                ProberPrefs.setCustomNickname(RatingActivity.this, nickEt.getText().toString());
                refreshAccountState();
                Toast.makeText(RatingActivity.this, "设置已保存", Toast.LENGTH_SHORT).show();
            }
        }, "取消");
    }

    private void hideKeyboard(View v) {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null && v != null) imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
    }
}
