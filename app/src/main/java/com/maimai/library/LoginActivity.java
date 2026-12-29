package com.maimai.library;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/** Diving-Fish Prober login with saved account switcher. */
public class LoginActivity extends Activity {

    private UiTheme.PageShell shell;
    private EditText usernameEt, passwordEt;
    private TextView togglePwdBtn, loginBtn;
    private ProgressBar loading;
    private boolean pwdVisible = false;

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
        shell = new UiTheme.PageShell(this, "登录水鱼查分器", "diving-fish.com 账号登录");

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, dp(16), 0, dp(24));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiTheme.glass(this, 24));
        card.setElevation(dp(2));
        card.setPadding(dp(18), dp(18), dp(18), dp(18));

        LinearLayout userRow = new LinearLayout(this);
        userRow.setOrientation(LinearLayout.HORIZONTAL);
        userRow.setGravity(Gravity.CENTER_VERTICAL);

        usernameEt = new EditText(this);
        usernameEt.setHint("输入水鱼用户名");
        usernameEt.setTextSize(14f);
        usernameEt.setSingleLine(true);
        usernameEt.setText(ProberPrefs.getUserName(this));
        LinearLayout userBox = UiTheme.wrapOutlinedField(this, "用户名", usernameEt);

        TextView pickBtn = UiTheme.makeBtn(this, "历史账号", false);
        pickBtn.setTextSize(12f);
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pblp.leftMargin = dp(8);
        userRow.addView(userBox, ulp);
        userRow.addView(pickBtn, pblp);
        card.addView(userRow);

        LinearLayout pwdRow = new LinearLayout(this);
        pwdRow.setOrientation(LinearLayout.HORIZONTAL);
        pwdRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams prlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prlp.topMargin = dp(10);

        passwordEt = new EditText(this);
        passwordEt.setHint("输入密码");
        passwordEt.setTextSize(14f);
        passwordEt.setSingleLine(true);
        passwordEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        passwordEt.setText(ProberPrefs.getPassword(this));
        LinearLayout pwdBox = UiTheme.wrapOutlinedField(this, "密码", passwordEt);

        togglePwdBtn = UiTheme.makeBtn(this, "显示", false);
        togglePwdBtn.setTextSize(12f);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams tplp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tplp.leftMargin = dp(8);
        pwdRow.addView(pwdBox, plp);
        pwdRow.addView(togglePwdBtn, tplp);
        card.addView(pwdRow, prlp);

        loginBtn = UiTheme.makeBtn(this, "登录", true);
        loginBtn.setTextSize(15f);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = dp(16);
        card.addView(loginBtn, llp);

        loading = new ProgressBar(this);
        loading.setVisibility(View.GONE);
        LinearLayout.LayoutParams pglp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pglp.gravity = Gravity.CENTER_HORIZONTAL;
        pglp.topMargin = dp(12);
        card.addView(loading, pglp);

        TextView note = new TextView(this);
        note.setText("账号仅保存在本地用于自动同步与查分，请求直连 diving-fish.com");
        note.setTextColor(UiTheme.MUTED_TEXT);
        note.setTextSize(11.5f);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = dp(12);
        card.addView(note, nlp);

        pickBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showAccountPicker(); }
        });
        togglePwdBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { togglePassword(); }
        });
        loginBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { doLogin(); }
        });

        body.addView(card);

        // Second card: LXNS Personal API sync
        LinearLayout lxCard = new LinearLayout(this);
        lxCard.setOrientation(LinearLayout.VERTICAL);
        lxCard.setBackground(UiTheme.glass(this, 24));
        lxCard.setElevation(dp(2));
        lxCard.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams lclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lclp.topMargin = dp(14);

        TextView lxTitle = new TextView(this);
        lxTitle.setText("落雪查分器 (LXNS) 同步");
        lxTitle.setTextColor(UiTheme.ON_SURFACE);
        lxTitle.setTextSize(15f);
        lxTitle.setTypeface(Typeface.DEFAULT_BOLD);
        lxCard.addView(lxTitle);

        final EditText lxTokenEt = new EditText(this);
        lxTokenEt.setHint("输入落雪个人 API 密钥 (maimai.lxns.net)");
        lxTokenEt.setTextSize(13.5f);
        lxTokenEt.setSingleLine(true);
        lxTokenEt.setText(ProberPrefs.getLxnsToken(this));
        LinearLayout.LayoutParams etlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        etlp.topMargin = dp(10);
        lxCard.addView(UiTheme.wrapOutlinedField(this, "个人 API 密钥", lxTokenEt), etlp);

        final TextView lxSyncBtn = UiTheme.makeBtn(this, "同步落雪成绩", false);
        lxSyncBtn.setTextSize(14f);
        LinearLayout.LayoutParams lslp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lslp.topMargin = dp(12);
        lxCard.addView(lxSyncBtn, lslp);

        TextView lxNote = new TextView(this);
        lxNote.setText("遵循落雪个人 API（X-User-Token → /api/v0/user/maimai/player & scores）；同步后也可在代理传分设置中勾选上传至落雪。");
        lxNote.setTextColor(UiTheme.MUTED_TEXT);
        lxNote.setTextSize(11.5f);
        lxNote.setPadding(0, dp(8), 0, 0);
        lxCard.addView(lxNote);

        lxSyncBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                String tok = lxTokenEt.getText().toString().trim();
                if (tok.isEmpty()) {
                    Toast.makeText(LoginActivity.this, "请输入落雪个人 API 密钥", Toast.LENGTH_SHORT).show();
                    return;
                }
                lxSyncBtn.setEnabled(false);
                lxSyncBtn.setText("正在同步...");
                loading.setVisibility(View.VISIBLE);
                LxnsApi.syncPersonalScoresAsync(LoginActivity.this, tok, new DataSourceManager.UpdateCallback() {
                    public void onDone(boolean ok, String message) {
                        loading.setVisibility(View.GONE);
                        lxSyncBtn.setEnabled(true);
                        lxSyncBtn.setText("同步落雪成绩");
                        Toast.makeText(LoginActivity.this, message, Toast.LENGTH_LONG).show();
                        if (ok) {
                            ProberPrefs.setActiveProberSource(LoginActivity.this, "lxns");
                            ProberPrefs.setUploadToLxns(LoginActivity.this, true);
                            startActivity(new Intent(LoginActivity.this, ProberActivity.class));
                            finish();
                        }
                    }
                });
            }
        });

        body.addView(lxCard, lclp);
        sv.addView(body);
        shell.root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(shell.frame);
    }

    private void togglePassword() {
        pwdVisible = !pwdVisible;
        if (pwdVisible) {
            passwordEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
            togglePwdBtn.setText("隐藏");
        } else {
            passwordEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            togglePwdBtn.setText("显示");
        }
        passwordEt.setSelection(passwordEt.getText().length());
    }

    private void showAccountPicker() {
        final List<ProberPrefs.Account> list = ProberPrefs.getAccountHistory(this);
        if (list.isEmpty()) {
            Toast.makeText(this, "无保存的账号", Toast.LENGTH_SHORT).show();
            return;
        }
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        final Dialog[] holder = new Dialog[1];
        for (int i = 0; i < list.size(); i++) {
            final ProberPrefs.Account a = list.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(6), dp(10), dp(6), dp(10));

            TextView name = new TextView(this);
            name.setText(a.username);
            name.setTextColor(UiTheme.ON_SURFACE);
            name.setTextSize(15f);
            name.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (holder[0] != null) holder[0].dismiss();
                    usernameEt.setText(a.username);
                    passwordEt.setText(a.password);
                }
            });
            row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView del = UiTheme.makeBtn(this, "删除", false);
            del.setTextSize(11.5f);
            del.setTextColor(UiTheme.isCurrentlyDark() ? 0xFFFF788B : 0xFFC02138);
            del.setPadding(dp(10), dp(4), dp(10), dp(4));
            del.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    ProberPrefs.removeAccount(LoginActivity.this, a.username);
                    Toast.makeText(LoginActivity.this, "已删除账号：" + a.username, Toast.LENGTH_SHORT).show();
                    if (holder[0] != null) holder[0].dismiss();
                    if (!ProberPrefs.getAccountHistory(LoginActivity.this).isEmpty()) showAccountPicker();
                }
            });
            row.addView(del);
            col.addView(row);
            if (i != list.size() - 1) {
                View dv = new View(this);
                dv.setBackgroundColor(UiTheme.DIVIDER);
                col.addView(dv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
            }
        }
        holder[0] = UiTheme.showGlassDialog(this, "选择账号", col, null, null, "取消");
    }

    private void doLogin() {
        final String u = usernameEt.getText().toString().trim();
        final String p = passwordEt.getText().toString();
        if (u.isEmpty() || p.isEmpty()) {
            Toast.makeText(this, "请输入用户名或密码", Toast.LENGTH_SHORT).show();
            return;
        }
        loading.setVisibility(View.VISIBLE);
        loginBtn.setEnabled(false);
        ProberApi.login(u, p, new ProberApi.LoginCallback() {
            public void onSuccess(String cookie) {
                loading.setVisibility(View.GONE);
                loginBtn.setEnabled(true);
                ProberPrefs.putLoginInfo(LoginActivity.this, u, p, cookie);
                startActivity(new Intent(LoginActivity.this, ProberActivity.class));
                finish();
            }

            public void onError(String message) {
                loading.setVisibility(View.GONE);
                loginBtn.setEnabled(true);
                Toast.makeText(LoginActivity.this, message, Toast.LENGTH_SHORT).show();
            }
        });
    }
}
