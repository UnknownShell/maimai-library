package com.maimai.library.vpn;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.util.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Pure Java replacement for NanoHTTPD HttpServer (8284) & HttpRedirectServer (9457).
 */
public class HttpServerService extends Service {

    private static final String TAG = "HttpServerService";
    public static final int AUTH_PORT = 8284;
    public static final int REDIRECT_PORT = 9457;

    private MiniServer authServer;
    private MiniServer redirectServer;

    @Override
    public void onCreate() {
        super.onCreate();
        ensureServers();
    }

    private synchronized void ensureServers() {
        if (authServer == null || authServer.ss.isClosed()) {
            try {
                authServer = new MiniServer(AUTH_PORT, true);
            } catch (IOException e) {
                Log.e(TAG, "Error creating authServer on " + AUTH_PORT, e);
                CrawlerCaller.writeLog("本地授权端口 " + AUTH_PORT + " 启动失败: " + e.getMessage());
            }
        }
        if (redirectServer == null || redirectServer.ss.isClosed()) {
            try {
                redirectServer = new MiniServer(REDIRECT_PORT, false);
            } catch (IOException e) {
                Log.e(TAG, "Error creating redirectServer on " + REDIRECT_PORT, e);
                CrawlerCaller.writeLog("本地回调端口 " + REDIRECT_PORT + " 启动失败: " + e.getMessage());
            }
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        ensureServers();
        if (authServer != null) authServer.start();
        if (redirectServer != null) redirectServer.start();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        if (authServer != null) authServer.stop();
        if (redirectServer != null) redirectServer.stop();
        super.onDestroy();
    }

    private static class MiniServer implements Runnable {
        private final ServerSocket ss;
        private final boolean isAuth;
        private final ExecutorService pool = Executors.newCachedThreadPool();
        private volatile boolean running = false;

        MiniServer(int port, boolean isAuth) throws IOException {
            this.ss = new ServerSocket();
            this.ss.setReuseAddress(true);
            this.ss.bind(new InetSocketAddress(port));
            this.isAuth = isAuth;
        }

        synchronized void start() {
            if (running) return;
            running = true;
            new Thread(this, "MiniHttp-" + ss.getLocalPort()).start();
        }

        synchronized void stop() {
            running = false;
            try { ss.close(); } catch (Exception ignore) {}
            pool.shutdownNow();
        }

        @Override
        public void run() {
            while (running && !ss.isClosed()) {
                try {
                    final Socket sock = ss.accept();
                    pool.execute(new Runnable() {
                        public void run() { handle(sock); }
                    });
                } catch (IOException e) {
                    if (running) Log.d(TAG, "Accept ended: " + e.getMessage());
                }
            }
        }

        private void handle(Socket sock) {
            try (Socket s = sock) {
                s.setSoTimeout(15000);
                BufferedReader br = new BufferedReader(new InputStreamReader(s.getInputStream(), "UTF-8"));
                String reqLine = br.readLine();
                String line;
                while ((line = br.readLine()) != null && !line.isEmpty()) {
                    // consume headers
                }
                String path = "/";
                if (reqLine != null) {
                    String[] parts = reqLine.split(" ");
                    if (parts.length >= 2) {
                        path = parts[1];
                        int q = path.indexOf('?');
                        if (q >= 0) path = path.substring(0, q);
                    }
                }

                OutputStream os = s.getOutputStream();
                if ("/favicon.ico".equals(path)) {
                    writeResp(os, "404 Not Found", "text/plain; charset=UTF-8", null, "");
                    return;
                }
                if (isAuth) {
                    if ("/auth".equals(path)) {
                        serveOAuthRedirect(os, "收到微信链接访问 /auth，正在获取 OAuth 授权地址...");
                    } else {
                        CrawlerCaller.writeLog("收到初始链接访问 (" + path + ")，跳转本地 /auth...");
                        String loc = "http://127.0.0.1:" + AUTH_PORT + "/auth?random=" + System.currentTimeMillis();
                        writeResp(os, "302 Found", "text/html; charset=UTF-8", loc, "");
                    }
                } else {
                    if (path != null && path.startsWith("/wc_auth/start")) {
                        serveOAuthRedirect(os, "收到双开隧道链接访问 (" + path + ")，正在获取 OAuth 授权地址...");
                    } else {
                        CrawlerCaller.writeLog("微信授权完成并命中本地回调页");
                        String html = "<html><meta charset=\"utf-8\"><body><h1>登录信息已获取,可关闭该窗口并请切回到更新器等待分数上传!</h1></body></html>"
                                + "<script>alert('登录信息已获取,请切回到更新器等待分数上传!');</script>";
                        writeResp(os, "202 Accepted", "text/html; charset=UTF-8", null, html);
                    }
                }
            } catch (Exception e) {
                Log.d(TAG, "Socket handle error: " + e.getMessage());
            }
        }

        private void serveOAuthRedirect(OutputStream os, String hitLog) throws IOException {
            CrawlerCaller.writeLog(hitLog);
            String url = CrawlerCaller.getWechatAuthUrl();
            if (url == null) {
                CrawlerCaller.writeLog("获取微信 OAuth 地址失败（请检查网络连接）");
                writeResp(os, "400 Bad Request", "text/html; charset=UTF-8", null, "");
            } else {
                CrawlerCaller.writeLog("已重定向微信至登录授权页面");
                String extra = "Cache-Control: no-cache, no-store, must-revalidate\r\n"
                        + "Pragma: no-cache\r\nExpires: 0\r\n";
                writeResp(os, "302 Found", "text/html; charset=UTF-8", url, extra);
            }
        }

        private void writeResp(OutputStream os, String status, String mime, String location, String extraOrBody) throws IOException {
            StringBuilder sb = new StringBuilder();
            sb.append("HTTP/1.1 ").append(status).append("\r\n");
            sb.append("Content-Type: ").append(mime).append("\r\n");
            byte[] bodyBytes = new byte[0];
            if (location != null) {
                sb.append("Location: ").append(location).append("\r\n");
                if (extraOrBody != null && !extraOrBody.isEmpty()) sb.append(extraOrBody);
            } else if (extraOrBody != null) {
                bodyBytes = extraOrBody.getBytes("UTF-8");
            }
            sb.append("Content-Length: ").append(bodyBytes.length).append("\r\n");
            sb.append("Connection: close\r\n\r\n");
            os.write(sb.toString().getBytes("UTF-8"));
            if (bodyBytes.length > 0) os.write(bodyBytes);
            os.flush();
        }
    }
}
