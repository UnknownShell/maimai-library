package com.maimai.library.vpn;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.SharedPreferences.Editor;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.VpnService;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.util.Log;

import com.maimai.library.R;
import com.maimai.library.RatingActivity;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class LocalVpnService extends VpnService implements Runnable {

    private static final String TAG = "LocalVpnService";
    public static LocalVpnService Instance;
    public static volatile boolean IsRunning = false;

    private static int ID;
    private static int LOCAL_IP;
    private static final ConcurrentHashMap<OnStatusChangedListener, Object> m_OnStatusChangedListeners = new ConcurrentHashMap<>();

    private Thread m_VPNThread;
    private ParcelFileDescriptor m_VPNInterface;
    private TcpProxyServer m_TcpProxyServer;
    private DnsProxy m_DnsProxy;
    private FileOutputStream m_VPNOutputStream;

    private final byte[] m_Packet;
    private final IPHeader m_IPHeader;
    private final TCPHeader m_TCPHeader;
    private final UDPHeader m_UDPHeader;
    private final ByteBuffer m_DNSBuffer;
    private final Handler m_Handler;
    private long m_SentBytes;
    private long m_ReceivedBytes;
    private String[] m_Blacklist;
    private int diagPktLogCount = 0;
    private int diagIpv6LogCount = 0;

    public LocalVpnService() {
        ID++;
        m_Handler = new Handler(Looper.getMainLooper());
        m_Packet = new byte[20000];
        m_IPHeader = new IPHeader(m_Packet, 0);
        m_TCPHeader = new TCPHeader(m_Packet, 20);
        m_UDPHeader = new UDPHeader(m_Packet, 20);
        m_DNSBuffer = ((ByteBuffer) ByteBuffer.wrap(m_Packet).position(28)).slice();
        Instance = this;
    }

    public static void addOnStatusChangedListener(OnStatusChangedListener listener) {
        if (listener != null) m_OnStatusChangedListeners.put(listener, 1);
    }

    public static void removeOnStatusChangedListener(OnStatusChangedListener listener) {
        if (listener != null) m_OnStatusChangedListeners.remove(listener);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            m_TcpProxyServer = new TcpProxyServer(0);
            m_TcpProxyServer.start();
            writeLog("LocalTcpServer started.");

            m_DnsProxy = new DnsProxy();
            m_DnsProxy.start();
        } catch (Exception e) {
            writeLog("Failed to start TCP/DNS Proxy");
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        super.onStartCommand(intent, flags, startId);
        IsRunning = true;
        if (m_VPNThread == null || !m_VPNThread.isAlive()) {
            m_VPNThread = new Thread(this, "VPNServiceThread");
            m_VPNThread.start();
        }
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        String action = intent != null ? intent.getAction() : null;
        if (VpnService.SERVICE_INTERFACE.equals(action)) {
            return super.onBind(intent);
        }
        return null;
    }

    private void onStatusChanged(final String status, final boolean isRunning) {
        m_Handler.post(new Runnable() {
            @Override
            public void run() {
                for (Map.Entry<OnStatusChangedListener, Object> entry : m_OnStatusChangedListeners.entrySet()) {
                    entry.getKey().onStatusChanged(status, isRunning);
                }
            }
        });
    }

    public void writeLog(final String format, Object... args) {
        final String logString = String.format(format, args);
        m_Handler.post(new Runnable() {
            @Override
            public void run() {
                for (Map.Entry<OnStatusChangedListener, Object> entry : m_OnStatusChangedListeners.entrySet()) {
                    entry.getKey().onLogReceived(logString);
                }
            }
        });
    }

    public void sendUDPPacket(IPHeader ipHeader, UDPHeader udpHeader) {
        try {
            CommonMethods.ComputeUDPChecksum(ipHeader, udpHeader);
            if (m_VPNOutputStream != null) {
                m_VPNOutputStream.write(ipHeader.m_Data, ipHeader.m_Offset, ipHeader.getTotalLength());
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    String getAppInstallID() {
        SharedPreferences preferences = getSharedPreferences(TAG, MODE_PRIVATE);
        String appInstallID = preferences.getString("AppInstallID", null);
        if (appInstallID == null || appInstallID.isEmpty()) {
            appInstallID = UUID.randomUUID().toString();
            Editor editor = preferences.edit();
            editor.putString("AppInstallID", appInstallID);
            editor.apply();
        }
        return appInstallID;
    }

    String getVersionName() {
        try {
            PackageManager packageManager = getPackageManager();
            PackageInfo packInfo = packageManager.getPackageInfo(getPackageName(), 0);
            return packInfo.versionName;
        } catch (Exception e) {
            return "2.5";
        }
    }

    @Override
    public synchronized void run() {
        try {
            ProxyConfig.AppInstallID = getAppInstallID();
            ProxyConfig.AppVersion = getVersionName();
            writeLog("Android version: %s", Build.VERSION.RELEASE);
            writeLog("App version: %s", ProxyConfig.AppVersion);

            waitUntilPrepared();
            runVPN();
        } catch (InterruptedException e) {
            Log.e(TAG, "Exception", e);
        } catch (Exception e) {
            e.printStackTrace();
            writeLog("Fatal error: %s", e.toString());
        }

        writeLog("VpnProxy terminated.");
        dispose();
    }

    private void runVPN() throws Exception {
        this.m_VPNInterface = establishVPN();
        this.m_VPNOutputStream = new FileOutputStream(m_VPNInterface.getFileDescriptor());
        FileInputStream in = new FileInputStream(m_VPNInterface.getFileDescriptor());
        try {
            while (IsRunning) {
                boolean idle = true;
                int size = in.read(m_Packet);
                if (size > 0) {
                    if (m_DnsProxy.Stopped || m_TcpProxyServer.Stopped) {
                        in.close();
                        throw new Exception("LocalServer stopped.");
                    }
                    try {
                        onIPPacketReceived(m_IPHeader, size);
                        idle = false;
                    } catch (IOException ex) {
                        Log.e(TAG, "IOException when processing IP packet", ex);
                    }
                }
                if (idle) {
                    Thread.sleep(100);
                }
            }
        } finally {
            in.close();
        }
    }

    void onIPPacketReceived(IPHeader ipHeader, int size) throws IOException {
        int ipVer = (ipHeader.m_Data[ipHeader.m_Offset] >> 4) & 0x0F;
        if (ipVer != 4) {
            return;
        }
        int proto = ipHeader.getProtocol();
        switch (proto) {
            case IPHeader.TCP:
                TCPHeader tcpHeader = m_TCPHeader;
                tcpHeader.m_Offset = ipHeader.getHeaderLength();
                if (ipHeader.getSourceIP() == LOCAL_IP) {
                    if (tcpHeader.getSourcePort() == m_TcpProxyServer.Port) {
                        NatSession session = NatSessionManager.getSession(tcpHeader.getDestinationPort());
                        if (session != null) {
                            ipHeader.setSourceIP(ipHeader.getDestinationIP());
                            tcpHeader.setSourcePort(session.RemotePort);
                            ipHeader.setDestinationIP(LOCAL_IP);

                            CommonMethods.ComputeTCPChecksum(ipHeader, tcpHeader);
                            m_VPNOutputStream.write(ipHeader.m_Data, ipHeader.m_Offset, size);
                            m_ReceivedBytes += size;
                        }
                    } else {
                        int portKey = tcpHeader.getSourcePort();
                        NatSession session = NatSessionManager.getSession(portKey);
                        if (session == null || session.RemoteIP != ipHeader.getDestinationIP() || session.RemotePort != tcpHeader.getDestinationPort()) {
                            session = NatSessionManager.createSession(portKey, ipHeader.getDestinationIP(), tcpHeader.getDestinationPort());
                        }

                        session.LastNanoTime = System.nanoTime();
                        session.PacketSent++;

                        int tcpDataSize = ipHeader.getDataLength() - tcpHeader.getHeaderLength();
                        if (session.PacketSent == 2 && tcpDataSize == 0) {
                            return;
                        }

                        if (session.BytesSent == 0 && tcpDataSize > 10) {
                            int dataOffset = tcpHeader.m_Offset + tcpHeader.getHeaderLength();
                            String host = HttpHostHeaderParser.parseHost(tcpHeader.m_Data, dataOffset, tcpDataSize);
                            if (host != null) {
                                session.RemoteHost = host;
                            }
                        }

                        ipHeader.setSourceIP(ipHeader.getDestinationIP());
                        ipHeader.setDestinationIP(LOCAL_IP);
                        tcpHeader.setDestinationPort(m_TcpProxyServer.Port);

                        CommonMethods.ComputeTCPChecksum(ipHeader, tcpHeader);
                        m_VPNOutputStream.write(ipHeader.m_Data, ipHeader.m_Offset, size);
                        session.BytesSent += tcpDataSize;
                        m_SentBytes += size;
                    }
                } else if (diagPktLogCount < 60) {
                    diagPktLogCount++;
                    writeLog("[TUN-TCP-NONLOCAL] src=%s -> dst=%s:%d",
                            CommonMethods.ipIntToString(ipHeader.getSourceIP()),
                            CommonMethods.ipIntToString(ipHeader.getDestinationIP()),
                            tcpHeader.getDestinationPort() & 0xFFFF);
                }
                break;
            case IPHeader.UDP:
                UDPHeader udpHeader = m_UDPHeader;
                udpHeader.m_Offset = ipHeader.getHeaderLength();
                int dstPort = udpHeader.getDestinationPort() & 0xFFFF;
                if (ipHeader.getSourceIP() == LOCAL_IP && dstPort == 53) {
                    m_DNSBuffer.clear();
                    m_DNSBuffer.limit(ipHeader.getDataLength() - 8);
                    DnsPacket dnsPacket = DnsPacket.FromBytes(m_DNSBuffer);
                    if (dnsPacket != null && dnsPacket.Header.QuestionCount > 0) {
                        m_DnsProxy.onDnsRequestReceived(ipHeader, udpHeader, dnsPacket);
                    }
                }
                break;
            default:
                break;
        }
    }

    private void waitUntilPrepared() {
        while (prepare(this) != null) {
            try {
                Thread.sleep(100);
            } catch (InterruptedException ignore) {}
        }
    }

    private InetAddress findActiveIpv4Dns() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
                if (cm != null) {
                    Network active = cm.getActiveNetwork();
                    if (active != null) {
                        LinkProperties lp = cm.getLinkProperties(active);
                        if (lp != null) {
                            for (InetAddress dns : lp.getDnsServers()) {
                                if (dns instanceof Inet4Address) {
                                    byte[] b = dns.getAddress();
                                    int ip = CommonMethods.readInt(b, 0);
                                    if (!ProxyConfig.isFakeIP(ip)) {
                                        return dns;
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } catch (Exception ignore) {}
        return null;
    }

    private List<String> resolveWahlapRealIps() {
        List<String> out = new ArrayList<>();
        ProxyConfig.Instance.clearWahlapIPs();
        try {
            InetAddress[] addrs = InetAddress.getAllByName("tgk-wcaime.wahlap.com");
            if (addrs != null) {
                for (InetAddress a : addrs) {
                    if (a instanceof Inet4Address) {
                        byte[] b = a.getAddress();
                        if (b != null && b.length == 4) {
                            int ipInt = CommonMethods.readInt(b, 0);
                            if (!ProxyConfig.isFakeIP(ipInt)) {
                                ProxyConfig.Instance.addWahlapIP(ipInt);
                                ProxyConfig.Instance.putRealHostAddress("tgk-wcaime.wahlap.com", a);
                                out.add(a.getHostAddress());
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "resolveWahlapRealIps failed: " + e.getMessage());
        }
        return out;
    }

    private ParcelFileDescriptor establishVPN() throws Exception {
        NatSessionManager.clearAllSessions();

        InetAddress activeDns = findActiveIpv4Dns();
        if (m_DnsProxy != null) {
            m_DnsProxy.setUpstreamDns(activeDns);
        }
        List<String> wahlapIps = resolveWahlapRealIps();

        Builder builder = new Builder();
        builder.setMtu(ProxyConfig.Instance.getMTU());

        ProxyConfig.IPAddress ipAddress = ProxyConfig.Instance.getDefaultLocalIP();
        LOCAL_IP = CommonMethods.ipStringToInt(ipAddress.Address);

        builder.addAddress(ipAddress.Address, ipAddress.PrefixLength);
        String vpnDns = CommonMethods.ipIntToString(DnsProxy.VPN_DNS_IP);
        builder.addDnsServer(vpnDns);

        if (m_Blacklist == null) {
            m_Blacklist = getResources().getStringArray(R.array.black_list);
        }
        ProxyConfig.Instance.resetDomain(m_Blacklist);

        // Surgical VPN routing: capture ONLY FakeIP range (26.25.0.0/16, incl. 26.25.0.53 DNS)
        // and tgk-wcaime.wahlap.com /32 host routes so all WeChat/QQ/internet traffic stays native.
        builder.addRoute(CommonMethods.ipIntToString(ProxyConfig.FAKE_NETWORK_IP), 16);
        for (String wIp : wahlapIps) {
            builder.addRoute(wIp, 32);
        }

        // Do NOT exclude getPackageName() via addDisallowedApplication():
        // TcpProxyServer runs in this process and MUST send SYN-ACK back into tun0 (26.25.x.x).

        Intent intent = new Intent(this, RatingActivity.class);
        int piFlags = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
        PendingIntent pendingIntent = PendingIntent.getActivity(this, 0, intent, piFlags);
        builder.setConfigureIntent(pendingIntent);

        builder.setSession(ProxyConfig.Instance.getSessionName());

        ParcelFileDescriptor pfdDescriptor = builder.establish();
        onStatusChanged(ProxyConfig.Instance.getSessionName() + " connected", true);
        diagPktLogCount = 0;
        diagIpv6LogCount = 0;
        writeLog("VPN 已就绪（目标 IP=%s，上游 DNS=%s）",
                wahlapIps.toString(), activeDns != null ? activeDns.getHostAddress() : "223.5.5.5");
        return pfdDescriptor;
    }

    private synchronized void dispose() {
        onStatusChanged(ProxyConfig.Instance.getSessionName() + " disconnected", false);
        IsRunning = false;

        try {
            if (m_VPNInterface != null) {
                m_VPNInterface.close();
                m_VPNInterface = null;
            }
        } catch (Exception ignore) {}

        try {
            if (m_VPNOutputStream != null) {
                m_VPNOutputStream.close();
                m_VPNOutputStream = null;
            }
        } catch (Exception ignore) {}

        if (m_VPNThread != null) {
            m_VPNThread.interrupt();
            m_VPNThread = null;
        }
    }

    @Override
    public void onDestroy() {
        if (IsRunning) dispose();
        try {
            if (m_TcpProxyServer != null) {
                m_TcpProxyServer.stop();
                m_TcpProxyServer = null;
            }
        } catch (Exception ignore) {}
        try {
            if (m_DnsProxy != null) {
                m_DnsProxy.stop();
                m_DnsProxy = null;
            }
        } catch (Exception ignore) {}
        super.onDestroy();
    }

    @Override
    public void onRevoke() {
        super.onRevoke();
        IsRunning = false;
        dispose();
    }

    public interface OnStatusChangedListener {
        void onStatusChanged(String status, Boolean isRunning);
        void onLogReceived(String logString);
    }
}
