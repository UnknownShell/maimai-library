package com.maimai.library;

import android.content.Context;
import android.content.res.AssetManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Locale;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Loads the bundled catalog (assets/data.json) into memory. */
public class Model {

    public static class Tag {
        public String name, color;
    }

    public static class TagGroup {
        public int id; public String name;
    }
    public static class TagInfo {
        public int id; public String name; public int group;
    }

    public static class Sheet {
        public int id = -1;
        public String type, typeName, diff, color, level, designer, notes, version, date, comment;
        public double internal;
        public boolean hasInternal;
        public boolean special;
        public List<String> multiver = new ArrayList<>();
        public List<String> servers = new ArrayList<>();
        public List<Tag> tags = new ArrayList<>();
    }

    public static class Song {
        public String id, title, artist, category, version, reading;
        public String imageName = "";
        public Double bpm;
        public boolean isNew, isLocked;
        public List<String> aliases = new ArrayList<>();
        public List<String> acronyms = new ArrayList<>();
        public List<Integer> tagIds = new ArrayList<>();
        public List<Sheet> sheets = new ArrayList<>();
        public String hay = "";  // lowercased search haystack
    }

    public static final List<Song> SONGS = new ArrayList<>();
    public static final List<String> CATEGORIES = new ArrayList<>();
    public static final List<String> VERSIONS = new ArrayList<>();
    public static final List<TagGroup> TAG_GROUPS = new ArrayList<>();
    public static final List<TagInfo> TAGS = new ArrayList<>();
    public static final Set<Integer> CN_NEW_IDS = new HashSet<>();
    public static final Set<Integer> CN_KNOWN_IDS = new HashSet<>();
    public static final Set<Integer> LXNS_B15_IDS = new HashSet<>();
    public static final Map<String, Double> LXNS_CHART_DS = new HashMap<>();
    public static volatile String lxnsB15Label = "";
    public static final Map<Integer, String> CN_FROM = new HashMap<>();
    public static volatile boolean hasCnDb = false;
    public static final Map<Integer, Song> BY_DF_ID = new HashMap<>();
    public static String updatedAt = "";
    public static int sheetCount = 0, aliasCount = 0;
    public static boolean loaded = false;

    public static void ensureLoaded(Context ctx) {
        if (loaded) return;
        synchronized (Model.class) {
            if (loaded) return;
            load(ctx);
            loaded = true;
        }
    }

    public static void reload(Context ctx) {
        synchronized (Model.class) {
            SONGS.clear();
            CATEGORIES.clear();
            VERSIONS.clear();
            TAG_GROUPS.clear();
            TAGS.clear();
            CN_NEW_IDS.clear();
            CN_KNOWN_IDS.clear();
            LXNS_B15_IDS.clear();
            LXNS_CHART_DS.clear();
            lxnsB15Label = "";
            CN_FROM.clear();
            hasCnDb = false;
            BY_DF_ID.clear();
            sheetCount = 0;
            aliasCount = 0;
            load(ctx);
            loaded = true;
        }
    }

