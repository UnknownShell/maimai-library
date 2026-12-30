package com.maimai.library;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Material Design 3 Tonal Palette (Light + Night Aurora Dark) + component builders over DynamicBgView. */
public class UiTheme {

    public static final int THEME_SYSTEM = 0;
    public static final int THEME_LIGHT = 1;
    public static final int THEME_DARK = 2;

    private static int cachedThemeMode = -1;
    private static boolean currentDark = false;

    // MD3 Seed (#555CCC) Tonal Tokens (dynamically updated by applyTheme)
    public static int PRIMARY = 0xFF555CCC;
    public static int PRIMARY_BTN = 0xFF555CCC;
    public static int ON_PRIMARY = 0xFFFFFFFF;
    public static int PRIMARY_CONTAINER = 0xDCE0E0FF;
    public static int ON_PRIMARY_CONTAINER = 0xFF151866;
    public static int SECONDARY_CONTAINER = 0xDAE5E0F7;
    public static int ON_SECONDARY_CONTAINER = 0xFF211E3A;
    public static int TERTIARY_CONTAINER = 0xDCFFD8EA;
    public static int ON_TERTIARY_CONTAINER = 0xFF3E0E27;
    public static int SURFACE = 0xD4FAF8FF;
    public static int SURFACE_HIGH = 0xE6F2EFFC;
    public static int DIALOG_SURFACE = 0xF4EEEBF9;
    public static int OUTLINE = 0x8C79768A;
    public static int OUTLINE_VARIANT = 0xBFC7C4D8;
    public static int ON_SURFACE = 0xFF1C1B22;
    public static int ON_SURFACE_VARIANT = 0xFF494554;
    public static int MUTED_TEXT = 0xFF5A6784;
    public static int DIVIDER = 0x1C1C1B22;
    public static int FIELD_BG = 0xECFFFFFF;
    public static int DIALOG_BORDER = 0xD0FFFFFF;
    public static int ROW_ALT = 0x48E0E0FF;
    public static int SHADOW_COLOR = 0x28191637;

    public static int getThemeMode(Context c) {
        if (cachedThemeMode < 0 && c != null) {
            SharedPreferences sp = c.getApplicationContext().getSharedPreferences("ui_prefs", Context.MODE_PRIVATE);
            cachedThemeMode = sp.getInt("theme_mode", THEME_SYSTEM);
        }
        return cachedThemeMode < 0 ? THEME_SYSTEM : cachedThemeMode;
    }

    public static void setThemeMode(Context c, int mode) {
        int clamped = Math.max(THEME_SYSTEM, Math.min(THEME_DARK, mode));
        cachedThemeMode = clamped;
        if (c != null) {
            c.getApplicationContext().getSharedPreferences("ui_prefs", Context.MODE_PRIVATE)
                    .edit().putInt("theme_mode", clamped).apply();
            applyTheme(c);
            DynamicBgView.notifyThemeChanged();
        }
    }

    public static String themeModeLabel(int mode) {
        if (mode == THEME_LIGHT) return "浅色模式 (白昼彩虹)";
        if (mode == THEME_DARK) return "深色模式 (夜空极光)";
        return "跟随系统";
    }

    public static boolean isDark(Context c) {
        int m = getThemeMode(c);
        if (m == THEME_LIGHT) return false;
        if (m == THEME_DARK) return true;
        if (c == null) return false;
        int nightMask = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return nightMask == Configuration.UI_MODE_NIGHT_YES;
    }

