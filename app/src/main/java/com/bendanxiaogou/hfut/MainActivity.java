package com.bendanxiaogou.hfut;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Base64;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

/**
 * 工大助手 — 合工大校园助手（只读版）
 */
public class MainActivity extends Activity {

    private static final String BASE = "file:///android_asset/index.html";
    private static final String JWC  = "http://jxglstu.hfut.edu.cn/eams5-student";
    private static final String CAS  = "https://cas.hfut.edu.cn";
    private static final String ONE  = "https://one.hfut.edu.cn";
    private static final int BUNDLED_WEB_CODE = 24;
    private static final String BUNDLED_WEB_VERSION = "1.9.3.24";
    private static final int REQ_CODE_CALENDAR = 2041;
    private static final int MAX_HTTP_BODY_BYTES = 4 * 1024 * 1024;
    private static final long OTA_WATCHDOG_TIMEOUT_MS = 10000L;
    private static final String[] MANIFEST_URLS = {
            "https://gh-proxy.org/https://raw.githubusercontent.com/bendanxiaogou520/hfut-assistant-updates/main/version.json",
            "https://gh-proxy.com/https://raw.githubusercontent.com/bendanxiaogou520/hfut-assistant-updates/main/version.json",
            "https://fastly.jsdelivr.net/gh/bendanxiaogou520/hfut-assistant-updates@main/version.json",
            "https://jsd.onmicrosoft.cn/gh/bendanxiaogou520/hfut-assistant-updates@main/version.json",
            "https://raw.githubusercontent.com/bendanxiaogou520/hfut-assistant-updates/main/version.json"
    };

    private static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/118.0.0.0 Safari/537.36 Edg/118.0.2088.17";

    private static final Pattern EXEC_PATTERN_1 = Pattern.compile(
            "name=[\"']execution[\"'][^>]*value=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern EXEC_PATTERN_2 = Pattern.compile(
            "value=[\"']([^\"']+)[\"'][^>]*name=[\"']execution[\"']", Pattern.CASE_INSENSITIVE);

