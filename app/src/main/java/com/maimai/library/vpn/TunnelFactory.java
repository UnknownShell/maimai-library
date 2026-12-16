package com.maimai.library.vpn;

import android.util.Log;



import java.net.InetSocketAddress;
import java.nio.channels.Selector;
import java.nio.channels.SocketChannel;

public class TunnelFactory {
    private final static String TAG = "TunnelFactory";

    public static Tunnel wrap(SocketChannel channel, Selector selector) throws Exception {
        return new RawTunnel(channel, selector);
    }

    public static Tunnel createTunnelByConfig(InetSocketAddress destAddress, Selector selector) throws Exception {
        String host = destAddress.getHostString();
        if (host == null) host = "";
        Log.d(TAG, host + ":" + destAddress.getPort());
        boolean isWahlap = host.endsWith("wahlap.com");
        if (!isWahlap && destAddress.getAddress() != null) {
            byte[] raw = destAddress.getAddress().getAddress();
            if (raw != null && raw.length == 4) {
                int ipInt = CommonMethods.readInt(raw, 0);
                isWahlap = ProxyConfig.Instance.isWahlapIP(ipInt);
            }
        }
        if (isWahlap && destAddress.getPort() == 80) {
            Log.d(TAG, "Request for wahlap.com caught");
            return new HttpCapturerTunnel(
                    new InetSocketAddress("127.0.0.1", HttpServerService.REDIRECT_PORT), selector);
        } else {
            if (destAddress.isUnresolved()) {
                java.net.InetAddress realIp = ProxyConfig.Instance.getRealHostAddress(host);
                if (realIp != null) {
                    return new RawTunnel(new InetSocketAddress(realIp, destAddress.getPort()), selector);
                }
                return new RawTunnel(new InetSocketAddress(host, destAddress.getPort()), selector);
            } else {
                return new RawTunnel(destAddress, selector);
            }
        }
    }


}