    public static synchronized void applyTheme(Context c) {
        boolean dark = isDark(c);
        currentDark = dark;
        if (dark) {
            PRIMARY = 0xFF9AA3FF;
            PRIMARY_BTN = 0xFF636DF2;
            ON_PRIMARY = 0xFFFFFFFF;
            PRIMARY_CONTAINER = 0xCC2A3268;
            ON_PRIMARY_CONTAINER = 0xFFE4E8FF;
            SECONDARY_CONTAINER = 0xCC252B52;
            ON_SECONDARY_CONTAINER = 0xFFE4E7FF;
            TERTIARY_CONTAINER = 0xCC4C2242;
            ON_TERTIARY_CONTAINER = 0xFFFFD8EC;
            SURFACE = 0xBA161A32;
            SURFACE_HIGH = 0xCE22284A;
            DIALOG_SURFACE = 0xF0181D38;
            OUTLINE = 0x8C7E88C8;
            OUTLINE_VARIANT = 0x668C96D8;
            ON_SURFACE = 0xFFF2F4FF;
            ON_SURFACE_VARIANT = 0xFFB4BCDE;
            MUTED_TEXT = 0xFF9BA5CA;
            DIVIDER = 0x24FFFFFF;
            FIELD_BG = 0xDC22284A;
            DIALOG_BORDER = 0x4894A0E8;
            ROW_ALT = 0x336F77F4;
            SHADOW_COLOR = 0x55000012;
        } else {
            PRIMARY = 0xFF555CCC;
            PRIMARY_BTN = 0xFF555CCC;
            ON_PRIMARY = 0xFFFFFFFF;
            PRIMARY_CONTAINER = 0xDCE0E0FF;
            ON_PRIMARY_CONTAINER = 0xFF151866;
            SECONDARY_CONTAINER = 0xDAE5E0F7;
            ON_SECONDARY_CONTAINER = 0xFF211E3A;
            TERTIARY_CONTAINER = 0xDCFFD8EA;
            ON_TERTIARY_CONTAINER = 0xFF3E0E27;
            SURFACE = 0xD4FAF8FF;
            SURFACE_HIGH = 0xE6F2EFFC;
            DIALOG_SURFACE = 0xF4EEEBF9;
            OUTLINE = 0x8C79768A;
            OUTLINE_VARIANT = 0xBFC7C4D8;
            ON_SURFACE = 0xFF1C1B22;
            ON_SURFACE_VARIANT = 0xFF494554;
            MUTED_TEXT = 0xFF5A6784;
            DIVIDER = 0x1C1C1B22;
            FIELD_BG = 0xECFFFFFF;
            DIALOG_BORDER = 0xD0FFFFFF;
            ROW_ALT = 0x48E0E0FF;
            SHADOW_COLOR = 0x28191637;
        }
    }

    public static boolean isCurrentlyDark() {
        return currentDark;
    }

    public static int dp(Context c, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    public static GradientDrawable round(Context c, int fill, int radius, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(c, radius));
        if (stroke != 0) g.setStroke(dp(c, 1), stroke);
        return g;
    }

    /** MD3 Surface Card (tonal surface + subtle outline). */
    public static GradientDrawable glass(Context c, int radius) {
        return round(c, SURFACE, radius, OUTLINE_VARIANT);
    }

    /** MD3 SearchBar / Surface High container. */
    public static GradientDrawable surfaceHigh(Context c, int radius) {
        return round(c, SURFACE_HIGH, radius, OUTLINE_VARIANT);
    }

    /** MD3 Filled Button background. */
    public static GradientDrawable primaryBtnBg(Context c, int radius) {
        return round(c, PRIMARY_BTN, radius, 0);
    }

    /** MD3 Filled Tonal Button background. */
    public static GradientDrawable tonalBtnBg(Context c, int radius) {
        return round(c, SECONDARY_CONTAINER, radius, 0);
    }

    /** MD3 Primary Container pill. */
    public static GradientDrawable primaryContainerBg(Context c, int radius) {
        return round(c, PRIMARY_CONTAINER, radius, 0);
    }

    /** MD3 FilterChip / AssistChip background. */
    public static GradientDrawable chipBg(Context c, boolean selected) {
        return selected
                ? round(c, SECONDARY_CONTAINER, 10, 0)
                : round(c, SURFACE, 10, OUTLINE_VARIANT);
    }

    /** MD3 Outlined input box. */
    public static GradientDrawable outlinedFieldBg(Context c) {
        return round(c, FIELD_BG, 12, OUTLINE);
    }

    public static void setupImmersive(Activity act) {
        applyTheme(act);
        boolean dark = isDark(act);
        Window w = act.getWindow();
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) {
            try { w.setNavigationBarDividerColor(Color.TRANSPARENT); } catch (Throwable ignore) {}
            try { w.setNavigationBarContrastEnforced(false); } catch (Throwable ignore) {}
        }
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

