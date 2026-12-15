package com.mubeennews.iran;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.UiModeManager;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Insets;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private WebView web;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newFixedThreadPool(6);
    private boolean tv = false;

    static final String CHANNEL_ID = "mbn_news2";
    static final int REQ_NOTIF = 991;
    private NotificationManager nManager;
    private String pendingTitle;
    private String pendingBody;

    static boolean isTv(Context c) {
        try {
            UiModeManager m = (UiModeManager) c.getSystemService(Context.UI_MODE_SERVICE);
            if (m != null && m.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION) return true;
            PackageManager pm = c.getSystemService(PackageManager.class);
            return pm.hasSystemFeature("android.software.leanback")
                    || !pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN);
        } catch (Exception e) {
            return false;
        }
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        tv = isTv(this);
        setRequestedOrientation(tv ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                   : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        web = new WebView(this);
        web.setFocusable(true);
        web.setFocusableInTouchMode(true);
        web.setBackgroundColor(Color.parseColor("#0B0B0B"));
        web.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                applySystemInsets(insets);
                return insets;
            }
        });
        setContentView(web);
        web.requestApplyInsets();

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setTextZoom(100);
        if (Build.VERSION.SDK_INT >= 21) {
            s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        }

        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                pushInsetVars();
            }
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                if (url.startsWith("file:")) return false;
                openExternalUrl(url);
                return true;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return shouldOverrideUrlLoading(view, request.getUrl().toString());
            }
        });
        web.addJavascriptInterface(new Bridge(), "Android");
        web.loadUrl("file:///android_asset/index.html" + (tv ? "?tv=1" : ""));
        web.requestFocus();

    }

    // ---------- system bars ----------
    private int insTop = -1;
    private int insBottom = -1;
    private int insLeft = -1;

    private void applySystemInsets(WindowInsets insets) {
        if (web == null || insets == null) return;
        int t, b, l;
        if (Build.VERSION.SDK_INT >= 30) {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            t = bars.top; b = bars.bottom; l = bars.left;
        } else {
            t = insets.getSystemWindowInsetTop();
            b = insets.getSystemWindowInsetBottom();
            l = insets.getSystemWindowInsetLeft();
        }
        // WindowInsets تأتي بالبكسل الفيزيائي، بينما px في CSS يساوي dp، فنحوّلها
        float dens = getResources().getDisplayMetrics().density;
        if (dens <= 0f) dens = 1f;
        insTop = Math.round(t / dens);
        insBottom = Math.round(b / dens);
        insLeft = Math.round(l / dens);
        pushInsetVars();
    }

    // تمرير مقاسات شريط الحالة وأزرار النظام الى الصفحة عبر متغيرات CSS
    private void pushInsetVars() {
        if (web == null || insTop < 0) return;
        String q = String.valueOf((char) 34);
        String js = "(function(){var d=document.documentElement;if(!d)return;"
                + "d.style.setProperty('--sat'," + q + insTop + "px" + q + ");"
                + "d.style.setProperty('--sab'," + q + insBottom + "px" + q + ");"
                + "d.style.setProperty('--sal'," + q + insLeft + "px" + q + ");})();";
        try { web.evaluateJavascript(js, null); } catch (Throwable ignored) { }
    }
    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.onBack ? window.onBack() : false", new ValueCallback<String>() {
            @Override
            public void onReceiveValue(String value) {
                if (!"true".equals(value)) MainActivity.super.onBackPressed();
            }
        });
    }

    @Override
    protected void onDestroy() {
        pool.shutdownNow();
        if (web != null) web.destroy();
        super.onDestroy();
    }

    // الجهات الوحيدة التي يحق للتطبيق جلب البيانات منها
    static final String[] ALLOWED_HOSTS = {
            "mubeennews.com", "qatifiyoon.com", "45.89.237.183", "t.me",
            "telewebion.ir", "mehrnews.com", "irna.ir", "tasnimnews.ir",
            "isna.ir", "mashreghnews.ir"
    };

    // السيرفر الإيراني وحده يعمل بلا شهادة، وبقية المواقع إلزامياً HTTPS
    static final String[] HTTP_HOSTS = { "45.89.237.183" };

    static boolean isAllowed(String address) {
        try {
            URL u = new URL(address);
            String p = u.getProtocol();
            if (!"https".equals(p) && !"http".equals(p)) return false;
            String h = u.getHost().toLowerCase();
            boolean hostOk = false;
            for (String a : ALLOWED_HOSTS) {
                if (h.equals(a) || h.endsWith("." + a)) { hostOk = true; break; }
            }
            if (!hostOk) return false;
            if ("http".equals(p)) {
                boolean ok = false;
                for (String a : HTTP_HOSTS) {
                    if (h.equals(a)) { ok = true; break; }
                }
                if (!ok) return false;
            }
            return true;
        } catch (Exception ignored) { }
        return false;
    }

    private void openExternalUrl(String url) {
        if (url == null || !(url.startsWith("https://") || url.startsWith("http://"))) return;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception ignored) { }
    }

    private void callback(final String id, final boolean ok, final String payload) {
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (web == null) return;
                String js = "window.__nativeCb && window.__nativeCb("
                        + JSONObject.quote(id == null ? "" : id) + ","
                        + (ok ? "true" : "false") + ","
                        + JSONObject.quote(payload == null ? "" : payload) + ")";
                web.evaluateJavascript(js, null);
            }
        });
    }

    static byte[] httpGet(String address) throws Exception {
        String current = address;
        for (int hop = 0; hop < 6; hop++) {
            if (!isAllowed(current)) throw new Exception("blocked host");
            HttpURLConnection c = (HttpURLConnection) new URL(current).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36 MubeenNews/1.0");
            c.setRequestProperty("Accept", "*/*");
            int code = c.getResponseCode();
            if (code >= 300 && code < 400) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null) throw new Exception("redirect without location");
                current = new URL(new URL(current), loc).toString();
                continue;
            }
            if (code != 200) {
                c.disconnect();
                throw new Exception("HTTP " + code);
            }
            InputStream in = c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > 8 * 1024 * 1024) break;
            }
            in.close();
            c.disconnect();
            return out.toByteArray();
        }
        throw new Exception("too many redirects");
    }

    // ---------- التنبيهات الأصلية (WebView لا يدعم Notification API) ----------
    private NotificationManager getManager() {
        if (nManager == null) nManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        return nManager;
    }

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager m = getManager();
        if (m.getNotificationChannel(CHANNEL_ID) != null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "التنبيهات", NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("تنبيهات الأخبار العاجلة");
        ch.enableVibration(true);
            ch.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                    new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build());
            m.createNotificationChannel(ch);
    }

    private boolean canPost() {
        if (Build.VERSION.SDK_INT < 33) return true;
        try {
            return checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    private void postNow(String title, String body) {
        try {
            ensureChannel();
            Notification.Builder b;
            if (Build.VERSION.SDK_INT >= 26) b = new Notification.Builder(this, CHANNEL_ID);
            else b = new Notification.Builder(this);
            b.setContentTitle(title == null || title.length() == 0 ? "مبين نيوز" : title);
            b.setContentText(body == null ? "" : body);
            b.setSmallIcon(R.drawable.ic_flame_fg);
            b.setAutoCancel(true);
            b.setWhen(System.currentTimeMillis());
            getManager().notify((int) (System.currentTimeMillis() & 0x7fffffff), b.build());
        } catch (Throwable ignored) { }
    }

    private void postOrAsk(String title, String body) {
        if (canPost()) { postNow(title, body); return; }
        if (Build.VERSION.SDK_INT < 23) { postNow(title, body); return; }
        pendingTitle = title;
        pendingBody = body;
        try {
            requestPermissions(new String[] { Manifest.permission.POST_NOTIFICATIONS }, REQ_NOTIF);
        } catch (Throwable ignored) { }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_NOTIF) {
            String t = pendingTitle;
            String b = pendingBody;
            pendingTitle = null;
            pendingBody = null;
            if (t != null && canPost()) postNow(t, b);
        }
    }

    public class Bridge {

        @JavascriptInterface
        public void fetch(final String id, final String url) {
            pool.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        byte[] data = httpGet(url);
                        callback(id, true, Base64.encodeToString(data, Base64.NO_WRAP));
                    } catch (Throwable e) {
                        String msg = String.valueOf(e.getMessage());
                        callback(id, false, Base64.encodeToString(msg.getBytes(), Base64.NO_WRAP));
                    }
                }
            });
        }

        @JavascriptInterface
        public void play(String url, String title, boolean audio) {
            Intent i = new Intent(MainActivity.this, PlayerActivity.class);
            i.putExtra("url", url);
            i.putExtra("title", title);
            i.putExtra("audio", audio);
            startActivity(i);
        }

        @JavascriptInterface
        public boolean isTv() {
            return tv;
        }

        @JavascriptInterface
        public void openExternal(String url) {
            openExternalUrl(url);
        }

        @JavascriptInterface
        public void share(String text) {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TEXT, text);
            try {
                startActivity(Intent.createChooser(i, "مشاركة"));
            } catch (Exception ignored) { }
        }

        @JavascriptInterface
        public boolean isOnline() {
            try {
                ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
                NetworkInfo ni = cm.getActiveNetworkInfo();
                return ni != null && ni.isConnected();
            } catch (Exception e) {
                return true;
            }
        }

        @JavascriptInterface
        public void notify(final String title, final String body) {
            ui.post(new Runnable() {
                @Override
                public void run() {
                    postOrAsk(title, body);
                }
            });
        }

        @JavascriptInterface
        public void requestNotifyPermission() {
            ui.post(new Runnable() {
                @Override
                public void run() {
                    if (Build.VERSION.SDK_INT < 33) return;
                    if (!canPost()) {
                        try {
                            requestPermissions(new String[] { Manifest.permission.POST_NOTIFICATIONS }, REQ_NOTIF);
                        } catch (Throwable ignored) { }
                    }
                }
            });
        }

        @JavascriptInterface
        public boolean notifAllowed() {
            return canPost();
        }
    }
}
