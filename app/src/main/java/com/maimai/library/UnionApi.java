package com.maimai.library;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client for ReiUnion Open API (https://reiunion.apifox.cn/8072988m0 -> https://union.godserver.cn/).
 */
public class UnionApi {

    public static final String BASE_URL = "https://union.godserver.cn";
    public static final String CDN_BASE = "https://cdn.godserver.cn";
    private static final String UA = "maimai-library/1.0.10 (ReiUnion-Client)";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Map<Integer, List<String>> ALIAS_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, Long> SEARCHED_ALIAS_QUERY_TS = new ConcurrentHashMap<>();
    private static final long QUERY_CACHE_TTL_MS = 60_000L;

    public static class ColItem {
        public final int id;
        public final String name;
        public ColItem(int id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    public static class KaleidxGate {
        public String id = "";
        public String name = "";
        public String image = "";
        public String description = "";
    }

    public interface BitmapCallback {
        void onResult(boolean ok, Bitmap bmp, String err);
    }

    public interface AliasesCallback {
        void onResult(List<String> aliases);
    }

    public interface AliasSearchCallback {
        void onFinished(String query, boolean updatedAny);
    }

    public interface ColCallback {
        void onResult(boolean ok, List<ColItem> icons, List<ColItem> plates, List<ColItem> charas, String err);
    }

    public interface GatesCallback {
        void onResult(boolean ok, List<KaleidxGate> gates, String err);
    }

    public static String cdnIconUrl(int id) {
        return String.format(Locale.US, CDN_BASE + "/resource/static/coll/Icon/UI_Icon_%06d.png", id);
    }

    public static String cdnPlateUrl(int id) {
        return String.format(Locale.US, CDN_BASE + "/resource/static/coll/Plate/UI_Plate_%06d.png", id);
    }

    public static String cdnCharaUrl(int id) {
        return String.format(Locale.US, CDN_BASE + "/resource/static/coll/Chara/UI_Chara_%06d.png", id);
    }

    /** Generates a server-rendered Union Best50 image via /api/union/b50imageDfAndProvideData. */
    public static void generateServerB50Async(final Context ctx,
                                              final List<ProberRecord> oldList,
                                              final List<ProberRecord> newList,
                                              final int type,
                                              final String iconId,
                                              final String plateId,
                                              final String charas,
                                              final CreateBest50.Callback cb) {
        new Thread(new Runnable() {
            public void run() {
                try {
                    JSONObject body = buildDivingFishPayload(ctx, oldList, newList);
                    String query = String.format(Locale.US,
                            "%s/api/union/b50imageDfAndProvideData?iconId=%s&plateId=%s&charas=%s&type=%d",
                            BASE_URL,
                            urlEnc(safeId(iconId, "1")),
                            urlEnc(safeId(plateId, "1")),
                            urlEnc(safeId(charas, "101")),
                            type);
                    byte[] imgBytes = httpPostJsonForBytesWithRetry(query, body.toString(), 28000);
                    Bitmap bmp = BitmapFactory.decodeByteArray(imgBytes, 0, imgBytes.length);
                    if (bmp == null) throw new Exception("服务器返回非图片内容 (" + imgBytes.length + "B)");
                    String time = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.CHINA).format(new Date());
                    final CreateBest50.SaveResult res = CreateBest50.savePicture(ctx, bmp, "best50_union_" + time);
                    bmp.recycle();
                    MAIN.post(new Runnable() {
                        public void run() {
                            if (res != null) {
                                if (cb != null) cb.onDone(true, res, null);
                            } else {
                                if (cb != null) cb.onDone(false, null, "保存图片失败");
                            }
                        }
                    });
                } catch (final Exception e) {
                    MAIN.post(new Runnable() {
                        public void run() {
                            if (cb != null) cb.onDone(false, null, e.getMessage());
                        }
                    });
                }
            }
        }).start();
    }

    private static String safeId(String s, String fallback) {
        if (s == null) return fallback;
        String t = s.trim();
        return t.isEmpty() ? fallback : t;
    }

    private static JSONObject buildDivingFishPayload(Context ctx,
                                                    List<ProberRecord> oldList,
                                                    List<ProberRecord> newList) throws Exception {
        String raw = ProberPrefs.getCachedRecords(ctx);
        JSONObject root = null;
        if (raw != null && !raw.isEmpty()) {
            try { root = new JSONObject(raw); } catch (Exception ignore) {}
        }
        if (root == null) root = new JSONObject();

        String nick = ProberPrefs.getCustomNickname(ctx);
        if (nick == null || nick.isEmpty()) nick = ProberPrefs.getDivingFishNickname(ctx);
        if (nick == null || nick.isEmpty()) nick = root.optString("nickname", "");
        if (nick == null || nick.isEmpty()) nick = ProberPrefs.getUserName(ctx);
        if (nick == null || nick.isEmpty()) nick = "PLAYER";
        root.put("nickname", nick);

        if (!root.has("additional_rating")) root.put("additional_rating", 0);
        if (!root.has("plate")) root.put("plate", "");

        int totalRating = 0;
        JSONArray sdArr = toFilteredRecordArray(oldList, 35);
        JSONArray dxArr = toFilteredRecordArray(newList, 15);
        for (int i = 0; i < sdArr.length(); i++) totalRating += sdArr.getJSONObject(i).optInt("ra", 0);
        for (int i = 0; i < dxArr.length(); i++) totalRating += dxArr.getJSONObject(i).optInt("ra", 0);
        if (totalRating > 0) root.put("rating", totalRating);

        JSONObject charts = new JSONObject();
        charts.put("sd", sdArr);
        charts.put("dx", dxArr);
        root.put("charts", charts);

        // Filter Utage ("[...") records from full records array too
        JSONArray recs = root.optJSONArray("records");
        if (recs != null && recs.length() > 0) {
            JSONArray clean = new JSONArray();
            for (int i = 0; i < recs.length(); i++) {
                JSONObject o = recs.optJSONObject(i);
                if (o == null) continue;
                String t = o.optString("title", "");
                if (t.startsWith("[")) continue;
                clean.put(o);
            }
            root.put("records", clean);
        } else {
            JSONArray combined = new JSONArray();
            for (int i = 0; i < sdArr.length(); i++) combined.put(sdArr.getJSONObject(i));
            for (int i = 0; i < dxArr.length(); i++) combined.put(dxArr.getJSONObject(i));
            root.put("records", combined);
        }
        return root;
    }

    private static JSONArray toFilteredRecordArray(List<ProberRecord> list, int limit) throws Exception {
        JSONArray arr = new JSONArray();
        if (list == null) return arr;
        for (ProberRecord r : list) {
            if (r == null || (r.title != null && r.title.startsWith("["))) continue;
            JSONObject o = new JSONObject();
            o.put("achievements", r.achievements);
            o.put("ds", r.ds);
            o.put("dxScore", r.dxScore);
            o.put("fc", r.fc == null ? "" : r.fc);
            o.put("fs", r.fs == null ? "" : r.fs);
            o.put("level", r.level == null ? "" : r.level);
            o.put("level_index", r.levelIndex);
            o.put("level_label", (r.levelLabel == null || r.levelLabel.isEmpty()) ? r.diffShortLabel() : r.levelLabel);
            o.put("ra", r.computedRating());
            o.put("rate", r.rate == null ? "" : r.rate);
            o.put("song_id", r.songId);
            o.put("title", r.title == null ? "" : r.title);
            o.put("type", (r.type == null || r.type.isEmpty()) ? "DX" : r.type);
            arr.put(o);
            if (arr.length() >= limit) break;
        }
        return arr;
    }

    /** Fetches online community aliases from /api/union/alias?songId=... for candidate DF IDs. */
    public static void fetchAliasesForSongAsync(final List<Integer> dfIds, final AliasesCallback cb) {
        if (dfIds == null || dfIds.isEmpty()) {
            if (cb != null) MAIN.post(new Runnable() { public void run() { cb.onResult(Collections.<String>emptyList()); } });
            return;
        }
        new Thread(new Runnable() {
            public void run() {
                Set<String> merged = new LinkedHashSet<>();
                for (int id : dfIds) {
                    if (id <= 0) continue;
                    merged.addAll(fetchAliasesSync(id, false));
                }
                final List<String> out = new ArrayList<>(merged);
                MAIN.post(new Runnable() {
                    public void run() { if (cb != null) cb.onResult(out); }
                });
            }
        }).start();
    }

    private static List<String> fetchAliasesSync(int dfId, boolean bypassCache) {
        if (dfId <= 0) return Collections.emptyList();
        if (!bypassCache) {
            List<String> cached = ALIAS_CACHE.get(dfId);
            if (cached != null) return cached;
        }
        try {
            byte[] raw = httpGetBytesWithRetry(BASE_URL + "/api/union/alias?songId=" + dfId, 7000);
            String body = new String(raw, "UTF-8").trim();
            if (body.isEmpty()) return Collections.emptyList();
            JSONObject o = new JSONObject(body);
            List<String> list = parseAliasStringArray(o.optJSONArray("alias"));
            ALIAS_CACHE.put(dfId, list);
            return list;
        } catch (Exception ignore) {
            List<String> prev = ALIAS_CACHE.get(dfId);
            return prev != null ? prev : Collections.<String>emptyList();
        }
    }

    private static List<String> parseAliasStringArray(JSONArray arr) {
        List<String> list = new ArrayList<>();
        if (arr == null) return list;
        for (int i = 0; i < arr.length(); i++) {
            String s = arr.optString(i, "").trim();
            if (!s.isEmpty()) list.add(s);
        }
        return list;
    }

    /**
     * Searches Union online aliases (/api/union/alias?alias= & /api/union/q?q=),
     * merges newly discovered aliases into Model.Song on the main thread, and caches them.
     */
    public static void searchOnlineAliasesAsync(final Context ctx, final String query, final AliasSearchCallback cb) {
        final String clean = query == null ? "" : query.trim();
        if (clean.isEmpty()) {
            if (cb != null) MAIN.post(new Runnable() { public void run() { cb.onFinished(clean, false); } });
            return;
        }
        final String key = clean.toLowerCase(Locale.ROOT);
        Long prevTs = SEARCHED_ALIAS_QUERY_TS.get(key);
        if (prevTs != null && (System.currentTimeMillis() - prevTs) < QUERY_CACHE_TTL_MS) {
            if (cb != null) MAIN.post(new Runnable() { public void run() { cb.onFinished(clean, false); } });
            return;
        }
        new Thread(new Runnable() {
            public void run() {
                final List<Model.Song> hitSongs = new ArrayList<>();
                final List<List<String>> hitAliases = new ArrayList<>();
                boolean anyNetworkOk = false;

                // 1) Exact alias query: /api/union/alias?alias=...
                try {
                    byte[] raw = httpGetBytesWithRetry(BASE_URL + "/api/union/alias?alias=" + urlEnc(clean), 7000);
                    anyNetworkOk = true;
                    String body = new String(raw, "UTF-8").trim();
                    if (!body.isEmpty()) {
                        if (body.startsWith("[")) {
                            JSONArray arr = new JSONArray(body);
                            for (int i = 0; i < arr.length(); i++) collectAliasEntry(arr.optJSONObject(i), hitSongs, hitAliases);
                        } else if (body.startsWith("{")) {
                            collectAliasEntry(new JSONObject(body), hitSongs, hitAliases);
                        }
                    }
                } catch (Exception ignore) {}

                // 2) Fuzzy song + alias search: /api/union/q?q=... -> hydrate aliases for matched IDs
                try {
                    byte[] raw = httpGetBytesWithRetry(BASE_URL + "/api/union/q?q=" + urlEnc(clean), 7000);
                    anyNetworkOk = true;
                    String body = new String(raw, "UTF-8").trim();
                    if (body.startsWith("[")) {
                        JSONArray arr = new JSONArray(body);
                        int lim = Math.min(arr.length(), 8);
                        for (int i = 0; i < lim; i++) {
                            JSONObject o = arr.optJSONObject(i);
                            if (o == null) continue;
                            int id = o.optInt("id", 0);
                            String title = o.optString("title", "");
                            Model.Song s = Model.findByUnionSong(id, title);
                            if (s != null) {
                                boolean bypassCache = !s.hay.contains(key);
                                List<String> als = fetchAliasesSync(id, bypassCache);
                                if (!als.isEmpty()) {
                                    hitSongs.add(s);
                                    hitAliases.add(als);
                                }
                            }
                        }
                    }
                } catch (Exception ignore) {}

                if (anyNetworkOk) SEARCHED_ALIAS_QUERY_TS.put(key, System.currentTimeMillis());

                MAIN.post(new Runnable() {
                    public void run() {
                        boolean updated = false;
                        for (int i = 0; i < hitSongs.size(); i++) {
                            if (Model.addOnlineAliases(ctx, hitSongs.get(i), hitAliases.get(i))) {
                                updated = true;
                            }
                        }
                        if (cb != null) cb.onFinished(clean, updated);
                    }
                });
            }
        }).start();
    }

    private static void collectAliasEntry(JSONObject o, List<Model.Song> hitSongs, List<List<String>> hitAliases) {
        if (o == null) return;
        int sid = o.optInt("songId", 0);
        int lxId = o.optInt("lxId", 0);
        String name = o.optString("songName", "");
        Model.Song s = Model.findByUnionSong(sid, name);
        if (s == null && lxId > 0) s = Model.findByUnionSong(lxId, name);
        List<String> als = parseAliasStringArray(o.optJSONArray("alias"));
        if (s != null && !als.isEmpty()) {
            ALIAS_CACHE.put(sid > 0 ? sid : lxId, als);
            hitSongs.add(s);
            hitAliases.add(als);
        }
    }

    /** Fetches collectible items (/api/col/all) with local JSON disk cache. */
    public static void fetchColAllAsync(final Context ctx, final boolean forceRefresh, final ColCallback cb) {
        new Thread(new Runnable() {
            public void run() {
                try {
                    String cached = forceRefresh ? "" : readFile(ctx.getFilesDir(), "union_col_all.json");
                    String raw = cached;
                    if (raw.isEmpty()) {
                        byte[] bytes = httpGetBytesWithRetry(BASE_URL + "/api/col/all", 15000);
                        raw = new String(bytes, "UTF-8");
                        writeFile(ctx.getFilesDir(), "union_col_all.json", raw);
                    }
                    JSONObject o = new JSONObject(raw);
                    final List<ColItem> icons = parseColMap(o.optJSONObject("icon"));
                    final List<ColItem> plates = parseColMap(o.optJSONObject("plate"));
                    final List<ColItem> charas = parseColMap(o.optJSONObject("chara"));
                    MAIN.post(new Runnable() {
                        public void run() { if (cb != null) cb.onResult(true, icons, plates, charas, null); }
                    });
                } catch (final Exception e) {
                    MAIN.post(new Runnable() {
                        public void run() { if (cb != null) cb.onResult(false, null, null, null, e.getMessage()); }
                    });
                }
            }
        }).start();
    }

    private static List<ColItem> parseColMap(JSONObject obj) {
        List<ColItem> out = new ArrayList<>();
        if (obj == null) return out;
        java.util.Iterator<String> it = obj.keys();
        while (it.hasNext()) {
            String k = it.next();
            try {
                int id = Integer.parseInt(k.trim());
                String name = obj.optString(k, "").trim();
                if (!name.isEmpty()) out.add(new ColItem(id, name));
            } catch (Exception ignore) {}
        }
        Collections.sort(out, new Comparator<ColItem>() {
            public int compare(ColItem a, ColItem b) { return Integer.compare(a.id, b.id); }
        });
        return out;
    }

    /** Downloads & caches /api/union/getSongsImageByRomVersion?romVersion=... (2200x2500 PNG). */
    public static void fetchRomSongsImageAsync(final Context ctx, final int romVersion,
                                               final boolean forceRefresh, final BitmapCallback cb) {
        new Thread(new Runnable() {
            public void run() {
                File cacheFile = new File(ctx.getCacheDir(), "union_rom_" + romVersion + ".png");
                try {
                    byte[] bytes = null;
                    if (!forceRefresh && cacheFile.exists() && cacheFile.length() > 10000) {
                        bytes = readBinaryFile(cacheFile);
                    }
                    if (bytes == null || bytes.length < 1024) {
                        String u = BASE_URL + "/api/union/getSongsImageByRomVersion?romVersion=" + romVersion;
                        bytes = httpGetBytesWithRetry(u, 25000);
                        writeBinaryFile(cacheFile, bytes);
                    }
                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    opts.inPreferredConfig = Bitmap.Config.RGB_565;
                    final Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
                    if (bmp == null) {
                        if (cacheFile.exists()) cacheFile.delete();
                        throw new Exception("图片解码失败");
                    }
                    MAIN.post(new Runnable() {
                        public void run() { if (cb != null) cb.onResult(true, bmp, null); }
                    });
                } catch (final Exception e) {
                    MAIN.post(new Runnable() {
                        public void run() { if (cb != null) cb.onResult(false, null, e.getMessage()); }
                    });
                }
            }
        }).start();
    }

    /** Fetches /api/kaleidx/KaleidxGates with local disk cache. */
    public static void fetchKaleidxGatesAsync(final Context ctx, final boolean forceRefresh, final GatesCallback cb) {
        new Thread(new Runnable() {
            public void run() {
                try {
                    String raw = forceRefresh ? "" : readFile(ctx.getFilesDir(), "union_kaleidx_gates.json");
                    if (raw.isEmpty()) {
                        byte[] bytes = httpGetBytesWithRetry(BASE_URL + "/api/kaleidx/KaleidxGates", 12000);
                        raw = new String(bytes, "UTF-8");
                        writeFile(ctx.getFilesDir(), "union_kaleidx_gates.json", raw);
                    }
                    JSONObject o = new JSONObject(raw);
                    JSONArray arr = o.optJSONArray("kaleidxGates");
                    final List<KaleidxGate> gates = new ArrayList<>();
                    if (arr != null) {
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject g = arr.optJSONObject(i);
                            if (g == null) continue;
                            KaleidxGate item = new KaleidxGate();
                            item.id = g.optString("id", "");
                            item.name = g.optString("name", "");
                            item.image = g.optString("image", "");
                            item.description = g.optString("description", "");
                            gates.add(item);
                        }
                    }
                    MAIN.post(new Runnable() {
                        public void run() { if (cb != null) cb.onResult(true, gates, null); }
                    });
                } catch (final Exception e) {
                    MAIN.post(new Runnable() {
                        public void run() { if (cb != null) cb.onResult(false, null, e.getMessage()); }
                    });
                }
            }
        }).start();
    }

    private static byte[] httpGetBytesWithRetry(String urlStr, int readTimeoutMs) throws Exception {
        Exception last = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(urlStr).openConnection();
                conn.setRequestMethod("GET");
                conn.setRequestProperty("User-Agent", UA);
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(readTimeoutMs);
                int code = conn.getResponseCode();
                if (code == 502 || code == 503) {
                    last = new Exception("Union 服务繁忙 (HTTP " + code + ")");
                    try { Thread.sleep(600); } catch (InterruptedException ignore) {}
                    continue;
                }
                if (code >= 400) throw new Exception("HTTP " + code);
                return readAll(conn.getInputStream());
            } catch (Exception e) {
                last = e;
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        throw last != null ? last : new Exception("请求失败");
    }

    private static byte[] httpPostJsonForBytesWithRetry(String urlStr, String jsonBody, int readTimeoutMs) throws Exception {
        Exception last = null;
        byte[] payload = jsonBody.getBytes("UTF-8");
        for (int attempt = 0; attempt < 2; attempt++) {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(urlStr).openConnection();
                conn.setRequestMethod("POST");
                conn.setDoOutput(true);
                conn.setRequestProperty("User-Agent", UA);
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(readTimeoutMs);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(payload);
                    os.flush();
                }
                int code = conn.getResponseCode();
                if (code == 502 || code == 503) {
                    last = new Exception("Union 渲染服务繁忙 (HTTP " + code + ")");
                    try { Thread.sleep(700); } catch (InterruptedException ignore) {}
                    continue;
                }
                if (code >= 400) throw new Exception("HTTP " + code);
                return readAll(conn.getInputStream());
            } catch (Exception e) {
                last = e;
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        throw last != null ? last : new Exception("请求失败");
    }

    private static byte[] readAll(InputStream is) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream(32768);
        byte[] buf = new byte[8192];
        int n;
        while (is != null && (n = is.read(buf)) > 0) bo.write(buf, 0, n);
        return bo.toByteArray();
    }

    private static String urlEnc(String s) {
        try { return URLEncoder.encode(s, "UTF-8"); } catch (Exception e) { return s; }
    }

    private static void writeFile(File dir, String name, String content) {
        try (FileOutputStream fos = new FileOutputStream(new File(dir, name))) {
            fos.write(content.getBytes("UTF-8"));
        } catch (Exception ignore) {}
    }

    private static String readFile(File dir, String name) {
        File f = new File(dir, name);
        if (!f.exists()) return "";
        try {
            return new String(readBinaryFile(f), "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    private static void writeBinaryFile(File f, byte[] data) {
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(data);
        } catch (Exception ignore) {}
    }

    private static byte[] readBinaryFile(File f) throws Exception {
        try (FileInputStream fis = new FileInputStream(f)) {
            return readAll(fis);
        }
    }
}
