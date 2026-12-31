package com.maimai.library;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Manages online updates and monthly check schedules for:
 *  1) Chart/song library data from https://miruku.dxrating.net/api/v1/dxdata
 *  2) Rating / B50 / Version & Level Progress CN song metadata from
 *     https://github.com/CrazyKidCN/maimaiDX-CN-songs-database (maidata.json)
 */
public class DataSourceManager {

    public static final String URL_DXDATA = "https://miruku.dxrating.net/api/v1/dxdata";
    public static final String URL_CRAZYKID_MAIDATA_CDN = "https://cdn.jsdelivr.net/gh/CrazyKidCN/maimaiDX-CN-songs-database@main/maidata.json";
    public static final String URL_CRAZYKID_MAIDATA_RAW = "https://raw.githubusercontent.com/CrazyKidCN/maimaiDX-CN-songs-database/main/maidata.json";
    public static final String URL_CRAZYKID_README_CDN = "https://cdn.jsdelivr.net/gh/CrazyKidCN/maimaiDX-CN-songs-database@main/README.md";
    public static final String URL_CRAZYKID_README_RAW = "https://raw.githubusercontent.com/CrazyKidCN/maimaiDX-CN-songs-database/main/README.md";
    public static final String URL_GITHUB_REPO = "https://github.com/UnknownShell/maimai-library";
    public static final String URL_GITHUB_RELEASES_API = "https://api.github.com/repos/UnknownShell/maimai-library/releases/latest";

    private static final String PREF = "data_source_prefs";
    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public interface UpdateCallback {
        void onDone(boolean ok, String message);
    }

    public interface AppUpdateCallback {
        void onResult(boolean ok, boolean hasUpdate, String latestTag, String releaseName,
                      String notes, String pageUrl, String apkUrl, String err);
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    // 0 = disabled, 1..28 = day of month
    public static int getLibraryCheckDay(Context c) { return prefs(c).getInt("lib_check_day", 1); }
    public static void setLibraryCheckDay(Context c, int day) {
        prefs(c).edit().putInt("lib_check_day", Math.max(0, Math.min(28, day))).apply();
    }
    public static int getB50CheckDay(Context c) { return prefs(c).getInt("b50_check_day", 1); }
    public static void setB50CheckDay(Context c, int day) {
        prefs(c).edit().putInt("b50_check_day", Math.max(0, Math.min(28, day))).apply();
    }

    public static String getLibraryLastTime(Context c) { return prefs(c).getString("lib_last_time", "内置默认库"); }
    public static String getB50DataVersion(Context c) { return prefs(c).getString("b50_data_version", "默认缓存"); }
    public static String getB50LastTime(Context c) { return prefs(c).getString("b50_last_time", "未检查"); }

    public static void resetLibraryToBundled(Context c) {
        File f = new File(c.getApplicationContext().getFilesDir(), "dxdata_library.json");
        if (f.exists()) f.delete();
        prefs(c).edit().remove("lib_last_time").remove("lib_last_month").apply();
        Model.reload(c);
    }

    public static void clearCoverCache(Context c) {
        File dir = new File(c.getApplicationContext().getCacheDir(), "covers");
        if (dir.exists() && dir.isDirectory()) {
            File[] files = dir.listFiles();
            if (files != null) for (File f : files) f.delete();
        }
    }

