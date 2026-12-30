package com.maimai.library;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;

/** SharedPreferences & local JSON cache for Diving-Fish Prober + settings. */
public class ProberPrefs {

    private static final String PREF_USER = "userInfo";
    private static final String PREF_SETTINGS = "proberSettings";

    public static class Account {
        public final String username;
        public final String password;
        public Account(String u, String p) { this.username = u; this.password = p; }
    }

    private static SharedPreferences user(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREF_USER, Context.MODE_PRIVATE);
    }

    private static SharedPreferences settings(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREF_SETTINGS, Context.MODE_PRIVATE);
    }

    public static String getUserName(Context c) { return user(c).getString("username", ""); }
    public static String getPassword(Context c) { return user(c).getString("password", ""); }
    public static String getCookie(Context c) { return user(c).getString("cookie", ""); }

    public static void putLoginInfo(Context c, String username, String password, String cookie) {
        user(c).edit()
                .putString("username", username)
                .putString("password", password)
                .putString("cookie", cookie)
                .putString("active_source", "df")
                .apply();
        saveAccountToHistory(c, username, password);
    }

    public static String getActiveProberSource(Context c) {
        String s = user(c).getString("active_source", "");
        if (!s.isEmpty()) return s;
        if (getCookie(c).isEmpty() && !getLxnsToken(c).isEmpty()) return "lxns";
        return "df";
    }

    public static void setActiveProberSource(Context c, String src) {
        user(c).edit().putString("active_source", src == null ? "df" : src).apply();
    }

    public static void saveAccountToHistory(Context c, String username, String password) {
        List<Account> list = getAccountHistory(c);
        List<Account> out = new ArrayList<>();
        boolean updated = false;
        for (Account a : list) {
            if (a.username.equals(username)) {
                out.add(new Account(username, password));
                updated = true;
            } else {
                out.add(a);
            }
        }
        if (!updated) out.add(new Account(username, password));
        saveAccountList(c, out);
    }

    public static List<Account> getAccountHistory(Context c) {
        List<Account> out = new ArrayList<>();
        String raw = user(c).getString("account_history", "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) {
                    String u = o.optString("u", "");
                    String p = o.optString("p", "");
                    if (!u.isEmpty()) out.add(new Account(u, p));
                }
            }
        } catch (Exception ignore) {}
        return out;
    }

    public static void removeAccount(Context c, String username) {
        List<Account> list = getAccountHistory(c);
        List<Account> out = new ArrayList<>();
        for (Account a : list) {
            if (!a.username.equals(username)) out.add(a);
        }
        saveAccountList(c, out);
    }

    private static void saveAccountList(Context c, List<Account> list) {
        JSONArray arr = new JSONArray();
        try {
            for (Account a : list) {
                JSONObject o = new JSONObject();
                o.put("u", a.username);
                o.put("p", a.password);
                arr.put(o);
            }
        } catch (Exception ignore) {}
        user(c).edit().putString("account_history", arr.toString()).apply();
    }

    public static void saveDivingFishNickname(Context c, String nick) {
        user(c).edit().putString("diving_fish_nickname", nick == null ? "" : nick).apply();
    }

    public static String getDivingFishNickname(Context c) {
        return user(c).getString("diving_fish_nickname", "");
    }

    public static void saveLastQueryVersion(Context c, int pos) {
        user(c).edit().putInt("last_query_version", pos).apply();
    }
    public static int getLastQueryVersion(Context c) {
        return user(c).getInt("last_query_version", 0);
    }

    public static void saveLastQueryLevelIndex(Context c, int idx) {
        user(c).edit().putInt("last_query_level_idx", idx).apply();
    }
    public static int getLastQueryLevelIndex(Context c) {
        return user(c).getInt("last_query_level_idx", 18);
    }

    // ---- Settings (nickname, use DF nickname, upload difficulties) ----
    public static boolean getUseDivingFishNickname(Context c) {
        return settings(c).getBoolean("enable_diving_fish_nickname", true);
    }
    public static void setUseDivingFishNickname(Context c, boolean v) {
        settings(c).edit().putBoolean("enable_diving_fish_nickname", v).apply();
    }

    public static String getCustomNickname(Context c) {
        return settings(c).getString("nickname", "");
    }
    public static void setCustomNickname(Context c, String v) {
        settings(c).edit().putString("nickname", v == null ? "" : v.trim()).apply();
    }

    public static String getB50Theme(Context c) {
        return settings(c).getString("b50_theme", "circle_2027");
    }
    public static void setB50Theme(Context c, String theme) {
        settings(c).edit().putString("b50_theme", theme == null ? "circle_2027" : theme).apply();
    }

    public static String getUnionIconId(Context c) {
        return settings(c).getString("union_icon_id", "1");
    }
    public static void setUnionIconId(Context c, String id, String name) {
        settings(c).edit().putString("union_icon_id", id == null ? "1" : id)
                .putString("union_icon_name", name == null ? "" : name).apply();
    }
    public static String getUnionIconName(Context c) {
        return settings(c).getString("union_icon_name", "");
    }

    public static String getUnionPlateId(Context c) {
        return settings(c).getString("union_plate_id", "1");
    }
    public static void setUnionPlateId(Context c, String id, String name) {
        settings(c).edit().putString("union_plate_id", id == null ? "1" : id)
                .putString("union_plate_name", name == null ? "" : name).apply();
    }
    public static String getUnionPlateName(Context c) {
        return settings(c).getString("union_plate_name", "");
    }

    public static String getUnionCharaId(Context c) {
        return settings(c).getString("union_chara_id", "101");
    }
    public static void setUnionCharaId(Context c, String id, String name) {
        settings(c).edit().putString("union_chara_id", id == null ? "101" : id)
                .putString("union_chara_name", name == null ? "" : name).apply();
    }
    public static String getUnionCharaName(Context c) {
        return settings(c).getString("union_chara_name", "");
    }

    public static String getLxnsToken(Context c) {
        return user(c).getString("lxns_token", "");
    }
    public static void setLxnsToken(Context c, String token) {
        user(c).edit().putString("lxns_token", token == null ? "" : token.trim()).apply();
    }

    public static boolean getUploadToDivingFish(Context c) {
        return settings(c).getBoolean("upload_target_df", true);
    }
    public static void setUploadToDivingFish(Context c, boolean v) {
        settings(c).edit().putBoolean("upload_target_df", v).apply();
    }

    public static boolean getUploadToLxns(Context c) {
        return settings(c).getBoolean("upload_target_lxns", false);
    }
    public static void setUploadToLxns(Context c, boolean v) {
        settings(c).edit().putBoolean("upload_target_lxns", v).apply();
    }

    public static Set<Integer> getUploadDifficulties(Context c) {
        Set<String> def = new HashSet<>();
        def.add("2"); def.add("3"); def.add("4");
        Set<String> raw = settings(c).getStringSet("select_difficulties", def);
        Set<Integer> out = new HashSet<>();
        if (raw != null) {
            for (String s : raw) {
                try { out.add(Integer.parseInt(s)); } catch (Exception ignore) {}
            }
        }
        return out;
    }
    public static void setUploadDifficulties(Context c, Set<Integer> diffs) {
        Set<String> out = new HashSet<>();
        for (int d : diffs) out.add(String.valueOf(d));
        settings(c).edit().putStringSet("select_difficulties", out).apply();
    }

    /** CHUNITHM crawl targets: 0=Basic..4=Ultima, 5=World's End, 6=Playlog */
    public static Set<Integer> getChuniUploadDiffs(Context c) {
        Set<String> def = new HashSet<>();
        for (int i = 0; i <= 6; i++) def.add(String.valueOf(i));
        Set<String> raw = settings(c).getStringSet("chuni_select_difficulties", def);
        Set<Integer> out = new HashSet<>();
        if (raw != null) {
            for (String s : raw) {
                try { out.add(Integer.parseInt(s)); } catch (Exception ignore) {}
            }
        }
        return out;
    }

    public static void setChuniUploadDiffs(Context c, Set<Integer> diffs) {
        Set<String> out = new HashSet<>();
        for (int d : diffs) out.add(String.valueOf(d));
        settings(c).edit().putStringSet("chuni_select_difficulties", out).apply();
    }

    // ---- File cache for records & music_data ----
    private static void writeFile(Context c, String name, String content) {
        try (FileOutputStream fos = new FileOutputStream(new File(c.getApplicationContext().getFilesDir(), name))) {
            fos.write(content.getBytes("UTF-8"));
        } catch (Exception ignore) {}
    }

    private static String readFile(Context c, String name) {
        File f = new File(c.getApplicationContext().getFilesDir(), name);
        if (!f.exists()) return "";
        try (FileInputStream fis = new FileInputStream(f); ByteArrayOutputStream bo = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = fis.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toString("UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    private static volatile int recordsEpoch = 0;
    private static volatile Map<String, ProberRecord> cachedRecordMap = null;
    private static volatile int cachedRecordEpoch = -1;

    public interface RecordMapCallback {
        void onReady(Map<String, ProberRecord> bestByChartKey);
    }

    public static void saveCachedRecords(Context c, String json) {
        if (json != null) {
            writeFile(c, "prober_records.json", json);
            recordsEpoch++;
            cachedRecordMap = null;
        }
    }
    public static String getCachedRecords(Context c) {
        return readFile(c, "prober_records.json");
    }

    /** Returns already-parsed chart score map in O(1) if warm, or null if not yet parsed. */
    public static Map<String, ProberRecord> getWarmRecordMap() {
        if (cachedRecordMap != null && cachedRecordEpoch == recordsEpoch) {
            return cachedRecordMap;
        }
        return null;
    }

    private static final java.util.concurrent.ExecutorService RECORD_MAP_EXEC = Executors.newSingleThreadExecutor();

    /** Parses prober_records.json on a background thread and returns a reusable chart map (songId:levelIndex -> best). */
    public static void loadCachedRecordMapAsync(final Context ctx, final RecordMapCallback cb) {
        Map<String, ProberRecord> warm = getWarmRecordMap();
        if (warm != null) {
            if (cb != null) cb.onReady(warm);
            return;
        }
        final Context app = ctx.getApplicationContext();
        final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        RECORD_MAP_EXEC.execute(new Runnable() {
            public void run() {
                final int epochAtStart = recordsEpoch;
                Map<String, ProberRecord> map = new HashMap<>();
                String raw = getCachedRecords(app);
                if (raw != null && !raw.isEmpty()) {
                    try {
                        JSONObject root = new JSONObject(raw);
                        List<ProberRecord> recs = ProberRecord.parseArray(root.optJSONArray("records"));
                        for (ProberRecord r : recs) {
                            if (r.songId > 0) {
                                String k = r.songId + ":" + r.levelIndex;
                                ProberRecord prev = map.get(k);
                                if (prev == null || r.achievements > prev.achievements) {
                                    map.put(k, r);
                                }
                            }
                        }
                    } catch (Exception ignore) {}
                }
                if (epochAtStart == recordsEpoch) {
                    cachedRecordMap = map;
                    cachedRecordEpoch = epochAtStart;
                }
                final Map<String, ProberRecord> res = map;
                main.post(new Runnable() {
                    public void run() { if (cb != null) cb.onReady(res); }
                });
            }
        });
    }

    public static void saveCachedMusicData(Context c, String json) {
        if (json != null) writeFile(c, "df_music_data.json", json);
    }
    public static String getCachedMusicData(Context c) {
        return readFile(c, "df_music_data.json");
    }

    public static boolean getUseRootProxy(Context c) {
        return settings(c).getBoolean("use_root_proxy", false);
    }
    public static void setUseRootProxy(Context c, boolean enabled) {
        settings(c).edit().putBoolean("use_root_proxy", enabled).apply();
    }
}
