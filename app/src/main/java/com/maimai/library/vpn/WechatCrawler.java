package com.maimai.library.vpn;

import android.util.Log;

import com.maimai.library.LxnsApi;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.zip.GZIPInputStream;

/**
 * Pure HttpURLConnection Wechat crawler + Diving-Fish pageparser uploader
 * matching PaperPig/MaimaiData WechatCrawler.java without OkHttp dependency.
 */
public class WechatCrawler {

    private static final int MAX_RETRY_COUNT = 4;
    private static final String TAG = "Crawler";
    private static final String WX_WINDOWS_UA =
            "Mozilla/5.0 (Windows NT 6.1; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/81.0.4044.138 Safari/537.36 NetType/WIFI "
                    + "MicroMessenger/7.0.20.1781(0x6700143B) WindowsWechat(0x6307001e)";

    private static final Map<Integer, String> diffMap = new HashMap<>();
    static {
        diffMap.put(0, "Basic");
        diffMap.put(1, "Advance");
        diffMap.put(2, "Expert");
        diffMap.put(3, "Master");
        diffMap.put(4, "Re:Master");
    }

    private static final String CHUNI_BASE = "https://chunithm.wahlap.com/mobile";
    private static final String[] CHUNI_DIFF_NAMES = {
            "BASIC", "ADVANCED", "EXPERT", "MASTER", "ULTIMA", "WORLD'S END", "最近游玩"
    };
    private static final String[] CHUNI_POST_URLS = {
            "/record/musicGenre/sendBasic",
            "/record/musicGenre/sendAdvanced",
            "/record/musicGenre/sendExpert",
            "/record/musicGenre/sendMaster",
            "/record/musicGenre/sendUltima"
    };
    private static final String[] CHUNI_GET_URLS = {
            "/record/musicGenre/basic",
            "/record/musicGenre/advanced",
            "/record/musicGenre/expert",
            "/record/musicGenre/master",
            "/record/musicGenre/ultima",
            "/record/worldsEndList/",
            "/record/playlog"
    };

    // Host -> (cookieName -> cookieValue)
    private final Map<String, Map<String, String>> cookieStore = new HashMap<>();

    private synchronized void saveCookies(String host, Map<String, List<String>> headers) {
        if (headers == null || host == null) return;
        Map<String, String> jar = cookieStore.get(host);
        if (jar == null) {
            jar = new HashMap<>();
            cookieStore.put(host, jar);
        }
        for (Map.Entry<String, List<String>> e : headers.entrySet()) {
            if (e.getKey() != null && e.getKey().equalsIgnoreCase("set-cookie") && e.getValue() != null) {
                for (String sc : e.getValue()) {
                    if (sc == null) continue;
                    String kv = sc.split(";")[0].trim();
                    int eq = kv.indexOf('=');
                    if (eq > 0) {
                        jar.put(kv.substring(0, eq).trim(), kv.substring(eq + 1).trim());
                    }
                }
            }
        }
    }