    public static void checkDueOnStartup(final Context ctx, final UpdateCallback onAnyUpdated) {
        Calendar cal = Calendar.getInstance();
        int dom = cal.get(Calendar.DAY_OF_MONTH);
        final String ym = String.format(Locale.US, "%04d-%02d",
                cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1);

        int libDay = getLibraryCheckDay(ctx);
        final boolean needLib = libDay > 0 && dom >= libDay && !ym.equals(prefs(ctx).getString("lib_last_month", ""));

        int b50Day = getB50CheckDay(ctx);
        String cachedMusic = ProberPrefs.getCachedMusicData(ctx);
        boolean emptyCnCache = cachedMusic == null || cachedMusic.isEmpty();
        final boolean needB50 = b50Day > 0 && (emptyCnCache || (dom >= b50Day && !ym.equals(prefs(ctx).getString("b50_last_month", ""))));

        if (!needLib && !needB50) return;

        EXEC.execute(new Runnable() {
            public void run() {
                final StringBuilder notes = new StringBuilder();
                if (needLib) {
                    try {
                        String msg = updateLibrarySync(ctx);
                        prefs(ctx).edit().putString("lib_last_month", ym).apply();
                        notes.append(msg);
                    } catch (Exception ignore) {}
                }
                if (needB50) {
                    try {
                        String msg = updateB50SourceSync(ctx);
                        prefs(ctx).edit().putString("b50_last_month", ym).apply();
                        if (notes.length() > 0) notes.append("\n");
                        notes.append(msg);
                    } catch (Exception ignore) {}
                }
                if (notes.length() > 0 && onAnyUpdated != null) {
                    final String out = notes.toString();
                    MAIN.post(new Runnable() {
                        public void run() { onAnyUpdated.onDone(true, out); }
                    });
                }
            }
        });
    }