    public static void setSystemBarsHidden(Activity act, boolean hide) {
        boolean dark = isDark(act);
        Window w = act.getWindow();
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

    /** MD3 Page Shell: DynamicBgView + TopAppBar (circular Tonal back button). */
    public static class PageShell {
        public final FrameLayout frame;
        public final LinearLayout root;
        public final LinearLayout headerRow;
        public final LinearLayout titleCol;
        public final boolean builtInDark;
        public boolean uiHidden = false;
        private long lastTitleTapMs = 0L;

        public PageShell(final Activity act, String titleText, String subText) {
            setupImmersive(act);
            builtInDark = isDark(act);
            frame = new FrameLayout(act);
            DynamicBgView bg = new DynamicBgView(act);
            frame.addView(bg, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            root = new LinearLayout(act);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setBackgroundColor(Color.TRANSPARENT);
            final int padH = dp(act, 16), padT = dp(act, 10);
            root.setPadding(padH, padT, padH, 0);

            headerRow = new LinearLayout(act);
            headerRow.setOrientation(LinearLayout.HORIZONTAL);
            headerRow.setGravity(Gravity.CENTER_VERTICAL);

            FrameLayout back = new FrameLayout(act);
            back.setContentDescription("返回");
            back.setBackground(round(act, SURFACE_HIGH, 20, OUTLINE_VARIANT));
            back.setElevation(dp(act, 2));
            final int backColor = ON_SURFACE;
            View backArrow = new View(act) {
                private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                private final android.graphics.Path path = new android.graphics.Path();
                @Override protected void onDraw(android.graphics.Canvas canvas) {
                    super.onDraw(canvas);
                    float size = Math.min(getWidth(), getHeight());
                    float cx = getWidth() / 2f;
                    float cy = getHeight() / 2f;
                    float sw = size * 0.052f;
                    float halfLen = size * 0.165f;
                    float head = size * 0.115f;
                    p.setColor(backColor);
                    p.setStyle(android.graphics.Paint.Style.STROKE);
                    p.setStrokeWidth(sw);
                    p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                    p.setStrokeJoin(android.graphics.Paint.Join.ROUND);
                    canvas.drawLine(cx - halfLen, cy, cx + halfLen, cy, p);
                    path.reset();
                    path.moveTo(cx - halfLen + head, cy - head * 0.90f);
                    path.lineTo(cx - halfLen, cy);
                    path.lineTo(cx - halfLen + head, cy + head * 0.90f);
                    canvas.drawPath(path, p);
                }
            };
            back.addView(backArrow, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            back.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { act.finish(); }
            });
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(act, 40), dp(act, 40));
            blp.rightMargin = dp(act, 12);
            headerRow.addView(back, blp);

            titleCol = new LinearLayout(act);
            titleCol.setOrientation(LinearLayout.VERTICAL);
            TextView tv = new TextView(act);
            tv.setText(titleText);
            tv.setTextColor(ON_SURFACE);
            tv.setTextSize(19.5f);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            titleCol.addView(tv);
            if (subText != null && !subText.isEmpty()) {
                TextView sv = new TextView(act);
                sv.setText(subText);
                sv.setTextColor(ON_SURFACE_VARIANT);
                sv.setTextSize(11f);
                titleCol.addView(sv);
            }
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            headerRow.addView(titleCol, tlp);
            root.addView(headerRow);

            frame.addView(root, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            bg.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (uiHidden) exitImmersive(act);
                }
            });