    private WebView web;
    private final ExecutorService pool = Executors.newFixedThreadPool(8);
    private final ExecutorService bgPool = Executors.newFixedThreadPool(3);
    private final ExecutorService racePool = Executors.newCachedThreadPool();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private SharedPreferences sp;
    private SharedPreferences spV2;
    private Runnable otaWatchdog;
    private volatile boolean usingOtaWeb = false;
    private volatile boolean otaReadyMarked = false;
    private volatile boolean pageLoaded = false;
    private String pendingInstallApkPath = null;
    private String pendingTargetTab = null;
    private final Object calPermLock = new Object();
    private String pendingCalAction = null;
    private String pendingCalEventsJson = null;
    private String pendingCalCallbackId = null;
    private final AtomicBoolean webUpdateInFlight = new AtomicBoolean(false);
    private final AtomicBoolean apkDownloadInFlight = new AtomicBoolean(false);

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);

        Intent initIntent = getIntent();
        if (initIntent != null) {
            String tab = initIntent.getStringExtra("target_tab");
            if (tab != null && !tab.isEmpty()) {
                pendingTargetTab = tab;
            }
        }

        sp = getSharedPreferences("hfut", MODE_PRIVATE);
        spV2 = getSharedPreferences("hfut_v2", MODE_PRIVATE);

        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            w.setStatusBarColor(Color.TRANSPARENT);
            w.setNavigationBarColor(Color.TRANSPARENT);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            w.setDecorFitsSystemWindows(false);
        }

        boolean isDebuggable = (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        WebView.setWebContentsDebuggingEnabled(isDebuggable);

        web = new WebView(this);
        applySystemBars();
        setContentView(web);

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, true);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowFileAccessFromFileURLs(true);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setAllowContentAccess(false);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        s.setUserAgentString(UA);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            s.setAlgorithmicDarkeningAllowed(false);
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            s.setForceDark(WebSettings.FORCE_DARK_OFF);
        }

        web.setLongClickable(false);
        web.setOnLongClickListener(v -> true);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setVerticalScrollBarEnabled(false);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                String u = req.getUrl().toString();
                String otaPrefix = Uri.fromFile(getOtaDir()).toString();
                return !u.startsWith("file:///android_asset/") && !u.startsWith(otaPrefix);
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                pageLoaded = true;
                CookieManager.getInstance().flush();
                dispatchPendingTargetTab();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                super.onReceivedError(view, request, error);
                if (request != null && request.isForMainFrame() && usingOtaWeb) {
                    rollbackOtaToBundled();
                }
            }

            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                if (usingOtaWeb) {
                    cancelOtaWatchdog();
                    clearOtaStateFiles();
                    usingOtaWeb = false;
                }
                return false;
            }
        });

        web.addJavascriptInterface(new Bridge(this), "Native");
        web.loadUrl(resolveStartUrl());
    }

    private void dispatchPendingTargetTab() {
        final String tab = pendingTargetTab;
        if (tab == null || tab.isEmpty() || web == null) return;
        pendingTargetTab = null;
        web.evaluateJavascript(
                "if(typeof window.__openTab==='function')window.__openTab(" + JSONObject.quote(tab) + ");",
                null
        );
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null) {
            final String tab = intent.getStringExtra("target_tab");
            if (tab != null && !tab.isEmpty()) {
                runOnUiThread(() -> {
                    if (web != null && pageLoaded) {
                        web.evaluateJavascript(
                                "if(typeof window.__openTab==='function')window.__openTab(" + JSONObject.quote(tab) + ");",
                                null
                        );
                    } else {
                        pendingTargetTab = tab;
                    }
                });
            }
        }
    }

    private boolean hasCalendarPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true;
        return checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED;
    }

    private void executeCalendarAction(final String action, final String eventsJson, final String callbackId) {
        if (!hasCalendarPermission()) {
            synchronized (calPermLock) {
                if (pendingCalCallbackId != null) {
                    callBack(callbackId, 200, errorJson("请先完成当前权限弹窗", null));
                    return;
                }
                pendingCalAction = action;
                pendingCalEventsJson = eventsJson;
                pendingCalCallbackId = callbackId;
            }
            runOnUiThread(() -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    requestPermissions(new String[]{
                            Manifest.permission.READ_CALENDAR,
                            Manifest.permission.WRITE_CALENDAR
                    }, REQ_CODE_CALENDAR);
                }
            });
            return;
        }
        bgPool.execute(() -> {
            try {
                if ("import".equals(action)) {
                    JSONObject res = CalendarSyncHelper.importEvents(this, eventsJson);
                    callBack(callbackId, 200, res.toString());
                } else if ("clear".equals(action)) {
                    int deleted = CalendarSyncHelper.clearEventsByTag(this, CalendarSyncHelper.TAG_BASE);
                    JSONObject res = new JSONObject();
                    res.put("ok", true);
                    res.put("deleted", deleted);
                    callBack(callbackId, 200, res.toString());
                }
            } catch (Exception e) {
                callBack(callbackId, 200, errorJson(e.getMessage(), null));
            }
        });
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_CODE_CALENDAR) {
            final String action;
            final String eventsJson;
            final String cbId;
            synchronized (calPermLock) {
                if (pendingCalCallbackId == null) return;
                action = pendingCalAction;
                eventsJson = pendingCalEventsJson;
                cbId = pendingCalCallbackId;
                pendingCalAction = null;
                pendingCalEventsJson = null;
                pendingCalCallbackId = null;
            }
            boolean granted = grantResults != null && grantResults.length > 0;
            if (granted) {
                for (int r : grantResults) {
                    if (r != PackageManager.PERMISSION_GRANTED) {
                        granted = false;
                        break;
                    }
                }
            }
            if (granted && hasCalendarPermission()) {
                executeCalendarAction(action, eventsJson, cbId);
            } else {
                callBack(cbId, 200, errorJson("未授予日历权限，请在手机系统设置中允许访问日历", null));
            }
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        // 切到后台时暂停 OTA 看门狗，防止低端机或用户切后台期间误杀完好的热更新包
        if (usingOtaWeb && !otaReadyMarked) {
            cancelOtaWatchdog();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (usingOtaWeb && !otaReadyMarked && otaWatchdog == null) {
            scheduleOtaWatchdog();
        }
        if (pendingInstallApkPath != null) {
            boolean canInstall = Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                    || getPackageManager().canRequestPackageInstalls();
            if (canInstall) {
                File f = new File(pendingInstallApkPath);
                pendingInstallApkPath = null;
                if (f.exists()) {
                    triggerApkInstall(f);
                }
            }
        }
    }

    private File getOtaDir() {
        File dir = new File(getFilesDir(), "web_ota");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    private int getCurrentApkCode() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                return (int) pi.getLongVersionCode();
            }
            return pi.versionCode;
        } catch (Exception e) {
            return 10;
        }
    }

    private String getCurrentApkVersion() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "1.7.0";
        }
    }

    private void ensureBadgeInOtaDir(File otaDir) {
        File badge = new File(otaDir, "hfut_badge.svg");
        if (badge.exists() && badge.length() > 100) return;
        try (InputStream is = getAssets().open("hfut_badge.svg");
             FileOutputStream fos = new FileOutputStream(badge)) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) {
                fos.write(buf, 0, n);
            }
            fos.flush();
        } catch (Exception ignored) {
        }
    }

    private void clearOtaStateFiles() {
        try {
            File otaIndex = new File(getOtaDir(), "index.html");
            if (otaIndex.exists()) otaIndex.delete();
            File tmp = new File(getOtaDir(), "index.html.tmp");
            if (tmp.exists()) tmp.delete();
        } catch (Exception ignored) {
        }
        if (spV2 != null) {
            spV2.edit()
                    .remove("ota_web_code")
                    .remove("ota_web_version")
                    .remove("ota_for_apk_code")
                    .remove("ota_boot_fails")
                    .apply();
        }
    }

    private void cancelOtaWatchdog() {
        if (otaWatchdog != null) {
            mainHandler.removeCallbacks(otaWatchdog);
            otaWatchdog = null;
        }
    }

    private void rollbackOtaToBundled() {
        cancelOtaWatchdog();
        clearOtaStateFiles();
        usingOtaWeb = false;
        otaReadyMarked = false;
        if (web != null) {
            pageLoaded = false;
            web.loadUrl(BASE);
        }
    }

    private void scheduleOtaWatchdog() {
        cancelOtaWatchdog();
        otaWatchdog = () -> {
            if (usingOtaWeb && !otaReadyMarked && web != null) {
                rollbackOtaToBundled();
            }
        };
        mainHandler.postDelayed(otaWatchdog, OTA_WATCHDOG_TIMEOUT_MS);
    }

    private String resolveStartUrl() {
        cancelOtaWatchdog();
        pageLoaded = false;
        otaReadyMarked = false;
        int apkCode = getCurrentApkCode();
        int forApk = spV2.getInt("ota_for_apk_code", 0);
        if (forApk > 0 && forApk < apkCode) {
            clearOtaStateFiles();
        }
        File otaDir = getOtaDir();
        File otaIndex = new File(otaDir, "index.html");
        int otaWebCode = spV2.getInt("ota_web_code", 0);
        int bootFails = spV2.getInt("ota_boot_fails", 0);
        if (otaIndex.exists() && otaIndex.length() > 1024
                && spV2.getInt("ota_for_apk_code", 0) == apkCode
                && otaWebCode > BUNDLED_WEB_CODE
                && bootFails < 2) {
            ensureBadgeInOtaDir(otaDir);
            spV2.edit().putInt("ota_boot_fails", bootFails + 1).apply();
            usingOtaWeb = true;
            scheduleOtaWatchdog();
            return Uri.fromFile(otaIndex).toString();
        }
        if (bootFails >= 2) {
            clearOtaStateFiles();
        }
        usingOtaWeb = false;
        return BASE;
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applySystemBars();
    }

    /** 根据用户保存的主题模式（默认浅色，不跟随系统）设置窗口背景与状态栏/导航栏图标对比度 */
    private void applySystemBars() {
        boolean isNight = "dark".equals(spV2 != null ? spV2.getString("theme_mode", "light") : "light");
        int bgColor = isNight ? Color.parseColor("#000000") : Color.parseColor("#F2F2F7");

        Window w = getWindow();
        w.getDecorView().setBackgroundColor(bgColor);
        if (web != null) {
            web.setBackgroundColor(bgColor);
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController wic = w.getInsetsController();
            if (wic != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                wic.setSystemBarsAppearance(isNight ? 0 : mask, mask);
            }
        } else {
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
            if (!isNight) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                }
            }
            w.getDecorView().setSystemUiVisibility(flags);
        }
    }

    /* ======================= JS 桥 ======================= */

    public static class Bridge {
        private final MainActivity act;

        Bridge(MainActivity a) {
            this.act = a;
        }

        @JavascriptInterface
        public void fetch(final String url, final String callbackId) {
            act.pool.execute(() -> {
                Result r = act.httpRequest(url, "GET", null, null);
                act.callBack(callbackId, r.code, r.body);
            });
        }

        @JavascriptInterface
        public void fetchWithHeader(final String url, final String headerJson, final String callbackId) {
            act.pool.execute(() -> {
                Result r = act.httpRequest(url, "GET", null, headerJson);
                act.callBack(callbackId, r.code, r.body);
            });
        }

        @JavascriptInterface
        public void postForm(final String url, final String body, final String headerJson, final String callbackId) {
            act.pool.execute(() -> {
                Result r = act.httpRequest(url, "POST", body, headerJson);
                act.callBack(callbackId, r.code, r.body);
            });
        }

        @JavascriptInterface
        public void postJson(final String url, final String jsonBody, final String headerJson, final String callbackId) {
            act.pool.execute(() -> {
                String merged = ensureJsonContentType(headerJson);
                Result r = act.httpRequest(url, "POST", jsonBody, merged);
                act.callBack(callbackId, r.code, r.body);
            });
        }

        private boolean followTicketAndVerifyJwc(String baseUrl, String ticketLoc, StringBuilder log) {
            String curUrl = resolveUrl(baseUrl, ticketLoc);
            for (int hop = 0; hop < 6 && curUrl != null; hop++) {
                if (curUrl.contains("cas.hfut.edu.cn") || curUrl.contains("/cas/login")) {
                    log.append("backToCas ");
                    return false;
                }
                Result rHop = act.httpRequest(curUrl, "GET", null, null);
                log.append("h").append(hop).append("=").append(rHop.code).append(' ');
                String nextLoc = extractLocation(rHop.body);
                if (nextLoc != null && !nextLoc.isEmpty()) {
                    curUrl = resolveUrl(curUrl, nextLoc);
                } else {
                    curUrl = null;
                }
            }

            String jwcCheckUrl = JWC + "/for-std/course-table";
            String ck = act.cookieFor(jwcCheckUrl);
            if (ck == null || ck.isEmpty()) {
                Result rJwc = act.httpRequest(jwcCheckUrl, "GET", null, null);
                log.append("jwc=").append(rJwc.code).append(' ');
                String next = extractLocation(rJwc.body);
                for (int hop = 0; hop < 3 && next != null; hop++) {
                    if (next.contains("cas.hfut.edu.cn") || next.contains("/cas/login") || next.endsWith("/login")) {
                        break;
                    }
                    String nextUrl = resolveUrl(jwcCheckUrl, next);
                    Result r2 = act.httpRequest(nextUrl, "GET", null, null);
                    log.append("j").append(hop).append("=").append(r2.code).append(' ');
                    next = extractLocation(r2.body);
                }
                ck = act.cookieFor(jwcCheckUrl);
            }

            if (ck == null || ck.isEmpty()) {
                return false;
            }
            CookieManager.getInstance().flush();
            return true;
        }

        private void doCasInit(final boolean forceRenew, final String callbackId) {
            act.pool.execute(() -> {
                StringBuilder log = new StringBuilder();
                try {
                    String svc = JWC + "/neusoft-sso/login";
                    String curUrl = CAS + "/cas/login?" + (forceRenew ? "renew=true&" : "") + "service=" + urlEnc(svc);
                    Result r1 = null;
                    boolean clearedCasOnce = false;

                    for (int hop = 0; hop < 4; hop++) {
                        r1 = act.httpRequest(curUrl, "GET", null, null);
                        log.append("c").append(hop).append("=").append(r1.code).append(' ');
                        if (r1.code == 301 || r1.code == 302 || r1.code == 303 || r1.code == 307) {
                            String loc = extractLocation(r1.body);
                            if (loc != null && loc.contains("ticket=")) {
                                if (!forceRenew) {
                                    if (followTicketAndVerifyJwc(curUrl, loc, log)) {
                                        JSONObject out = new JSONObject();
                                        out.put("ok", true);
                                        out.put("alreadyLoggedIn", true);
                                        out.put("log", log.toString().trim());
                                        act.callBack(callbackId, 200, out.toString());
                                        return;
                                    }
                                    break;
                                } else if (!clearedCasOnce) {
                                    clearedCasOnce = true;
                                    CookieManager cm = CookieManager.getInstance();
                                    cm.setCookie(CAS + "/cas", "TGC=; Max-Age=0");
                                    cm.setCookie(CAS + "/cas/", "TGC=; Max-Age=0");
                                    cm.removeSessionCookies(null);
                                    cm.flush();
                                    curUrl = CAS + "/cas/login?renew=true&service=" + urlEnc(svc);
                                    continue;
                                } else {
                                    break;
                                }
                            } else if (loc != null && !loc.isEmpty()) {
                                curUrl = resolveUrl(curUrl, loc);
                                continue;
                            }
                        }
                        break;
                    }

                    if (r1 == null || r1.code != 200) {
                        throw new Exception("CAS 无法访问 (HTTP " + (r1 == null ? -1 : r1.code) + ")");
                    }

                    String execution = extractExecution(r1.body);
                    if (execution == null || execution.isEmpty()) {
                        execution = "e1s1";
                    }

                    Result rc = act.httpGetBytes(CAS + "/cas/vercode");
                    if (rc.code != 200 || rc.b64 == null) {
                        throw new Exception("验证码获取失败 (HTTP " + rc.code + ")");
                    }

                    JSONObject out = new JSONObject();
                    out.put("ok", true);
                    out.put("alreadyLoggedIn", false);
                    out.put("execution", execution);
                    out.put("captcha", "data:image/jpeg;base64," + rc.b64);
                    act.callBack(callbackId, 200, out.toString());
                } catch (Exception e) {
                    act.callBack(callbackId, 200, errorJson(e.getMessage(), log.toString().trim()));
                }
            });
        }

        /** 第一步：获取 execution 与验证码图片（若 CAS 仍有效则无感自动续期） */
        @JavascriptInterface
        public void casInit(final String callbackId) {
            doCasInit(false, callbackId);
        }

        /** 手动强制重新登录 CAS（加 renew=true 跳过已有 TGC 会话） */
        @JavascriptInterface
        public void casInitRenew(final String callbackId) {
            doCasInit(true, callbackId);
        }

        /** 静默尝试用有效的 CAS 会话无验证码续期教务 */
        @JavascriptInterface
        public void casSilentRenew(final String callbackId) {
            act.pool.execute(() -> {
                StringBuilder log = new StringBuilder();
                try {
                    String svc = JWC + "/neusoft-sso/login";
                    String curUrl = CAS + "/cas/login?service=" + urlEnc(svc);
                    for (int hop = 0; hop < 3; hop++) {
                        Result r = act.httpRequest(curUrl, "GET", null, null);
                        log.append("r").append(hop).append("=").append(r.code).append(' ');
                        if (r.code == 301 || r.code == 302 || r.code == 303 || r.code == 307) {
                            String loc = extractLocation(r.body);
                            if (loc != null && loc.contains("ticket=")) {
                                if (followTicketAndVerifyJwc(curUrl, loc, log)) {
                                    JSONObject out = new JSONObject();
                                    out.put("ok", true);
                                    out.put("log", log.toString().trim());
                                    act.callBack(callbackId, 200, out.toString());
                                    return;
                                }
                                break;
                            } else if (loc != null && !loc.isEmpty()) {
                                curUrl = resolveUrl(curUrl, loc);
                                continue;
                            }
                        }
                        break;
                    }
                    act.callBack(callbackId, 200, errorJson("CAS 会话已过期", log.toString().trim()));
                } catch (Exception e) {
                    act.callBack(callbackId, 200, errorJson(e.getMessage(), log.toString().trim()));
                }
            });
        }

        /** 静默复用有效 CAS 会话，通过 OAuth2 换取信息门户 (one.hfut.edu.cn) Bearer Token */
        @JavascriptInterface
        public void oneSilentLogin(final String callbackId) {
            act.pool.execute(() -> {
                StringBuilder log = new StringBuilder();
                try {
                    String oauthUrl = CAS + "/cas/oauth2.0/authorize?response_type=code&client_id=BsHfutEduPortal&redirect_uri=" + urlEnc(ONE + "/home/index");
                    String foundRedirect = null;
                    String foundCode = null;
                    boolean casExpired = false;
                    Pattern codePattern = Pattern.compile("[?&]code=([^&#]+)");

                    for (int attempt = 0; attempt < 2 && foundCode == null; attempt++) {
                        String curUrl = oauthUrl;
                        for (int hop = 0; hop < 6; hop++) {
                            Result r = act.httpRequest(curUrl, "GET", null, null);
                            log.append("a").append(attempt).append("h").append(hop).append("=").append(r.code).append(' ');
                            if (r.code == 301 || r.code == 302 || r.code == 303 || r.code == 307) {
                                String loc = extractLocation(r.body);
                                if (loc != null && !loc.isEmpty()) {
                                    String nextUrl = resolveUrl(curUrl, loc);
                                    Matcher cm = codePattern.matcher(nextUrl);
                                    if (cm.find()) {
                                        foundRedirect = nextUrl;
                                        foundCode = cm.group(1);
                                        break;
                                    }
                                    if (attempt == 1 && nextUrl.contains("/cas/login")) {
                                        casExpired = true;
                                        break;
                                    }
                                    curUrl = nextUrl;
                                    continue;
                                }
                            }
                            if (r.code == 200 && curUrl.contains("/cas/login") && attempt == 1) {
                                casExpired = true;
                            }
                            break;
                        }
                    }

                    if (foundCode == null || foundCode.isEmpty()) {
                        JSONObject errOut = new JSONObject();
                        errOut.put("ok", false);
                        errOut.put("needCas", true);
                        errOut.put("err", casExpired ? "统一认证会话已过期，请先重新登录教务" : "未获取到信息门户授权码，请重新登录教务");
                        errOut.put("log", log.toString().trim());
                        act.callBack(callbackId, 200, errOut.toString());
                        return;
                    }

                    String tokenUrl = ONE + "/api/auth/oauth/getToken?type=portal&redirect=" + urlEnc(foundRedirect) + "&code=" + urlEnc(foundCode);
                    Result rt = act.httpRequest(tokenUrl, "GET", null, null);
                    log.append("tok=").append(rt.code);
                    if (rt.code != 200 || rt.body == null) {
                        throw new Exception("信息门户令牌交换失败 (HTTP " + rt.code + ")");
                    }
                    JSONObject tj = new JSONObject(rt.body);
                    JSONObject dataObj = tj.optJSONObject("data");
                    String rawTok = dataObj != null ? dataObj.optString("access_token", "").trim() : "";
                    if (rawTok.isEmpty()) {
                        String msg = tj.optString("msg", tj.optString("message", "未返回访问令牌"));
                        throw new Exception("信息门户登录失败: " + msg);
                    }
                    String bearer = rawTok.startsWith("Bearer ") ? rawTok : ("Bearer " + rawTok);
                    act.spV2.edit().putString("one_token", bearer).apply();

                    JSONObject out = new JSONObject();
                    out.put("ok", true);
                    out.put("token", bearer);
                    out.put("log", log.toString().trim());
                    act.callBack(callbackId, 200, out.toString());
                } catch (Exception e) {
                    act.callBack(callbackId, 200, errorJson(e.getMessage(), log.toString().trim()));
                }
            });
        }

        /** 换一张验证码 */
        @JavascriptInterface
        public void casCaptcha(final String callbackId) {
            act.pool.execute(() -> {
                try {
                    Result rc = act.httpGetBytes(CAS + "/cas/vercode");
                    JSONObject out = new JSONObject();
                    if (rc.code == 200 && rc.b64 != null) {
                        out.put("ok", true);
                        out.put("captcha", "data:image/jpeg;base64," + rc.b64);
                    } else {
                        out.put("ok", false);
                        out.put("err", "验证码刷新失败 (HTTP " + rc.code + ")");
                    }
                    act.callBack(callbackId, 200, out.toString());
                } catch (Exception e) {
                    act.callBack(callbackId, 200, errorJson(e.getMessage(), ""));
                }
            });
        }

        /** 第二步：AES 加密密码并提交 CAS 登录，跟踪 ticket 换取教务会话 */
        @JavascriptInterface
        public void casLogin(final String username, final String password,
                             final String captcha, final String execution,
                             final String callbackId) {
            act.pool.execute(() -> {
                StringBuilder log = new StringBuilder();
                try {
                    String svc = JWC + "/neusoft-sso/login";

                    Result rInit = act.httpRequest(CAS + "/cas/checkInitParams", "GET", null, null);
                    log.append("init=").append(rInit.code).append(' ');

                    String casLoginUrl = CAS + "/cas/login";
                    String allCookie = act.cookieFor(casLoginUrl);
                    if (allCookie == null || allCookie.isEmpty()) {
                        allCookie = act.cookieFor(CAS);
                    }

                    String flavoring = pickCookie(allCookie, "LOGIN_FLAVORING");
                    if (flavoring == null || flavoring.isEmpty()) {
                        throw new Exception("未获取到 LOGIN_FLAVORING");
                    }
                    if (flavoring.length() != 16 && flavoring.length() != 24 && flavoring.length() != 32) {
                        throw new Exception("AES 密钥长度异常: " + flavoring.length());
                    }
                    log.append("key=").append(flavoring.length()).append(' ');

                    String encPwd = aesEncrypt(password, flavoring);
                    String form = "username=" + urlEnc(username)
                            + "&password=" + urlEnc(encPwd)
                            + "&execution=" + urlEnc(execution == null || execution.isEmpty() ? "e1s1" : execution)
                            + "&_eventId=submit"
                            + "&capcha=" + urlEnc(captcha);

                    JSONObject hdr = new JSONObject();
                    hdr.put("Content-Type", "application/x-www-form-urlencoded");
                    if (allCookie != null && !allCookie.isEmpty()) {
                        hdr.put("Cookie", allCookie);
                    }

                    Result rPost = act.httpRequest(CAS + "/cas/login?service=" + urlEnc(svc), "POST", form, hdr.toString());
                    log.append("post=").append(rPost.code).append(' ');

                    if (rPost.code == 401) {
                        throw new Exception("账号、密码或验证码错误");
                    }

                    String loc = extractLocation(rPost.body);
                    if (loc == null || !loc.contains("ticket=")) {
                        if (rPost.body != null && (rPost.body.contains("vercode")
                                || rPost.body.contains("captcha")
                                || rPost.body.contains("execution"))) {
                            throw new Exception("学号、密码或验证码有误");
                        }
                        throw new Exception("登录未返回 ticket (HTTP " + rPost.code + ")");
                    }
                    log.append("ticket ");

                    if (!followTicketAndVerifyJwc(CAS + "/cas/login", loc, log)) {
                        throw new Exception("教务系统未下发有效会话 Cookie");
                    }

                    JSONObject out = new JSONObject();
                    out.put("ok", true);
                    out.put("log", log.toString().trim());
                    act.callBack(callbackId, 200, out.toString());
                } catch (Exception e) {
                    act.callBack(callbackId, 200, errorJson(e.getMessage(), log.toString().trim()));
                }
            });
        }

        @JavascriptInterface
        public boolean hasCookie() {
            String ck = act.cookieFor(JWC + "/for-std/course-table");
            return ck != null && !ck.isEmpty();
        }

        @JavascriptInterface
        public void clearCookie() {
            CookieManager cm = CookieManager.getInstance();
            cm.removeAllCookies(null);
            cm.flush();
            act.sp.edit().remove("hx_token").apply();
            act.spV2.edit().remove("one_token").apply();
        }

        @JavascriptInterface
        public void saveHxToken(String t) {
            act.sp.edit().putString("hx_token", t == null ? "" : t).apply();
        }

        @JavascriptInterface
        public String loadHxToken() {
            return act.sp.getString("hx_token", "");
        }

        @JavascriptInterface
        public void clearHxToken() {
            act.sp.edit().remove("hx_token").apply();
        }

        @JavascriptInterface
        public void savePref(String key, String val) {
            if (key == null || key.isEmpty()) return;
            act.spV2.edit().putString(key, val == null ? "" : val).apply();
        }

        @JavascriptInterface
        public String loadPref(String key) {
            if (key == null || key.isEmpty()) return "";
            return act.spV2.getString(key, "");
        }

        @JavascriptInterface
        public void removePref(String key) {
            if (key == null || key.isEmpty()) return;
            act.spV2.edit().remove(key).apply();
        }

        @JavascriptInterface
        public void setThemeMode(String mode) {
            String normalized = "dark".equals(mode) ? "dark" : "light";
            act.spV2.edit().putString("theme_mode", normalized).apply();
            act.runOnUiThread(act::applySystemBars);
        }

        @JavascriptInterface
        public boolean copyText(String text) {
            try {
                ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm == null) return false;
                cm.setPrimaryClip(ClipData.newPlainText("hfut_log", text == null ? "" : text));
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public int getStatusBarHeight() {
            try {
                int resId = act.getResources().getIdentifier("status_bar_height", "dimen", "android");
                int px = resId > 0 ? act.getResources().getDimensionPixelSize(resId) : 0;
                float density = act.getResources().getDisplayMetrics().density;
                if (px > 0 && density > 0f) {
                    return (int) Math.ceil(px / density);
                }
            } catch (Exception ignored) {
            }
            return 28;
        }

        @JavascriptInterface
        public String getAppVersion() {
            try {
                return act.getPackageManager().getPackageInfo(act.getPackageName(), 0).versionName;
            } catch (Exception e) {
                return "1.1.0";
            }
        }

        @JavascriptInterface
        public void haptic() {
            act.runOnUiThread(() -> {
                if (act.web != null) {
                    act.web.performHapticFeedback(
                            HapticFeedbackConstants.LONG_PRESS,
                            HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING
                    );
                }
            });
        }

        @JavascriptInterface
        public void markWebReady() {
            act.runOnUiThread(() -> {
                act.otaReadyMarked = true;
                act.cancelOtaWatchdog();
                act.spV2.edit().putInt("ota_boot_fails", 0).apply();
            });
        }

        @JavascriptInterface
        public String getUpdateMeta() {
            try {
                int apkCode = act.getCurrentApkCode();
                String apkVer = act.getCurrentApkVersion();
                int webCode = BUNDLED_WEB_CODE;
                String webVer = BUNDLED_WEB_VERSION;
                if (act.usingOtaWeb) {
                    webCode = Math.max(BUNDLED_WEB_CODE, act.spV2.getInt("ota_web_code", BUNDLED_WEB_CODE));
                    String savedVer = act.spV2.getString("ota_web_version", "");
                    if (!savedVer.isEmpty()) webVer = savedVer;
                }
                JSONObject o = new JSONObject();
                o.put("apkCode", apkCode);
                o.put("apkVersion", apkVer);
                o.put("webCode", webCode);
                o.put("webVersion", webVer);
                o.put("usingOta", act.usingOtaWeb);
                return o.toString();
            } catch (Exception e) {
                return "{\"apkCode\":11,\"apkVersion\":\"1.7.1\",\"webCode\":1,\"webVersion\":\"1.7.1.1\",\"usingOta\":false}";
            }
        }

        @JavascriptInterface
        public void checkUpdate(final String callbackId) {
            act.bgPool.execute(() -> {
                try {
                    ManifestWinner winner = act.raceManifestMirrors();
                    JSONObject m = winner.manifest;
                    String hitUrl = winner.url;

                    int curApkCode = act.getCurrentApkCode();
                    String curApkVer = act.getCurrentApkVersion();
                    int curWebCode = act.usingOtaWeb
                            ? Math.max(BUNDLED_WEB_CODE, act.spV2.getInt("ota_web_code", BUNDLED_WEB_CODE))
                            : BUNDLED_WEB_CODE;
                    String curWebVer = act.usingOtaWeb
                            ? act.spV2.getString("ota_web_version", BUNDLED_WEB_VERSION)
                            : BUNDLED_WEB_VERSION;

                    int remoteApkCode = m.optInt("apkCode", 0);
                    int remoteWebCode = m.optInt("webCode", 0);
                    int minApkCode = m.optInt("minApkCode", 1);

                    boolean hasApkUpdate = remoteApkCode > curApkCode;
                    boolean hasWebUpdate = !hasApkUpdate && remoteWebCode > curWebCode && curApkCode >= minApkCode;

                    JSONObject out = new JSONObject();
                    out.put("ok", true);
                    out.put("hasApkUpdate", hasApkUpdate);
                    out.put("hasWebUpdate", hasWebUpdate);
                    out.put("currentApkCode", curApkCode);
                    out.put("currentApkVersion", curApkVer);
                    out.put("currentWebCode", curWebCode);
                    out.put("currentWebVersion", curWebVer);
                    out.put("manifest", m);
                    out.put("source", hitUrl);
                    act.callBack(callbackId, 200, out.toString());
                } catch (Exception e) {
                    act.callBack(callbackId, 0, errorJson("检查更新失败: " + e.getMessage(), null));
                }
            });
        }

        @JavascriptInterface
        public void applyWebUpdate(final String urlsJson, final String expectedSha256, final int webCode, final String webVersion, final String callbackId) {
            if (!act.webUpdateInFlight.compareAndSet(false, true)) {
                act.callBack(callbackId, 0, errorJson("正在下载界面更新，请稍候", null));
                return;
            }
            act.bgPool.execute(() -> {
                try {
                    String[] urls = parseUrlsJson(urlsJson);
                    if (urls.length == 0) {
                        throw new Exception("更新地址为空");
                    }
                    File otaDir = act.getOtaDir();
                    File target = new File(otaDir, "index.html");
                    String hitUrl = act.raceDownloadWebHtml(urls, target, expectedSha256);

                    act.ensureBadgeInOtaDir(otaDir);
                    act.spV2.edit()
                            .putInt("ota_web_code", webCode)
                            .putString("ota_web_version", webVersion == null ? "" : webVersion)
                            .putInt("ota_for_apk_code", act.getCurrentApkCode())
                            .putInt("ota_boot_fails", 0)
                            .apply();

                    JSONObject out = new JSONObject();
                    out.put("ok", true);
                    out.put("webCode", webCode);
                    out.put("webVersion", webVersion == null ? "" : webVersion);
                    out.put("source", hitUrl);
                    act.callBack(callbackId, 200, out.toString());
                } catch (Exception e) {
                    act.callBack(callbackId, 0, errorJson("界面热更新失败: " + e.getMessage(), null));
                } finally {
                    act.webUpdateInFlight.set(false);
                }
            });
        }

        @JavascriptInterface
        public void reloadApp() {
            act.runOnUiThread(() -> {
                if (act.web != null) {
                    act.web.loadUrl(act.resolveStartUrl());
                }
            });
        }

        @JavascriptInterface
        public void clearOtaCache() {
            act.runOnUiThread(() -> {
                act.cancelOtaWatchdog();
                act.clearOtaStateFiles();
                act.usingOtaWeb = false;
                if (act.web != null) {
                    act.web.loadUrl(BASE);
                }
            });
        }

        @JavascriptInterface
        public void downloadAndInstallApk(final String urlsJson, final String expectedSha256, final String versionName, final String callbackId) {
            if (!act.apkDownloadInFlight.compareAndSet(false, true)) {
                act.callBack(callbackId, 0, errorJson("正在下载安装包，请稍候", null));
                return;
            }
            act.bgPool.execute(() -> {
                try {
                    String[] urls = parseUrlsJson(urlsJson);
                    if (urls.length == 0) {
                        throw new Exception("安装包地址为空");
                    }
                    File dir = new File(act.getCacheDir(), "apk_updates");
                    if (!dir.exists()) dir.mkdirs();
                    String safeVer = (versionName == null || versionName.isEmpty())
                            ? "latest"
                            : versionName.replaceAll("[^0-9A-Za-z._-]", "");
                    File apkFile = new File(dir, "hfut-assistant-" + safeVer + ".apk");
                    act.downloadFileWithProgress(urls, apkFile, expectedSha256, true);

                    act.mainHandler.post(() -> {
                        try {
                            boolean ok = act.triggerApkInstall(apkFile);
                            JSONObject out = new JSONObject();
                            out.put("ok", true);
                            out.put("launched", ok);
                            out.put("needPermission", !ok);
                            act.callBack(callbackId, 200, out.toString());
                        } catch (Exception ex) {
                            act.callBack(callbackId, 0, errorJson("拉起安装失败: " + ex.getMessage(), null));
                        }
                    });
                } catch (Exception e) {
                    act.callBack(callbackId, 0, errorJson("安装包下载失败: " + e.getMessage(), null));
                } finally {
                    act.apkDownloadInFlight.set(false);
                }
            });
        }

        @JavascriptInterface
        public boolean installPendingApk() {
            if (act.pendingInstallApkPath == null) return false;
            File f = new File(act.pendingInstallApkPath);
            if (!f.exists()) return false;
            boolean ok = act.triggerApkInstall(f);
            if (ok) act.pendingInstallApkPath = null;
            return ok;
        }

        @JavascriptInterface
        public void syncTodaySchedule(final String summaryJson, final String todayCoursesJson, final String dateYmd) {
            act.bgPool.execute(() -> {
                ScheduleHubStore.save(act, summaryJson, todayCoursesJson, dateYmd);
                TodayScheduleWidgetProvider.refreshAll(act);
            });
        }

        @JavascriptInterface
        public void syncTodayScheduleFull(final String summaryJson, final String todayCoursesJson,
                                          final String dateYmd, final String fullScheduleJson,
                                          final String week1MondayYmd) {
            act.bgPool.execute(() -> {
                ScheduleHubStore.save(act, summaryJson, todayCoursesJson, dateYmd, fullScheduleJson, week1MondayYmd);
                TodayScheduleWidgetProvider.refreshAll(act);
            });
        }

        @JavascriptInterface
        public void importToSystemCalendar(final String eventsJson, final String callbackId) {
            act.executeCalendarAction("import", eventsJson, callbackId);
        }

        @JavascriptInterface
        public void clearAppCalendarEvents(final String callbackId) {
            act.executeCalendarAction("clear", null, callbackId);
        }
    }

    private byte[] downloadBytesSingleUrl(String url, int connectTimeout, int readTimeout) throws Exception {
        HttpURLConnection c = null;
        try {
            c = openFollowRedirect(url, connectTimeout, readTimeout);
            try (InputStream is = c.getInputStream();
                 ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = is.read(buf)) != -1) {
                    bos.write(buf, 0, n);
                }
                return bos.toByteArray();
            }
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String[] parseUrlsJson(String urlsJson) {
        List<String> list = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(urlsJson);
            for (int i = 0; i < arr.length(); i++) {
                String s = arr.optString(i, "").trim();
                if (!s.isEmpty()) list.add(s);
            }
        } catch (Exception ignored) {
        }
        return list.toArray(new String[0]);
    }

    private static String readFilePrefix(File f, int maxBytes) throws Exception {
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] buf = new byte[Math.min(maxBytes, (int) Math.max(0, f.length()))];
            int n = fis.read(buf);
            return n > 0 ? new String(buf, 0, n, StandardCharsets.UTF_8) : "";
        }
    }

    private HttpURLConnection openFollowRedirect(String rawUrl, int connectTimeout, int readTimeout) throws Exception {
        String cur = rawUrl;
        for (int hop = 0; hop < 6; hop++) {
            HttpURLConnection c = (HttpURLConnection) new URL(cur).openConnection();
            c.setRequestMethod("GET");
            c.setConnectTimeout(connectTimeout);
            c.setReadTimeout(readTimeout);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Cache-Control", "no-cache");
            int code = c.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null || loc.isEmpty()) {
                    throw new Exception("重定向缺少目标地址");
                }
                cur = new URL(new URL(cur), loc).toString();
                continue;
            }
            if (code != 200) {
                c.disconnect();
                throw new Exception("HTTP " + code);
            }
            return c;
        }
        throw new Exception("重定向次数过多");
    }

    static class ManifestWinner {
        JSONObject manifest;
        String url;
    }

    private static boolean isLiveManifestMirror(String url) {
        return url.contains("gh-proxy.org") || url.contains("gh-proxy.com") || url.contains("raw.githubusercontent.com");
    }

    private ManifestWinner raceManifestMirrors() throws Exception {
        long ts = System.currentTimeMillis();
        final Object lock = new Object();
        final List<ManifestWinner> candidates = new ArrayList<>();
        final Exception[] lastErr = {null};
        final CountDownLatch liveLatch = new CountDownLatch(1);
        final CountDownLatch allLatch = new CountDownLatch(MANIFEST_URLS.length);

        for (final String baseUrl : MANIFEST_URLS) {
            final String u = baseUrl + (baseUrl.contains("?") ? "&t=" : "?t=") + ts;
            final boolean isLive = isLiveManifestMirror(baseUrl);
            racePool.execute(() -> {
                try {
                    byte[] bytes = downloadBytesSingleUrl(u, 4500, 5500);
                    String raw = new String(bytes, StandardCharsets.UTF_8);
                    JSONObject cand = new JSONObject(raw);
                    if (cand.optInt("schema", 0) >= 1) {
                        ManifestWinner mw = new ManifestWinner();
                        mw.manifest = cand;
                        mw.url = u;
                        synchronized (lock) {
                            candidates.add(mw);
                        }
                        if (isLive) {
                            liveLatch.countDown();
                        }
                    }
                } catch (Exception ex) {
                    synchronized (lock) {
                        lastErr[0] = ex;
                    }
                } finally {
                    allLatch.countDown();
                }
            });
        }

        // Prefer first live mirror within 2.5s; otherwise fall back to fastest valid mirror up to 6s
        boolean gotLive = liveLatch.await(2500, TimeUnit.MILLISECONDS);
        if (!gotLive) {
            synchronized (lock) {
                if (candidates.isEmpty()) {
                    allLatch.await(3500, TimeUnit.MILLISECONDS);
                }
            }
        }

        synchronized (lock) {
            if (candidates.isEmpty()) {
                throw (lastErr[0] != null ? lastErr[0] : new Exception("所有更新源均不可达"));
            }
            ManifestWinner best = candidates.get(0);
            for (int i = 1; i < candidates.size(); i++) {
                ManifestWinner c = candidates.get(i);
                int cApk = c.manifest.optInt("apkCode", 0);
                int bApk = best.manifest.optInt("apkCode", 0);
                int cWeb = c.manifest.optInt("webCode", 0);
                int bWeb = best.manifest.optInt("webCode", 0);
                if (cApk > bApk || (cApk == bApk && cWeb > bWeb)
                        || (cApk == bApk && cWeb == bWeb && isLiveManifestMirror(c.url) && !isLiveManifestMirror(best.url))) {
                    best = c;
                }
            }
            return best;
        }
    }

    private String raceDownloadWebHtml(String[] urls, File destFile, String expectedSha256) throws Exception {
        int limit = Math.min(4, urls.length);
        final String exp = expectedSha256 == null ? "" : expectedSha256.trim().toLowerCase();
        final AtomicBoolean won = new AtomicBoolean(false);
        final CountDownLatch doneLatch = new CountDownLatch(1);
        final CountDownLatch allLatch = new CountDownLatch(limit);
        final Object lock = new Object();
        final String[] winUrl = {null};
        final byte[][] winBytes = {null};
        final Exception[] lastErr = {null};

        for (int i = 0; i < limit; i++) {
            final String u = urls[i];
            racePool.execute(() -> {
                try {
                    byte[] bytes = downloadBytesSingleUrl(u, 5000, 12000);
                    if (bytes.length < 1024) {
                        throw new Exception("文件过小");
                    }
                    String head = new String(bytes, 0, Math.min(4096, bytes.length), StandardCharsets.UTF_8);
                    String tail = new String(bytes, Math.max(0, bytes.length - 1024), Math.min(1024, bytes.length), StandardCharsets.UTF_8);
                    if ((!head.contains("<!DOCTYPE html") && !head.contains("<!doctype html"))
                            || !tail.toLowerCase().contains("</html>")) {
                        throw new Exception("网页文件不完整或格式无效");
                    }
                    if (!exp.isEmpty()) {
                        MessageDigest md = MessageDigest.getInstance("SHA-256");
                        String actualSha = bytesToHex(md.digest(bytes));
                        if (!exp.equals(actualSha)) {
                            throw new Exception("文件校验不一致");
                        }
                    }
                    if (won.compareAndSet(false, true)) {
                        winUrl[0] = u;
                        winBytes[0] = bytes;
                        doneLatch.countDown();
                    }
                } catch (Exception ex) {
                    synchronized (lock) {
                        lastErr[0] = ex;
                    }
                } finally {
                    allLatch.countDown();
                    if (allLatch.getCount() == 0) {
                        doneLatch.countDown();
                    }
                }
            });
        }

        doneLatch.await(15000, TimeUnit.MILLISECONDS);
        if (!won.get() || winBytes[0] == null) {
            throw (lastErr[0] != null ? lastErr[0] : new Exception("下载界面更新超时"));
        }

        File tmp = new File(destFile.getParentFile(),
                destFile.getName() + "." + System.currentTimeMillis() + "." + Thread.currentThread().getId() + ".tmp");
        if (tmp.exists()) tmp.delete();
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(winBytes[0]);
            fos.flush();
        }
        replaceFileSafely(tmp, destFile);
        return winUrl[0];
    }

    private static void replaceFileSafely(File tmp, File destFile) throws Exception {
        if (tmp.renameTo(destFile)) {
            return;
        }
        File backup = new File(destFile.getParentFile(), destFile.getName() + "." + System.nanoTime() + ".bak.tmp");
        boolean backedUp = destFile.exists() && destFile.renameTo(backup);
        try {
            if (!tmp.renameTo(destFile)) {
                try (FileInputStream fis = new FileInputStream(tmp);
                     FileOutputStream fos = new FileOutputStream(destFile)) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = fis.read(buf)) != -1) {
                        fos.write(buf, 0, n);
                    }
                    fos.flush();
                }
                tmp.delete();
            }
            if (backedUp && backup.exists()) backup.delete();
        } catch (Exception e) {
            if (tmp.exists()) tmp.delete();
            if (backedUp && backup.exists()) {
                if (destFile.exists()) destFile.delete();
                backup.renameTo(destFile);
            }
            throw new Exception("写入更新文件失败: " + e.getMessage());
        }
    }

    private void downloadFileWithProgress(String[] urls, File destFile, String expectedSha256, boolean notifyProgress) throws Exception {
        Exception lastErr = null;
        String exp = expectedSha256 == null ? "" : expectedSha256.trim().toLowerCase();
        for (String url : urls) {
            HttpURLConnection c = null;
            File tmp = new File(destFile.getParentFile(),
                    destFile.getName() + "." + System.currentTimeMillis() + "." + Thread.currentThread().getId() + ".tmp");
            if (tmp.exists()) tmp.delete();
            try {
                c = openFollowRedirect(url, 6000, 30000);
                long total = c.getContentLengthLong();
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                long loaded = 0;
                long lastNotify = 0;
                try (InputStream is = c.getInputStream();
                     FileOutputStream fos = new FileOutputStream(tmp)) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = is.read(buf)) != -1) {
                        fos.write(buf, 0, n);
                        md.update(buf, 0, n);
                        loaded += n;
                        if (notifyProgress) {
                            long now = System.currentTimeMillis();
                            if (now - lastNotify >= 180) {
                                lastNotify = now;
                                notifyApkProgress(loaded, total);
                            }
                        }
                    }
                    fos.flush();
                }
                if (notifyProgress) {
                    notifyApkProgress(loaded, total > 0 ? total : loaded);
                }
                String actualSha = bytesToHex(md.digest());
                if (!exp.isEmpty() && !exp.equals(actualSha)) {
                    tmp.delete();
                    throw new Exception("文件校验不一致");
                }
                replaceFileSafely(tmp, destFile);
                return;
            } catch (Exception e) {
                if (tmp.exists()) tmp.delete();
                lastErr = e;
            } finally {
                if (c != null) c.disconnect();
            }
        }
        throw (lastErr != null ? lastErr : new Exception("下载更新失败"));
    }

    private void notifyApkProgress(final long loaded, final long total) {
        final int pct = total > 0 ? (int) Math.min(100, Math.round(loaded * 100.0 / total)) : -1;
        final String js = "if(typeof window.__apkProgress==='function')window.__apkProgress(" + pct + "," + loaded + "," + total + ");";
        runOnUiThread(() -> {
            if (web != null) web.evaluateJavascript(js, null);
        });
    }

    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }

    private boolean triggerApkInstall(File apkFile) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (!getPackageManager().canRequestPackageInstalls()) {
                pendingInstallApkPath = apkFile.getAbsolutePath();
                Intent permIntent = new Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName())
                );
                permIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(permIntent);
                return false;
            }
        }
        Uri contentUri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", apkFile);
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(contentUri, "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(intent);
        return true;
    }

    /* ======================= HTTP 核心 ======================= */

    static class Result {
        int code;
        String body;
        String b64;
    }

    String cookieFor(String url) {
        try {
            return CookieManager.getInstance().getCookie(url);
        } catch (Exception e) {
            return null;
        }
    }

    private void saveCookies(String url, HttpURLConnection c) {
        try {
            CookieManager cm = CookieManager.getInstance();
            Map<String, List<String>> headers = c.getHeaderFields();
            if (headers != null) {
                for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
                    if (entry.getKey() != null && "Set-Cookie".equalsIgnoreCase(entry.getKey())) {
                        List<String> values = entry.getValue();
                        if (values != null) {
                            for (String cookie : values) {
                                if (cookie != null && !cookie.isEmpty()) {
                                    cm.setCookie(url, cookie);
                                }
                            }
                        }
                    }
                }
            }
            cm.flush();
        } catch (Exception ignored) {
        }
    }

    Result httpGetBytes(String url) {
        Result r = new Result();
        r.code = -1;
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestMethod("GET");
            c.setConnectTimeout(15000);
            c.setReadTimeout(25000);
            String ck = cookieFor(url);
            if (ck != null && !ck.isEmpty()) {
                c.setRequestProperty("Cookie", ck);
            }
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept", "image/*,*/*");

            r.code = c.getResponseCode();
            saveCookies(url, c);

            if (r.code == 200) {
                try (InputStream is = c.getInputStream();
                     ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                    byte[] buf = new byte[4096];
                    int n;
                    int total = 0;
                    while ((n = is.read(buf)) > 0) {
                        total += n;
                        if (total > MAX_HTTP_BODY_BYTES) {
                            throw new Exception("响应体超出大小限制");
                        }
                        bos.write(buf, 0, n);
                    }
                    r.b64 = Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP);
                }
            }
        } catch (Exception e) {
            r.body = "__ERROR__" + e.getClass().getSimpleName() + ": " + e.getMessage();
        } finally {
            if (c != null) c.disconnect();
        }
        return r;
    }

    Result httpRequest(String url, String method, String body, String headerJson) {
        Result r = new Result();
        r.code = -1;
        r.body = "";
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestMethod(method);
            c.setConnectTimeout(15000);
            c.setReadTimeout(25000);
            c.setInstanceFollowRedirects(false);

            boolean hasContentType = false;
            boolean hasCookie = false;
            boolean hasUa = false;
            boolean hasAccept = false;

            if (headerJson != null && !headerJson.trim().isEmpty()) {
                JSONObject obj = new JSONObject(headerJson);
                Iterator<String> keys = obj.keys();
                while (keys.hasNext()) {
                    String k = keys.next();
                    String v = obj.optString(k, "");
                    if (k == null || k.isEmpty()) continue;
                    c.setRequestProperty(k, v);
                    if ("Content-Type".equalsIgnoreCase(k)) hasContentType = true;
                    else if ("Cookie".equalsIgnoreCase(k)) hasCookie = true;
                    else if ("User-Agent".equalsIgnoreCase(k)) hasUa = true;
                    else if ("Accept".equalsIgnoreCase(k)) hasAccept = true;
                }
            }

            if (!hasUa) c.setRequestProperty("User-Agent", UA);
            if (!hasAccept) c.setRequestProperty("Accept", "*/*");
            if (!hasCookie) {
                String ck = cookieFor(url);
                if (ck != null && !ck.isEmpty()) {
                    c.setRequestProperty("Cookie", ck);
                }
            }

            if ("POST".equalsIgnoreCase(method)) {
                if (!hasContentType) {
                    c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                }
                if (body != null) {
                    c.setDoOutput(true);
                    byte[] data = body.getBytes(StandardCharsets.UTF_8);
                    c.setFixedLengthStreamingMode(data.length);
                    try (OutputStream os = c.getOutputStream()) {
                        os.write(data);
                        os.flush();
                    }
                }
            }

            r.code = c.getResponseCode();
            saveCookies(url, c);

            String loc = c.getHeaderField("Location");
            if (loc != null && !loc.isEmpty()) {
                r.body = "__LOCATION__" + loc;
            } else {
                InputStream is = (r.code >= 200 && r.code < 400) ? c.getInputStream() : c.getErrorStream();
                if (is != null) {
                    r.body = readStream(is);
                }
            }
        } catch (Exception e) {
            r.body = "__ERROR__" + e.getClass().getSimpleName() + ": " + e.getMessage();
        } finally {
            if (c != null) c.disconnect();
        }
        return r;
    }

    /* ======================= 工具函数 ======================= */

    private static String extractExecution(String html) {
        if (html == null) return null;
        Matcher m1 = EXEC_PATTERN_1.matcher(html);
        if (m1.find()) return m1.group(1);
        Matcher m2 = EXEC_PATTERN_2.matcher(html);
        if (m2.find()) return m2.group(1);
        return null;
    }

    private static String extractLocation(String body) {
        if (body != null && body.startsWith("__LOCATION__")) {
            return body.substring("__LOCATION__".length()).trim();
        }
        return null;
    }

    private static String resolveUrl(String base, String location) {
        try {
            return new URL(new URL(base), location).toString();
        } catch (Exception e) {
            return location;
        }
    }

    private static String ensureJsonContentType(String headerJson) {
        try {
            JSONObject obj = (headerJson != null && !headerJson.trim().isEmpty())
                    ? new JSONObject(headerJson)
                    : new JSONObject();
            boolean hasCt = false;
            Iterator<String> it = obj.keys();
            while (it.hasNext()) {
                if ("Content-Type".equalsIgnoreCase(it.next())) {
                    hasCt = true;
                    break;
                }
            }
            if (!hasCt) {
                obj.put("Content-Type", "application/json; charset=UTF-8");
            }
            return obj.toString();
        } catch (Exception e) {
            return "{\"Content-Type\":\"application/json; charset=UTF-8\"}";
        }
    }

    private static String errorJson(String err, String log) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("ok", false);
            obj.put("err", err == null ? "未知错误" : err);
            if (log != null && !log.isEmpty()) {
                obj.put("log", log);
            }
            return obj.toString();
        } catch (Exception e) {
            return "{\"ok\":false,\"err\":\"error\"}";
        }
    }

    private static String aesEncrypt(String plain, String key) throws Exception {
        Cipher c = Cipher.getInstance("AES/ECB/PKCS5Padding");
        SecretKeySpec ks = new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "AES");
        c.init(Cipher.ENCRYPT_MODE, ks);
        byte[] out = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
        return Base64.encodeToString(out, Base64.NO_WRAP);
    }

    private static String pickCookie(String cookieStr, String name) {
        if (cookieStr == null) return null;
        for (String part : cookieStr.split(";")) {
            String p = part.trim();
            if (p.startsWith(name + "=")) {
                String val = p.substring(name.length() + 1).trim();
                if (val.length() >= 2 && val.startsWith("\"") && val.endsWith("\"")) {
                    val = val.substring(1, val.length() - 1);
                }
                return val;
            }
        }
        return null;
    }

    private static String urlEnc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (Exception e) {
            return s == null ? "" : s;
        }
    }

    private static String readStream(InputStream is) throws Exception {
        try (ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            int total = 0;
            while ((n = is.read(buf)) != -1) {
                total += n;
                if (total > MAX_HTTP_BODY_BYTES) {
                    throw new Exception("响应体超出大小限制");
                }
                bos.write(buf, 0, n);
            }
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private void callBack(final String id, final int code, final String body) {
        final String js = "window.__nativeResult(" + JSONObject.quote(id) + "," + code + "," + JSONObject.quote(body == null ? "" : body) + ");";
        runOnUiThread(() -> {
            if (web != null) {
                web.evaluateJavascript(js, null);
            }
        });
    }

    @Override
    public void onBackPressed() {
        if (web != null) {
            web.evaluateJavascript(
                    "(function(){return typeof window.__handleBack==='function'&&window.__handleBack();})()",
                    value -> {
                        if (!"true".equals(value)) {
                            if (web != null && web.canGoBack()) {
                                web.goBack();
                            } else {
                                moveTaskToBack(true);
                            }
                        }
                    });
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        cancelOtaWatchdog();
        synchronized (calPermLock) {
            pendingCalAction = null;
            pendingCalEventsJson = null;
            pendingCalCallbackId = null;
        }
        pool.shutdownNow();
        bgPool.shutdownNow();
        racePool.shutdownNow();
        if (web != null) {
            try {
                web.stopLoading();
                web.removeJavascriptInterface("Native");
                web.setWebViewClient(null);
                web.setWebChromeClient(null);
                web.loadUrl("about:blank");
                web.clearHistory();
                if (web.getParent() instanceof ViewGroup) {
                    ((ViewGroup) web.getParent()).removeView(web);
                }
                web.destroy();
            } catch (Exception ignored) {
            }
            web = null;
        }
        super.onDestroy();
    }
}
