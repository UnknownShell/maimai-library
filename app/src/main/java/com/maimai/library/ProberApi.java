package com.maimai.library;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.GZIPInputStream;

/** Pure HttpURLConnection client for Diving-Fish Prober API. */
public class ProberApi {

    private static final String BASE = "https://www.diving-fish.com";
    private static final ExecutorService EXEC = Executors.newCachedThreadPool();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public interface LoginCallback {
        void onSuccess(String cookie);
        void onError(String message);
    }

    public interface RecordsCallback {
        void onSuccess(String rawJson, JSONObject root, boolean fromCache);
        void onError(String message, boolean needRelogin);
    }

    private static String readStream(InputStream in, String encoding) throws Exception {
        if (in == null) return "";
        if (encoding != null && encoding.toLowerCase().contains("gzip")) {
            in = new GZIPInputStream(in);
        }
        try (InputStream s = in; ByteArrayOutputStream bo = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = s.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toString("UTF-8");
        }
    }

    public static void login(final String username, final String password, final LoginCallback cb) {
        EXEC.execute(new Runnable() {
            public void run() {
                HttpURLConnection conn = null;
                try {
                    URL u = new URL(BASE + "/api/maimaidxprober/login");
                    conn = (HttpURLConnection) u.openConnection();
                    conn.setRequestMethod("POST");
                    conn.setConnectTimeout(20000);
                    conn.setReadTimeout(20000);
                    conn.setDoOutput(true);
                    conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                    conn.setRequestProperty("Accept", "application/json");

                    JSONObject body = new JSONObject();
                    body.put("username", username);
                    body.put("password", password);
                    byte[] bytes = body.toString().getBytes("UTF-8");
                    try (OutputStream os = conn.getOutputStream()) {
                        os.write(bytes);
                    }

                    int code = conn.getResponseCode();
                    if (code == 200) {
                        StringBuilder cookieSb = new StringBuilder();
                        Map<String, List<String>> hdrs = conn.getHeaderFields();
                        if (hdrs != null) {
                            for (Map.Entry<String, List<String>> e : hdrs.entrySet()) {
                                if (e.getKey() != null && e.getKey().equalsIgnoreCase("set-cookie") && e.getValue() != null) {
                                    for (String sc : e.getValue()) {
                                        if (sc == null) continue;
                                        String kv = sc.split(";")[0].trim();
                                        if (!kv.isEmpty()) {
                                            if (cookieSb.length() > 0) cookieSb.append("; ");
                                            cookieSb.append(kv);
                                        }
                                    }
                                }
                            }
                        }
                        final String cookie = cookieSb.toString();
                        if (cookie.isEmpty()) {
                            MAIN.post(new Runnable() { public void run() { cb.onError("未获取到登录 Cookie"); } });
                        } else {
                            MAIN.post(new Runnable() { public void run() { cb.onSuccess(cookie); } });
                        }
                    } else {
                        String err = readStream(conn.getErrorStream(), conn.getContentEncoding());
                        String msg = "登录失败 (HTTP " + code + ")";
                        try {
                            JSONObject eo = new JSONObject(err);
                            if (eo.has("message")) msg = eo.optString("message", msg);
                        } catch (Exception ignore) {}
                        final String fMsg = msg;
                        MAIN.post(new Runnable() { public void run() { cb.onError(fMsg); } });
                    }
                } catch (final Exception e) {
                    MAIN.post(new Runnable() { public void run() { cb.onError("网络错误: " + e.getMessage()); } });
                } finally {
                    if (conn != null) conn.disconnect();
                }
            }
        });
    }

    public static void fetchRecords(final Context ctx, final String cookie, final RecordsCallback cb) {
        EXEC.execute(new Runnable() {
            public void run() {
                HttpURLConnection conn = null;
                try {
                    URL u = new URL(BASE + "/api/maimaidxprober/player/records");
                    conn = (HttpURLConnection) u.openConnection();
                    conn.setRequestMethod("GET");
                    conn.setConnectTimeout(12000);
                    conn.setReadTimeout(18000);
                    conn.setRequestProperty("Cookie", cookie);
                    conn.setRequestProperty("Accept-Encoding", "gzip");

                    int code = conn.getResponseCode();
                    InputStream is = (code >= 200 && code < 400) ? conn.getInputStream() : conn.getErrorStream();
                    final String raw = readStream(is, conn.getContentEncoding());
                    if (code >= 400) {
                        MAIN.post(new Runnable() { public void run() { cb.onError("请求出错，请重新登录 (HTTP " + code + ")", true); } });
                        return;
                    }
                    final JSONObject root = new JSONObject(raw);
                    if ("error".equals(root.optString("status"))) {
                        MAIN.post(new Runnable() { public void run() { cb.onError("登录已过期，请重新登录", true); } });
                        return;
                    }
                    ProberPrefs.saveCachedRecords(ctx, raw);
                    MAIN.post(new Runnable() { public void run() { cb.onSuccess(raw, root, false); } });
                } catch (final Exception e) {
                    // Fallback to local cached records if offline
                    String cached = ProberPrefs.getCachedRecords(ctx);
                    if (cached != null && !cached.isEmpty()) {
                        try {
                            final JSONObject root = new JSONObject(cached);
                            MAIN.post(new Runnable() { public void run() { cb.onSuccess(cached, root, true); } });
                            return;
                        } catch (Exception ignore) {}
                    }
                    MAIN.post(new Runnable() { public void run() { cb.onError("请求出错: " + e.getMessage(), true); } });
                } finally {
                    if (conn != null) conn.disconnect();
                }
            }
        });
    }

    /**
     * Refreshes LXNS B15 song scope and CN music_data concurrently in the background,
     * invoking {@code onUpdated} on the main thread only if local metadata actually changed.
     */
    public static void refreshMetadataAsync(final Context ctx, final Runnable onUpdated) {
        final Context appCtx = ctx.getApplicationContext();
        EXEC.execute(new Runnable() {
            public void run() {
                boolean updated = false;
                try {
                    if (LxnsApi.refreshB15ScopeSync(appCtx, false)) {
                        updated = true;
                    }
                } catch (Exception ignore) {}
                if (updated && onUpdated != null) {
                    MAIN.post(onUpdated);
                }
            }
        });
        EXEC.execute(new Runnable() {
            public void run() {
                try {
                    String cached = ProberPrefs.getCachedMusicData(appCtx);
                    long lastMs = appCtx.getSharedPreferences("data_source_prefs", Context.MODE_PRIVATE)
                            .getLong("b50_last_ms", 0L);
                    if (cached == null || cached.isEmpty()
                            || System.currentTimeMillis() - lastMs > 12L * 3600L * 1000L) {
                        DataSourceManager.updateB50SourceSync(appCtx);
                        if (onUpdated != null) {
                            MAIN.post(onUpdated);
                        }
                    }
                } catch (Exception ignore) {}
            }
        });
    }
}