    public static void updateLibraryAsync(final Context ctx, final UpdateCallback cb) {
        EXEC.execute(new Runnable() {
            public void run() {
                try {
                    final String msg = updateLibrarySync(ctx);
                    String ym = new SimpleDateFormat("yyyy-MM", Locale.US).format(new Date());
                    prefs(ctx).edit().putString("lib_last_month", ym).apply();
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

    public static void updateB50SourceAsync(final Context ctx, final UpdateCallback cb) {
        EXEC.execute(new Runnable() {
            public void run() {
                try {
                    final String msg = updateB50SourceSync(ctx);
                    String ym = new SimpleDateFormat("yyyy-MM", Locale.US).format(new Date());
                    prefs(ctx).edit().putString("b50_last_month", ym).apply();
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

    private static String updateLibrarySync(Context ctx) throws Exception {
        String raw = httpGet(URL_DXDATA, "MaimaiLibrary/1.2.2");
        JSONObject dx = new JSONObject(raw);
        JSONArray srcSongs = dx.optJSONArray("songs");
        if (srcSongs == null || srcSongs.length() < 100) {
            throw new Exception("曲库返回数据为空");
        }

        // Preserve bundled readings, acronyms, imageName, sheet ids/designers/notes & fallback multiver constants
        Model.ensureLoaded(ctx);
        Map<String, String> readingById = new HashMap<>();
        Map<String, String> imageById = new HashMap<>();
        Map<String, List<String>> acroById = new HashMap<>();
        Map<String, List<String>> multiverByKey = new HashMap<>();
        Map<String, Model.Sheet> prevSheetByKey = new HashMap<>();
        for (Model.Song s : Model.SONGS) {
            if (s.reading != null && !s.reading.isEmpty()) readingById.put(s.id, s.reading);
            if (s.imageName != null && !s.imageName.isEmpty()) imageById.put(s.id, s.imageName);
            if (!s.acronyms.isEmpty()) acroById.put(s.id, s.acronyms);
            for (Model.Sheet sh : s.sheets) {
                String sk = s.id + "|" + sh.type + "|" + sh.diff;
                prevSheetByKey.put(sk, sh);
                if (!sh.multiver.isEmpty()) {
                    multiverByKey.put(sk, sh.multiver);
                }
            }
        }

        // Build tag lookup maps
        Map<Integer, String> tagName = new HashMap<>();
        Map<Integer, String> tagColor = new HashMap<>();
        Map<Integer, Integer> tagGroup = new HashMap<>();
        JSONObject tgColors = new JSONObject();
        JSONArray srcTgs = dx.optJSONArray("tagGroups");
        JSONArray outTgs = new JSONArray();
        if (srcTgs != null) {
            for (int i = 0; i < srcTgs.length(); i++) {
                JSONObject g = srcTgs.optJSONObject(i);
                if (g == null) continue;
                int gid = g.optInt("id");
                String gname = locName(g.optJSONObject("localized_name"), "zh-Hans");
                String gcol = g.optString("color", "#7dd3fc");
                tgColors.put(String.valueOf(gid), gcol);
                JSONObject og = new JSONObject();
                og.put("id", gid);
                og.put("name", gname);
                outTgs.put(og);
            }
        }
        JSONArray srcTags = dx.optJSONArray("tags");
        JSONArray outTags = new JSONArray();
        if (srcTags != null) {
            for (int i = 0; i < srcTags.length(); i++) {
                JSONObject t = srcTags.optJSONObject(i);
                if (t == null) continue;
                int tid = t.optInt("id");
                int gid = t.optInt("group_id", 1);
                String tname = locName(t.optJSONObject("localized_name"), "zh-Hans");
                String col = tgColors.optString(String.valueOf(gid), "#7dd3fc");
                tagName.put(tid, tname);
                tagColor.put(tid, col);
                tagGroup.put(tid, gid);
                JSONObject ot = new JSONObject();
                ot.put("id", tid);
                ot.put("name", tname);
                ot.put("group", gid);
                outTags.put(ot);
            }
        }

        // Build sheet tag map: songId|type|diff -> List<Integer> tagIds
        Map<String, List<Integer>> sheetTagMap = new HashMap<>();
        Map<String, List<Integer>> songTagIds = new HashMap<>();
        JSONArray srcTs = dx.optJSONArray("tagSongs");
        if (srcTs != null) {
            for (int i = 0; i < srcTs.length(); i++) {
                JSONObject ts = srcTs.optJSONObject(i);
                if (ts == null) continue;
                String sid = ts.optString("song_id", "");
                String stype = ts.optString("sheet_type", "");
                String sdiff = ts.optString("sheet_difficulty", "");
                int tid = ts.optInt("tag_id", -1);
                if (sid.isEmpty() || tid < 0) continue;
                String key = sid + "|" + stype.toLowerCase(Locale.US) + "|" + sdiff.toLowerCase(Locale.US);
                List<Integer> tl = sheetTagMap.get(key);
                if (tl == null) { tl = new ArrayList<>(); sheetTagMap.put(key, tl); }
                if (!tl.contains(tid)) tl.add(tid);

                List<Integer> stl = songTagIds.get(sid);
                if (stl == null) { stl = new ArrayList<>(); songTagIds.put(sid, stl); }
                if (!stl.contains(tid)) stl.add(tid);
            }
        }

        // Build alias map
        Map<String, List<String>> aliasMap = new HashMap<>();
        JSONArray srcAliases = dx.optJSONArray("aliases");
        int totalAliases = 0;
        if (srcAliases != null) {
            for (int i = 0; i < srcAliases.length(); i++) {
                JSONObject al = srcAliases.optJSONObject(i);
                if (al == null) continue;
                String sid = al.optString("song_id", "");
                String name = al.optString("name", "");
                if (sid.isEmpty() || name.isEmpty()) continue;
                List<String> l = aliasMap.get(sid);
                if (l == null) { l = new ArrayList<>(); aliasMap.put(sid, l); }
                l.add(name);
                totalAliases++;
            }
        }

        // Convert categories & versions
        JSONArray outCats = new JSONArray();
        JSONArray srcCats = dx.optJSONArray("categories");
        if (srcCats != null) {
            for (int i = 0; i < srcCats.length(); i++) {
                JSONObject co = srcCats.optJSONObject(i);
                if (co != null) outCats.put(co.optString("category", ""));
            }
        }
        JSONArray outVers = new JSONArray();
        final Map<String, String> verAbbrMap = new HashMap<>();
        final Map<String, Integer> verOrderMap = new HashMap<>();
        JSONArray srcVers = dx.optJSONArray("versions");
        if (srcVers != null) {
            for (int i = 0; i < srcVers.length(); i++) {
                JSONObject vo = srcVers.optJSONObject(i);
                if (vo == null) continue;
                String vFull = vo.optString("version", "");
                String vAbbr = vo.optString("abbr", "");
                String vDisplay = !vAbbr.isEmpty() ? vAbbr : vFull;
                if (!vFull.isEmpty()) {
                    verAbbrMap.put(vFull, vDisplay);
                    verOrderMap.put(vFull, i);
                }
                outVers.put(vDisplay);
            }
        }

        // Convert songs
        JSONArray outSongs = new JSONArray();
        int totalSheets = 0;
        for (int i = 0; i < srcSongs.length(); i++) {
            JSONObject s = srcSongs.optJSONObject(i);
            if (s == null) continue;
            String id = s.optString("id", "");
            JSONObject os = new JSONObject();
            os.put("id", id);
            os.put("title", s.optString("title", ""));
            os.put("artist", s.optString("artist", ""));
            os.put("category", s.optString("category", ""));
            String songVerRaw = s.optString("version", "");
            os.put("version", verAbbrMap.containsKey(songVerRaw) ? verAbbrMap.get(songVerRaw) : songVerRaw);
            if (!s.isNull("bpm")) os.put("bpm", s.optDouble("bpm"));
            os.put("isNew", s.optBoolean("isNew", false));
            os.put("isLocked", s.optBoolean("isLocked", false));
            os.put("reading", readingById.containsKey(id) ? readingById.get(id) : "");
            String imgName = s.isNull("imageName") ? "" : s.optString("imageName", "").trim();
            if ("null".equalsIgnoreCase(imgName)) imgName = "";
            if (imgName.isEmpty() && imageById.containsKey(id)) imgName = imageById.get(id);
            if (!imgName.isEmpty()) os.put("imageName", imgName);

            JSONArray alArr = new JSONArray();
            List<String> alList = aliasMap.get(id);
            if (alList != null) for (String a : alList) alArr.put(a);
            os.put("aliases", alArr);

            JSONArray acArr = new JSONArray();
            List<String> acList = acroById.get(id);
            if (acList != null) for (String a : acList) acArr.put(a);
            os.put("acronyms", acArr);

            JSONArray tIdArr = new JSONArray();
            List<Integer> stIds = songTagIds.get(id);
            if (stIds != null) for (int tid : stIds) tIdArr.put(tid);
            os.put("tagIds", tIdArr);

            JSONArray outSheets = new JSONArray();
            JSONArray srcSheets = s.optJSONArray("sheets");
            if (srcSheets != null) {
                for (int k = 0; k < srcSheets.length(); k++) {
                    JSONObject sh = srcSheets.optJSONObject(k);
                    if (sh == null) continue;
                    totalSheets++;
                    String rawType = sh.optString("type", "dx").toLowerCase(Locale.US);
                    String rawDiff = sh.optString("difficulty", "master").toLowerCase(Locale.US);

                    String typeUpper = "std".equals(rawType) ? "STD"
                            : ("dx".equals(rawType) ? "DX"
                            : ("utage".equals(rawType) ? "宴"
                            : ("utage2p".equals(rawType) ? "BUDDY" : rawType.toUpperCase(Locale.US))));
                    String diffLabel = formatDiff(rawDiff);
                    Model.Sheet prevSh = prevSheetByKey.get(id + "|" + typeUpper + "|" + diffLabel);

                    JSONObject osh = new JSONObject();
                    int shId = sh.isNull("internalId") ? -1 : sh.optInt("internalId", -1);
                    if (shId <= 0 && prevSh != null && prevSh.id > 0) shId = prevSh.id;
                    if (shId > 0) osh.put("id", shId);
                    osh.put("type", typeUpper);
                    osh.put("typeName", "STD".equals(typeUpper) ? "标准"
                            : ("DX".equals(typeUpper) ? "DX（でらっくす）"
                            : ("宴".equals(typeUpper) ? "宴会場" : typeUpper)));
                    osh.put("diff", diffLabel);
                    osh.put("color", diffColor(rawDiff));
                    osh.put("level", sh.optString("level", ""));
                    if (!sh.isNull("internalLevelValue")) osh.put("internal", sh.optDouble("internalLevelValue"));
                    String desStr = sh.isNull("noteDesigner") ? "" : sh.optString("noteDesigner", "").trim();
                    if ("null".equalsIgnoreCase(desStr)) desStr = "";
                    if ((desStr.isEmpty() || "-".equals(desStr)) && prevSh != null
                            && prevSh.designer != null && !prevSh.designer.isEmpty() && !"-".equals(prevSh.designer)) {
                        desStr = prevSh.designer;
                    }
                    osh.put("designer", desStr.isEmpty() ? "-" : desStr);
                    String notesStr = formatNotes(sh.optJSONObject("noteCounts"));
                    if (notesStr.isEmpty() && prevSh != null && prevSh.notes != null && !prevSh.notes.isEmpty()) {
                        notesStr = prevSh.notes;
                    }
                    osh.put("notes", notesStr);
                    String shVerRaw = sh.optString("version", "");
                    osh.put("version", verAbbrMap.containsKey(shVerRaw) ? verAbbrMap.get(shVerRaw) : shVerRaw);
                    osh.put("date", sh.optString("releaseDate", ""));
                    osh.put("special", sh.optBoolean("isSpecial", false));
                    if (!sh.isNull("comment")) osh.put("comment", sh.optString("comment"));

                    JSONArray sidArr = sh.optJSONArray("serverIds");
                    osh.put("servers", sidArr != null ? sidArr : new JSONArray());

                    JSONArray mvArr = new JSONArray();
                    JSONObject mvObj = sh.optJSONObject("multiverInternalLevelValue");
                    if (mvObj != null && mvObj.length() > 0) {
                        List<String> mvKeys = new ArrayList<>();
                        Iterator<String> mvit = mvObj.keys();
                        while (mvit.hasNext()) mvKeys.add(mvit.next());
                        Collections.sort(mvKeys, new Comparator<String>() {
                            public int compare(String a, String b) {
                                int oa = verOrderMap.containsKey(a) ? verOrderMap.get(a) : 999;
                                int ob = verOrderMap.containsKey(b) ? verOrderMap.get(b) : 999;
                                return Integer.compare(oa, ob);
                            }
                        });
                        for (String mk : mvKeys) {
                            Object val = mvObj.opt(mk);
                            if (val == null || JSONObject.NULL.equals(val)) continue;
                            String label = verAbbrMap.containsKey(mk) ? verAbbrMap.get(mk) : mk;
                            String valStr = val instanceof Number
                                    ? String.format(Locale.US, "%.1f", ((Number) val).doubleValue())
                                    : String.valueOf(val);
                            mvArr.put(label + " " + valStr);
                        }
                    }
                    if (mvArr.length() == 0) {
                        List<String> prevMv = multiverByKey.get(id + "|" + typeUpper + "|" + formatDiff(rawDiff));
                        if (prevMv != null) {
                            for (String item : prevMv) mvArr.put(item);
                        }
                    }
                    osh.put("multiver", mvArr);

                    JSONArray tgArr = new JSONArray();
                    String key = id + "|" + rawType + "|" + rawDiff;
                    List<Integer> shTids = sheetTagMap.get(key);
                    if (shTids != null) {
                        for (int tid : shTids) {
                            JSONObject to = new JSONObject();
                            to.put("n", tagName.containsKey(tid) ? tagName.get(tid) : "");
                            to.put("c", tagColor.containsKey(tid) ? tagColor.get(tid) : "#7dd3fc");
                            tgArr.put(to);
                        }
                    }
                    osh.put("tags", tgArr);
                    outSheets.put(osh);
                }
            }
            os.put("sheets", outSheets);
            outSongs.put(os);
        }

        // Preserve cnNewIds & cnFrom
        JSONArray cnNewArr = new JSONArray();
        for (int nid : Model.CN_NEW_IDS) cnNewArr.put(nid);
        JSONObject cnFromObj = new JSONObject();
        for (Map.Entry<Integer, String> en : Model.CN_FROM.entrySet()) {
            cnFromObj.put(String.valueOf(en.getKey()), en.getValue());
        }

        JSONObject outRoot = new JSONObject();
        outRoot.put("updatedAt", dx.optString("updatedAt", ""));
        JSONObject counts = new JSONObject();
        counts.put("sheets", totalSheets);
        counts.put("aliases", totalAliases);
        outRoot.put("counts", counts);
        outRoot.put("categories", outCats);
        outRoot.put("versions", outVers);
        outRoot.put("tagGroups", outTgs);
        outRoot.put("tags", outTags);
        outRoot.put("cnNewIds", cnNewArr);
        outRoot.put("cnFrom", cnFromObj);
        outRoot.put("songs", outSongs);

        File outFile = new File(ctx.getApplicationContext().getFilesDir(), "dxdata_library.json");
        try (FileOutputStream fos = new FileOutputStream(outFile)) {
            fos.write(outRoot.toString().getBytes("UTF-8"));
        }

        Model.reload(ctx);
        String now = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(new Date());
        prefs(ctx).edit().putString("lib_last_time", now).apply();
        return "曲库已更新：" + outSongs.length() + " 首 / " + totalSheets + " 谱面";
    }

    public static String updateB50SourceSync(Context ctx) throws Exception {
        String musicJson = null;
        String[] urls = {URL_CRAZYKID_MAIDATA_CDN, URL_CRAZYKID_MAIDATA_RAW};
        for (String u : urls) {
            try {
                String candidate = httpGet(u, "MaimaiLibrary/1.2.2");
                JSONArray check = new JSONArray(candidate);
                if (check.length() > 100) {
                    musicJson = candidate;
                    break;
                }
            } catch (Exception ignore) {}
        }
        if (musicJson == null) {
            throw new Exception("无法下载 CrazyKidCN 歌曲数据库");
        }

        String verTag = "";
        for (String ru : new String[]{URL_CRAZYKID_README_CDN, URL_CRAZYKID_README_RAW}) {
            try {
                String md = httpGet(ru, "MaimaiLibrary/1.2.2");
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("Ver\\.[A-Za-z0-9._-]+").matcher(md);
                if (m.find()) {
                    verTag = m.group(0);
                    break;
                }
            } catch (Exception ignore) {}
        }

        ProberPrefs.saveCachedMusicData(ctx, musicJson);
        JSONArray arr = new JSONArray(musicJson);
        Model.updateCnMetaFromMusicData(arr);

        // Keep B15 scope synchronized with LXNS song/list
        LxnsApi.refreshB15ScopeSync(ctx, true);

        String scope = Model.getB15ScopeLabel();
        String usedSource = verTag.isEmpty() ? ("CrazyKidCN · " + arr.length() + " 首") : (verTag + " · " + arr.length() + " 首");
        String now = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(new Date());
        prefs(ctx).edit()
                .putString("b50_data_version", usedSource)
                .putString("b50_last_time", now)
                .putLong("b50_last_ms", System.currentTimeMillis())
                .apply();
        return "Rating 数据源已更新 (" + usedSource + (scope.isEmpty() ? "" : " | B15: " + scope) + ")";
    }

    private static String locName(JSONObject loc, String prefLang) {
        if (loc == null) return "";
        String v = loc.optString(prefLang, "");
        if (!v.isEmpty()) return v;
        v = loc.optString("zh-Hant", "");
        if (!v.isEmpty()) return v;
        v = loc.optString("ja", "");
        if (!v.isEmpty()) return v;
        return loc.optString("en", "");
    }

    private static String formatDiff(String d) {
        if ("remaster".equals(d)) return "Re:MASTER";
        return d.toUpperCase(Locale.US);
    }

    private static String diffColor(String d) {
        if ("basic".equals(d)) return "#22bb5b";
        if ("advanced".equals(d)) return "#fb9c2d";
        if ("expert".equals(d)) return "#f64861";
        if ("master".equals(d)) return "#9e45e2";
        if ("remaster".equals(d)) return "#ba68c8";
        return "#8695b8";
    }

    private static String formatNotes(JSONObject nc) {
        if (nc == null) return "";
        int tap = nc.optInt("tap", 0);
        int hold = nc.optInt("hold", 0);
        int slide = nc.optInt("slide", 0);
        boolean hasTouch = nc.has("touch") && !nc.isNull("touch");
        int touch = nc.optInt("touch", 0);
        int brk = nc.optInt("break", 0);
        int total = nc.optInt("total", tap + hold + slide + touch + brk);
        if (total <= 0) return "";
        if (hasTouch) {
            return String.format(Locale.US, "%d / %d / %d / %d / %d · 总 %d", tap, hold, slide, touch, brk, total);
        }
        return String.format(Locale.US, "%d / %d / %d / %d · 总 %d", tap, hold, slide, brk, total);
    }

    public static void checkAppUpdateAsync(final String currentVersion, final AppUpdateCallback cb) {
        EXEC.execute(new Runnable() {
            public void run() {
                HttpURLConnection conn = null;
                try {
                    conn = (HttpURLConnection) new URL(URL_GITHUB_RELEASES_API).openConnection();
                    conn.setRequestMethod("GET");
                    conn.setRequestProperty("Accept", "application/vnd.github+json");
                    conn.setRequestProperty("User-Agent", "maimai-library/" + currentVersion);
                    conn.setConnectTimeout(10000);
                    conn.setReadTimeout(15000);
                    int code = conn.getResponseCode();
                    InputStream is = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
                    ByteArrayOutputStream bo = new ByteArrayOutputStream(8192);
                    byte[] buf = new byte[4096];
                    int n;
                    while (is != null && (n = is.read(buf)) > 0) bo.write(buf, 0, n);
                    String bodyStr = bo.toString("UTF-8");
                    if (code == 404) {
                        MAIN.post(new Runnable() {
                            public void run() {
                                if (cb != null) cb.onResult(false, false, "", "", "",
                                        URL_GITHUB_REPO + "/releases", "", "GitHub 暂未发布 Release");
                            }
                        });
                        return;
                    }
                    if (code >= 400) throw new Exception("HTTP " + code);

                    JSONObject rel = new JSONObject(bodyStr);
                    final String tag = rel.optString("tag_name", "").trim();
                    final String relName = rel.optString("name", tag).trim();
                    final String notes = rel.optString("body", "").trim();
                    String htmlUrl = rel.optString("html_url", URL_GITHUB_REPO + "/releases").trim();
                    String apkUrl = "";
                    JSONArray assets = rel.optJSONArray("assets");
                    if (assets != null) {
                        for (int i = 0; i < assets.length(); i++) {
                            JSONObject a = assets.optJSONObject(i);
                            if (a == null) continue;
                            String name = a.optString("name", "").toLowerCase(Locale.ROOT);
                            String dl = a.optString("browser_download_url", "");
                            if (name.endsWith(".apk") && !dl.isEmpty()) {
                                apkUrl = dl;
                                break;
                            }
                        }
                    }
                    final boolean hasNew = compareVersions(tag, currentVersion) > 0;
                    final String fPageUrl = htmlUrl;
                    final String fApkUrl = apkUrl;
                    MAIN.post(new Runnable() {
                        public void run() {
                            if (cb != null) cb.onResult(true, hasNew, tag, relName, notes, fPageUrl, fApkUrl, "");
                        }
                    });
                } catch (final Exception e) {
                    MAIN.post(new Runnable() {
                        public void run() {
                            if (cb != null) cb.onResult(false, false, "", "", "",
                                    URL_GITHUB_REPO + "/releases", "", e.getMessage());
                        }
                    });
                } finally {
                    if (conn != null) conn.disconnect();
                }
            }
        });
    }

    private static int compareVersions(String remote, String local) {
        int[] a = parseVerNums(remote);
        int[] b = parseVerNums(local);
        int len = Math.max(a.length, b.length);
        for (int i = 0; i < len; i++) {
            int av = i < a.length ? a[i] : 0;
            int bv = i < b.length ? b[i] : 0;
            if (av != bv) return Integer.compare(av, bv);
        }
        boolean remotePre = isPreRelease(remote);
        boolean localPre = isPreRelease(local);
        if (remotePre != localPre) {
            return remotePre ? -1 : 1;
        }
        return 0;
    }

    private static boolean isPreRelease(String v) {
        return v != null && v.trim().indexOf('-') >= 0;
    }

    private static int[] parseVerNums(String v) {
        if (v == null) return new int[]{0};
        String s = v.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        int dash = s.indexOf('-');
        if (dash >= 0) s = s.substring(0, dash);
        String[] parts = s.split("\\.");
        int[] nums = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try {
                nums[i] = Integer.parseInt(parts[i].replaceAll("[^0-9]", ""));
            } catch (Exception ignore) {
                nums[i] = 0;
            }
        }
        return nums;
    }

    /** Interactive GitHub Release check shared by Settings and About screens. */
    public static void checkAndShowAppUpdate(final Activity act, final TextView triggerBtn) {
        checkAppUpdateWithUi(act, triggerBtn, false);
    }

    private static boolean startupUpdateChecked = false;

    /** Silent GitHub Release check run once per process launch; only pops a dialog when a newer version exists. */
    public static void checkAppUpdateSilentlyOnStartup(final Activity act) {
        if (startupUpdateChecked) return;
        startupUpdateChecked = true;
        checkAppUpdateWithUi(act, null, true);
    }

    private static void checkAppUpdateWithUi(final Activity act, final TextView triggerBtn, final boolean silent) {
        if (act == null || act.isFinishing()) return;
        final CharSequence prevText = triggerBtn != null ? triggerBtn.getText() : "检查更新";
        if (triggerBtn != null) {
            triggerBtn.setEnabled(false);
            triggerBtn.setText("检查中...");
        }
        checkAppUpdateAsync(MainActivity.VERSION_NAME, new AppUpdateCallback() {
            public void onResult(boolean ok, boolean hasUpdate, final String latestTag,
                                 final String releaseName, final String notes,
                                 final String pageUrl, final String apkUrl, final String err) {
                if (triggerBtn != null) {
                    triggerBtn.setEnabled(true);
                    triggerBtn.setText(prevText);
                }
                if (act.isFinishing() || act.isDestroyed()) return;
                if (!ok) {
                    if (!silent) {
                        Toast.makeText(act, "检查更新失败: " + (err == null || err.isEmpty() ? "网络异常" : err),
                                Toast.LENGTH_LONG).show();
                    }
                    return;
                }
                if (!hasUpdate) {
                    if (!silent) {
                        Toast.makeText(act, "当前已是最新版本 v" + MainActivity.VERSION_NAME
                                        + (latestTag.isEmpty() ? "" : "（GitHub: " + latestTag + "）"),
                                Toast.LENGTH_SHORT).show();
                    }
                    return;
                }
                LinearLayout body = new LinearLayout(act);
                body.setOrientation(LinearLayout.VERTICAL);

                TextView summary = new TextView(act);
                summary.setText("当前版本：v" + MainActivity.VERSION_NAME + "\n最新版本：" + latestTag
                        + (releaseName.isEmpty() || releaseName.equals(latestTag) ? "" : " (" + releaseName + ")"));
                summary.setTextColor(UiTheme.ON_SURFACE);
                summary.setTextSize(13.5f);
                summary.setTypeface(Typeface.DEFAULT_BOLD);
                body.addView(summary);

                TextView noteTv = new TextView(act);
                noteTv.setText(notes.isEmpty() ? "GitHub Releases 已发布新版本，点击下方按钮前往下载更新。" : notes);
                noteTv.setTextColor(UiTheme.ON_SURFACE_VARIANT);
                noteTv.setTextSize(12.5f);
                noteTv.setPadding(0, UiTheme.dp(act, 10), 0, 0);
                body.addView(noteTv);

                final String targetUrl = !apkUrl.isEmpty() ? apkUrl : pageUrl;
                UiTheme.showGlassDialog(act, "发现新版本 " + latestTag, body,
                        "前往下载", new Runnable() {
                            public void run() {
                                try {
                                    act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)));
                                } catch (Exception e) {
                                    Toast.makeText(act, "无法打开链接: " + targetUrl, Toast.LENGTH_SHORT).show();
                                }
                            }
                        }, "稍后");
            }
        });
    }

    private static String httpGet(String urlStr, String ua) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod("GET");
        conn.setRequestProperty("User-Agent", ua);
        conn.setConnectTimeout(12000);
        conn.setReadTimeout(25000);
        try {
            int code = conn.getResponseCode();
            InputStream is = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream(32768);
            byte[] buf = new byte[16384];
            int n;
            while (is != null && (n = is.read(buf)) > 0) bo.write(buf, 0, n);
            if (code >= 400) throw new Exception("HTTP " + code);
            return bo.toString("UTF-8");
        } finally {
            conn.disconnect();
        }
    }
}
