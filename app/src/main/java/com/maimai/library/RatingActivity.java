package com.maimai.library;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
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
    private LinearLayout proxyStatusGroup;
    private TextView proxySimpleText;
    private ProgressBar proxyIndicator;
    private final StringBuilder proxyLogBuf = new StringBuilder();
    private TextView logDialogTextView;

    private UiTheme.PageShell shell;
    private EditText targetRatingEdit, inputSongLevel, inputSongAchievement;
    private TextView outputSingleRating;
    private LinearLayout ratingResultContainer;

    private int dp(float v) { return UiTheme.dp(this, v); }

    @Override public void onBackPressed() {
        if (shell != null && shell.handleBack(this)) return;
        super.onBackPressed();
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Model.ensureLoaded(this);

        shell = new UiTheme.PageShell(this, "Rating相关", "水鱼查分器 · 反推 · 单曲计算 · 系数表");

        ScrollView sv = new ScrollView(this);
        sv.setClipToPadding(false);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, dp(10), 0, dp(24));

        body.addView(buildProberCard());
        body.addView(buildTargetCard(), topMarginLp(12));
        body.addView(buildSingleCard(), topMarginLp(12));
        body.addView(buildRankTableCard(), topMarginLp(12));

        sv.addView(body);
        shell.root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(shell.frame);

        CrawlerCaller.setListener(this);
        LocalVpnService.addOnStatusChangedListener(this);
    }

    @Override protected void onResume() {
        super.onResume();
        refreshAccountState();
        refreshProxyButton(LocalVpnService.IsRunning);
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
    }

    private void refreshProxyButton(boolean running) {
        if (proberProxyBtn != null) {
            proberProxyBtn.setText(running ? "关闭代理" : "开启代理（微信传分）");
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
        TextView arcadeBtn = UiTheme.makeBtn(this, "机厅查询 / 收藏", false);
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

        // Row 3: DX分数转换 (MD3 OutlinedButton)
        TextView f2dBtn = UiTheme.makeOutlinedBtn(this, "DX 分数转换（FiNALE → DX）");
        card.addView(f2dBtn, topMarginLp(8));
        f2dBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { startActivity(new Intent(RatingActivity.this, FinaleToDxActivity.class)); }
        });

        // Row 4: 开启代理 + 传分帮助 (MD3 PrimaryContainer '?' tonal button)
        LinearLayout r4 = new LinearLayout(this);
        r4.setOrientation(LinearLayout.HORIZONTAL);
        r4.setGravity(Gravity.CENTER_VERTICAL);
        proberProxyBtn = UiTheme.makeBtn(this, "开启代理（微信传分）", true);
        TextView helpBtn = new TextView(this);
        helpBtn.setText("?");
        helpBtn.setGravity(Gravity.CENTER);
        helpBtn.setTextSize(14f);
        helpBtn.setTypeface(Typeface.DEFAULT_BOLD);
        helpBtn.setTextColor(UiTheme.ON_PRIMARY_CONTAINER);
        helpBtn.setBackground(UiTheme.primaryContainerBg(this, 20));
        helpBtn.setPadding(dp(10), dp(10), dp(10), dp(10));
        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(dp(42), ViewGroup.LayoutParams.WRAP_CONTENT);
        p2.leftMargin = dp(8);
        r4.addView(proberProxyBtn, p1);
        r4.addView(helpBtn, p2);
        card.addView(r4, topMarginLp(8));

        proberProxyBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { onToggleProxy(); }
        });
        helpBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showHelpDialog(); }
        });

        // Proxy status area
        proxyStatusGroup = new LinearLayout(this);
        proxyStatusGroup.setOrientation(LinearLayout.VERTICAL);
        proxyStatusGroup.setVisibility(View.GONE);

        proxySimpleText = new TextView(this);
        proxySimpleText.setTextColor(0xFF3C4763);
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
            empty.setTextColor(0xFF6B7793);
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
            if (i % 2 == 1) row.setBackground(UiTheme.round(this, 0x55E0E0FF, 8, 0));

            String[] vals = {
                    String.valueOf(r.innerLevel),
                    r.achievement,
                    String.valueOf(r.singleRating),
                    String.valueOf(r.totalRating)
            };
            for (int c = 0; c < vals.length; c++) {
                TextView tv = new TextView(this);
                tv.setText(vals[c]);
                tv.setTextColor(0xFF23304A);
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
        title.setTextColor(0xFF232838);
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
            if (r % 2 == 1) tr.setBackground(UiTheme.round(this, 0x146C72F5, 8, 0));
            for (int c = 0; c < 4; c++) {
                TextView tv = new TextView(this);
                tv.setText(rows[r][c]);
                tv.setTextColor(0xFF23304A);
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

    private void onToggleProxy() {
        if (!LocalVpnService.IsRunning) {
            if (!hasValidUploadTarget()) {
                Toast.makeText(this, "请先登录水鱼账号，或在设置中填写落雪密钥并开启上传目标", Toast.LENGTH_LONG).show();
                return;
            }
            Intent vpnIntent = VpnService.prepare(this);
            if (vpnIntent == null) {
                startProxyServices();
            } else {
                startActivityForResult(vpnIntent, REQ_VPN);
            }
        } else {
            LocalVpnService.IsRunning = false;
            stopService(new Intent(this, HttpServerService.class));
            refreshProxyButton(false);
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_VPN && resultCode == RESULT_OK) {
            startProxyServices();
        }
    }

    private void startProxyServices() {
        if (!hasValidUploadTarget()) {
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
        proxyLogBuf.append(line).append('\n');
        if (logDialogTextView != null) logDialogTextView.setText(proxyLogBuf.toString());
        if (proxySimpleText != null) proxySimpleText.setText(line);
    }

    @Override public void onStatusChanged(String status, Boolean isRunning) {
        refreshProxyButton(isRunning != null && isRunning);
    }

    @Override public void onLogReceived(String logString) {
        appendProxyLog(logString);
    }

    @Override public void onMessageReceived(String msg) {
        proxyStatusGroup.setVisibility(View.VISIBLE);
        appendProxyLog(msg);
    }

    @Override public void onStartAuth() {
        proxyStatusGroup.setVisibility(View.VISIBLE);
        proxyIndicator.setVisibility(View.VISIBLE);
        proxyIndicator.setIndeterminate(true);
        proxySimpleText.setText("");
    }

    @Override public void onFinishUpdate() {
        proxyIndicator.setVisibility(View.INVISIBLE);
        stopService(new Intent(this, HttpServerService.class));
        refreshProxyButton(false);
    }

    @Override public void onError(Exception e) {
        appendProxyLog(String.valueOf(e));
        proxyIndicator.setVisibility(View.INVISIBLE);
        stopService(new Intent(this, HttpServerService.class));
        refreshProxyButton(false);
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
                + "④. App 会按设置中勾选的难度与目标平台自动抓取成绩：水鱼端提交至 pageparser，落雪端自动同步玩家信息、最近游玩及各难度页面至 /api/v0/user/maimai/player/html（及 scores 接口）";
        UiTheme.showGlassMessage(this, "传分帮助", msg, "知道了");
    }

    private void showLogDialog() {
        logDialogTextView = new TextView(this);
        logDialogTextView.setText(proxyLogBuf.length() == 0 ? "暂无日志" : proxyLogBuf.toString());
        logDialogTextView.setTextColor(0xFF23304A);
        logDialogTextView.setTextSize(12.5f);
        logDialogTextView.setMinHeight(dp(180));
        UiTheme.showGlassDialog(this, "传分日志", logDialogTextView, "关闭", null, null);
    }

    private void showProberSettingsDialog() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);

        TextView targetTitle = new TextView(this);
        targetTitle.setText("上传目标查分器");
        targetTitle.setTextColor(0xFF232838);
        targetTitle.setTypeface(Typeface.DEFAULT_BOLD);
        targetTitle.setTextSize(14f);
        panel.addView(targetTitle);

        final CheckBox cbDf = new CheckBox(this);
        cbDf.setText("上传至水鱼查分器 (Diving-Fish)");
        cbDf.setTextColor(0xFF23304A);
        cbDf.setChecked(ProberPrefs.getUploadToDivingFish(this));
        panel.addView(cbDf);

        final CheckBox cbLx = new CheckBox(this);
        cbLx.setText("上传至落雪查分器 (LXNS 个人 API)");
        cbLx.setTextColor(0xFF23304A);
        cbLx.setChecked(ProberPrefs.getUploadToLxns(this));
        panel.addView(cbLx);

        TextView lxLbl = new TextView(this);
        lxLbl.setText("落雪个人 API 密钥（X-User-Token）");
        lxLbl.setTextColor(0xFF3C4763);
        lxLbl.setTextSize(12f);
        panel.addView(lxLbl, topMarginLp(6));

        final EditText lxTokEt = new EditText(this);
        lxTokEt.setHint("留空则不上传至落雪");
        lxTokEt.setHintTextColor(0xFF6B7793);
        lxTokEt.setTextColor(0xFF23304A);
        lxTokEt.setTextSize(13f);
        lxTokEt.setText(ProberPrefs.getLxnsToken(this));
        lxTokEt.setSingleLine(true);
        lxTokEt.setBackground(UiTheme.round(this, 0xF5FFFFFF, 10, 0x334B5D82));
        lxTokEt.setPadding(dp(10), dp(8), dp(10), dp(8));
        panel.addView(lxTokEt, topMarginLp(4));

        TextView diffTitle = new TextView(this);
        diffTitle.setText("选择上传查分器难度");
        diffTitle.setTextColor(0xFF232838);
        diffTitle.setTypeface(Typeface.DEFAULT_BOLD);
        diffTitle.setTextSize(14f);
        panel.addView(diffTitle, topMarginLp(12));

        final String[] diffNames = {"BASIC", "ADVANCED", "EXPERT", "MASTER", "RE:MASTER"};
        final Set<Integer> currentDiffs = new HashSet<>(ProberPrefs.getUploadDifficulties(this));
        final CheckBox[] checks = new CheckBox[5];
        for (int i = 0; i < 5; i++) {
            CheckBox cb = new CheckBox(this);
            cb.setText(diffNames[i]);
            cb.setTextColor(0xFF23304A);
            cb.setChecked(currentDiffs.contains(i));
            checks[i] = cb;
            panel.addView(cb);
        }

        final CheckBox useDfNick = new CheckBox(this);
        useDfNick.setText("使用查分器账号昵称（Best导出）");
        useDfNick.setTextColor(0xFF23304A);
        useDfNick.setChecked(ProberPrefs.getUseDivingFishNickname(this));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = dp(10);
        panel.addView(useDfNick, nlp);

        TextView nickLbl = new TextView(this);
        nickLbl.setText("全局用户昵称（Best导出时优先显示）");
        nickLbl.setTextColor(0xFF3C4763);
        nickLbl.setTextSize(12.5f);
        panel.addView(nickLbl, topMarginLp(8));

        final EditText nickEt = new EditText(this);
        nickEt.setHint("留空则使用查分器昵称或用户名");
        nickEt.setHintTextColor(0xFF6B7793);
        nickEt.setTextColor(0xFF23304A);
        nickEt.setText(ProberPrefs.getCustomNickname(this));
        nickEt.setSingleLine(true);
        nickEt.setBackground(UiTheme.round(this, 0xF5FFFFFF, 10, 0x334B5D82));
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
