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
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * LXNS (落雪咖啡屋) Maimai DX Personal API client
 * per https://maimai.lxns.net/docs/api/maimai#%E4%B8%AA%E4%BA%BA-api
 *
 * Auth header: X-User-Token: <personal_api_token>
 * Endpoints:
 *  - GET  /api/v0/user/maimai/player
 *  - GET  /api/v0/user/maimai/player/scores
 *  - POST /api/v0/user/maimai/player/scores
 *  - POST /api/v0/user/maimai/player/html
 */
public class LxnsApi {

    public static final String BASE = "https://maimai.lxns.net";
    private static final String UA = "maimai-library/1.2.1 (LXNS-Personal-Client)";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static class HttpResult {
        final int code;
        final String body;
        HttpResult(int code, String body) { this.code = code; this.body = body; }
    }

    /**
     * Fetches player info + all scores using LXNS Personal API (X-User-Token)
     * and persists them in ProberPrefs' unified records cache.
     */
    private static final ExecutorService NET_POOL = Executors.newFixedThreadPool(4);

    public static void syncPersonalScoresAsync(final Context ctx, final String token,
                                               final DataSourceManager.UpdateCallback cb) {
        final String cleanToken = token == null ? "" : token.trim();
        if (cleanToken.isEmpty()) {
            MAIN.post(new Runnable() {
                public void run() { if (cb != null) cb.onDone(false, "请输入落雪个人 API 密钥"); }
            });
            return;
        }
        NET_POOL.execute(new Runnable() {
            public void run() {
                try {
                    Model.ensureLoaded(ctx);

                    // Fetch player profile and scores concurrently (gzip enabled)
                    Future<HttpResult> playerFuture = NET_POOL.submit(new Callable<HttpResult>() {
                        public HttpResult call() throws Exception {
                            return httpRequest(BASE + "/api/v0/user/maimai/player", "GET", cleanToken, null, null);
                        }
                    });
                    Future<HttpResult> scoresFuture = NET_POOL.submit(new Callable<HttpResult>() {
                        public HttpResult call() throws Exception {
                            return httpRequest(BASE + "/api/v0/user/maimai/player/scores", "GET", cleanToken, null, null);
                        }
                    });

                    String nickname = "";
                    int lxRating = 0;
                    try {
                        JSONObject playerJson = parseEnvelope(playerFuture.get(), false);
                        if (playerJson != null) {
                            JSONObject pData = playerJson.optJSONObject("data");
                            if (pData != null) {
                                nickname = optStr(pData, "name");
                                lxRating = pData.optInt("rating", 0);
                            }
                        }
                    } catch (Exception ignore) {}

                    HttpResult scoresRes = scoresFuture.get();
                    JSONObject scoresJson = parseEnvelope(scoresRes, true);
                    JSONArray arr = scoresJson.optJSONArray("data");
                    if (arr == null || arr.length() == 0) {
                        throw new Exception("落雪账户暂无成绩数据");
                    }

                    JSONArray outRecords = new JSONArray();
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject conv = convertLxnsScoreToProber(arr.optJSONObject(i));
                        if (conv != null) outRecords.put(conv);
                    }
                    if (outRecords.length() == 0) {
                        throw new Exception("未解析到有效成绩记录");
                    }

                    JSONObject unified = new JSONObject();
                    unified.put("nickname", nickname.isEmpty() ? "LXNS用户" : nickname);
                    if (lxRating > 0) unified.put("rating", lxRating);
                    unified.put("records", outRecords);

                    ProberPrefs.setLxnsToken(ctx, cleanToken);
                    if (!nickname.isEmpty()) ProberPrefs.saveDivingFishNickname(ctx, nickname);
                    ProberPrefs.saveCachedRecords(ctx, unified.toString());

                    final String msg = "落雪个人 API 同步成功："
                            + (nickname.isEmpty() ? "" : nickname + " · ")
                            + outRecords.length() + " 条成绩";
                    MAIN.post(new Runnable() {
                        public void run() { if (cb != null) cb.onDone(true, msg); }
                    });
                } catch (final Exception e) {
                    MAIN.post(new Runnable() {
                        public void run() { if (cb != null) cb.onDone(false, e.getMessage()); }
                    });
                }
            }
        });
    }

    /**
     * Uploads raw maimai-mobile HTML to LXNS Personal API:
     * POST /api/v0/user/maimai/player/html
     */
    public static String uploadPlayerHtml(String token, String htmlBody) throws Exception {
        if (token == null || token.trim().isEmpty()) throw new Exception("未设置落雪个人 API 密钥");
        HttpResult res = httpRequest(BASE + "/api/v0/user/maimai/player/html", "POST",
                token.trim(), "text/plain; charset=UTF-8", htmlBody == null ? "" : htmlBody);
        JSONObject env = parseEnvelope(res, true);
        JSONArray changes = env.optJSONArray("data");
        if (changes != null) return "HTTP " + res.code + "（更新 " + changes.length() + " 条变化）";
        return "HTTP " + res.code + " 成功";
    }

    /**
     * Uploads raw CHUNITHM-NET HTML to LXNS Personal API:
     * POST /api/v0/user/chunithm/player/html
     */
    public static String uploadChunithmHtml(String token, String htmlBody) throws Exception {
        if (token == null || token.trim().isEmpty()) throw new Exception("未设置落雪个人 API 密钥");
        HttpResult res = httpRequest(BASE + "/api/v0/user/chunithm/player/html", "POST",
                token.trim(), "text/plain; charset=UTF-8", htmlBody == null ? "" : htmlBody);
        JSONObject env = parseEnvelope(res, true);
        JSONArray changes = env != null ? env.optJSONArray("data") : null;
        if (changes != null) return "上传成功（" + changes.length() + " 条变化）";
        return "上传成功";
    }

    /**
     * Uploads diff HTML to LXNS via /api/v0/user/maimai/player/html first;
     * if /html rejects (404/405/403), parses HTML into Score[] and posts to
     * POST /api/v0/user/maimai/player/scores per LXNS Personal API spec.
     */
    public static String uploadDiffHtmlWithScoreFallback(String token, int diffIndex, String htmlBody) throws Exception {
        if (token == null || token.trim().isEmpty()) throw new Exception("未设置落雪个人 API 密钥");
        String cleanToken = token.trim();
        HttpResult res = httpRequest(BASE + "/api/v0/user/maimai/player/html", "POST",
                cleanToken, "text/plain; charset=UTF-8", htmlBody == null ? "" : htmlBody);
        if (res.code >= 200 && res.code < 300) {
            JSONObject env = parseEnvelope(res, false);
            if (env != null && env.optBoolean("success", true)) {
                JSONArray changes = env.optJSONArray("data");
                return "HTML 上传成功" + (changes != null ? "（" + changes.length() + " 条变化）" : "");
            }
        }
        // Check if auth failed vs HTML route unsupported -> only fallback if not 401 token error
        if (res.code == 401) {
            parseEnvelope(res, true); // throws clear unauthorized error
        }

        // Fallback: parse HTML scores -> POST /api/v0/user/maimai/player/scores
        JSONArray scores = parseMusicHtmlToLxnsScores(htmlBody, diffIndex);
        if (scores.length() == 0) {
            // Re-throw original /html error if nothing parsed locally
            parseEnvelope(res, true);
            return "无新增成绩可上传";
        }
        JSONObject body = new JSONObject();
        body.put("scores", scores);
        HttpResult scRes = httpRequest(BASE + "/api/v0/user/maimai/player/scores", "POST",
                cleanToken, "application/json; charset=UTF-8", body.toString());
        JSONObject scEnv = parseEnvelope(scRes, true);
        JSONArray changes = scEnv.optJSONArray("data");
        return "JSON 上传 " + scores.length() + " 条" + (changes != null ? "（" + changes.length() + " 条变化）" : "");
    }

    private static JSONObject parseEnvelope(HttpResult res, boolean throwOnError) throws Exception {
        JSONObject o = null;
        try {
            if (res.body != null && res.body.trim().startsWith("{")) {
                o = new JSONObject(res.body);
            }
        } catch (Exception ignore) {}

        if (res.code >= 200 && res.code < 300 && (o == null || o.optBoolean("success", true))) {
            return o;
        }
        if (!throwOnError) return null;
        String msg = o != null ? optStr(o, "message") : "";
        if (res.code == 401) throw new Exception("落雪密钥无效或无权限 (401" + (msg.isEmpty() ? "" : ": " + msg) + ")");
        if (!msg.isEmpty()) throw new Exception("LXNS HTTP " + res.code + ": " + msg);
        throw new Exception("LXNS 请求失败 (HTTP " + res.code + ")");
    }

    /**
     * Converts one LXNS Score JSON object into Diving-Fish compatible record JSON
     * used across ProberActivity, VersionCheckActivity, LevelCheckActivity & DetailActivity.
     */
    /**
     * Fetches public LXNS song/list?notes=false to keep B15 song scope (and fallback ds constants)
     * aligned with LXNS regardless of whether the user logs in with Diving-Fish or LXNS.
     */
    public static boolean refreshB15ScopeSync(Context ctx, boolean force) {
        if (ctx == null) return false;
        java.io.File out = new java.io.File(ctx.getApplicationContext().getFilesDir(), "lxns_song_scope.json");
        long ttlMs = 12L * 3600L * 1000L;
        if (!force && out.exists() && out.length() > 100
                && (System.currentTimeMillis() - out.lastModified() < ttlMs)) {
            if (Model.LXNS_B15_IDS.isEmpty()) Model.loadLxnsScopeCache(ctx);
            return true;
        }
        try {
            HttpResult res = httpRequest(BASE + "/api/v0/maimai/song/list?notes=false", "GET", "", null, null);
            if (res.code >= 200 && res.code < 300 && res.body != null && res.body.length() > 1000) {
                JSONObject root = new JSONObject(res.body);
                if (root.has("songs") && root.has("versions")) {
                    try (java.io.FileOutputStream fos = new java.io.FileOutputStream(out)) {
                        fos.write(res.body.getBytes("UTF-8"));
                    }
                    Model.ensureLoaded(ctx);
                    Model.updateB15ScopeFromLxns(root);
                    return true;
                }
            }
        } catch (Exception ignore) {}
        return false;
    }

    private static JSONObject convertLxnsScoreToProber(JSONObject o) {
        if (o == null) return null;
        try {
            int baseId = o.optInt("id", 0);
            String rawType = optStr(o, "type");
            if (rawType.isEmpty()) rawType = "dx";
            String dfType = "standard".equalsIgnoreCase(rawType) ? "SD" : "DX";

            // In LXNS, standard & dx share id < 10000; utage > 100000. Diving-Fish DX uses id + 10000.
            int dfId = ("DX".equals(dfType) && baseId > 0 && baseId < 10000) ? (baseId + 10000) : baseId;
            int lvIdx = o.optInt("level_index", 3);
            double achi = o.optDouble("achievements", 0);
            String title = optStr(o, "song_name");
            String lv = optStr(o, "level");
            double ds = 0;

            Model.Song s = Model.findByUnionSong(dfId, title);
            if (s == null && baseId > 0) s = Model.findByUnionSong(baseId, title);
            if (s != null) {
                if (title.isEmpty()) title = s.title;
                for (Model.Sheet sh : s.sheets) {
                    boolean typeMatch = "DX".equals(dfType)
                            ? "DX".equalsIgnoreCase(sh.type)
                            : ("STD".equalsIgnoreCase(sh.type) || "SD".equalsIgnoreCase(sh.type));
                    if (typeMatch && sheetDiffIdx(sh.diff) == lvIdx) {
                        if (sh.id > 0) dfId = sh.id;
                        if (sh.hasInternal) ds = sh.internal;
                        if (lv.isEmpty() && sh.level != null) lv = sh.level;
                        break;
                    }
                }
            }

            if (ds <= 0) {
                ds = Model.getLxnsChartDs(dfId, lvIdx);
            }
            JSONObject out = new JSONObject();
            out.put("song_id", dfId);
            out.put("title", title);
            out.put("type", dfType);
            out.put("level", lv);
            out.put("level_index", lvIdx);
            out.put("level_label", diffNameForIndex(lvIdx));
            out.put("ds", ds);
            out.put("achievements", achi);
            out.put("dxScore", o.optInt("dx_score", 0));
            out.put("fc", optStr(o, "fc"));
            out.put("fs", optStr(o, "fs"));
            out.put("rate", optStr(o, "rate"));

            int ra = (int) Math.floor(o.optDouble("dx_rating", 0));
            if (ds > 0) {
                int calc = RatingCalc.achievementToRating((int) Math.round(ds * 10.0), (int) Math.round(achi * 10000.0));
                if (ra <= 0) ra = calc;
            }
            out.put("ra", ra);
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    /** Lightweight HTML parser fallback extracting played scores from maimai-mobile musicSort/musicGenre HTML. */
    private static JSONArray parseMusicHtmlToLxnsScores(String html, int diffIndex) {
        JSONArray out = new JSONArray();
        if (html == null || html.isEmpty()) return out;
        String[] blocks = html.split("class=[\"'][^\"']*\\bw_450\\b[^\"']*\\bm_15\\b");
        Pattern namePat = Pattern.compile("class=[\"'][^\"']*\\bmusic_name_block\\b[^\"']*[\"'][^>]*>(.*?)</div>", Pattern.DOTALL);
        Pattern lvPat = Pattern.compile("class=[\"'][^\"']*\\bmusic_lv_block\\b[^\"']*[\"'][^>]*>([^<]+)<", Pattern.DOTALL);
        Pattern achiPat = Pattern.compile("(\\d{1,3}\\.\\d{4})%");
        Pattern dxScorePat = Pattern.compile("music_score_block\\s+w_190[^>]*>\\s*([\\d,]+)\\s*/\\s*[\\d,]+");
        Set<String> seen = new HashSet<>();

        for (int i = 1; i < blocks.length; i++) {
            String blk = blocks[i];
            int cut = blk.indexOf("<div class=\"clearfix\"></div>\n</div>");
            if (cut > 0 && cut < 4000) blk = blk.substring(0, cut);

            Matcher nm = namePat.matcher(blk);
            if (!nm.find()) continue;
            String title = android.text.Html.fromHtml(nm.group(1)).toString().trim();

            Matcher am = achiPat.matcher(blk);
            if (!am.find()) continue;
            double achi;
            try { achi = Double.parseDouble(am.group(1)); } catch (Exception e) { continue; }

            String htmlLv = "";
            Matcher lvm = lvPat.matcher(blk);
            if (lvm.find()) htmlLv = lvm.group(1).trim();

            String type = blk.contains("music_dx.png") ? "dx" : "standard";
            int lxId = resolveLxIdFromLibrary(title, type, diffIndex, htmlLv);
            if (lxId <= 0) continue;

            String dedupeKey = lxId + ":" + type + ":" + diffIndex;
            if (seen.contains(dedupeKey)) continue;
            seen.add(dedupeKey);

            int dxScore = 0;
            Matcher dm = dxScorePat.matcher(blk);
            if (dm.find()) {
                try { dxScore = Integer.parseInt(dm.group(1).replace(",", "")); } catch (Exception ignore) {}
            }

            String fc = null;
            if (blk.contains("music_icon_app.png")) fc = "app";
            else if (blk.contains("music_icon_ap.png")) fc = "ap";
            else if (blk.contains("music_icon_fcp.png")) fc = "fcp";
            else if (blk.contains("music_icon_fc.png")) fc = "fc";

            String fs = null;
            if (blk.contains("music_icon_fsdp.png")) fs = "fsdp";
            else if (blk.contains("music_icon_fsd.png")) fs = "fsd";
            else if (blk.contains("music_icon_fsp.png")) fs = "fsp";
            else if (blk.contains("music_icon_fs.png")) fs = "fs";
            else if (blk.contains("music_icon_sync.png")) fs = "sync";

            try {
                JSONObject item = new JSONObject();
                item.put("id", lxId);
                item.put("type", type);
                item.put("level_index", diffIndex);
                item.put("achievements", achi);
                item.put("fc", fc != null ? fc : JSONObject.NULL);
                item.put("fs", fs != null ? fs : JSONObject.NULL);
                item.put("dx_score", dxScore);
                out.put(item);
            } catch (Exception ignore) {}
        }
        return out;
    }

    /** Resolves exact LXNS song id, disambiguating same-title songs via chart type, diffIndex and level label. */
    private static int resolveLxIdFromLibrary(String title, String lxType, int diffIndex, String htmlLevel) {
        int fallbackId = -1;
        for (Model.Song cand : Model.SONGS) {
            if (!title.equalsIgnoreCase(cand.title)) continue;
            for (Model.Sheet sh : cand.sheets) {
                if (sh.id <= 0) continue;
                boolean typeMatch = "dx".equals(lxType)
                        ? "DX".equalsIgnoreCase(sh.type)
                        : ("STD".equalsIgnoreCase(sh.type) || "SD".equalsIgnoreCase(sh.type));
                if (!typeMatch) continue;
                int idCandidate = sh.id >= 100000 ? sh.id : (sh.id % 10000);
                if (sheetDiffIdx(sh.diff) == diffIndex) {
                    if (!htmlLevel.isEmpty() && htmlLevel.equalsIgnoreCase(sh.level)) {
                        return idCandidate;
                    }
                    if (fallbackId < 0) fallbackId = idCandidate;
                } else if (fallbackId < 0) {
                    fallbackId = idCandidate;
                }
            }
        }
        return fallbackId;
    }

    private static String optStr(JSONObject o, String key) {
        if (o == null || o.isNull(key)) return "";
        String v = o.optString(key, "");
        return "null".equals(v) ? "" : v.trim();
    }

    private static int sheetDiffIdx(String diff) {
        if ("BASIC".equalsIgnoreCase(diff)) return 0;
        if ("ADVANCED".equalsIgnoreCase(diff)) return 1;
        if ("EXPERT".equalsIgnoreCase(diff)) return 2;
        if ("MASTER".equalsIgnoreCase(diff)) return 3;
        if ("Re:MASTER".equalsIgnoreCase(diff)) return 4;
        return -1;
    }

    private static String diffNameForIndex(int idx) {
        String[] n = {"Basic", "Advanced", "Expert", "Master", "Re:MASTER"};
        return (idx >= 0 && idx < n.length) ? n[idx] : "Master";
    }

    private static HttpResult httpRequest(String urlStr, String method, String token,
                                          String contentType, String body) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod(method);
        conn.setRequestProperty("User-Agent", UA);
        conn.setRequestProperty("Accept-Encoding", "gzip");
        if (token != null && !token.isEmpty()) conn.setRequestProperty("X-User-Token", token);
        if (contentType != null) conn.setRequestProperty("Content-Type", contentType);
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(15000);
        if (body != null) {
            conn.setDoOutput(true);
            byte[] bytes = body.getBytes("UTF-8");
            try (OutputStream os = conn.getOutputStream()) {
                os.write(bytes);
                os.flush();
            }
        }
        try {
            int code = conn.getResponseCode();
            InputStream is = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            String enc = conn.getContentEncoding();
            if (is != null && enc != null && enc.toLowerCase(Locale.ROOT).contains("gzip")) {
                is = new GZIPInputStream(is);
            }
            ByteArrayOutputStream bo = new ByteArrayOutputStream(16384);
            byte[] buf = new byte[8192];
            int n;
            while (is != null && (n = is.read(buf)) > 0) bo.write(buf, 0, n);
            return new HttpResult(code, bo.toString("UTF-8"));
        } finally {
            conn.disconnect();
        }
    }
}
