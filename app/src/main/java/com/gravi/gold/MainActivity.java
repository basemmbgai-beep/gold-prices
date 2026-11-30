package com.gravi.gold;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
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
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

public class MainActivity extends Activity {
    // Releases are read from this (public) GitHub repository.
    static final String REPO = "basemmbgai-beep/gold-prices";
    static final long CHECK_EVERY_MS = 30 * 60 * 1000L;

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
        h.postDelayed(new Runnable() { public void run() { checkUpdate(); h.postDelayed(this, CHECK_EVERY_MS); } }, CHECK_EVERY_MS);
    }

    class Bridge {
        @JavascriptInterface public String version() {
            try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return ""; }
        }
        @JavascriptInterface public void update() { runOnUiThread(new Runnable() { public void run() { startUpdate(); } }); }
    }

    private int currentCode() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode; } catch (Exception e) { return 0; }
    }

    private void checkUpdate() {
        new Thread(new Runnable() { public void run() {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL("https://api.github.com/repos/" + REPO + "/releases/latest").openConnection();
                c.setRequestProperty("User-Agent", "gold-prices-app");
                c.setRequestProperty("Accept", "application/vnd.github+json");
                c.setConnectTimeout(10000); c.setReadTimeout(10000);
                if (c.getResponseCode() != 200) return;
                StringBuilder sb = new StringBuilder(); String line;
                BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream()));
                while ((line = r.readLine()) != null) sb.append(line);
                JSONObject j = new JSONObject(sb.toString());
                int code = Integer.parseInt(j.getString("tag_name").replaceAll("\\D", ""));
                JSONArray assets = j.getJSONArray("assets"); String url = null;
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.getJSONObject(i);
                    if (a.getString("name").endsWith(".apk")) { url = a.getString("browser_download_url"); break; }
                }
                if (url != null && code > currentCode()) {
                    apkUrl = url; newName = j.optString("name", "v" + code);
                    runOnUiThread(new Runnable() { public void run() {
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
