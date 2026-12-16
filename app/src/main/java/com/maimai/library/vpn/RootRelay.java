package com.maimai.library.vpn;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;

/**
 * Lightweight standalone TCP relay launched via /system/bin/app_process under root (uid=0)
 * when HyperOS / Android 17 blocks Dual-App (User 999) from connecting directly to User 0's socket.
 */
public class RootRelay {

    public static void main(String[] args) throws Exception {
        if (args == null || args.length < 2) {
            System.err.println("Usage: RootRelay <listenPort> <targetPort>");
            System.exit(1);
        }
        final int listenPort = Integer.parseInt(args[0]);
        final int targetPort = Integer.parseInt(args[1]);

        ServerSocket ss = new ServerSocket();
        ss.setReuseAddress(true);
        ss.bind(new InetSocketAddress(InetAddress.getByAddress(new byte[]{0, 0, 0, 0}), listenPort));
        System.out.println("RootRelay listening on 0.0.0.0:" + listenPort + " -> 127.0.0.1:" + targetPort);
        System.out.flush();

        while (true) {
            final Socket client = ss.accept();
            new Thread(new Runnable() {
                @Override
                public void run() {
                    Socket target = null;
                    try {
                        client.setSoTimeout(30000);
                        target = new Socket();
                        target.connect(new InetSocketAddress("127.0.0.1", targetPort), 5000);
                        target.setSoTimeout(30000);

                        final Socket c = client;
                        final Socket t = target;
                        Thread up = new Thread(new Runnable() {
                            @Override
                            public void run() {
                                pipe(c, t);
                            }
                        });
                        up.start();
                        pipe(t, c);
                        try { up.join(1000); } catch (Exception ignore) {}
                    } catch (Exception ignore) {
                    } finally {
                        closeQuiet(client);
                        closeQuiet(target);
                    }
                }
            }).start();
        }
    }

    private static void pipe(Socket src, Socket dst) {
        try {
            InputStream in = src.getInputStream();
            OutputStream out = dst.getOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                out.flush();
            }
            try { dst.shutdownOutput(); } catch (Exception ignore) {}
        } catch (Exception ignore) {}
    }

    private static void closeQuiet(Socket s) {
        if (s != null) {
            try { s.close(); } catch (Exception ignore) {}
        }
    }
}
