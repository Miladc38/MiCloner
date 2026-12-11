package com.milad.micloner.stub;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;

/**
 * v1.5.0 #38 / #39 — the clone's own lock screen, built with plain framework views (the stub runs inside any app:
 * no AndroidX, no resources of its own).
 *
 * Faces:
 * <ul>
 *   <li><b>Calculator</b> (disguise): a complete calculator (see {@link CalcEngine}). Typing the code alone does
 *       nothing special; the code followed by "=" opens the app (its result is never shown). Any other input simply
 *       calculates.</li>
 *   <li><b>Lock</b>: fingerprint / face (when chosen and enrolled) with the clone's PIN pad as fallback.</li>
 * </ul>
 * Started from the launcher (disguise) or by {@link StubRuntime} when the app returns to the front while locked.
 */
public final class GateActivity extends Activity {
    public static final String EXTRA_MODE = "micloner.gate.mode";
    public static final int MODE_LAUNCHER = 0;
    public static final int MODE_RELOCK = 1;

    private StubConfig cfg;
    private int mode;
    private boolean fa;
    private boolean dark;
    private final Handler main = new Handler(Looper.getMainLooper());
    private float dp;

    // palette (dark / light), "Āyineh" family but neutral enough to pass for any calculator
    private int cBg, cOnBg, cMuted, cKey, cOnKey, cOp, cOnOp, cAccent, cOnAccent, cFn, cOnFn;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        cfg = StubConfig.get(getClassLoader());
        mode = getIntent() == null ? MODE_LAUNCHER : getIntent().getIntExtra(EXTRA_MODE, MODE_LAUNCHER);
        if (mode == MODE_RELOCK) Gate.showing = true;
        dp = getResources().getDisplayMetrics().density;
        String lang = Locale.getDefault().getLanguage();
        fa = "fa".equals(lang) || "ar".equals(lang);
        dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        palette();
        if (mode == MODE_LAUNCHER && !cfg.calcGate) {
            // no disguise configured: go straight to the app
            openApp();
            return;
        }
        setupWindow();
        // v1.6.0: the disguise is what the launcher shows; the PIN / pattern lock is a separate secret behind it.
        if (mode == MODE_LAUNCHER) setContentView(buildCalculator());
        else if (cfg.hasLock()) setContentView(buildLock());
        else setContentView(buildCalculator());
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (mode == MODE_RELOCK) Gate.showing = false;
        if (bioCancel != null) try { bioCancel.cancel(); } catch (Throwable ignored) { }
    }

    @Override
    public void onBackPressed() {
        if (mode == MODE_RELOCK) {
            // stay locked: send the whole app to the background instead of revealing it
            try { if (!moveTaskToBack(true)) goHome(); } catch (Throwable t) { goHome(); }
        } else {
            finish();
        }
    }

    private void goHome() {
        try { startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Throwable ignored) { }
    }

    private void palette() {
        if (dark) {
            cBg = 0xFF0E1015; cOnBg = 0xFFF2F4F8; cMuted = 0xFF8D93A3;
            cKey = 0xFF1C1F27; cOnKey = 0xFFEDEFF5;
            cOp = 0xFF173733; cOnOp = 0xFF7FE6D8;
            cFn = 0xFF2A2F3B; cOnFn = 0xFFFFC98A;
            cAccent = 0xFF14A39A; cOnAccent = 0xFFFFFFFF;
        } else {
            cBg = 0xFFF6F7FB; cOnBg = 0xFF15171E; cMuted = 0xFF6B7080;
            cKey = 0xFFFFFFFF; cOnKey = 0xFF1A1D26;
            cOp = 0xFFDDF3EF; cOnOp = 0xFF00695F;
            cFn = 0xFFEEE7DC; cOnFn = 0xFFA45C00;
            cAccent = 0xFF14A39A; cOnAccent = 0xFFFFFFFF;
        }
    }

    @SuppressWarnings("deprecation")
    private void setupWindow() {
        try {
            Window w = getWindow();
            w.setBackgroundDrawable(new ColorDrawable(cBg));
            w.setStatusBarColor(Color.TRANSPARENT);
            w.setNavigationBarColor(Color.TRANSPARENT);
            if (Build.VERSION.SDK_INT >= 30) {
                w.setDecorFitsSystemWindows(false);
                android.view.WindowInsetsController c = w.getInsetsController();
                if (c != null) {
                    int light = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    c.setSystemBarsAppearance(dark ? 0 : light, light);
                }
            } else {
                int f = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
                if (!dark) f |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                w.getDecorView().setSystemUiVisibility(f);
            }
            // the gate itself is never captured in Recents
            if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false);
        } catch (Throwable ignored) { }
    }

    private int px(float v) { return Math.round(v * dp); }

    /** Pads [v] by the system bars (edge-to-edge). */
    private void insets(final View v, final int extraTop, final int extraBottom) {
        v.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @SuppressWarnings("deprecation")
            @Override public WindowInsets onApplyWindowInsets(View view, WindowInsets in) {
                int t, b, l, r;
                if (Build.VERSION.SDK_INT >= 30) {
                    android.graphics.Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    t = i.top; b = i.bottom; l = i.left; r = i.right;
                } else { t = in.getSystemWindowInsetTop(); b = in.getSystemWindowInsetBottom(); l = in.getSystemWindowInsetLeft(); r = in.getSystemWindowInsetRight(); }
                view.setPadding(l + px(16), t + extraTop, r + px(16), b + extraBottom);
                return in;
            }
        });
    }

    // =========================================================================================== unlock / open

    private void unlocked() {
        Gate.unlock();
        Gate.succeeded(getNoBackupFilesDir());
        if (mode == MODE_RELOCK) {
            finish();
            overridePendingTransition(0, android.R.anim.fade_out);
        } else {
            openApp();
        }
    }

    /** Starts the app's real launcher activity (hidden from the app drawer by the disguise). */
    private void openApp() {
        try {
            Intent target = null;
            PackageManager pm = getPackageManager();
            Intent q = new Intent(Intent.ACTION_MAIN).addCategory("com.milad.micloner.category.LOCKED").setPackage(getPackageName());
            List<ResolveInfo> ri = pm.queryIntentActivities(q, 0);
            for (ResolveInfo r : ri) {
                ActivityInfo ai = r.activityInfo;
                if (ai != null && !ai.name.equals(GateActivity.class.getName())) {
                    target = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(new ComponentName(ai.packageName, ai.name));
                    break;
                }
            }
            if (target == null) {
                Intent l = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(getPackageName());
                for (ResolveInfo r : pm.queryIntentActivities(l, 0)) {
                    if (r.activityInfo != null && !r.activityInfo.name.equals(GateActivity.class.getName())) {
                        target = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(new ComponentName(r.activityInfo.packageName, r.activityInfo.name));
                        break;
                    }
                }
            }
            if (target != null) {
                target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                startActivity(target);
                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
            }
        } catch (Throwable t) {
            android.util.Log.w("MiClonerStub", "gate open", t);
        }
        finish();
    }

    // =========================================================================================== keys

    /** Round key with ripple + springy press. */
    private TextView key(String label, int bg, int fg, float textSp, final Runnable onClick) {
        final TextView t = new TextView(this);
        t.setText(label);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(fg);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp);
        t.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        t.setIncludeFontPadding(false);
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.RECTANGLE);
        shape.setCornerRadius(px(40));
        shape.setColor(bg);
        GradientDrawable mask = new GradientDrawable();
        mask.setCornerRadius(px(40));
        mask.setColor(Color.WHITE);
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(dark ? 0x33FFFFFF : 0x22000000), shape, mask));
        t.setClickable(true);
        t.setSoundEffectsEnabled(true);
        t.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    v.animate().scaleX(0.9f).scaleY(0.9f).setDuration(90).setInterpolator(new DecelerateInterpolator()).start();
                } else if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(320).setInterpolator(new OvershootInterpolator(3f)).start();
                }
                return false;
            }
        });
        t.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                try { onClick.run(); } catch (Throwable ignored) { }
            }
        });
        return t;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        return r;
    }

    private void addKey(LinearLayout row, View k, float weight) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight);
        lp.setMargins(px(5), px(5), px(5), px(5));
        row.addView(k, lp);
    }

    // =========================================================================================== calculator

    private final CalcEngine calc = new CalcEngine();
    /** Digits typed since the last clear / result; null once any other key was pressed. */
    private StringBuilder typed = new StringBuilder();
    private TextView exprView, resultView;
    private HorizontalScrollView exprScroll;
    private static final char[] FA_DIGITS = {'۰', '۱', '۲', '۳', '۴', '۵', '۶', '۷', '۸', '۹'};

    private char[] digitMap() { return fa ? FA_DIGITS : null; }

    private View buildCalculator() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(cBg);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        insets(root, px(8), px(12));

        // display -----------------------------------------------------------------------------------------
        LinearLayout display = new LinearLayout(this);
        display.setOrientation(LinearLayout.VERTICAL);
        display.setGravity(Gravity.BOTTOM | Gravity.END);
        display.setPadding(px(12), px(12), px(12), px(18));

        exprScroll = new HorizontalScrollView(this);
        exprScroll.setHorizontalScrollBarEnabled(false);
        exprScroll.setFillViewport(true);
        exprView = new TextView(this);
        exprView.setGravity(Gravity.END | Gravity.BOTTOM);
        exprView.setTextColor(cOnBg);
        exprView.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        exprView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 56);
        exprView.setSingleLine(true);
        exprView.setText(fa ? "۰" : "0");
        exprScroll.addView(exprView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END));
        display.addView(exprScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        resultView = new TextView(this);
        resultView.setGravity(Gravity.END);
        resultView.setTextColor(cMuted);
        resultView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        resultView.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        resultView.setSingleLine(true);
        resultView.setEllipsize(TextUtils.TruncateAt.START);
        display.addView(resultView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // backspace row
        LinearLayout tools = row();
        tools.setGravity(Gravity.CENTER_VERTICAL);
        View spacer = new View(this);
        tools.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        final TextView bs = key("⌫", Color.TRANSPARENT, cOnOp, 24, new Runnable() { @Override public void run() { press('B'); } });
        bs.setOnLongClickListener(new View.OnLongClickListener() { @Override public boolean onLongClick(View v) { press('C'); return true; } });
        tools.addView(bs, new LinearLayout.LayoutParams(px(64), px(48)));
        display.addView(tools, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(display, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // thin divider
        View div = new View(this);
        div.setBackgroundColor(dark ? 0x1FFFFFFF : 0x14000000);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, px(1)));
        dl.setMargins(px(12), 0, px(12), px(10));
        root.addView(div, dl);

        // keypad ------------------------------------------------------------------------------------------
        LinearLayout pad = new LinearLayout(this);
        pad.setOrientation(LinearLayout.VERTICAL);
        String[][] rows = {
                {"C", "( )", "%", "÷"},
                {"7", "8", "9", "×"},
                {"4", "5", "6", "−"},
                {"1", "2", "3", "+"},
                {"±", "0", ".", "="},
        };
        char[] codes = {'C', 'P', '%', '/', '7', '8', '9', '*', '4', '5', '6', '-', '1', '2', '3', '+', 'N', '0', '.', '='};
        int k = 0;
        for (String[] r : rows) {
            LinearLayout rr = row();
            for (String label : r) {
                final char code = codes[k++];
                int bg, fg; float size = 30;
                if (code == '=') { bg = cAccent; fg = cOnAccent; size = 34; }
                else if (code == '/' || code == '*' || code == '-' || code == '+') { bg = cOp; fg = cOnOp; size = 32; }
                else if (code == 'C' || code == 'P' || code == '%') { bg = cFn; fg = cOnFn; size = code == 'P' ? 24 : 28; }
                else if (code == 'N') { bg = cKey; fg = cOnOp; size = 26; }
                else { bg = cKey; fg = cOnKey; }
                String shown = label;
                if (fa && code >= '0' && code <= '9') shown = String.valueOf(FA_DIGITS[code - '0']);
                if (fa && code == '.') shown = "٫";
                addKey(rr, key(shown, bg, fg, size, new Runnable() { @Override public void run() { press(code); } }), 1f);
            }
            pad.addView(rr, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }
        root.addView(pad, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.55f));
        refresh(false);
        return root;
    }

    private void press(char c) {
        boolean wasResult = calc.isResultShown();
        if (c >= '0' && c <= '9') {
            if (wasResult || typed == null && calc.isEmpty()) typed = new StringBuilder();
            calc.digit(c);
            if (typed != null) typed.append(c);
        } else if (c == 'B') {
            calc.backspace();
            if (typed != null && typed.length() > 0) typed.setLength(typed.length() - 1);
            if (calc.isEmpty()) typed = new StringBuilder();
        } else if (c == 'C') {
            calc.clear();
            typed = new StringBuilder();
        } else if (c == '=') {
            onEquals();
            return;
        } else {
            typed = null;
            switch (c) {
                case '.': calc.point(); break;
                case '%': calc.percent(); break;
                case 'P': calc.parens(); break;
                case 'N': calc.negate(); break;
                default: calc.operator(c);
            }
        }
        refresh(false);
    }

    private void onEquals() {
        String code = typed == null ? null : typed.toString();
        // Unlock only when the code was typed on its own AND "=" was pressed; the result is never shown.
        if (code != null && CalcEngine.isCode(code) && Gate.verify(code, cfg.gateCode)) {
            exprView.animate().alpha(0f).setDuration(120).start();
            resultView.animate().alpha(0f).setDuration(120).start();
            main.postDelayed(new Runnable() { @Override public void run() { calc.clear(); calculatorPassed(); } }, 90);
            return;
        }
        if (calc.isEmpty()) return;
        try {
            BigDecimal v = calc.equalsKey();
            typed = new StringBuilder();
            showResult(v);
        } catch (CalcEngine.CalcException e) {
            resultView.setTextColor(0xFFE5484D);
            resultView.setText(e.kind == CalcEngine.CalcException.DIV_ZERO ? (fa ? "تقسیم بر صفر ممکن نیست" : "Can't divide by 0")
                    : (fa ? "عبارت نادرست" : "Format error"));
            shake(resultView);
        }
    }

    /** Code + "=" accepted: the app's own PIN / pattern still asks when it is set and the app is locked. */
    private void calculatorPassed() {
        if (cfg.hasLock() && !Gate.isUnlocked()) {
            final View lock = buildLock();
            lock.setAlpha(0f);
            lock.setScaleX(0.96f); lock.setScaleY(0.96f);
            setContentView(lock);
            lock.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(320).setInterpolator(new OvershootInterpolator(1.2f)).start();
        } else {
            unlocked();
        }
    }

    private void showResult(BigDecimal v) {
        // the preview line "flies" up into the main line
        resultView.setText("");
        exprView.setText(CalcEngine.display(CalcEngine.plain(v), true, digitMap()));
        fitExpr();
        exprView.setTranslationY(px(28));
        exprView.setAlpha(0.4f);
        exprView.animate().translationY(0).alpha(1f).setDuration(260).setInterpolator(new OvershootInterpolator(1.4f)).start();
        exprView.setTextColor(cOnBg);
    }

    private void refresh(boolean animate) {
        String raw = calc.raw();
        exprView.setTextColor(cOnBg);
        exprView.setText(raw.isEmpty() ? (fa ? "۰" : "0") : CalcEngine.display(raw, true, digitMap()));
        fitExpr();
        resultView.setTextColor(cMuted);
        BigDecimal p = calc.preview();
        boolean trivial = p == null || raw.isEmpty() || CalcEngine.plain(p).equals(raw) || calc.isResultShown();
        resultView.setText(trivial ? "" : CalcEngine.display(CalcEngine.plain(p), true, digitMap()));
        exprScroll.post(new Runnable() { @Override public void run() { exprScroll.fullScroll(View.FOCUS_RIGHT); } });
    }

    /** Large text while short, smaller as the line grows (like AOSP's CalculatorFormula auto-size). */
    private void fitExpr() {
        int n = exprView.getText().length();
        float sp = n <= 9 ? 56 : n <= 12 ? 46 : n <= 16 ? 38 : 32;
        exprView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
    }

    private void shake(View v) {
        ObjectAnimator a = ObjectAnimator.ofFloat(v, "translationX", 0, px(10), -px(10), px(7), -px(7), px(3), 0);
        a.setDuration(360);
        a.start();
        v.performHapticFeedback(Build.VERSION.SDK_INT >= 30 ? HapticFeedbackConstants.REJECT : HapticFeedbackConstants.LONG_PRESS);
    }

    // =========================================================================================== lock (PIN / biometric)

    private static final int MAX_PIN = 16;
    private final StringBuilder pin = new StringBuilder();
    private PatternLockView patternView;

    private String idleHint() {
        if ("pattern".equals(cfg.lockType)) return fa ? "برای باز کردن، الگو را بکشید" : "Draw your pattern to open";
        return fa ? "پین را وارد کنید و ✓ را بزنید" : "Enter your PIN, then tap ✓";
    }

    private View feedbackTarget() { return patternView != null ? patternView : dots; }

    private void patternDone(List<Integer> p) {
        if (Gate.blockedForMs(getNoBackupFilesDir()) > 0) { patternView.clear(); shake(hint); return; }
        if (p.size() < PatternCodec.MIN_CELLS) {
            hint.setTextColor(0xFFE5484D);
            hint.setText(fa ? "دست‌کم ۴ نقطه را به هم وصل کنید" : "Connect at least 4 dots");
            patternView.showWrong();
            return;
        }
        if (PatternCodec.verify(p, cfg.lockPattern)) {
            patternView.setInputEnabled(false);
            patternView.animate().scaleX(1.06f).scaleY(1.06f).alpha(0f).setDuration(200).start();
            main.postDelayed(new Runnable() { @Override public void run() { unlocked(); } }, 160);
            return;
        }
        patternView.showWrong();
        shake(patternView);
        hint.setTextColor(0xFFE5484D);
        hint.setText(fa ? "الگو اشتباه است" : "Wrong pattern");
        long ms = Gate.failed(getNoBackupFilesDir());
        if (ms > 0) blocked(ms);
    }
    private LinearLayout dots;
    private TextView hint;
    private CancellationSignal bioCancel;

    private View buildLock() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackgroundColor(cBg);
        insets(root, px(36), px(20));

        // app icon in a soft disc with a small lock badge
        FrameLayout iconBox = new FrameLayout(this);
        GradientDrawable disc = new GradientDrawable();
        disc.setShape(GradientDrawable.OVAL);
        disc.setColor(dark ? 0xFF1A1E29 : 0xFFE9ECF6);
        iconBox.setBackground(disc);
        ImageView icon = new ImageView(this);
        try { icon.setImageDrawable(getPackageManager().getApplicationIcon(getPackageName())); } catch (Throwable ignored) { }
        FrameLayout.LayoutParams il = new FrameLayout.LayoutParams(px(64), px(64), Gravity.CENTER);
        iconBox.addView(icon, il);
        View badge = new LockBadge(this);
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(px(30), px(30), Gravity.BOTTOM | Gravity.END);
        iconBox.addView(badge, bl);
        LinearLayout.LayoutParams ibl = new LinearLayout.LayoutParams(px(104), px(104));
        root.addView(iconBox, ibl);
        iconBox.setScaleX(0.6f); iconBox.setScaleY(0.6f); iconBox.setAlpha(0f);
        iconBox.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(420).setInterpolator(new OvershootInterpolator(2f)).start();

        TextView title = new TextView(this);
        CharSequence label;
        try { label = getPackageManager().getApplicationLabel(getApplicationInfo()); } catch (Throwable t) { label = ""; }
        title.setText(label);
        title.setTextColor(cOnBg);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.topMargin = px(18);
        root.addView(title, tl);

        hint = new TextView(this);
        hint.setText(idleHint());
        hint.setTextColor(cMuted);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        hint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hl.topMargin = px(6);
        root.addView(hint, hl);

        if ("pattern".equals(cfg.lockType)) {
            View grow0 = new View(this);
            root.addView(grow0, new LinearLayout.LayoutParams(1, 0, 0.6f));
            patternView = new PatternLockView(this, dark ? 0x66FFFFFF : 0x55000000, cAccent, 0xFFE5484D);
            patternView.setListener(new PatternLockView.Listener() {
                @Override public void onPatternStart() { hint.setTextColor(cMuted); hint.setText(fa ? "وقتی تمام شد، انگشت را بردارید" : "Release your finger when done"); }
                @Override public void onPatternDone(List<Integer> p) { patternDone(p); }
            });
            root.addView(patternView, new LinearLayout.LayoutParams(px(300), px(300)));
            View grow1 = new View(this);
            root.addView(grow1, new LinearLayout.LayoutParams(1, 0, 1f));
            patternView.setAlpha(0f); patternView.setTranslationY(px(24));
            patternView.animate().alpha(1f).translationY(0).setDuration(380).setInterpolator(new OvershootInterpolator(1.4f)).start();
        } else {
            dots = new LinearLayout(this);
            dots.setOrientation(LinearLayout.HORIZONTAL);
            dots.setGravity(Gravity.CENTER);
            dots.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(28));
            dl.topMargin = px(26);
            root.addView(dots, dl);

            View grow = new View(this);
            root.addView(grow, new LinearLayout.LayoutParams(1, 0, 1f));

            // keypad 3 × 4
            LinearLayout pad = new LinearLayout(this);
            pad.setOrientation(LinearLayout.VERTICAL);
            pad.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            String[] order = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "✓"};
            for (int r = 0; r < 4; r++) {
                LinearLayout rr = row();
                for (int c = 0; c < 3; c++) {
                    final String s = order[r * 3 + c];
                    TextView k;
                    if (s.equals("⌫")) k = key("⌫", Color.TRANSPARENT, cOnOp, 24, new Runnable() { @Override public void run() { pinKey('B'); } });
                    else if (s.equals("✓")) k = key("✓", cAccent, cOnAccent, 26, new Runnable() { @Override public void run() { pinKey('='); } });
                    else {
                        String shown = fa ? String.valueOf(FA_DIGITS[s.charAt(0) - '0']) : s;
                        k = key(shown, cKey, cOnKey, 28, new Runnable() { @Override public void run() { pinKey(s.charAt(0)); } });
                    }
                    addKey(rr, k, 1f);
                }
                pad.addView(rr, new LinearLayout.LayoutParams(px(300), px(76)));
            }
            root.addView(pad, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        }
        if (cfg.lockBio && Build.VERSION.SDK_INT >= 28) {
            TextView bio = new TextView(this);
            bio.setText(fa ? "استفاده از اثر انگشت" : "Use fingerprint");
            bio.setTextColor(cOnOp);
            bio.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            bio.setGravity(Gravity.CENTER);
            bio.setPadding(px(20), px(12), px(20), px(12));
            GradientDrawable pill = new GradientDrawable();
            pill.setCornerRadius(px(24));
            pill.setColor(cOp);
            bio.setBackground(pill);
            bio.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { biometric(); } });
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bp.topMargin = px(14);
            root.addView(bio, bp);
            main.postDelayed(new Runnable() { @Override public void run() { biometric(); } }, 250);
        }
        if (dots != null) renderDots();
        long left = Gate.blockedForMs(getNoBackupFilesDir());
        if (left > 0) blocked(left);
        return root;
    }

    private void pinKey(char c) {
        if (Gate.blockedForMs(getNoBackupFilesDir()) > 0) { shake(dots); return; }
        if (c == 'B') { if (pin.length() > 0) pin.setLength(pin.length() - 1); }
        else if (c == '=') { check(); return; }
        else if (pin.length() < MAX_PIN) pin.append(c);
        renderDots();
    }

    private void check() {
        if (pin.length() < 4) { shake(dots); return; }
        if (Gate.verify(pin.toString(), cfg.lockPin)) {
            dots.animate().scaleX(1.15f).scaleY(1.15f).alpha(0f).setDuration(180).start();
            main.postDelayed(new Runnable() { @Override public void run() { unlocked(); } }, 150);
            return;
        }
        pin.setLength(0);
        renderDots();
        shake(dots);
        hint.setTextColor(0xFFE5484D);
        hint.setText(fa ? "پین اشتباه است" : "Wrong PIN");
        long ms = Gate.failed(getNoBackupFilesDir());
        if (ms > 0) blocked(ms);
    }

    private void blocked(final long ms) {
        hint.setTextColor(0xFFE5484D);
        if (patternView != null) patternView.setInputEnabled(false);
        final long until = System.currentTimeMillis() + ms;
        main.post(new Runnable() {
            @Override public void run() {
                long s = (until - System.currentTimeMillis() + 999) / 1000;
                if (s <= 0) { hint.setTextColor(cMuted); hint.setText(idleHint()); if (patternView != null) patternView.setInputEnabled(true); return; }
                hint.setText(fa ? ("تلاش زیاد؛ " + s + " ثانیه صبر کنید") : ("Too many attempts. Try again in " + s + " s"));
                main.postDelayed(this, 500);
            }
        });
    }

    private void renderDots() {
        dots.removeAllViews();
        int n = Math.max(4, pin.length());
        for (int i = 0; i < n; i++) {
            View d = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            boolean on = i < pin.length();
            g.setColor(on ? cAccent : Color.TRANSPARENT);
            g.setStroke(px(2), on ? cAccent : cMuted);
            d.setBackground(g);
            int size = n > 10 ? 10 : n > 6 ? 12 : 14;
            int gap = n > 10 ? 4 : n > 6 ? 5 : 7;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(size), px(size));
            lp.setMargins(px(gap), 0, px(gap), 0);
            dots.addView(d, lp);
            if (on && i == pin.length() - 1) {
                d.setScaleX(0.3f); d.setScaleY(0.3f);
                d.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(new OvershootInterpolator(3f)).start();
            }
        }
    }

    private void biometric() {
        if (Build.VERSION.SDK_INT < 28 || isFinishing()) return;
        try {
            Executor ex = getMainExecutor();
            BiometricPrompt.Builder b = new BiometricPrompt.Builder(this);
            CharSequence label = getPackageManager().getApplicationLabel(getApplicationInfo());
            b.setTitle(label);
            b.setSubtitle(fa ? "برای باز کردن تأیید کنید" : "Confirm to open");
            if (Build.VERSION.SDK_INT >= 30) b.setAllowedAuthenticators(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK);
            boolean pat = "pattern".equals(cfg.lockType);
            b.setNegativeButton(pat ? (fa ? "استفاده از الگو" : "Use pattern") : (fa ? "استفاده از پین" : "Use PIN"), ex, new android.content.DialogInterface.OnClickListener() {
                @Override public void onClick(android.content.DialogInterface d, int w) { }
            });
            bioCancel = new CancellationSignal();
            b.build().authenticate(bioCancel, ex, new BiometricPrompt.AuthenticationCallback() {
                @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r) { unlocked(); }
                @Override public void onAuthenticationError(int code, CharSequence msg) { /* PIN pad stays */ }
            });
        } catch (Throwable t) {
            android.util.Log.w("MiClonerStub", "biometric", t);
        }
    }

    /** Tiny padlock disc drawn in code (no resources in the stub). */
    private final class LockBadge extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        LockBadge(Context c) { super(c); }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            p.setStyle(Paint.Style.FILL);
            p.setColor(cBg);
            c.drawCircle(w / 2, h / 2, w / 2, p);
            p.setColor(cAccent);
            c.drawCircle(w / 2, h / 2, w / 2 - px(2), p);
            p.setColor(Color.WHITE);
            RectF body = new RectF(w * 0.3f, h * 0.46f, w * 0.7f, h * 0.74f);
            c.drawRoundRect(body, px(2), px(2), p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(px(2));
            Path arc = new Path();
            arc.addArc(new RectF(w * 0.37f, h * 0.27f, w * 0.63f, h * 0.56f), 180, 180);
            c.drawPath(arc, p);
        }
    }
}
