package com.maimai.library;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Bitmap cache + async/sync loader for bundled covers & UI sprites. */
public class Covers {
    private static final String TAG = "Covers";
    private static final LruCache<String, Bitmap> CACHE;
    private static final Map<ImageView, String> TARGET_KEYS = Collections.synchronizedMap(new WeakHashMap<ImageView, String>());
    private static final ExecutorService EXEC = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    static {
        int maxKb = (int) (Runtime.getRuntime().maxMemory() / 1024);
        CACHE = new LruCache<String, Bitmap>(maxKb / 8) {
            @Override protected int sizeOf(String key, Bitmap b) { return b.getByteCount() / 1024; }
        };
    }

    private static byte[] readAll(InputStream in) throws Exception {
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream(65536);
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toByteArray();
        } finally {
            try { in.close(); } catch (Exception ignore) {}
        }
    }

    private static Bitmap decode(byte[] data, int sample) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inPreferredConfig = Bitmap.Config.ARGB_8888;
        o.inSampleSize = sample < 1 ? 1 : sample;
        return BitmapFactory.decodeByteArray(data, 0, data.length, o);
    }

    public static Bitmap get(Context ctx, String id, int reqPx) {
        if (id == null) return null;
        String key = id + "@" + reqPx;
        Bitmap cached = CACHE.get(key);
        if (cached != null) return cached;

        String path = "images/" + id + ".jpg";
        Bitmap bmp = null;
        try {
            byte[] data = readAll(ctx.getAssets().open(path));
            int sample = (reqPx * 2 < 400) ? 2 : 1;
            bmp = decode(data, sample);
            if (bmp == null) {
                bmp = decode(data, 1);
            }
        } catch (Exception e) {
            bmp = getDiskOrRemoteCover(ctx, id, reqPx);
        }

        if (bmp != null) CACHE.put(key, bmp);
        return bmp;
    }

    private static Bitmap getDiskOrRemoteCover(Context ctx, String songId, int reqPx) {
        try {
            File dir = new File(ctx.getApplicationContext().getCacheDir(), "covers");
            String safeName = songId.replaceAll("[^A-Za-z0-9._-]", "_");
            File cacheFile = new File(dir, safeName + ".jpg");
            int sample = (reqPx * 2 < 400) ? 2 : 1;
            if (cacheFile.exists() && cacheFile.length() > 100) {
                try (FileInputStream fis = new FileInputStream(cacheFile)) {
                    byte[] data = readAll(fis);
                    Bitmap b = decode(data, sample);
                    if (b == null) b = decode(data, 1);
                    if (b != null) return b;
                }
            }
            // Lookup dfId from Model
            Model.Song s = Model.byId(songId);
            int dfId = -1;
            if (s != null && s.sheets != null) {
                for (Model.Sheet sh : s.sheets) {
                    if (sh.id > 0) { dfId = sh.id; break; }
                }
            }
            if (dfId > 0) {
                byte[] img = downloadUrlBytes(String.format(Locale.US, "https://www.diving-fish.com/covers/%05d.png", dfId));
                if ((img == null || img.length <= 100) && dfId >= 100000) {
                    img = downloadUrlBytes(String.format(Locale.US, "https://www.diving-fish.com/covers/%05d.png", dfId % 100000));
                }
                if (img == null || img.length <= 100) {
                    int lxId = (dfId >= 100000) ? (dfId % 100000) : ((dfId >= 10000) ? (dfId % 10000) : dfId);
                    img = downloadUrlBytes("https://assets2.lxns.net/maimai/jacket/" + lxId + ".png");
                }
                if (img != null && img.length > 100) {
                    saveCoverCache(dir, cacheFile, img);
                    Bitmap b = decode(img, sample);
                    if (b == null) b = decode(img, 1);
                    if (b != null) return b;
                }
            }
            if (s != null && s.imageName != null && !s.imageName.isEmpty()) {
                String imgName = s.imageName;
                boolean hasExt = imgName.endsWith(".jpg") || imgName.endsWith(".png") || imgName.endsWith(".webp");
                String dxJpg = "https://shama.dxrating.net/images/cover/v2/" + (hasExt ? imgName : (imgName + ".jpg"));
                String cfPng = "https://dp4p6x0xfi5o9.cloudfront.net/maimai/img/cover/" + (hasExt ? imgName : (imgName + ".png"));
                byte[] img = downloadUrlBytes(dxJpg);
                if (img == null || img.length <= 100) {
                    img = downloadUrlBytes(cfPng);
                }
                if (img != null && img.length > 100) {
                    saveCoverCache(dir, cacheFile, img);
                    Bitmap b = decode(img, sample);
                    if (b == null) b = decode(img, 1);
                    if (b != null) return b;
                }
            }
        } catch (Exception ignore) {}
        return null;
    }

    private static void saveCoverCache(File dir, File cacheFile, byte[] img) {
        if (!dir.exists()) dir.mkdirs();
        try (FileOutputStream fos = new FileOutputStream(cacheFile)) {
            fos.write(img);
        } catch (Exception ignore) {}
    }

    private static byte[] downloadUrlBytes(String urlStr) {
        HttpURLConnection conn = null;
        try {
            URL u = new URL(urlStr);
            conn = (HttpURLConnection) u.openConnection();
            conn.setRequestProperty("User-Agent", "maimai-library/" + MainActivity.VERSION_NAME);
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(8000);
            if (conn.getResponseCode() != 200) return null;
            return readAll(conn.getInputStream());
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** Async cover loader for dense grids/lists so UI thread & DynamicBgView never stutter. */
    public static void loadInto(final Context ctx, final String id, final int reqPx, final ImageView iv) {
        loadInto(ctx, id, reqPx, iv, null, null);
    }

    public static void loadInto(final Context ctx, final String id, final int reqPx,
                                final ImageView iv, final android.view.View fallback, final Runnable onMiss) {
        if (iv == null) return;
        if (id == null) {
            TARGET_KEYS.remove(iv);
            iv.setImageDrawable(null);
            if (fallback != null) fallback.setVisibility(android.view.View.VISIBLE);
            if (onMiss != null) onMiss.run();
            return;
        }
        final String key = id + "@" + reqPx;
        TARGET_KEYS.put(iv, key);
        Bitmap cached = CACHE.get(key);
        if (cached != null) {
            iv.setImageBitmap(cached);
            if (fallback != null) fallback.setVisibility(android.view.View.GONE);
            return;
        }
        iv.setImageDrawable(null);
        if (fallback != null) fallback.setVisibility(android.view.View.VISIBLE);
        if (onMiss != null) onMiss.run();

        final WeakReference<ImageView> ref = new WeakReference<>(iv);
        final WeakReference<android.view.View> fbRef = fallback != null ? new WeakReference<>(fallback) : null;
        final Context appCtx = ctx.getApplicationContext();
        EXEC.execute(new Runnable() {
            public void run() {
                ImageView cur = ref.get();
                if (cur == null || !key.equals(TARGET_KEYS.get(cur))) return;
                final Bitmap bmp = get(appCtx, id, reqPx);
                MAIN.post(new Runnable() {
                    public void run() {
                        ImageView target = ref.get();
                        if (target != null && key.equals(TARGET_KEYS.get(target))) {
                            if (bmp != null) {
                                target.setImageBitmap(bmp);
                                android.view.View fb = fbRef != null ? fbRef.get() : null;
                                if (fb != null) fb.setVisibility(android.view.View.GONE);
                            } else {
                                android.view.View fb = fbRef != null ? fbRef.get() : null;
                                if (fb != null) fb.setVisibility(android.view.View.VISIBLE);
                                if (onMiss != null) onMiss.run();
                            }
                        }
                    }
                });
            }
        });
    }

    public static Bitmap loadAsset(Context ctx, String path) {
        try {
            byte[] data = readAll(ctx.getAssets().open(path));
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            return BitmapFactory.decodeByteArray(data, 0, data.length, o);
        } catch (Exception e) {
            Log.e(TAG, "loadAsset failed: " + path + " -> " + e);
            return null;
        }
    }

    public static Bitmap loadAssetCached(Context ctx, String path) {
        if (path == null) return null;
        String key = "asset:" + path;
        Bitmap cached = CACHE.get(key);
        if (cached != null) return cached;
        Bitmap bmp = loadAsset(ctx, path);
        if (bmp != null) CACHE.put(key, bmp);
        return bmp;
    }
}
