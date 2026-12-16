package com.maimai.library.vpn;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.maimai.library.ProberPrefs;

import java.util.Set;

/** Coordinator between HttpServerService/HttpCapturerTunnel, WechatCrawler, and UI. */
public class CrawlerCaller {

    public interface WechatCrawlerListener {
        void onMessageReceived(String logString);
        void onStartAuth();
        void onFinishUpdate();
        void onError(Exception e);
    }

    public static final String GAME_MAIMAI = "maimai-dx";
    public static final String GAME_CHUNITHM = "chunithm";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile WechatCrawlerListener listener;
    private static volatile Context appContext;
    private static volatile String activeGameMode = GAME_MAIMAI;
    private static String lastAuthUrl = null;
    private static long lastAuthTimeMs = 0L;

    public static void setGameMode(String mode) {
        activeGameMode = GAME_CHUNITHM.equals(mode) ? GAME_CHUNITHM : GAME_MAIMAI;
    }

    public static String getGameMode() {
        return activeGameMode;
    }

    public static void init(Context ctx) {
        if (ctx != null) appContext = ctx.getApplicationContext();
    }

    public static void setListener(WechatCrawlerListener l) {
        listener = l;
        if (l instanceof Context) init((Context) l);
    }

    public static void removeListener() {
        listener = null;
    }

    public static String getWechatAuthUrl() {
        try {
            return new WechatCrawler().getWechatAuthUrl(activeGameMode);
        } catch (Exception error) {
            writeLog("获取微信登录url时出现错误:");
            onError(error);
            return null;
        }
    }

    public static void writeLog(final String text) {
        MAIN.post(new Runnable() {
            public void run() {
                WechatCrawlerListener l = listener;
                if (l != null) l.onMessageReceived(text);
            }
        });
    }

    public static void startAuth() {
        MAIN.post(new Runnable() {
            public void run() {
                WechatCrawlerListener l = listener;
                if (l != null) l.onStartAuth();
            }
        });
    }

    public static void finishUpdate() {
        MAIN.post(new Runnable() {
            public void run() {
                WechatCrawlerListener l = listener;
                if (l != null) l.onFinishUpdate();
            }
        });
    }

    public static void onError(final Exception e) {
        MAIN.post(new Runnable() {
            public void run() {
                WechatCrawlerListener l = listener;
                if (l != null) l.onError(e);
            }
        });
    }

    public static void fetchData(final String authUrl) {
        long now = System.currentTimeMillis();
        synchronized (CrawlerCaller.class) {
            if (authUrl != null && authUrl.equals(lastAuthUrl) && (now - lastAuthTimeMs) < 15000L) {
                return;
            }
            lastAuthUrl = authUrl;
            lastAuthTimeMs = now;
        }
        new Thread(new Runnable() {
            public void run() {
                try {
                    Thread.sleep(3000);
                    LocalVpnService.IsRunning = false;
                    if (RootProxyManager.IsRunning) {
                        RootProxyManager.stop();
                    }
                    Thread.sleep(3000);
                } catch (InterruptedException e) {
                    onError(e);
                }
                Context ctx = appContext != null ? appContext : LocalVpnService.Instance;
                if (ctx == null) {
                    onError(new IllegalStateException("Context unavailable"));
                    return;
                }
                com.maimai.library.Model.ensureLoaded(ctx);
                String lxToken = ProberPrefs.getLxnsToken(ctx);
                boolean isChuni = (authUrl != null && authUrl.contains("/callback/chunithm"))
                        || GAME_CHUNITHM.equals(activeGameMode);
                if (isChuni) {
                    Set<Integer> chuniDiffs = ProberPrefs.getChuniUploadDiffs(ctx);
                    new WechatCrawler().fetchAndUploadChunithmData(lxToken, chuniDiffs, authUrl);
                    return;
                }
                String user = ProberPrefs.getUserName(ctx);
                String pwd = ProberPrefs.getPassword(ctx);
                boolean uploadDf = ProberPrefs.getUploadToDivingFish(ctx);
                boolean uploadLxns = ProberPrefs.getUploadToLxns(ctx);
                Set<Integer> diffs = ProberPrefs.getUploadDifficulties(ctx);
                new WechatCrawler().fetchAndUploadData(user, pwd, uploadDf, lxToken, uploadLxns, diffs, authUrl);
            }
        }, "WechatCrawlerThread").start();
    }
}
