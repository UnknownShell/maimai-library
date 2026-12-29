package com.maimai.library;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/** FiNALE -> DX achievement converter matching MaimaiData's FinaleToDxActivity. */
public class FinaleToDxActivity extends Activity {

    private UiTheme.PageShell shell;
    private EditText tapP, tapG, tapGd, tapM;
    private EditText holdP, holdG, holdGd, holdM;
    private EditText slideP, slideG, slideGd, slideM;
    private EditText brkP, brkG, brkGd, brkM, brkScoreEt;
    private TextView resultView;

    private int dp(float v) { return UiTheme.dp(this, v); }

    private EditText numCell(String hint) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setHintTextColor(UiTheme.MUTED_TEXT);
        et.setTextColor(UiTheme.ON_SURFACE);
        et.setTextSize(13f);
        et.setGravity(Gravity.CENTER);
        et.setSingleLine(true);
        et.setInputType(InputType.TYPE_CLASS_NUMBER);
        et.setBackground(UiTheme.outlinedFieldBg(this));
        et.setPadding(dp(4), dp(7), dp(4), dp(7));
        return et;
    }

    private EditText[] addJudgeRow(LinearLayout card, String label, int badgeColor) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(8);

        TextView lb = new TextView(this);
        lb.setText(label);
        lb.setTextColor(0xFFFFFFFF);
        lb.setTextSize(11.5f);
        lb.setTypeface(Typeface.DEFAULT_BOLD);
        lb.setGravity(Gravity.CENTER);
        lb.setBackground(UiTheme.round(this, badgeColor, 8, 0));
        lb.setPadding(dp(6), dp(7), dp(6), dp(7));
        row.addView(lb, new LinearLayout.LayoutParams(dp(58), ViewGroup.LayoutParams.WRAP_CONTENT));

        EditText[] cells = new EditText[4];
        String[] hints = {"P", "G", "Gd", "M"};
        for (int i = 0; i < 4; i++) {
            cells[i] = numCell(hints[i]);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            clp.leftMargin = dp(6);
            row.addView(cells[i], clp);
        }
        card.addView(row, rlp);
        return cells;
    }

    private int val(EditText et) {
        String s = et.getText().toString().trim();
        if (s.isEmpty()) return 0;
        try { return Integer.parseInt(s); } catch (Exception e) { return 0; }
    }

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
        shell = new UiTheme.PageShell(this, "DX分数转换", "FiNALE 旧框成绩 → DX 达成率");

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, dp(10), 0, dp(24));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiTheme.glass(this, 24));
        card.setElevation(dp(2));
        card.setPadding(dp(16), dp(16), dp(16), dp(18));

        // Column header
        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        TextView blank = new TextView(this);
        hdr.addView(blank, new LinearLayout.LayoutParams(dp(58), ViewGroup.LayoutParams.WRAP_CONTENT));
        String[] hNames = {"PERFECT", "GREAT", "GOOD", "MISS"};
        int[] hColors = {0xFFE88B00, 0xFFF75EA3, 0xFF2FCA4C, 0xFF868686};
        for (int i = 0; i < 4; i++) {
            TextView tv = new TextView(this);
            tv.setText(hNames[i]);
            tv.setTextSize(10.5f);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setTextColor(hColors[i]);
            tv.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.leftMargin = dp(6);
            hdr.addView(tv, lp);
        }
        card.addView(hdr);

        EditText[] t = addJudgeRow(card, "TAP", 0xFF4285F4);
        tapP = t[0]; tapG = t[1]; tapGd = t[2]; tapM = t[3];
        EditText[] h = addJudgeRow(card, "HOLD", 0xFF9C27B0);
        holdP = h[0]; holdG = h[1]; holdGd = h[2]; holdM = h[3];
        EditText[] s = addJudgeRow(card, "SLIDE", 0xFF009688);
        slideP = s[0]; slideG = s[1]; slideGd = s[2]; slideM = s[3];
        EditText[] b = addJudgeRow(card, "BREAK", 0xFFE91E63);
        brkP = b[0]; brkG = b[1]; brkGd = b[2]; brkM = b[3];

        TextView brkLbl = new TextView(this);
        brkLbl.setText("BREAK SCORE（绝赞全黄/全P时填写，留空则算区间）");
        brkLbl.setTextColor(UiTheme.ON_SURFACE_VARIANT);
        brkLbl.setTextSize(11.5f);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(12);
        card.addView(brkLbl, blp);

        brkScoreEt = numCell("break score (可选)");
        LinearLayout.LayoutParams bslp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bslp.topMargin = dp(6);
        card.addView(brkScoreEt, bslp);

        TextView calcBtn = UiTheme.makeBtn(this, "计算 DX Achievement", true);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(14);
        card.addView(calcBtn, clp);

        resultView = new TextView(this);
        resultView.setText("DX Achievement：—");
        resultView.setTextColor(UiTheme.ON_TERTIARY_CONTAINER);
        resultView.setTextSize(15.5f);
        resultView.setTypeface(Typeface.DEFAULT_BOLD);
        resultView.setGravity(Gravity.CENTER);
        resultView.setBackground(UiTheme.round(this, UiTheme.TERTIARY_CONTAINER, 16, 0));
        resultView.setPadding(dp(12), dp(14), dp(12), dp(14));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(12);
        card.addView(resultView, rlp);

        calcBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { calculate(); }
        });

        col.addView(card);
        sv.addView(col);
        shell.root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(shell.frame);
    }

    private void calculate() {
        int tp = val(tapP), tg = val(tapG), tgd = val(tapGd), tm = val(tapM);
        int hp = val(holdP), hg = val(holdG), hgd = val(holdGd), hm = val(holdM);
        int sp = val(slideP), sg = val(slideG), sgd = val(slideGd), sm = val(slideM);
        int bp = val(brkP), bg = val(brkG), bgd = val(brkGd), bm = val(brkM);
        int breakScore = val(brkScoreEt);

        int tapCount = tp + tg + tgd + tm;
        int holdCount = hp + hg + hgd + hm;
        int slideCount = sp + sg + sgd + sm;
        int breakCount = bp + bg + bgd + bm;

        int dxTotalScore = tapCount * 10 + holdCount * 20 + slideCount * 30 + breakCount * 50;
        if (dxTotalScore == 0) {
            Toast.makeText(this, "请填写音符判定数量", Toast.LENGTH_SHORT).show();
            return;
        }
        int dxPlayMaxScore = tp * 10 + tg * 8 + tgd * 5
                + hp * 20 + hg * 16 + hgd * 10
                + sp * 30 + sg * 24 + sgd * 15
                + bp * 50 + bg * 40 + bgd * 20;
        int dxPlayMinScore = tp * 10 + tg * 8 + tgd * 5
                + hp * 20 + hg * 16 + hgd * 10
                + sp * 30 + sg * 24 + sgd * 15
                + bp * 50 + bg * 25 + bgd * 20;

        if (breakScore == 0) {
            double bc = breakCount == 0 ? 1.0 : breakCount;
            double dxMaxScore = (double) dxPlayMaxScore / dxTotalScore * 100.0
                    + (breakCount == 0 ? 0 : (bp / bc * 1.0 + bg / bc * 0.4 + bgd / bc * 0.3));
            double dxMinScore = (double) dxPlayMinScore / dxTotalScore * 100.0
                    + (breakCount == 0 ? 0 : (bp / bc * 0.5 + bg / bc * 0.4 + bgd / bc * 0.3));
            resultView.setText(String.format(Locale.getDefault(),
                    "DX Achievement：%.4f%% — %.4f%%", dxMinScore, dxMaxScore));
        } else {
            if (bg > 0 || bgd > 0 || bm > 0 || bp * 2600 < breakScore || bp * 2500 > breakScore || breakCount == 0) {
                Toast.makeText(this, "绝赞数据错误，请重新填写", Toast.LENGTH_SHORT).show();
            } else {
                double dxBreakScore = 1.0 - 0.25 * (breakCount * 2600 - breakScore) / 50.0 / breakCount;
                double dxCurrentScore = (double) dxPlayMaxScore / dxTotalScore * 100.0 + dxBreakScore;
                resultView.setText(String.format(Locale.getDefault(),
                        "DX Achievement：%.4f%%", dxCurrentScore));
            }
        }
    }
}
