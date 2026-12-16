package com.maimai.library.vpn;

import android.content.Context;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class ProxyConfig {
    public static final ProxyConfig Instance = new ProxyConfig();
    public static final boolean IS_DEBUG = false;
    public static final int FAKE_NETWORK_MASK = CommonMethods.ipStringToInt("255.255.0.0");
    public static final int FAKE_NETWORK_IP = CommonMethods.ipStringToInt("26.25.0.0");
    public static String AppInstallID;
    public static String AppVersion;

    ArrayList<IPAddress> m_IpList;
    ArrayList<IPAddress> m_DnsList;
    ArrayList<Config> m_ProxyList;
    HashMap<String, Boolean> m_DomainMap;
    private final Set<Integer> m_WahlapRealIps = new HashSet<>();
    private final Map<String, InetAddress> m_RealHostAddresses = new HashMap<>();

    int m_dns_ttl = 10;
    String m_welcome_info = Constant.TAG;
    String m_session_name = Constant.TAG;
    String m_user_agent = System.getProperty("http.agent");
    int m_mtu = 1500;

    public ProxyConfig() {
        m_IpList = new ArrayList<>();
        m_DnsList = new ArrayList<>();
        m_ProxyList = new ArrayList<>();
        m_DomainMap = new HashMap<>();

        m_IpList.add(new IPAddress("26.26.26.2", 32));
        m_DnsList.add(new IPAddress("119.29.29.29"));
        m_DnsList.add(new IPAddress("223.5.5.5"));
        m_DnsList.add(new IPAddress("8.8.8.8"));
    }

    public static String getHttpProxyServer(Context ctx) {
        return ctx.getSharedPreferences("proxyConfig", Context.MODE_PRIVATE)
                .getString("serverAddress", "http://user1:pass1@192.168.2.10:1082");
    }

    public static void setHttpProxyServer(Context ctx, String address) {
        ctx.getSharedPreferences("proxyConfig", Context.MODE_PRIVATE).edit()
                .putString("serverAddress", address)
                .apply();
    }

    public void setProxy(String proxy) {
        Config config = HttpConnectConfig.parse(proxy);
        m_ProxyList.clear();
        m_ProxyList.add(config);
    }

    public Config getDefaultProxy() {
        if (m_ProxyList.isEmpty()) {
            return HttpConnectConfig.parse("http://user1:pass1@192.168.2.10:1082");
        } else {
            return m_ProxyList.get(0);
        }
    }

    public Config getDefaultTunnelConfig(InetSocketAddress destAddress) {
        return getDefaultProxy();
    }

    public IPAddress getDefaultLocalIP() {
        return m_IpList.get(0);
    }

    public ArrayList<IPAddress> getDnsList() {
        return m_DnsList;
    }

    public int getDnsTTL() {
        return m_dns_ttl;
    }

    public String getWelcomeInfo() {
        return m_welcome_info;
    }

    public String getSessionName() {
        return m_session_name;
    }

    public String getUserAgent() {
        return m_user_agent;
    }

    public int getMTU() {
        return m_mtu;
    }

    public void resetDomain(String[] items) {
        m_DomainMap.clear();
        addDomainToHashMap(items, 0, true);
    }

    private void addDomainToHashMap(String[] items, int offset, Boolean state) {
        for (int i = offset; i < items.length; i++) {
            String domainString = items[i].toLowerCase().trim();
            if (domainString.length() == 0) continue;
            if (domainString.charAt(0) == '.') {
                domainString = domainString.substring(1);
            }
            m_DomainMap.put(domainString, state);
        }
    }

    public static boolean isFakeIP(int ip) {
        return (ip & FAKE_NETWORK_MASK) == FAKE_NETWORK_IP;
    }

    public synchronized void clearWahlapIPs() {
        m_WahlapRealIps.clear();
        m_RealHostAddresses.clear();
    }

    public synchronized void addWahlapIP(int ip) {
        m_WahlapRealIps.add(ip);
    }

    public synchronized void putRealHostAddress(String host, InetAddress addr) {
        if (host != null && addr != null) {
            m_RealHostAddresses.put(host.toLowerCase(Locale.ENGLISH), addr);
        }
    }

    public synchronized InetAddress getRealHostAddress(String host) {
        if (host == null) return null;
        return m_RealHostAddresses.get(host.toLowerCase(Locale.ENGLISH));
    }

    public synchronized boolean isWahlapIP(int ip) {
        return m_WahlapRealIps.contains(ip);
    }

    public boolean needProxy(String host) {
        if (host == null || host.isEmpty()) return false;
        String lower = host.toLowerCase(Locale.ENGLISH).trim();
        return "wahlap.com".equals(lower) || lower.endsWith(".wahlap.com");
    }

    public boolean needProxy(int ip) {
        return isFakeIP(ip) || isWahlapIP(ip);
    }

    public class IPAddress {
        public final String Address;
        public final int PrefixLength;

        public IPAddress(String address, int prefixLength) {
            this.Address = address;
            this.PrefixLength = prefixLength;
        }

        public IPAddress(String ipAddresString) {
            String[] arrStrings = ipAddresString.split("/");
            String address = arrStrings[0];
            int prefixLength = 32;
            if (arrStrings.length > 1) {
                prefixLength = Integer.parseInt(arrStrings[1]);
            }
            this.Address = address;
            this.PrefixLength = prefixLength;
        }

        @Override
        public String toString() {
            return String.format(Locale.ENGLISH, "%s/%d", Address, PrefixLength);
        }

        @Override
        public boolean equals(Object o) {
            if (o == null) {
                return false;
            } else {
                return this.toString().equals(o.toString());
            }
        }
    }
}
