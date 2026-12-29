package com.maimai.library;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** About & Open-source Acknowledgements screen. */
public class AboutActivity extends Activity {

    private UiTheme.PageShell shell;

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
        shell = new UiTheme.PageShell(this, "关于", "maimai library · 开源致谢与版本信息");

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, dp(10), 0, dp(24));

        // --- Card 1: App Summary + Actions ---
        LinearLayout appCard = makeCard();
        LinearLayout heroRow = new LinearLayout(this);
        heroRow.setOrientation(LinearLayout.HORIZONTAL);
        heroRow.setGravity(Gravity.CENTER_VERTICAL);

        ImageView iconIv = new ImageView(this);
        iconIv.setImageResource(R.mipmap.ic_launcher);
        LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(dp(54), dp(54));
        icLp.rightMargin = dp(12);
        heroRow.addView(iconIv, icLp);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        LinearLayout nameRow = new LinearLayout(this);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView appName = new TextView(this);
        appName.setText("maimai library");
        appName.setTextColor(UiTheme.ON_SURFACE);
        appName.setTextSize(18f);
        appName.setTypeface(Typeface.DEFAULT_BOLD);
        nameRow.addView(appName);

        TextView verBadge = new TextView(this);
        verBadge.setText("v" + MainActivity.VERSION_NAME);
        verBadge.setTextColor(UiTheme.ON_PRIMARY_CONTAINER);
        verBadge.setTextSize(11f);
        verBadge.setTypeface(Typeface.DEFAULT_BOLD);
        verBadge.setBackground(UiTheme.primaryContainerBg(this, 8));
        verBadge.setPadding(dp(8), dp(2), dp(8), dp(2));
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.leftMargin = dp(8);
        nameRow.addView(verBadge, vlp);
        titleCol.addView(nameRow);

        TextView tagLine = new TextView(this);
        tagLine.setText("舞萌 DX 离线曲库 & 查分辅助工具");
        tagLine.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        tagLine.setTextSize(12.5f);
        tagLine.setPadding(0, dp(3), 0, 0);
        titleCol.addView(tagLine);

        heroRow.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        appCard.addView(heroRow);

        TextView intro = new TextView(this);
        intro.setText("支持离线曲库多维度检索、社区在线别名搜索、Rating 与 Best 50 查分出图、定数/牌子完成进度、新歌更新日历及附近机厅查询。");
        intro.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        intro.setTextSize(12.5f);
        intro.setLineSpacing(dp(2), 1.0f);
        intro.setPadding(0, dp(10), 0, dp(12));
        appCard.addView(intro);

        LinearLayout actRow = new LinearLayout(this);
        actRow.setOrientation(LinearLayout.HORIZONTAL);

        final TextView checkUpdBtn = UiTheme.makeBtn(this, "检查更新", true);
        checkUpdBtn.setTextSize(12.5f);
        checkUpdBtn.setPadding(dp(12), dp(9), dp(12), dp(9));
        checkUpdBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                DataSourceManager.checkAndShowAppUpdate(AboutActivity.this, checkUpdBtn);
            }
        });

        TextView repoBtn = UiTheme.makeOutlinedBtn(this, "GitHub 仓库 ↗");
        repoBtn.setTextSize(12.5f);
        repoBtn.setPadding(dp(12), dp(9), dp(12), dp(9));
        repoBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openUrl(DataSourceManager.URL_GITHUB_REPO); }
        });

        LinearLayout.LayoutParams al1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams al2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        al2.leftMargin = dp(8);
        actRow.addView(checkUpdBtn, al1);
        actRow.addView(repoBtn, al2);
        appCard.addView(actRow);
        body.addView(appCard);

        // --- Card 2: Acknowledgements ---
        LinearLayout ackCard = makeCard();
        LinearLayout.LayoutParams ackLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ackLp.topMargin = dp(10);

        TextView ackTitle = new TextView(this);
        ackTitle.setText("开源致谢与数据支持（点击可跳转）");
        ackTitle.setTextColor(UiTheme.ON_SURFACE);
        ackTitle.setTextSize(14.5f);
        ackTitle.setTypeface(Typeface.DEFAULT_BOLD);
        ackTitle.setPadding(0, 0, 0, dp(6));
        ackCard.addView(ackTitle);

        addLinkRow(ackCard, false,
                "CrazyKidCN/maimaiDX-CN-songs-database",
                "舞萌 DX 国服歌曲、等级与最新版本数据源",
                "https://github.com/CrazyKidCN/maimaiDX-CN-songs-database");
        addLinkRow(ackCard, true,
                "nearcade（Naptie/nearcade）",
                "全球音游街机地图、附近机厅定位与机台状态查询",
                "https://github.com/Naptie/nearcade");
        addLinkRow(ackCard, true,
                "MaimaiData",
                "Rating 查分计算、定数算法与牌子完成进度参考",
                "https://github.com/PaperPig/MaimaiData");
        addLinkRow(ackCard, true,
                "Unionapp（ReiUnion）",
                "Best 50 云端拼贴模板与在线别名检索接口",
                "https://union.godserver.cn/");
        addLinkRow(ackCard, true,
                "水鱼查分器（Diving-Fish）",
                "舞萌 DX 成绩同步、B50 查分与微信传分支持",
                "https://www.diving-fish.com/maimaidx/prober/");
        addLinkRow(ackCard, true,
                "落雪查分器（LXNS）",
                "个人 API 成绩同步、传分接口、全曲库收藏品图鉴与更新日历",
                "https://maimai.lxns.net/");
        addLinkRow(ackCard, true,
                "DXRating（dxdata）",
                "离线基础曲库与多维度谱面检索数据源",
                "https://dxrating.net/");

        body.addView(ackCard, ackLp);

        // --- Card 3: Disclaimer & Usage ---
        LinearLayout noteCard = makeCard();
        LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        noteLp.topMargin = dp(10);

        TextView noteTitle = new TextView(this);
        noteTitle.setText("说明与声明");
        noteTitle.setTextColor(UiTheme.ON_SURFACE);
        noteTitle.setTextSize(14f);
        noteTitle.setTypeface(Typeface.DEFAULT_BOLD);
        noteCard.addView(noteTitle);

        TextView noteTv = new TextView(this);
        noteTv.setText("1. 本应用内歌曲元数据、曲绘与谱面信息版权均归原权利方及各数据提供方所有，仅作个人离线查询与成绩整理使用。\n"
                + "2. 本地传分功能（VPN 代理）仅在您主动开启并选择目标平台时转发微信传分所需的特定请求，不收集或上传其他流量。\n"
                + "3. 欢迎在 GitHub 仓库提交 Issue 或查看后续版本更新。");
        noteTv.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        noteTv.setTextSize(12f);
        noteTv.setLineSpacing(dp(2.5f), 1.0f);
        noteTv.setPadding(0, dp(6), 0, 0);
        noteCard.addView(noteTv);
        body.addView(noteCard, noteLp);

        sv.addView(body);
        shell.root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(shell.frame);
    }

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiTheme.glass(this, 20));
        card.setElevation(dp(2));
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        return card;
    }

    private void addLinkRow(LinearLayout parent, boolean divider, final String name, String desc, final String url) {
        if (divider) {
            View sep = new View(this);
            sep.setBackgroundColor(UiTheme.DIVIDER);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
            slp.topMargin = dp(4);
            slp.bottomMargin = dp(4);
            parent.addView(sep, slp);
        }

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(8), dp(4), dp(8));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        TextView titleTv = new TextView(this);
        titleTv.setText(name);
        titleTv.setTextColor(UiTheme.PRIMARY);
        titleTv.setTextSize(14f);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(titleTv);

        TextView descTv = new TextView(this);
        descTv.setText(desc);
        descTv.setTextColor(UiTheme.ON_SURFACE);
        descTv.setTextSize(12f);
        descTv.setPadding(0, dp(2), 0, dp(2));
        col.addView(descTv);

        TextView urlTv = new TextView(this);
        urlTv.setText(url);
        urlTv.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        urlTv.setTextSize(11f);
        col.addView(urlTv);

        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView arrow = new TextView(this);
        arrow.setText("↗");
        arrow.setTextColor(UiTheme.PRIMARY);
        arrow.setTextSize(16f);
        arrow.setTypeface(Typeface.DEFAULT_BOLD);
        arrow.setPadding(dp(10), 0, dp(2), 0);
        row.addView(arrow);

        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openUrl(url); }
        });
        parent.addView(row);
    }

    private void openUrl(String url) {
        try {
            Intent it = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            startActivity(it);
        } catch (Exception e) {
            Toast.makeText(this, "无法打开链接: " + url, Toast.LENGTH_SHORT).show();
        }
    }
}
