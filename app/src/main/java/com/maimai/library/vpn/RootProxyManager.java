package com.maimai.library.vpn;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.InputStreamReader;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;

/**
 * Root (su + iptables nat) transparent HTTP redirector for rooted Android devices.
 * Automatically bridges Dual-App WeChat via root-owned RootRelay when OEM isolates User 999 -> User 0 sockets.
 */
public class RootProxyManager {

    private static final String TAG = "RootProxyManager";
    private static final String CHAIN = "MAIMAI_PROXY";
    private static final int RELAY_PORT = 9458;
    private static final String RELAY_PID_FILE = "/data/local/tmp/maimai_relay.pid";
    private static final String RELAY_LOG_FILE = "/data/local/tmp/maimai_relay.log";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public static volatile boolean IsRunning = false;
    private static volatile Boolean cachedNeedsRelay = null;

    public interface StartCallback {
        void onResult(boolean ok, String message);
    }

    private static List<String> resolveWahlapIps() {
        List<String> ips = new ArrayList<>();
        try {
            InetAddress[] addrs = InetAddress.getAllByName("tgk-wcaime.wahlap.com");
            if (addrs != null) {
                for (InetAddress a : addrs) {
                    if (a instanceof Inet4Address) {
                        String host = a.getHostAddress();
                        if (host != null && !host.isEmpty() && !ips.contains(host)) {
                            ips.add(host);
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "DNS lookup tgk-wcaime.wahlap.com failed: " + e.getMessage());
        }
        if (ips.isEmpty()) {
            ips.add("114.117.135.47");
        }
        return ips;
    }

    public static void start(final Context ctx, final StartCallback cb) {
        final int myUid = android.os.Process.myUid();
        final String apkPath = ctx.getPackageCodePath();
        final int skipDirect = Boolean.TRUE.equals(cachedNeedsRelay) ? 1 : 0;
        new Thread(new Runnable() {
            @Override
            public void run() {
                List<String> ips = resolveWahlapIps();
                String primaryIp = ips.get(0);
                CrawlerCaller.writeLog("[ROOT] 正在启动 Root 免 VPN 代理...");

                StringBuilder ipArgs = new StringBuilder();
                for (String ip : ips) {
                    ipArgs.append(ip).append(" ");
                }

                String script = ""
                        + "for t in 1 2 3 4 5 6 7 8 9 10; do\n"
                        + "  cat /proc/net/tcp /proc/net/tcp6 2>/dev/null | grep -qi ':24F1 ' && break\n"
                        + "  sleep 0.1\n"
                        + "done\n"
                        + "MAIN_UID=$(grep -m1 '^com\\.tencent\\.mm ' /data/system/packages.list 2>/dev/null | awk '{print $2}')\n"
                        + "[ -z \"$MAIN_UID\" ] && MAIN_UID=$(pm list packages -U --user 0 com.tencent.mm 2>/dev/null | sed -n 's/.*uid:\\([0-9]*\\).*/\\1/p' | head -n 1)\n"
                        + "DUAL_UID=$(pm list packages -U --user 999 com.tencent.mm 2>/dev/null | sed -n 's/.*uid:\\([0-9]*\\).*/\\1/p' | head -n 1)\n"
                        + "if [ -z \"$DUAL_UID\" ] && [ -n \"$MAIN_UID\" ]; then\n"
                        + "  CAND=\"999$MAIN_UID\"\n"
                        + "  ip rule show 2>/dev/null | grep -q \"$CAND\" && DUAL_UID=\"$CAND\"\n"
                        + "fi\n"
                        + "sysctl -w net.ipv4.conf.all.route_localnet=1 >/dev/null 2>&1 || true\n"
                        + "sysctl -w net.ipv4.conf.lo.route_localnet=1 >/dev/null 2>&1 || true\n"
                        + "sysctl -w net.ipv4.conf.all.rp_filter=0 >/dev/null 2>&1 || true\n"
                        + "SRC_IP=$(ip route get " + primaryIp + " 2>/dev/null | sed -n 's/.*src \\([0-9.]*\\).*/\\1/p' | head -n 1)\n"
                        + "probe_hp() {\n"
                        + "  UID_ARG=\"$1\"; H=\"$2\"; P=\"$3\"\n"
                        + "  CMD=\"printf 'HEAD /favicon.ico HTTP/1.0\\r\\nHost: tgk-wcaime.wahlap.com\\r\\n\\r\\n' | timeout 1 toybox nc -w 1 $H $P 2>&1 | head -n 1\"\n"
                        + "  if [ -n \"$UID_ARG\" ]; then\n"
                        + "    OUT=$(su \"$UID_ARG\" -c \"$CMD\" 2>&1)\n"
                        + "  else\n"
                        + "    OUT=$(sh -c \"$CMD\" 2>&1)\n"
                        + "  fi\n"
                        + "  echo \"$OUT\" | grep -q '404 Not Found'\n"
                        + "}\n"
                        + "stop_relay() {\n"
                        + "  if [ -f " + RELAY_PID_FILE + " ]; then kill $(cat " + RELAY_PID_FILE + ") 2>/dev/null || true; rm -f " + RELAY_PID_FILE + "; fi\n"
                        + "  pkill -f 'com\\.maimai\\.library\\.vpn\\.RootRelay' 2>/dev/null || true\n"
                        + "}\n"
                        + "start_relay() {\n"
                        + "  stop_relay\n"
                        + "  CLASSPATH=\"" + apkPath + "\" app_process /system/bin com.maimai.library.vpn.RootRelay " + RELAY_PORT + " " + HttpServerService.REDIRECT_PORT + " </dev/null >" + RELAY_LOG_FILE + " 2>&1 &\n"
                        + "  echo \"$!\" > " + RELAY_PID_FILE + "\n"
                        + "  for t in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15; do\n"
                        + "    cat /proc/net/tcp /proc/net/tcp6 2>/dev/null | grep -qi ':24F2 ' && break\n"
                        + "    sleep 0.1\n"
                        + "  done\n"
                        + "}\n"
                        + "install_rules() {\n"
                        + "  IPT=\"$1\"; MODE=\"$2\"; DST=\"$3\"; TPORT=\"$4\"\n"
                        + "  \"$IPT\" -w 3 -t nat -N " + CHAIN + " 2>/dev/null || true\n"
                        + "  \"$IPT\" -w 3 -t nat -F " + CHAIN + "\n"
                        + "  \"$IPT\" -w 3 -t nat -A " + CHAIN + " -m owner --uid-owner " + myUid + " -j RETURN\n"
                        + "  for ip in " + ipArgs.toString().trim() + "; do\n"
                        + "    if [ \"$MODE\" = \"DNAT\" ]; then\n"
                        + "      \"$IPT\" -w 3 -t nat -A " + CHAIN + " -p tcp -d \"$ip\" --dport 80 -j DNAT --to-destination \"$DST:$TPORT\"\n"
                        + "    else\n"
                        + "      \"$IPT\" -w 3 -t nat -A " + CHAIN + " -p tcp -d \"$ip\" --dport 80 -j REDIRECT --to-ports \"$TPORT\"\n"
                        + "    fi\n"
                        + "  done\n"
                        + "  if [ \"$MODE\" = \"DNAT\" ]; then\n"
                        + "    \"$IPT\" -w 3 -t nat -A " + CHAIN + " -p tcp -d 127.0.0.2 --dport " + HttpServerService.AUTH_PORT + " -j DNAT --to-destination \"$DST:" + HttpServerService.AUTH_PORT + "\"\n"
                        + "  else\n"
                        + "    \"$IPT\" -w 3 -t nat -A " + CHAIN + " -p tcp -d 127.0.0.2 --dport " + HttpServerService.AUTH_PORT + " -j REDIRECT --to-ports " + HttpServerService.AUTH_PORT + "\n"
                        + "  fi\n"
                        + "  \"$IPT\" -w 3 -t nat -C OUTPUT -j " + CHAIN + " 2>/dev/null || \"$IPT\" -w 3 -t nat -I OUTPUT 1 -j " + CHAIN + "\n"
                        + "}\n"
                        + "clean_rules() {\n"
                        + "  IPT=\"$1\"\n"
                        + "  while \"$IPT\" -w 3 -t nat -D OUTPUT -j " + CHAIN + " 2>/dev/null; do :; done\n"
                        + "  \"$IPT\" -w 3 -t nat -F " + CHAIN + " 2>/dev/null || true\n"
                        + "  \"$IPT\" -w 3 -t nat -X " + CHAIN + " 2>/dev/null || true\n"
                        + "}\n"
                        + "IPT=$(command -v iptables 2>/dev/null || echo /system/bin/iptables)\n"
                        + "clean_rules \"$IPT\"\n"
                        + "ACTIVE_MODE=''; USED_RELAY=0\n"
                        + "if [ -n \"$DUAL_UID\" ]; then\n"
                        + "  if [ \"" + skipDirect + "\" = \"0\" ] && probe_hp \"$DUAL_UID\" 127.0.0.1 " + HttpServerService.REDIRECT_PORT + "; then\n"
                        + "    install_rules \"$IPT\" REDIRECT \"\" " + HttpServerService.REDIRECT_PORT + "\n"
                        + "    if probe_hp \"\" " + primaryIp + " 80 && probe_hp \"$DUAL_UID\" " + primaryIp + " 80; then\n"
                        + "      ACTIVE_MODE=\"REDIRECT(9457)\"\n"
                        + "    fi\n"
                        + "  fi\n"
                        + "  if [ -z \"$ACTIVE_MODE\" ]; then\n"
                        + "    start_relay\n"
                        + "    USED_RELAY=1\n"
                        + "    clean_rules \"$IPT\"\n"
                        + "    install_rules \"$IPT\" REDIRECT \"\" " + RELAY_PORT + "\n"
                        + "    if probe_hp \"\" " + primaryIp + " 80 && probe_hp \"$DUAL_UID\" " + primaryIp + " 80; then\n"
                        + "      ACTIVE_MODE=\"RELAY_REDIRECT(9458)\"\n"
                        + "    elif [ -n \"$SRC_IP\" ]; then\n"
                        + "      clean_rules \"$IPT\"\n"
                        + "      install_rules \"$IPT\" DNAT \"$SRC_IP\" " + RELAY_PORT + "\n"
                        + "      if probe_hp \"\" " + primaryIp + " 80 && probe_hp \"$DUAL_UID\" " + primaryIp + " 80; then\n"
                        + "        ACTIVE_MODE=\"RELAY_DNAT($SRC_IP:9458)\"\n"
                        + "      fi\n"
                        + "    fi\n"
                        + "  fi\n"
                        + "else\n"
                        + "  install_rules \"$IPT\" REDIRECT \"\" " + HttpServerService.REDIRECT_PORT + "\n"
                        + "  if probe_hp \"\" " + primaryIp + " 80; then\n"
                        + "    ACTIVE_MODE=\"REDIRECT(9457)\"\n"
                        + "  elif [ -n \"$SRC_IP\" ]; then\n"
                        + "    clean_rules \"$IPT\"\n"
                        + "    install_rules \"$IPT\" DNAT \"$SRC_IP\" " + HttpServerService.REDIRECT_PORT + "\n"
                        + "    if probe_hp \"\" " + primaryIp + " 80; then\n"
                        + "      ACTIVE_MODE=\"DNAT($SRC_IP:9457)\"\n"
                        + "    fi\n"
                        + "  fi\n"
                        + "fi\n"
                        + "if [ -n \"$ACTIVE_MODE\" ]; then\n"
                        + "  [ \"$USED_RELAY\" = \"0\" ] && stop_relay\n"
                        + "  echo \"MODE=$ACTIVE_MODE RELAY=$USED_RELAY\"\n"
                        + "  exit 0\n"
                        + "else\n"
                        + "  echo \"WECHAT_UID main=$MAIN_UID dual=$DUAL_UID src=$SRC_IP\"\n"
                        + "  stop_relay\n"
                        + "  clean_rules \"$IPT\"\n"
                        + "  exit 2\n"
                        + "fi\n";

                ExecResult res = runSu(script);
                final boolean ok = res.exitCode == 0;
                IsRunning = ok;
                if (!ok) {
                    if (res.output != null && !res.output.trim().isEmpty()) {
                        for (String line : res.output.trim().split("\\r?\\n")) {
                            CrawlerCaller.writeLog("[ROOT] " + line);
                        }
                    }
                    CrawlerCaller.writeLog("[ROOT] 启动失败 (exit=" + res.exitCode + "): " + res.error);
                } else {
                    if (res.output != null && res.output.contains("RELAY=1")) {
                        cachedNeedsRelay = Boolean.TRUE;
                    } else if (res.output != null && res.output.contains("RELAY=0")) {
                        cachedNeedsRelay = Boolean.FALSE;
                    }
                    String summary = res.output != null ? res.output.trim().replaceAll("\\s+", " ") : "";
                    CrawlerCaller.writeLog("[ROOT] 免 VPN 代理已就绪 (" + summary + ")");
                }
                if (cb != null) {
                    final String errMsg = ok ? null : (res.error.isEmpty() ? "Root 代理自检未通过" : res.error);
                    MAIN.post(new Runnable() {
                        @Override
                        public void run() {
                            cb.onResult(ok, errMsg);
                        }
                    });
                }
            }
        }, "RootProxyStartThread").start();
    }

    public static void stop() {
        IsRunning = false;
        new Thread(new Runnable() {
            @Override
            public void run() {
                String script = ""
                        + "if [ -f " + RELAY_PID_FILE + " ]; then kill $(cat " + RELAY_PID_FILE + ") 2>/dev/null || true; rm -f " + RELAY_PID_FILE + "; fi\n"
                        + "pkill -f 'com\\.maimai\\.library\\.vpn\\.RootRelay' 2>/dev/null || true\n"
                        + "for ipt in $(command -v iptables 2>/dev/null) /system/bin/iptables-nft /system/bin/iptables-legacy; do\n"
                        + "  [ -x \"$ipt\" ] || continue\n"
                        + "  while \"$ipt\" -w 3 -t nat -D OUTPUT -j " + CHAIN + " 2>/dev/null; do :; done\n"
                        + "  \"$ipt\" -w 3 -t nat -F " + CHAIN + " 2>/dev/null || true\n"
                        + "  \"$ipt\" -w 3 -t nat -X " + CHAIN + " 2>/dev/null || true\n"
                        + "done\n";
                ExecResult res = runSu(script);
                if (res.exitCode == 0) {
                    CrawlerCaller.writeLog("[ROOT] 已清理代理规则");
                } else if (!res.error.isEmpty()) {
                    CrawlerCaller.writeLog("[ROOT] 清理规则提示: " + res.error);
                }
            }
        }, "RootProxyStopThread").start();
    }

    private static class ExecResult {
        int exitCode = -1;
        String output = "";
        String error = "";
    }

    private static ExecResult runSu(String script) {
        ExecResult r = new ExecResult();
        Process proc = null;
        try {
            proc = Runtime.getRuntime().exec(new String[]{"su"});
            try (DataOutputStream os = new DataOutputStream(proc.getOutputStream())) {
                os.write(script.getBytes("UTF-8"));
                os.writeBytes("\nexit\n");
                os.flush();
            }
            StringBuilder outSb = new StringBuilder();
            StringBuilder errSb = new StringBuilder();
            try (BufferedReader brOut = new BufferedReader(new InputStreamReader(proc.getInputStream(), "UTF-8"));
                 BufferedReader brErr = new BufferedReader(new InputStreamReader(proc.getErrorStream(), "UTF-8"))) {
                String line;
                while ((line = brOut.readLine()) != null) {
                    outSb.append(line).append('\n');
                }
                while ((line = brErr.readLine()) != null) {
                    errSb.append(line).append('\n');
                }
            }
            r.exitCode = proc.waitFor();
            r.output = outSb.toString();
            r.error = errSb.toString().trim();
        } catch (Exception e) {
            r.error = e.getClass().getSimpleName() + ": " + e.getMessage();
        } finally {
            if (proc != null) {
                try { proc.destroy(); } catch (Exception ignore) {}
            }
        }
        return r;
    }
}