    private synchronized String loadCookieHeader(String host) {
        Map<String, String> jar = cookieStore.get(host);
        if (jar == null || jar.isEmpty()) return null;
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : jar.entrySet()) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(e.getKey()).append("=").append(e.getValue());
        }
        return sb.toString();
    }

    private synchronized void clearCookies() {
        cookieStore.clear();
    }

    private static String readBody(HttpURLConnection conn) throws IOException {
        InputStream in;
        try {
            in = conn.getInputStream();
        } catch (IOException e) {
            in = conn.getErrorStream();
            if (in == null) throw e;
        }
        String enc = conn.getContentEncoding();
        if (enc != null && enc.toLowerCase().contains("gzip")) {
            in = new GZIPInputStream(in);
        }
        try (InputStream s = in; ByteArrayOutputStream bo = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = s.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toString("UTF-8");
        }
    }

    private synchronized String getChuniFormToken() {
        Map<String, String> jar = cookieStore.get("chunithm.wahlap.com");
        if (jar == null || jar.isEmpty()) return null;
        if (jar.containsKey("_t")) return jar.get("_t");
        for (String v : jar.values()) {
            if (v != null && !v.isEmpty()) return v;
        }
        return null;
    }

    public String getWechatAuthUrl() throws IOException {
        return getWechatAuthUrl("maimai-dx");
    }

    public String getWechatAuthUrl(String game) throws IOException {
        String targetGame = "chunithm".equals(game) ? "chunithm" : "maimai-dx";
        String current = "https://tgk-wcaime.wahlap.com/wc_auth/oauth/authorize/" + targetGame;
        for (int hop = 0; hop < 10; hop++) {
            URL u = new URL(current);
            HttpURLConnection conn = (HttpURLConnection) u.openConnection();
            try {
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(60000);
                conn.setReadTimeout(60000);
                conn.setInstanceFollowRedirects(false);
                conn.setRequestProperty("Cache-Control", "no-cache");
                if (hop == 0) {
                    conn.setRequestProperty("Upgrade-Insecure-Requests", "1");
                    conn.setRequestProperty("User-Agent",
                            "Mozilla/5.0 (Linux; Android 12; IN2010 Build/RKQ1.211119.001; wv) "
                                    + "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/86.0.4240.99 "
                                    + "XWEB/4317 MMWEBSDK/20220903 Mobile Safari/537.36 MMWEBID/363 "
                                    + "MicroMessenger/8.0.28.2240(0x28001C57) WeChat/arm64 Weixin NetType/WIFI Language/zh_CN ABI/arm64");
                    conn.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
                    conn.setRequestProperty("X-Requested-With", "com.tencent.mm");
                    conn.setRequestProperty("Accept-Encoding", "gzip, deflate");
                    conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en-US;q=0.8,en;q=0.7");
                }
                String ck = loadCookieHeader(u.getHost());
                if (ck != null) conn.setRequestProperty("Cookie", ck);

                int code = conn.getResponseCode();
                saveCookies(u.getHost(), conn.getHeaderFields());
                if (code >= 300 && code < 400) {
                    String loc = conn.getHeaderField("Location");
                    if (loc != null && !loc.isEmpty()) {
                        current = new URL(u, loc).toString();
                        continue;
                    }
                }
                readBody(conn);
                break;
            } finally {
                conn.disconnect();
            }
        }
        String url = current.replace("redirect_uri=https", "redirect_uri=http");
        Log.d(TAG, "Auth url:" + url);
        return url;
    }

    public void fetchAndUploadData(String username, String password, Set<Integer> difficulties, String wechatAuthUrl) {
        fetchAndUploadData(username, password, true, "", false, difficulties, wechatAuthUrl);
    }

    public void fetchAndUploadData(String username, String password, boolean uploadDf,
                                   String lxnsToken, boolean uploadLxns,
                                   Set<Integer> difficulties, String wechatAuthUrl) {
        if (wechatAuthUrl.startsWith("http://")) {
            wechatAuthUrl = wechatAuthUrl.replaceFirst("http://", "https://");
        }
        clearCookies();

        try {
            CrawlerCaller.startAuth();
            CrawlerCaller.writeLog("开始登录net，请稍后...");
            loginWechat(wechatAuthUrl);
            CrawlerCaller.writeLog("登陆完成");
        } catch (Exception error) {
            CrawlerCaller.writeLog("登陆时出现错误:");
            CrawlerCaller.onError(error);
            return;
        }

        boolean doDf = uploadDf && username != null && !username.isEmpty() && password != null && !password.isEmpty();
        boolean doLx = uploadLxns && lxnsToken != null && !lxnsToken.trim().isEmpty();
        if (!doDf && !doLx) {
            CrawlerCaller.onError(new IllegalStateException("未配置水鱼账号或落雪个人 API 密钥"));
            return;
        }

        try {
            if (doLx) {
                uploadLxnsExtraPages(lxnsToken);
            }
            fetchAndUploadAll(username, password, doDf, lxnsToken, doLx, difficulties);
            CrawlerCaller.writeLog("maimai 数据更新完成");
            CrawlerCaller.finishUpdate();
        } catch (Exception error) {
            CrawlerCaller.writeLog("maimai 数据更新时出现错误:");
            CrawlerCaller.onError(error);
        }
    }

    /**
     * CHUNITHM WeChat OAuth -> serial CHUNITHM-NET crawl -> LXNS Personal API HTML upload.
     * Supports BASIC..ULTIMA (POST send* + GET musicGenre/*), WORLD'S END, playlog & playerData.
     */
    public void fetchAndUploadChunithmData(String lxnsToken, Set<Integer> difficulties, String wechatAuthUrl) {
        if (wechatAuthUrl != null && wechatAuthUrl.startsWith("http://")) {
            wechatAuthUrl = wechatAuthUrl.replaceFirst("http://", "https://");
        }
        clearCookies();

        String cleanToken = lxnsToken == null ? "" : lxnsToken.trim();
        if (cleanToken.isEmpty()) {
            CrawlerCaller.onError(new IllegalStateException("未配置落雪个人 API 密钥"));
            return;
        }

        try {
            CrawlerCaller.startAuth();
            CrawlerCaller.writeLog("开始登录中二节奏 NET，请稍后...");
            loginWechat(wechatAuthUrl);
            CrawlerCaller.writeLog("中二节奏登录完成");
        } catch (Exception error) {
            CrawlerCaller.writeLog("中二登录时出现错误:");
            CrawlerCaller.onError(error);
            return;
        }

        try {
            List<Integer> sorted = new ArrayList<>();
            if (difficulties != null) sorted.addAll(difficulties);
            Collections.sort(sorted);

            for (int diff : sorted) {
                if (diff < 0 || diff >= CHUNI_GET_URLS.length) continue;
                fetchAndUploadChuniSingle(cleanToken, diff, 1);
                try { Thread.sleep(1200); } catch (InterruptedException ignore) {}
            }

            // Best-effort profile sync (home/playerData)
            try {
                CrawlerCaller.writeLog("正在获取中二玩家资料 (home/playerData)...");
                String profileHtml = fetchWahlapPage(CHUNI_BASE + "/home/playerData");
                if (profileHtml.length() >= 200) {
                    String msg = LxnsApi.uploadChunithmHtml(cleanToken, profileHtml);
                    CrawlerCaller.writeLog("落雪中二玩家资料" + msg);
                } else {
                    CrawlerCaller.writeLog("中二玩家资料页内容异常，已跳过");
                }
            } catch (Exception e) {
                CrawlerCaller.writeLog("中二玩家资料上传跳过：" + e.getMessage());
            }

            CrawlerCaller.writeLog("中二节奏数据上传落雪完成");
            CrawlerCaller.finishUpdate();
        } catch (Exception error) {
            CrawlerCaller.writeLog("中二节奏数据更新时出现错误:");
            CrawlerCaller.onError(error);
        }
    }

    private void fetchAndUploadChuniSingle(String lxnsToken, int diff, int retryCount) {
        String label = CHUNI_DIFF_NAMES[diff];
        CrawlerCaller.writeLog("开始获取中二 " + label + " 数据 (落雪)");
        try {
            if (diff < 5) {
                String token = getChuniFormToken();
                postChuniGenreFilter(CHUNI_BASE + CHUNI_POST_URLS[diff], token);
            }
            String html = fetchWahlapPage(CHUNI_BASE + CHUNI_GET_URLS[diff]);
            if (html.length() < 200) {
                CrawlerCaller.writeLog("中二 " + label + " 页面内容异常，已跳过（请确认在微信中打开链接完成授权）");
                return;
            }
            CrawlerCaller.writeLog("中二 " + label + " 页面已获取（" + html.length() + " 字节），正在上传落雪...");
            String msg = LxnsApi.uploadChunithmHtml(lxnsToken, html);
            CrawlerCaller.writeLog("落雪中二 " + label + "：" + msg);
        } catch (Exception e) {
            String em = e.getMessage() == null ? "" : e.getMessage();
            CrawlerCaller.writeLog("落雪中二 " + label + " 出错: " + em);
            boolean fatal = em.contains("401") || em.contains("无效") || em.contains("绑定玩家");
            if (!fatal && retryCount < MAX_RETRY_COUNT) {
                CrawlerCaller.writeLog("落雪中二 " + label + " 第 " + retryCount + " 次重试");
                fetchAndUploadChuniSingle(lxnsToken, diff, retryCount + 1);
            } else {
                CrawlerCaller.writeLog("中二 " + label + " 上传失败！");
            }
        }
    }

    private void postChuniGenreFilter(String urlStr, String formToken) throws IOException {
        HttpURLConnection conn = null;
        try {
            URL u = new URL(urlStr);
            conn = (HttpURLConnection) u.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(60000);
            conn.setReadTimeout(60000);
            conn.setInstanceFollowRedirects(false);
            conn.setDoOutput(true);
            conn.setRequestProperty("Cache-Control", "no-cache");
            conn.setRequestProperty("User-Agent", WX_WINDOWS_UA);
            conn.setRequestProperty("Accept-Encoding", "gzip, deflate");
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            String ck = loadCookieHeader(u.getHost());
            if (ck != null) conn.setRequestProperty("Cookie", ck);

            String body = "genre=99" + (formToken != null && !formToken.isEmpty()
                    ? "&token=" + URLEncoder.encode(formToken, "UTF-8") : "");
            byte[] bytes = body.getBytes("UTF-8");
            try (OutputStream os = conn.getOutputStream()) {
                os.write(bytes);
                os.flush();
            }
            conn.getResponseCode();
            saveCookies(u.getHost(), conn.getHeaderFields());
            readBody(conn);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private void loginWechat(String wechatAuthUrl) throws Exception {
        String current = wechatAuthUrl;
        int lastCode = 200;
        String pendingLocation = null;

        for (int hop = 0; hop < 10; hop++) {
            URL u = new URL(current);
            HttpURLConnection conn = (HttpURLConnection) u.openConnection();
            try {
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(120000);
                conn.setReadTimeout(120000);
                conn.setInstanceFollowRedirects(false);
                conn.setRequestProperty("Connection", "keep-alive");
                conn.setRequestProperty("Upgrade-Insecure-Requests", "1");
                conn.setRequestProperty("User-Agent", WX_WINDOWS_UA);
                conn.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/webp,*/*;q=0.8");
                conn.setRequestProperty("Accept-Encoding", "gzip, deflate");
                conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en-US;q=0.8,en;q=0.7");
                conn.setRequestProperty("Cache-Control", "no-cache");
                String ck = loadCookieHeader(u.getHost());
                if (ck != null) conn.setRequestProperty("Cookie", ck);

                lastCode = conn.getResponseCode();
                saveCookies(u.getHost(), conn.getHeaderFields());
                pendingLocation = conn.getHeaderField("Location");
                readBody(conn);

                if (lastCode >= 300 && lastCode < 400 && pendingLocation != null && !pendingLocation.isEmpty()) {
                    String next = new URL(u, pendingLocation).toString();
                    // Stop following if redirecting back to localhost HttpRedirectServer
                    if (next.contains("127.0.0.1") || next.contains("localhost")) {
                        break;
                    }
                    current = next;
                    continue;
                }
                break;
            } finally {
                conn.disconnect();
            }
        }

        CrawlerCaller.writeLog(String.valueOf(lastCode));
        if (lastCode >= 400) {
            Exception ex = new Exception("登陆时出现错误，请重试！");
            CrawlerCaller.onError(ex);
            throw ex;
        }
    }

    private void uploadLxnsExtraPages(String lxnsToken) {
        String[][] extras = {
                {"玩家信息", "https://maimai.wahlap.com/maimai-mobile/friend/userFriendCode/"},
                {"最近游玩记录", "https://maimai.wahlap.com/maimai-mobile/record/"}
        };
        for (String[] pair : extras) {
            try {
                CrawlerCaller.writeLog("正在获取落雪" + pair[0] + "...");
                String html = fetchWahlapPage(pair[1]);
                String msg = LxnsApi.uploadPlayerHtml(lxnsToken, html);
                CrawlerCaller.writeLog("落雪" + pair[0] + "上传：" + msg);
            } catch (Exception e) {
                CrawlerCaller.writeLog("落雪" + pair[0] + "上传失败：" + e.getMessage());
            }
        }
    }

    private String fetchWahlapPage(String urlStr) throws IOException {
        HttpURLConnection conn = null;
        try {
            URL u = new URL(urlStr);
            conn = (HttpURLConnection) u.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(120000);
            conn.setReadTimeout(120000);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("Cache-Control", "no-cache");
            conn.setRequestProperty("User-Agent", WX_WINDOWS_UA);
            conn.setRequestProperty("Accept-Encoding", "gzip, deflate");
            String ck = loadCookieHeader(u.getHost());
            if (ck != null) conn.setRequestProperty("Cookie", ck);

            int code = conn.getResponseCode();
            saveCookies(u.getHost(), conn.getHeaderFields());
            String body = readBody(conn);
            if (code >= 300) {
                String loc = conn.getHeaderField("Location");
                throw new IOException("会话异常或重定向 HTTP " + code + (loc != null ? " -> " + loc : ""));
            }
            return body;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private void fetchAndUploadAll(final String username, final String password, final boolean doDf,
                                   final String lxnsToken, final boolean doLx, Set<Integer> difficulties) {
        ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, difficulties.size()));
        List<Future<Void>> tasks = new ArrayList<>();
        for (final Integer diff : difficulties) {
            tasks.add(pool.submit(new Callable<Void>() {
                public Void call() {
                    if (doDf) fetchAndUploadDiff(username, password, diff, 1);
                    if (doLx) fetchAndUploadDiffLxns(lxnsToken, diff, 1);
                    return null;
                }
            }));
        }
        for (Future<Void> f : tasks) {
            try { f.get(); } catch (Exception ignore) {}
        }
        pool.shutdown();
    }

    private void fetchAndUploadDiff(String username, String password, int diff, int retryCount) {
        CrawlerCaller.writeLog("开始获取 " + diffMap.get(diff) + " 难度的数据 (水鱼)");
        try {
            String data = fetchWahlapPage("https://maimai.wahlap.com/maimai-mobile/record/musicGenre/search/?genre=99&diff=" + diff);
            CrawlerCaller.writeLog(diffMap.get(diff) + " 难度的数据已获取，正在上传至水鱼查分器");
            uploadData(diff, "<login><u>" + username + "</u><p>" + password + "</p></login>" + data, 1);
        } catch (Exception e) {
            CrawlerCaller.writeLog("获取 " + diffMap.get(diff) + " 难度数据时出现错误: " + e);
            if (retryCount < MAX_RETRY_COUNT) {
                CrawlerCaller.writeLog("进行第" + retryCount + "次重试");
                fetchAndUploadDiff(username, password, diff, retryCount + 1);
            } else {
                CrawlerCaller.writeLog(diffMap.get(diff) + "难度数据更新失败！");
            }
        }
    }

    private void fetchAndUploadDiffLxns(String lxnsToken, int diff, int retryCount) {
        CrawlerCaller.writeLog("开始获取 " + diffMap.get(diff) + " 难度数据 (落雪)");
        try {
            String url = "https://maimai.wahlap.com/maimai-mobile/record/musicSort/search/?search=V&sort=1&playCheck=on&diff=" + diff;
            String html = fetchWahlapPage(url);
            CrawlerCaller.writeLog(diffMap.get(diff) + " 落雪页面已获取，正在上传至落雪查分器");
            String msg = LxnsApi.uploadDiffHtmlWithScoreFallback(lxnsToken, diff, html);
            CrawlerCaller.writeLog("落雪 " + diffMap.get(diff) + " 上传状态：" + msg);
        } catch (Exception e) {
            CrawlerCaller.writeLog("落雪 " + diffMap.get(diff) + " 传分出错: " + e.getMessage());
            if (retryCount < MAX_RETRY_COUNT) {
                CrawlerCaller.writeLog("落雪 " + diffMap.get(diff) + " 第" + retryCount + "次重试");
                fetchAndUploadDiffLxns(lxnsToken, diff, retryCount + 1);
            } else {
                CrawlerCaller.writeLog("落雪 " + diffMap.get(diff) + " 难度数据更新失败！");
            }
        }
    }

    private void uploadData(int diff, String data, int retryCount) {
        HttpURLConnection conn = null;
        try {
            URL u = new URL("https://www.diving-fish.com/api/pageparser/page");
            conn = (HttpURLConnection) u.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(120000);
            conn.setReadTimeout(120000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "text/plain; charset=UTF-8");
            conn.setRequestProperty("Cache-Control", "no-cache");
            byte[] bytes = data.getBytes("UTF-8");
            try (OutputStream os = conn.getOutputStream()) {
                os.write(bytes);
            }
            String result = readBody(conn);
            CrawlerCaller.writeLog(diffMap.get(diff) + " 难度数据上传状态：" + result);
        } catch (Exception e) {
            CrawlerCaller.writeLog("上传 " + diffMap.get(diff) + " 分数数据至水鱼查分器时出现错误: " + e);
            if (retryCount < MAX_RETRY_COUNT) {
                CrawlerCaller.writeLog("进行第" + retryCount + "次重试");
                uploadData(diff, data, retryCount + 1);
            } else {
                CrawlerCaller.writeLog(diffMap.get(diff) + "难度数据上传失败！");
            }
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
