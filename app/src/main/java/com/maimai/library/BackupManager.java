package com.maimai.library;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Iterator;
import java.util.Map;

/**
 * Exports and restores local user data (prober scores, online aliases cache,
 * arcade favorites, UI settings, and prober customization) via Storage Access Framework URIs.
 */
public class BackupManager {

    private static final String[] PREF_NAMES = {
            "userInfo", "proberSettings", "data_source_prefs", "ui_prefs", "arcade_favorites"
    };
    private static final String[] FILE_NAMES = {
            "prober_records.json", "union_aliases_cache.json"
    };

    public static String buildBackupJson(Context ctx) throws Exception {
        Context app = ctx.getApplicationContext();
        JSONObject root = new JSONObject();
        root.put("app", "maimai library");
        root.put("version", 1);

        JSONObject prefsObj = new JSONObject();
        for (String name : PREF_NAMES) {
            SharedPreferences sp = app.getSharedPreferences(name, Context.MODE_PRIVATE);
            JSONObject one = new JSONObject();
            for (Map.Entry<String, ?> en : sp.getAll().entrySet()) {
                Object val = en.getValue();
                if (val instanceof java.util.Set) {
                    org.json.JSONArray arr = new org.json.JSONArray();
                    for (Object item : (java.util.Set<?>) val) arr.put(String.valueOf(item));
                    one.put(en.getKey(), arr);
                } else {
                    one.put(en.getKey(), val);
                }
            }
            prefsObj.put(name, one);
        }
        root.put("prefs", prefsObj);

        JSONObject filesObj = new JSONObject();
        File filesDir = app.getFilesDir();
        for (String fn : FILE_NAMES) {
            File f = new File(filesDir, fn);
            if (f.exists() && f.length() > 0) {
                filesObj.put(fn, readText(f));
            }
        }
        root.put("files", filesObj);
        return root.toString(2);
    }

    public static void writeBackupToUri(Context ctx, Uri uri) throws Exception {
        String json = buildBackupJson(ctx);
        try (OutputStream os = ctx.getContentResolver().openOutputStream(uri)) {
            if (os == null) throw new Exception("无法写入目标文件");
            os.write(json.getBytes("UTF-8"));
            os.flush();
        }
    }

    public static String restoreBackupFromUri(Context ctx, Uri uri) throws Exception {
        Context app = ctx.getApplicationContext();
        String raw;
        try (InputStream is = ctx.getContentResolver().openInputStream(uri)) {
            if (is == null) throw new Exception("无法读取备份文件");
            ByteArrayOutputStream bo = new ByteArrayOutputStream(16384);
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
            raw = bo.toString("UTF-8");
        }
        JSONObject root = new JSONObject(raw);
        if (!"maimai library".equals(root.optString("app"))) {
            throw new Exception("不是有效的 maimai library 备份文件");
        }

        int restoredPrefs = 0, restoredFiles = 0;
        JSONObject prefsObj = root.optJSONObject("prefs");
        if (prefsObj != null) {
            for (String name : PREF_NAMES) {
                JSONObject one = prefsObj.optJSONObject(name);
                if (one == null) continue;
                SharedPreferences.Editor ed = app.getSharedPreferences(name, Context.MODE_PRIVATE).edit();
                Iterator<String> keys = one.keys();
                while (keys.hasNext()) {
                    String k = keys.next();
                    Object v = one.opt(k);
                    if (v instanceof Boolean) ed.putBoolean(k, (Boolean) v);
                    else if (v instanceof Integer) ed.putInt(k, (Integer) v);
                    else if (v instanceof Long) ed.putLong(k, (Long) v);
                    else if (v instanceof String) ed.putString(k, (String) v);
                    else if (v instanceof org.json.JSONArray) {
                        org.json.JSONArray arr = (org.json.JSONArray) v;
                        java.util.Set<String> set = new java.util.HashSet<>();
                        for (int i = 0; i < arr.length(); i++) set.add(arr.optString(i, ""));
                        ed.putStringSet(k, set);
                    }
                    restoredPrefs++;
                }
                ed.apply();
            }
        }

        JSONObject filesObj = root.optJSONObject("files");
        if (filesObj != null) {
            File filesDir = app.getFilesDir();
            for (String fn : FILE_NAMES) {
                String content = filesObj.optString(fn, "");
                if (!content.isEmpty()) {
                    try (FileOutputStream fos = new FileOutputStream(new File(filesDir, fn))) {
                        fos.write(content.getBytes("UTF-8"));
                    }
                    restoredFiles++;
                }
            }
        }

        DynamicBgView.setBgMode(app, app.getSharedPreferences("ui_prefs", Context.MODE_PRIVATE).getInt("bg_mode", 0));
        UiTheme.applyTheme(app);
        Model.reload(app);
        return "恢复完成：" + restoredFiles + " 份缓存文件 / " + restoredPrefs + " 项配置";
    }

    private static String readText(File f) throws Exception {
        try (FileInputStream fis = new FileInputStream(f); ByteArrayOutputStream bo = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = fis.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toString("UTF-8");
        }
    }
}