    private static String readStream(InputStream in) throws Exception {
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toString("UTF-8");
        } finally {
            try { in.close(); } catch (Exception ignore) {}
        }
    }

    private static String readAsset(AssetManager am, String name) {
        try {
            return readStream(am.open(name));
        } catch (Exception e) {
            throw new RuntimeException("Failed to read asset " + name, e);
        }
    }

    private static boolean loadedFromOverride = false;

    private static String readCatalogJson(Context ctx) {
        loadedFromOverride = false;
        File cached = new File(ctx.getApplicationContext().getFilesDir(), "dxdata_library.json");
        if (cached.exists() && cached.length() > 1024) {
            try {
                String s = readStream(new FileInputStream(cached));
                JSONObject test = new JSONObject(s);
                if (test.optJSONArray("songs") != null && test.optJSONArray("songs").length() > 0) {
                    loadedFromOverride = true;
                    return s;
                }
            } catch (Exception ignore) {}
        }
        return readAsset(ctx.getAssets(), "data.json");
    }

    private static void load(Context ctx) {
        try {
            JSONObject root = new JSONObject(readCatalogJson(ctx));
            updatedAt = root.optString("updatedAt", "");
            JSONObject counts = root.optJSONObject("counts");
            if (counts != null) { sheetCount = counts.optInt("sheets"); aliasCount = counts.optInt("aliases"); }

            JSONArray cats = root.optJSONArray("categories");
            if (cats != null) for (int i = 0; i < cats.length(); i++) CATEGORIES.add(cats.getString(i));

            JSONArray vers = root.optJSONArray("versions");
            if (vers != null) for (int i = 0; i < vers.length(); i++) VERSIONS.add(vers.getString(i));

            JSONArray tgs = root.optJSONArray("tagGroups");
            if (tgs != null) for (int i = 0; i < tgs.length(); i++) {
                JSONObject g = tgs.getJSONObject(i);
                TagGroup tg = new TagGroup(); tg.id = g.optInt("id"); tg.name = g.optString("name");
                TAG_GROUPS.add(tg);
            }
            JSONArray tars = root.optJSONArray("tags");
            if (tars != null) for (int i = 0; i < tars.length(); i++) {
                JSONObject o = tars.getJSONObject(i);
                TagInfo ti = new TagInfo(); ti.id = o.optInt("id"); ti.name = o.optString("name"); ti.group = o.optInt("group");
                TAGS.add(ti);
            }

            JSONArray cnew = root.optJSONArray("cnNewIds");
            if (cnew != null) for (int i = 0; i < cnew.length(); i++) CN_NEW_IDS.add(cnew.getInt(i));
            JSONObject cfrom = root.optJSONObject("cnFrom");
            if (cfrom != null) {
                Iterator<String> it = cfrom.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    try { CN_FROM.put(Integer.parseInt(k), cfrom.optString(k)); } catch (Exception ignore) {}
                }
            }

            JSONArray arr = root.optJSONArray("songs");
            int multiverSheetCount = 0;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Song s = new Song();
                s.id = o.optString("id");
                s.title = o.optString("title");
                s.artist = o.optString("artist");
                s.category = o.optString("category");
                s.version = o.optString("version");
                s.reading = o.optString("reading", "");
                s.imageName = o.isNull("imageName") ? "" : o.optString("imageName", "").trim();
                if (!o.isNull("bpm")) s.bpm = o.optDouble("bpm");
                s.isNew = o.optBoolean("isNew");
                s.isLocked = o.optBoolean("isLocked");
                JSONArray al = o.optJSONArray("aliases");
                if (al != null) for (int k = 0; k < al.length(); k++) s.aliases.add(al.getString(k));
                JSONArray ac = o.optJSONArray("acronyms");
                if (ac != null) for (int k = 0; k < ac.length(); k++) s.acronyms.add(ac.getString(k));
                JSONArray tids = o.optJSONArray("tagIds");
                if (tids != null) for (int k = 0; k < tids.length(); k++) s.tagIds.add(tids.getInt(k));
                JSONArray shs = o.optJSONArray("sheets");
                if (shs != null) for (int k = 0; k < shs.length(); k++) {
                    JSONObject so = shs.getJSONObject(k);
                    Sheet sh = new Sheet();
                    sh.id = so.isNull("id") ? -1 : so.optInt("id", -1);
                    String rawShType = so.optString("type");
                    if ("UTAGE".equalsIgnoreCase(rawShType)) rawShType = "宴";
                    else if ("UTAGE2P".equalsIgnoreCase(rawShType)) rawShType = "BUDDY";
                    sh.type = rawShType;
                    sh.typeName = so.optString("typeName");
                    sh.diff = so.optString("diff");
                    sh.color = so.optString("color", "#8695b8");
                    sh.level = so.optString("level");
                    sh.hasInternal = !so.isNull("internal");
                    sh.internal = so.optDouble("internal");
                    sh.designer = so.isNull("designer") ? "" : so.optString("designer");
                    sh.notes = so.optString("notes");
                    sh.version = so.optString("version");
                    sh.date = so.optString("date");
                    sh.special = so.optBoolean("special");
                    sh.comment = so.isNull("comment") ? "" : so.optString("comment");
                    JSONArray mv = so.optJSONArray("multiver");
                    if (mv != null) {
                        for (int m = 0; m < mv.length(); m++) sh.multiver.add(mv.getString(m));
                        if (!sh.multiver.isEmpty()) multiverSheetCount++;
                    }
                    JSONArray sv = so.optJSONArray("servers");
                    if (sv != null) for (int m = 0; m < sv.length(); m++) sh.servers.add(sv.getString(m));
                    JSONArray tg = so.optJSONArray("tags");
                    if (tg != null) for (int m = 0; m < tg.length(); m++) {
                        JSONObject to = tg.getJSONObject(m);
                        Tag t = new Tag();
                        t.name = to.optString("n");
                        t.color = to.optString("c", "#7b88ab");
                        sh.tags.add(t);
                    }
                    s.sheets.add(sh);
                }
                for (Sheet sh : s.sheets) {
                    if (sh.id > 0) BY_DF_ID.put(sh.id, s);
                }
                rebuildSongHay(s);
                SONGS.add(s);
            }
            if (loadedFromOverride && multiverSheetCount == 0) {
                restoreMultiverFromAsset(ctx);
            }
            String cachedMusic = ProberPrefs.getCachedMusicData(ctx);
            if (cachedMusic != null && !cachedMusic.isEmpty()) {
                try { updateCnMetaFromMusicData(new JSONArray(cachedMusic)); } catch (Exception ignore) {}
            }
            loadLxnsScopeCache(ctx);
            loadOnlineAliasesCache(ctx);
        } catch (Exception e) {
            throw new RuntimeException("Failed to parse data.json", e);
        }
    }

    /** Restores missing multiver constant history from bundled data.json when older dxdata overrides omitted it. */
    private static void restoreMultiverFromAsset(Context ctx) {
        try {
            JSONObject assetRoot = new JSONObject(readAsset(ctx.getAssets(), "data.json"));
            JSONArray assetSongs = assetRoot.optJSONArray("songs");
            if (assetSongs == null) return;
            Map<String, List<String>> mvMap = new HashMap<>();
            for (int i = 0; i < assetSongs.length(); i++) {
                JSONObject ao = assetSongs.optJSONObject(i);
                if (ao == null) continue;
                String sid = ao.optString("id", "");
                JSONArray shs = ao.optJSONArray("sheets");
                if (shs == null) continue;
                for (int k = 0; k < shs.length(); k++) {
                    JSONObject so = shs.optJSONObject(k);
                    if (so == null) continue;
                    JSONArray mv = so.optJSONArray("multiver");
                    if (mv == null || mv.length() == 0) continue;
                    List<String> list = new ArrayList<>(mv.length());
                    for (int m = 0; m < mv.length(); m++) list.add(mv.getString(m));
                    mvMap.put(sid + "|" + so.optString("type", "") + "|" + so.optString("diff", ""), list);
                }
            }
            for (Song s : SONGS) {
                for (Sheet sh : s.sheets) {
                    if (!sh.multiver.isEmpty()) continue;
                    List<String> fallback = mvMap.get(s.id + "|" + sh.type + "|" + sh.diff);
                    if (fallback != null) sh.multiver.addAll(fallback);
                }
            }
        } catch (Exception ignore) {}
    }

    public static void rebuildSongHay(Song s) {
        if (s == null) return;
        StringBuilder designers = new StringBuilder();
        for (Sheet sh : s.sheets) {
            if (sh.designer != null && !sh.designer.isEmpty() && !"-".equals(sh.designer)) {
                if (designers.length() > 0) designers.append(' ');
                designers.append(sh.designer);
            }
        }
        s.hay = (s.title + "\u0001" + s.artist + "\u0001" + join(s.aliases) + "\u0001"
                + join(s.acronyms) + "\u0001" + s.reading + "\u0001" + designers + "\u0001"
                + s.id + "\u0001" + s.category + "\u0001" + s.version).toLowerCase(Locale.ROOT);
    }

    private static String join(List<String> l) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < l.size(); i++) { if (i > 0) b.append(' '); b.append(l.get(i)); }
        return b.toString();
    }

    public static Song byId(String id) {
        for (Song s : SONGS) if (s.id.equals(id)) return s;
        return null;
    }

    public static Song byDfId(int dfId) {
        return BY_DF_ID.get(dfId);
    }

    public static Song findByUnionSong(int unionId, String title) {
        if (unionId > 0) {
            Song s = BY_DF_ID.get(unionId);
            if (s != null) return s;
            if (unionId < 10000) {
                s = BY_DF_ID.get(unionId + 10000);
                if (s != null) return s;
            } else {
                s = BY_DF_ID.get(unionId % 10000);
                if (s != null) return s;
            }
        }
        if (title != null && !title.trim().isEmpty()) {
            String t = title.trim();
            for (Song cand : SONGS) {
                if (t.equalsIgnoreCase(cand.title)) return cand;
            }
        }
        return null;
    }

    private static boolean containsAliasIgnoreCase(List<String> list, String target) {
        for (String a : list) {
            if (a != null && a.equalsIgnoreCase(target)) return true;
        }
        return false;
    }

    public static synchronized boolean addOnlineAliases(Context ctx, Song s, List<String> aliases) {
        if (s == null || aliases == null || aliases.isEmpty()) return false;
        boolean added = false;
        for (String al : aliases) {
            if (al == null) continue;
            String trimmed = al.trim();
            if (trimmed.isEmpty()) continue;
            if (!containsAliasIgnoreCase(s.aliases, trimmed) && !containsAliasIgnoreCase(s.acronyms, trimmed)) {
                s.aliases.add(trimmed);
                added = true;
            }
        }
        if (added) {
            rebuildSongHay(s);
            if (ctx != null) saveOnlineAliasesCache(ctx, s);
        }
        return added;
    }

    private static synchronized void loadOnlineAliasesCache(Context ctx) {
        if (ctx == null) return;
        File f = new File(ctx.getApplicationContext().getFilesDir(), "union_aliases_cache.json");
        if (!f.exists()) return;
        try (FileInputStream fis = new FileInputStream(f); ByteArrayOutputStream bo = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = fis.read(buf)) > 0) bo.write(buf, 0, n);
            JSONObject obj = new JSONObject(bo.toString("UTF-8"));
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                Song s = byId(k);
                if (s == null) continue;
                JSONArray arr = obj.optJSONArray(k);
                if (arr == null) continue;
                boolean changed = false;
                for (int i = 0; i < arr.length(); i++) {
                    String al = arr.optString(i, "").trim();
                    if (!al.isEmpty() && !containsAliasIgnoreCase(s.aliases, al) && !containsAliasIgnoreCase(s.acronyms, al)) {
                        s.aliases.add(al);
                        changed = true;
                    }
                }
                if (changed) rebuildSongHay(s);
            }
        } catch (Exception ignore) {}
    }

    private static void saveOnlineAliasesCache(Context ctx, Song s) {
        File f = new File(ctx.getApplicationContext().getFilesDir(), "union_aliases_cache.json");
        JSONObject obj = new JSONObject();
        if (f.exists()) {
            try (FileInputStream fis = new FileInputStream(f); ByteArrayOutputStream bo = new ByteArrayOutputStream()) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = fis.read(buf)) > 0) bo.write(buf, 0, n);
                obj = new JSONObject(bo.toString("UTF-8"));
            } catch (Exception ignore) {}
        }
        try {
            JSONArray arr = new JSONArray();
            for (String al : s.aliases) arr.put(al);
            obj.put(s.id, arr);
            try (FileOutputStream fos = new FileOutputStream(f)) {
                fos.write(obj.toString().getBytes("UTF-8"));
            }
        } catch (Exception ignore) {}
    }

    public static synchronized boolean hasCnDatabase() {
        return hasCnDb && !CN_KNOWN_IDS.isEmpty();
    }

    public static synchronized boolean isChartInCn(int dfId) {
        if (!hasCnDb || CN_KNOWN_IDS.isEmpty()) return true;
        return CN_KNOWN_IDS.contains(dfId);
    }

    public static synchronized boolean isCnNew(int dfId) {
        if (!LXNS_B15_IDS.isEmpty()) return LXNS_B15_IDS.contains(dfId);
        if (!CN_NEW_IDS.isEmpty()) return CN_NEW_IDS.contains(dfId);
        Song s = BY_DF_ID.get(dfId);
        return s != null && s.isNew;
    }

    public static synchronized String getB15ScopeLabel() {
        return lxnsB15Label == null ? "" : lxnsB15Label;
    }

    public static synchronized double getLxnsChartDs(int dfId, int diffIdx) {
        Double v = LXNS_CHART_DS.get(dfId + ":" + diffIdx);
        return v != null ? v : 0.0;
    }

    public static void loadLxnsScopeCache(Context ctx) {
        if (ctx == null) return;
        File f = new File(ctx.getApplicationContext().getFilesDir(), "lxns_song_scope.json");
        if (!f.exists() || f.length() < 100) return;
        try (FileInputStream fis = new FileInputStream(f)) {
            JSONObject root = new JSONObject(readStream(fis));
            updateB15ScopeFromLxns(root);
        } catch (Exception ignore) {}
    }

    /**
     * Updates B15 (new charts) scope and fallback chart constants from LXNS public
     * /api/v0/maimai/song/list?notes=false. Tracks chart-level versions for the latest
     * two major versions (e.g. 25500 舞萌DX 2026 + 26000 舞萌DX 2027).
     */
    public static synchronized void updateB15ScopeFromLxns(JSONObject root) {
        if (root == null) return;
        JSONArray versArr = root.optJSONArray("versions");
        JSONArray songsArr = root.optJSONArray("songs");
        if (versArr == null || songsArr == null || versArr.length() == 0 || songsArr.length() == 0) return;

        Map<Integer, String> verTitles = new HashMap<>();
        List<Integer> verNums = new ArrayList<>();
        for (int i = 0; i < versArr.length(); i++) {
            JSONObject vo = versArr.optJSONObject(i);
            if (vo == null) continue;
            int v = vo.optInt("version", 0);
            String t = vo.optString("title", "").trim();
            if (v > 0 && !verTitles.containsKey(v)) {
                verTitles.put(v, t);
                verNums.add(v);
            }
        }
        if (verNums.isEmpty()) return;
        java.util.Collections.sort(verNums);
        int latestVer = verNums.get(verNums.size() - 1);
        int prevVer = verNums.size() >= 2 ? verNums.get(verNums.size() - 2) : latestVer;

        Set<Integer> b15 = new HashSet<>();
        Map<String, Double> dsMap = new HashMap<>();
        for (int i = 0; i < songsArr.length(); i++) {
            JSONObject s = songsArr.optJSONObject(i);
            if (s == null) continue;
            int sid = s.optInt("id", 0);
            if (sid <= 0 || sid >= 100000) continue; // exclude utage/buddy
            int sVer = s.optInt("version", 0);
            String title = s.optString("title", "");
            JSONObject diffs = s.optJSONObject("difficulties");
            if (diffs == null) continue;

            for (String typeKey : new String[]{"standard", "dx"}) {
                JSONArray chs = diffs.optJSONArray(typeKey);
                if (chs == null || chs.length() == 0) continue;
                int dfId = ("dx".equals(typeKey) && sid < 10000) ? (10000 + sid) : sid;
                int maxChartVer = 0;
                int minChartVer = Integer.MAX_VALUE;
                for (int k = 0; k < chs.length(); k++) {
                    JSONObject ch = chs.optJSONObject(k);
                    if (ch == null) continue;
                    int cv = ch.optInt("version", sVer);
                    if (cv > maxChartVer) maxChartVer = cv;
                    if (cv > 0 && cv < minChartVer) minChartVer = cv;
                    int dIdx = ch.optInt("difficulty", -1);
                    double lvVal = ch.optDouble("level_value", 0);
                    if (dIdx >= 0 && lvVal > 0) {
                        dsMap.put(dfId + ":" + dIdx, lvVal);
                    }
                }
                int refVer = (minChartVer != Integer.MAX_VALUE) ? minChartVer : sVer;
                String lxVerTitle = resolveLxnsVersionTitle(refVer, verNums, verTitles);
                if (!lxVerTitle.isEmpty()) {
                    CN_FROM.put(dfId, lxVerTitle);
                }
                Song local = BY_DF_ID.get(dfId);
                if (local == null) local = findByUnionSong(dfId, title);
                if (local != null) {
                    for (int k = 0; k < chs.length(); k++) {
                        JSONObject ch = chs.optJSONObject(k);
                        if (ch == null) continue;
                        int dIdx = ch.optInt("difficulty", -1);
                        String lxDes = ch.isNull("note_designer") ? "" : ch.optString("note_designer", "").trim();
                        for (Sheet sh : local.sheets) {
                            boolean matchType = "dx".equals(typeKey)
                                    ? "DX".equalsIgnoreCase(sh.type)
                                    : ("STD".equalsIgnoreCase(sh.type) || "SD".equalsIgnoreCase(sh.type));
                            if (!matchType) continue;
                            if (sh.id <= 0 && !"宴".equals(sh.type) && !"BUDDY".equalsIgnoreCase(sh.type)) {
                                sh.id = dfId;
                                BY_DF_ID.put(dfId, local);
                            }
                            if (sh.id > 0 && !lxVerTitle.isEmpty()) {
                                CN_FROM.put(sh.id, lxVerTitle);
                            }
                            if (dIdx >= 0 && dIdx == diffIndexOfName(sh.diff)
                                    && (sh.designer == null || sh.designer.isEmpty() || "-".equals(sh.designer))
                                    && !lxDes.isEmpty() && !"-".equals(lxDes)) {
                                sh.designer = lxDes;
                            }
                        }
                    }
                }
                if (maxChartVer >= prevVer) {
                    b15.add(dfId);
                    if (local != null) {
                        for (Sheet sh : local.sheets) {
                            if (sh.id <= 0) continue;
                            boolean matchType = "dx".equals(typeKey)
                                    ? "DX".equalsIgnoreCase(sh.type)
                                    : ("STD".equalsIgnoreCase(sh.type) || "SD".equalsIgnoreCase(sh.type));
                            if (matchType) b15.add(sh.id);
                        }
                    }
                }
            }
        }

        if (!b15.isEmpty()) {
            LXNS_B15_IDS.clear();
            LXNS_B15_IDS.addAll(b15);
            String pTitle = verTitles.containsKey(prevVer) ? verTitles.get(prevVer) : String.valueOf(prevVer);
            String lTitle = verTitles.containsKey(latestVer) ? verTitles.get(latestVer) : String.valueOf(latestVer);
            lxnsB15Label = (prevVer == latestVer) ? lTitle : (pTitle + " + " + lTitle);
        }
        if (!dsMap.isEmpty()) {
            LXNS_CHART_DS.clear();
            LXNS_CHART_DS.putAll(dsMap);
        }
    }

    private static String resolveLxnsVersionTitle(int chartVer, List<Integer> verNums, Map<Integer, String> verTitles) {
        if (chartVer <= 0 || verNums == null || verNums.isEmpty()) return "";
        int matched = verNums.get(0);
        for (int v : verNums) {
            if (v <= chartVer) matched = v;
            else break;
        }
        String t = verTitles.get(matched);
        return t != null ? t : "";
    }

    public static synchronized String cnFromStrict(int dfId) {
        return CN_FROM.get(dfId);
    }

    public static synchronized String cnFrom(int dfId) {
        String f = CN_FROM.get(dfId);
        if (f != null) return f;
        Song s = BY_DF_ID.get(dfId);
        return s != null ? s.version : "";
    }

    private static String normTitleKey(String s) {
        if (s == null) return "";
        String lower = s.toLowerCase(Locale.ROOT).trim();
        StringBuilder sb = new StringBuilder(lower.length());
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if (Character.isLetterOrDigit(c) || c >= 0x3040) {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static boolean hasNonEmptyKeys(JSONObject o, String... keys) {
        for (String k : keys) {
            String v = o.optString(k, "").trim();
            if (!v.isEmpty()) return true;
        }
        return false;
    }

    private static int parseDxYear(String ver) {
        if (ver == null || !ver.startsWith("舞萌DX")) return -1;
        String tail = ver.substring("舞萌DX".length()).trim();
        if (tail.isEmpty()) return 2020;
        try { return Integer.parseInt(tail); } catch (Exception e) { return -1; }
    }

    public static synchronized void updateCnMetaFromMusicData(JSONArray arr) {
        if (arr == null || arr.length() == 0) return;
        JSONObject probe = arr.optJSONObject(0);
        if (probe != null && probe.has("basic_info")) {
            Set<Integer> newIds = new HashSet<>();
            Map<Integer, String> fromMap = new HashMap<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                int id = -1;
                try { id = Integer.parseInt(o.optString("id")); } catch (Exception ignore) {}
                if (id <= 0) continue;
                JSONObject bi = o.optJSONObject("basic_info");
                if (bi != null) {
                    if (bi.optBoolean("is_new", false)) newIds.add(id);
                    String fr = bi.optString("from", "");
                    if (!fr.isEmpty()) fromMap.put(id, fr);
                }
            }
            if (!newIds.isEmpty()) {
                CN_NEW_IDS.clear();
                CN_NEW_IDS.addAll(newIds);
            }
            if (!fromMap.isEmpty()) {
                CN_FROM.putAll(fromMap);
            }
            return;
        }

        // CrazyKidCN/maimaiDX-CN-songs-database maidata.json format
        Map<String, List<Song>> exactMap = new HashMap<>();
        Map<String, List<Song>> normMap = new HashMap<>();
        for (Song s : SONGS) {
            if (s.title == null) continue;
            List<Song> el = exactMap.get(s.title);
            if (el == null) { el = new ArrayList<>(); exactMap.put(s.title, el); }
            el.add(s);

            String nk = normTitleKey(s.title);
            if (!nk.isEmpty()) {
                List<Song> nl = normMap.get(nk);
                if (nl == null) { nl = new ArrayList<>(); normMap.put(nk, nl); }
                nl.add(s);
            }
        }

        int maxYear = -1;
        int prevYear = -1;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String ver = o.optString("version", "").trim();
            int y = parseDxYear(ver);
            if (y > maxYear) {
                prevYear = maxYear;
                maxYear = y;
            } else if (y < maxYear && y > prevYear) {
                prevYear = y;
            }
        }

        Set<Integer> knownIds = new HashSet<>();
        Set<Integer> newIds = new HashSet<>();
        Map<Integer, String> fromMap = new HashMap<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String title = o.optString("title", "");
            if (title.isEmpty()) continue;
            String artist = o.optString("artist", "");
            String ver = o.optString("version", "").trim();
            boolean hasDx = hasNonEmptyKeys(o, "dx_lev_bas", "dx_lev_adv", "dx_lev_exp", "dx_lev_mas", "dx_lev_remas");
            boolean hasStd = hasNonEmptyKeys(o, "lev_bas", "lev_adv", "lev_exp", "lev_mas", "lev_remas");

            List<Song> candidates = exactMap.get(title);
            if (candidates == null || candidates.isEmpty()) {
                candidates = normMap.get(normTitleKey(title));
            }
            if (candidates == null || candidates.isEmpty()) continue;

            List<Song> picked = candidates;
            if (candidates.size() > 1 && !artist.isEmpty()) {
                String normArt = normTitleKey(artist);
                List<Song> artMatch = new ArrayList<>();
                for (Song c : candidates) {
                    if (normTitleKey(c.artist).equals(normArt)) artMatch.add(c);
                }
                if (!artMatch.isEmpty()) picked = artMatch;
            }

            int vy = parseDxYear(ver);
            boolean isNewVer = maxYear > 0 && (vy == maxYear || (prevYear > 0 && vy == prevYear));
            for (Song s : picked) {
                for (Sheet sh : s.sheets) {
                    if (sh.id <= 0) continue;
                    boolean isDxSh = "DX".equalsIgnoreCase(sh.type);
                    boolean isStdSh = "STD".equalsIgnoreCase(sh.type) || "SD".equalsIgnoreCase(sh.type);
                    if ((isDxSh && hasDx) || (isStdSh && hasStd)) {
                        knownIds.add(sh.id);
                        if (!ver.isEmpty()) fromMap.put(sh.id, ver);
                        if (isNewVer) newIds.add(sh.id);
                    }
                }
            }
        }
        if (!knownIds.isEmpty()) {
            CN_KNOWN_IDS.clear();
            CN_KNOWN_IDS.addAll(knownIds);
            hasCnDb = true;
        }
        if (!newIds.isEmpty()) {
            CN_NEW_IDS.clear();
            CN_NEW_IDS.addAll(newIds);
        }
        if (!fromMap.isEmpty()) {
            for (Map.Entry<Integer, String> e : fromMap.entrySet()) {
                if (!CN_FROM.containsKey(e.getKey())) {
                    CN_FROM.put(e.getKey(), e.getValue());
                }
            }
        }
    }

    private static int diffIndexOfName(String diff) {
        if (diff == null) return -1;
        if ("BASIC".equalsIgnoreCase(diff)) return 0;
        if ("ADVANCED".equalsIgnoreCase(diff)) return 1;
        if ("EXPERT".equalsIgnoreCase(diff)) return 2;
        if ("MASTER".equalsIgnoreCase(diff)) return 3;
        if ("Re:MASTER".equalsIgnoreCase(diff)) return 4;
        return -1;
    }

    public static int tagGroupOf(int tagId) {
        for (TagInfo t : TAGS) if (t.id == tagId) return t.group;
        return -1;
    }
    public static String groupName(int gid) {
        for (TagGroup g : TAG_GROUPS) if (g.id == gid) return g.name;
        return "";
    }
}