            frame.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                    int top, bottom;
                    if (Build.VERSION.SDK_INT >= 30) {
                        top = insets.getInsets(WindowInsets.Type.systemBars()).top;
                        bottom = insets.getInsets(WindowInsets.Type.tappableElement()).bottom;
                    } else if (Build.VERSION.SDK_INT == 29) {
                        top = insets.getSystemWindowInsetTop();
                        bottom = insets.getTappableElementInsets().bottom;
                    } else {
                        top = insets.getSystemWindowInsetTop();
                        bottom = insets.getSystemWindowInsetBottom();
                    }
                    root.setPadding(padH, padT + top, padH, bottom);
                    return insets;
                }
            });
        }

        public void setOnTitleDoubleTap(final Runnable action) {
            if (action == null) return;
            titleCol.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    long now = android.os.SystemClock.uptimeMillis();
                    if (now - lastTitleTapMs <= 420L) {
                        lastTitleTapMs = 0L;
                        action.run();
                    } else {
                        lastTitleTapMs = now;
                    }
                }
            });
        }

        public boolean recreateIfThemeChanged(Activity act) {
            if (act != null && builtInDark != isDark(act)) {
                applyTheme(act);
                act.recreate();
                return true;
            }
            return false;
        }

        public void exitImmersive(Activity act) {
            uiHidden = false;
            root.setVisibility(View.VISIBLE);
            setSystemBarsHidden(act, false);
        }

        public boolean handleBack(Activity act) {
            if (uiHidden) {
                exitImmersive(act);
                return true;
            }
            return false;
        }
    }

    /** Crisp vector Canvas close/clear "×" icon view (centered regardless of font metrics). */
    public static View makeCloseIcon(Context c, final int color, float sizeDp) {
        final int px = dp(c, sizeDp);
        View v = new View(c) {
            private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override protected void onMeasure(int ws, int hs) {
                setMeasuredDimension(resolveSize(px, ws), resolveSize(px, hs));
            }
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                super.onDraw(canvas);
                float cx = getWidth() / 2f;
                float cy = getHeight() / 2f;
                float r = Math.min(getWidth(), getHeight()) * 0.19f;
                float sw = Math.max(dp(getContext(), 1.6f), Math.min(getWidth(), getHeight()) * 0.06f);
                p.setColor(color);
                p.setStyle(android.graphics.Paint.Style.STROKE);
                p.setStrokeWidth(sw);
                p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                canvas.drawLine(cx - r, cy - r, cx + r, cy + r, p);
                canvas.drawLine(cx - r, cy + r, cx + r, cy - r, p);
            }
        };
        v.setContentDescription("清空");
        return v;
    }

    /** MD3 Filled Button (primary=true) or Filled Tonal Button (primary=false). */
    public static TextView makeBtn(Context c, String text, boolean primary) {
        TextView tv = new TextView(c);
        tv.setText(text);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(13f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(primary ? ON_PRIMARY : ON_SECONDARY_CONTAINER);
        tv.setBackground(primary ? primaryBtnBg(c, 20) : tonalBtnBg(c, 20));
        tv.setPadding(dp(c, 14), dp(c, 10), dp(c, 14), dp(c, 10));
        if (primary) tv.setElevation(dp(c, 2));
        return tv;
    }

    /** MD3 Outlined Button. */
    public static TextView makeOutlinedBtn(Context c, String text) {
        TextView tv = new TextView(c);
        tv.setText(text);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(13f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(PRIMARY);
        tv.setBackground(round(c, SURFACE, 20, OUTLINE));
        tv.setPadding(dp(c, 14), dp(c, 10), dp(c, 14), dp(c, 10));
        return tv;
    }

    /** Wraps an EditText with an MD3 OutlinedTextField-style label + outlined box. */
    public static LinearLayout wrapOutlinedField(Context c, String labelText, EditText et) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(outlinedFieldBg(c));
        box.setPadding(dp(c, 12), dp(c, 5), dp(c, 12), dp(c, 7));

        TextView lbl = new TextView(c);
        lbl.setText(labelText);
        lbl.setTextColor(PRIMARY);
        lbl.setTextSize(10f);
        lbl.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(lbl);

        et.setBackground(null);
        et.setPadding(0, dp(c, 2), 0, dp(c, 2));
        et.setTextColor(ON_SURFACE);
        et.setHintTextColor(MUTED_TEXT);
        box.addView(et);
        return box;
    }

    /** MD3 28dp Modal Dialog. */
    public static Dialog showGlassDialog(Activity act, String titleText, View bodyView,
                                         String posText, final Runnable onPos,
                                         String negText) {
        final Dialog dialog = new Dialog(act);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout panel = new LinearLayout(act);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(round(act, DIALOG_SURFACE, 28, DIALOG_BORDER));
        panel.setElevation(dp(act, 6));
        panel.setPadding(dp(act, 20), dp(act, 18), dp(act, 20), dp(act, 16));

        TextView title = new TextView(act);
        title.setText(titleText);
        title.setTextColor(ON_SURFACE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextSize(17.5f);
        panel.addView(title);

        View sep = new View(act);
        sep.setBackgroundColor(DIVIDER);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(act, 1));
        slp.topMargin = dp(act, 10);
        slp.bottomMargin = dp(act, 12);
        panel.addView(sep, slp);

        if (bodyView != null) {
            ScrollView sv = new ScrollView(act);
            sv.setVerticalScrollBarEnabled(false);
            sv.addView(bodyView);
            LinearLayout.LayoutParams bvlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            panel.addView(sv, bvlp);
        }

        if (posText != null || negText != null) {
            LinearLayout btnRow = new LinearLayout(act);
            btnRow.setOrientation(LinearLayout.HORIZONTAL);
            btnRow.setGravity(Gravity.END);
            LinearLayout.LayoutParams brlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            brlp.topMargin = dp(act, 14);

            if (negText != null) {
                TextView nb = makeOutlinedBtn(act, negText);
                nb.setPadding(dp(act, 18), dp(act, 9), dp(act, 18), dp(act, 9));
                nb.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) { dialog.dismiss(); }
                });
                LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (posText != null) nlp.rightMargin = dp(act, 8);
                btnRow.addView(nb, nlp);
            }
            if (posText != null) {
                TextView pb = makeBtn(act, posText, true);
                pb.setPadding(dp(act, 20), dp(act, 9), dp(act, 20), dp(act, 9));
                pb.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        dialog.dismiss();
                        if (onPos != null) onPos.run();
                    }
                });
                btnRow.addView(pb, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            panel.addView(btnRow, brlp);
        }

        dialog.setContentView(panel);
        Window win = dialog.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            WindowManager.LayoutParams lp = win.getAttributes();
            lp.width = (int) (act.getResources().getDisplayMetrics().widthPixels * 0.86);
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            lp.dimAmount = isDark(act) ? 0.62f : 0.42f;
            win.setAttributes(lp);
            win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        dialog.show();
        return dialog;
    }

    public static void showGlassMessage(Activity act, String titleText, String msg, String btnText) {
        TextView tv = new TextView(act);
        tv.setText(msg);
        tv.setTextColor(ON_SURFACE_VARIANT);
        tv.setTextSize(14f);
        tv.setLineSpacing(dp(act, 4), 1f);
        showGlassDialog(act, titleText, tv, btnText, null, null);
    }

    /** MD3 3-segment SegmentedButton bar for Rank / FC / FS mode switching. */
    public interface OnSegmentSelected {
        void onSelect(int index);
    }

    public static void buildSegmentedBar(final Context c, LinearLayout container,
                                         final String[] labels, final int[] activeRef,
                                         final OnSegmentSelected cb) {
        container.removeAllViews();
        container.setOrientation(LinearLayout.HORIZONTAL);
        container.setBackground(round(c, SURFACE, 18, OUTLINE));
        container.setPadding(dp(c, 2), dp(c, 2), dp(c, 2), dp(c, 2));

        final TextView[] btns = new TextView[labels.length];
        for (int i = 0; i < labels.length; i++) {
            TextView tv = new TextView(c);
            tv.setGravity(Gravity.CENTER);
            tv.setTextSize(12f);
            tv.setPadding(dp(c, 6), dp(c, 7), dp(c, 6), dp(c, 7));
            btns[i] = tv;
            container.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }

        final Runnable refresh = new Runnable() {
            public void run() {
                for (int i = 0; i < labels.length; i++) {
                    boolean active = (i == activeRef[0]);
                    btns[i].setText((active ? "✓ " : "") + labels[i]);
                    btns[i].setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                    btns[i].setTextColor(active ? ON_SECONDARY_CONTAINER : ON_SURFACE_VARIANT);
                    btns[i].setBackground(active ? round(c, SECONDARY_CONTAINER, 16, 0) : null);
                }
            }
        };
        refresh.run();

        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            btns[i].setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (activeRef[0] == idx) return;
                    activeRef[0] = idx;
                    refresh.run();
                    cb.onSelect(idx);
                }
            });
        }
    }
}
