package com.gravi.gold;

import android.app.Activity;
import android.app.DownloadManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.pm.PackageManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import android.view.WindowManager;
import androidx.core.content.FileProvider;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

public class MainActivity extends Activity {
    // Releases are read from this (public) GitHub repository.
    static final String REPO = "basemmbgai-beep/gold-prices";

    private WebView web;
    private String apkUrl, newName;
    private long dlId = -1;
    private final Handler h = new Handler(Looper.getMainLooper());

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        web.setBackgroundColor(0xFF0B1020);
        web.addJavascriptInterface(new Bridge(), "Android");
        web.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView v, String u) { checkUpdate(); }
        });
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        schedule();
    }

    private void notifyUpdate(String name) {
        SharedPreferences sp = getSharedPreferences("gold", MODE_PRIVATE);
        if (name.equals(sp.getString("notified", ""))) return;   // one notification per version
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) return;
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(new NotificationChannel("updates", "التحديثات", NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent pi = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder nb = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, "updates") : new Notification.Builder(this);
        nb.setSmallIcon(android.R.drawable.stat_sys_download_done).setContentTitle("أسعار الذهب")
          .setContentText("يتوفر تحديث جديد " + name + " – افتح التطبيق واضغط تحديث").setContentIntent(pi).setAutoCancel(true);
        nm.notify(1, nb.build());
        sp.edit().putString("notified", name).apply();
    }

    private int intervalSec() { return getSharedPreferences("gold", MODE_PRIVATE).getInt("interval", 60); }
    private final Runnable tick = new Runnable() { public void run() { checkUpdate(); h.postDelayed(this, intervalSec() * 1000L); } };
    private void schedule() { h.removeCallbacks(tick); h.postDelayed(tick, intervalSec() * 1000L); }

    class Bridge {
        @JavascriptInterface public String version() {
            try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return ""; }
        }
        @JavascriptInterface public int getInterval() { return intervalSec(); }
        @JavascriptInterface public void setInterval(int sec) {
            final int v = Math.max(30, Math.min(3600, sec));
            getSharedPreferences("gold", MODE_PRIVATE).edit().putInt("interval", v).apply();
            runOnUiThread(new Runnable() { public void run() { schedule(); } });
        }
        @JavascriptInterface public void update() { runOnUiThread(new Runnable() { public void run() { startUpdate(); } }); }
    }

    private int currentCode() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode; } catch (Exception e) { return 0; }
    }

    private void checkUpdate() {
        new Thread(new Runnable() { public void run() {
            try {
                // /releases/latest redirects to /releases/tag/vN : no API rate limit.
                HttpURLConnection c = (HttpURLConnection) new URL("https://github.com/" + REPO + "/releases/latest").openConnection();
                c.setInstanceFollowRedirects(false);
                c.setRequestProperty("User-Agent", "gold-prices-app");
                c.setConnectTimeout(10000); c.setReadTimeout(10000);
                String loc = c.getHeaderField("Location");
                if (loc == null) return;
                int code = Integer.parseInt(loc.substring(loc.lastIndexOf('/') + 1).replaceAll("\\D", ""));
                if (code > currentCode()) {
                    apkUrl = "https://github.com/" + REPO + "/releases/latest/download/gold-prices.apk";
                    newName = String.format(java.util.Locale.US, "1.%02d", code - 4);
                    runOnUiThread(new Runnable() { public void run() {
                        notifyUpdate(newName);
                        web.evaluateJavascript("window.goldUpdate && window.goldUpdate(" + JSONObject.quote(newName) + ")", null);
                    } });
                }
            } catch (Exception ignored) { }
        } }).start();
    }

    private void startUpdate() {
        if (apkUrl == null) return;
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(this, "فعّل «السماح بالتثبيت من هذا المصدر» ثم اضغط تحديث مرة أخرى", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
            return;
        }
        File f = new File(getExternalFilesDir(null), "update.apk");
        if (f.exists()) f.delete();
        DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
        DownloadManager.Request rq = new DownloadManager.Request(Uri.parse(apkUrl))
            .setTitle("تحديث أسعار الذهب")
            .setDestinationInExternalFilesDir(this, null, "update.apk")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
        dlId = dm.enqueue(rq);
        BroadcastReceiver done = new BroadcastReceiver() {
            @Override public void onReceive(Context ctx, Intent i) {
                if (i.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1) != dlId) return;
                try { unregisterReceiver(this); } catch (Exception ignored) { }
                File apk = new File(getExternalFilesDir(null), "update.apk");
                Uri u = FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".fileprovider", apk);
                Intent in = new Intent(Intent.ACTION_VIEW).setDataAndType(u, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(in);
            }
        };
        IntentFilter fl = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(done, fl, Context.RECEIVER_EXPORTED); else registerReceiver(done, fl);
        Toast.makeText(this, "جارٍ تنزيل التحديث…", Toast.LENGTH_SHORT).show();
    }

    @Override public void onBackPressed() { if (web.canGoBack()) web.goBack(); else super.onBackPressed(); }
    @Override protected void onResume() { super.onResume(); web.onResume(); }
    @Override protected void onPause() { web.onPause(); super.onPause(); }
}
