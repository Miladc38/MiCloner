package com.milad.idprobe;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.webkit.WebSettings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

/**
 * Mi Cloner "ID probe" (v1.3, research/07 C.2 #11): shows what a clone actually sees — Build fields, ANDROID_ID,
 * http.agent, WebView UA, native/system properties and the advertising ID (as returned by Play services).
 * Plain Java, no libraries; reads only; nothing leaves the phone except through "Copy all".
 */
public class ProbeActivity extends Activity {
    private LinearLayout list;
    private final List<String[]> rows = new ArrayList<>();
    private volatile String adId = "…";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(getColor(R.color.bg));
        sv.setFitsSystemWindows(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(16);
        root.setPadding(p, p, p, p * 2);
        sv.addView(root);

        TextView title = new TextView(this);
        title.setText(getString(R.string.app_name) + " · " + getPackageName());
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(getColor(R.color.fg));
        root.addView(title);
        TextView intro = new TextView(this);
        intro.setText(R.string.intro);
        intro.setTextColor(getColor(R.color.muted));
        intro.setPadding(0, dp(6), 0, dp(12));
        root.addView(intro);

        LinearLayout buttons = new LinearLayout(this);
        Button copy = new Button(this);
        copy.setText(R.string.copy);
        copy.setOnClickListener(v -> copyAll());
        Button refresh = new Button(this);
        refresh.setText(R.string.refresh);
        refresh.setOnClickListener(v -> fill());
        buttons.addView(copy);
        buttons.addView(refresh);
        root.addView(buttons);

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        root.addView(list);
        setContentView(sv);
        fill();
        queryAdId();
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private void fill() {
        rows.clear();
        add("Package / targetSdk", getPackageName() + " / " + getApplicationInfo().targetSdkVersion);
        add("Mi Cloner profile", stubStatus());
        add("Build.MANUFACTURER", Build.MANUFACTURER);
        add("Build.BRAND", Build.BRAND);
        add("Build.MODEL", Build.MODEL);
        add("Build.DEVICE", Build.DEVICE);
        add("Build.PRODUCT", Build.PRODUCT);
        add("Build.BOARD", Build.BOARD);
        add("Build.HARDWARE", Build.HARDWARE);
        add("Build.FINGERPRINT", Build.FINGERPRINT);
        add("Build.ID / VERSION", Build.ID + " / Android " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ")");
        add("ANDROID_ID", safe(() -> Settings.Secure.getString(getContentResolver(), Settings.Secure.ANDROID_ID)));
        add("System http.agent", safe(() -> System.getProperty("http.agent")));
        add("WebView user agent", safe(() -> WebSettings.getDefaultUserAgent(this)));
        add("SystemProperties ro.product.model", safe(() -> sysprop("ro.product.model")));
        add("getprop ro.product.model (native)", safe(() -> getprop("ro.product.model")));
        add("getprop ro.product.manufacturer", safe(() -> getprop("ro.product.manufacturer")));
        add("AD_ID permission declared", safe(this::adIdDeclared));
        add("Advertising ID (Play services)", adId);
        add("Build.getSerial()", safe(() -> Build.getSerial()));
        render();
    }

    interface S { String get() throws Throwable; }

    private static String safe(S s) {
        try { String v = s.get(); return v == null ? "(null)" : v; } catch (Throwable t) { return "⚠ " + t.getClass().getSimpleName() + (t.getMessage() == null ? "" : ": " + t.getMessage()); }
    }

    private void add(String k, String v) { rows.add(new String[] { k, v }); }

    private void render() {
        list.removeAllViews();
        for (String[] r : rows) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(getColor(R.color.card));
            bg.setCornerRadius(dp(16));
            card.setBackground(bg);
            card.setPadding(dp(14), dp(10), dp(14), dp(10));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(8);
            TextView k = new TextView(this);
            k.setText(r[0]);
            k.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            k.setTextColor(getColor(R.color.muted));
            TextView v = new TextView(this);
            v.setText(r[1]);
            v.setTypeface(Typeface.MONOSPACE);
            v.setTextColor(getColor(R.color.fg));
            v.setTextIsSelectable(true);
            v.setTextDirection(View.TEXT_DIRECTION_LTR);
            v.setGravity(Gravity.START);
            card.addView(k);
            card.addView(v);
            list.addView(card, lp);
        }
    }

    private String stubStatus() {
        try {
            Class<?> c = Class.forName("com.milad.micloner.stub.IdentityApplier", false, getClassLoader());
            return String.valueOf(c.getField("status").get(null));
        } catch (Throwable t) {
            return "not a Mi Cloner clone (or built without the helper)";
        }
    }

    private String adIdDeclared() throws Exception {
        PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), PackageManager.GET_PERMISSIONS);
        if (pi.requestedPermissions != null) for (String s : pi.requestedPermissions) if ("com.google.android.gms.permission.AD_ID".equals(s)) return "yes";
        return "no (removed)";
    }

    private static String sysprop(String k) throws Exception {
        Class<?> c = Class.forName("android.os.SystemProperties");
        return (String) c.getMethod("get", String.class).invoke(null, k);
    }

    private static String getprop(String k) throws Exception {
        Process pr = Runtime.getRuntime().exec(new String[] { "getprop", k });
        try (BufferedReader r = new BufferedReader(new InputStreamReader(pr.getInputStream()))) {
            String line = r.readLine();
            pr.waitFor();
            return line == null ? "" : line;
        }
    }

    /** Same binder call the Play services ads-identifier library makes. */
    private void queryAdId() {
        Intent i = new Intent("com.google.android.gms.ads.identifier.service.START").setPackage("com.google.android.gms");
        final Handler main = new Handler(Looper.getMainLooper());
        ServiceConnection conn = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName n, final IBinder binder) {
                new Thread(() -> {
                    String v;
                    Parcel data = Parcel.obtain(), reply = Parcel.obtain();
                    try {
                        data.writeInterfaceToken("com.google.android.gms.ads.identifier.internal.IAdvertisingIdService");
                        binder.transact(1, data, reply, 0);
                        reply.readException();
                        v = reply.readString();
                    } catch (Throwable t) { v = "⚠ " + t.getClass().getSimpleName(); }
                    finally { data.recycle(); reply.recycle(); }
                    final String res = v;
                    main.post(() -> { adId = res; try { unbindService(this); } catch (Throwable ignored) { } fill(); });
                }).start();
            }
            @Override public void onServiceDisconnected(ComponentName n) { }
        };
        boolean ok;
        try { ok = bindService(i, conn, Context.BIND_AUTO_CREATE); } catch (Throwable t) { ok = false; }
        if (!ok) { adId = "Play services not available"; fill(); }
    }

    private void copyAll() {
        StringBuilder sb = new StringBuilder();
        for (String[] r : rows) sb.append(r[0]).append(": ").append(r[1]).append('\n');
        ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("ID probe", sb.toString()));
        Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show();
    }
}
