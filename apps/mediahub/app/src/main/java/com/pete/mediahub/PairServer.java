package com.pete.mediahub;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.SecureRandom;
import java.util.Collections;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Lets the "Green Bin: Add" phone app hand its saved GitHub token to this TV over the home Wi-Fi.
 * The TV shows a 4-digit code. Both sides prove they know the code (HMAC over random nonces)
 * before the token is sent, so a stranger's device can neither receive nor plant a token.
 * Only listens while the pairing dialog is open.
 */
public class PairServer {

    public static final String SERVICE_TYPE = "_greenbin._tcp.";
    public static final int PREFERRED_PORT = 47321;

    public interface Listener {
        void paired(String token);
        void failed(String why);
    }

    public final String code;
    private final Context app;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private ServerSocket server;
    private NsdManager nsd;
    private NsdManager.RegistrationListener reg;
    private volatile boolean running = true;
    private int badAttempts = 0;

    public PairServer(Context c, Listener l) {
        app = c.getApplicationContext();
        listener = l;
        code = String.format("%04d", new SecureRandom().nextInt(10000));
    }

    /** Starts listening; returns "ip:port" for manual entry, or null if it couldn't start. */
    public String start() {
        try {
            try {
                server = new ServerSocket(PREFERRED_PORT);
            } catch (Exception busy) {
                server = new ServerSocket(0);
            }
        } catch (Exception e) {
            return null;
        }
        final int port = server.getLocalPort();
        advertise(port);
        new Thread(this::loop, "pair").start();
        String ip = localIp();
        return ip == null ? null : ip + ":" + port;
    }

    public void stop() {
        running = false;
        try { if (server != null) server.close(); } catch (Exception ignored) { }
        try { if (nsd != null && reg != null) nsd.unregisterService(reg); } catch (Exception ignored) { }
        reg = null;
    }

    private void advertise(int port) {
        try {
            nsd = (NsdManager) app.getSystemService(Context.NSD_SERVICE);
            NsdServiceInfo info = new NsdServiceInfo();
            info.setServiceName("The Green Bin (" + Build.MODEL + ")");
            info.setServiceType(SERVICE_TYPE);
            info.setPort(port);
            reg = new NsdManager.RegistrationListener() {
                public void onRegistrationFailed(NsdServiceInfo s, int e) { }
                public void onUnregistrationFailed(NsdServiceInfo s, int e) { }
                public void onServiceRegistered(NsdServiceInfo s) { }
                public void onServiceUnregistered(NsdServiceInfo s) { }
            };
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, reg);
        } catch (Exception ignored) {
            // manual ip:port still works
        }
    }

    private void loop() {
        while (running) {
            try (Socket s = server.accept()) {
                s.setSoTimeout(20000);
                BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), "UTF-8"));
                OutputStream out = s.getOutputStream();

                JSONObject hello = new JSONObject(in.readLine());
                if (!"greenbin".equals(hello.optString("hello"))) continue;
                String n1 = hello.getString("nonce");
                String n2 = nonce();
                JSONObject reply = new JSONObject();
                reply.put("nonce", n2);
                reply.put("proof", hmac(code, "tv|" + n1 + "|" + n2));
                send(out, reply);

                String line = in.readLine();
                if (line == null) { strike(); continue; } // phone rejected our proof (wrong code typed)
                JSONObject msg = new JSONObject(line);
                if (!hmac(code, "phone|" + n1 + "|" + n2).equals(msg.optString("proof"))) {
                    send(out, new JSONObject().put("ok", false).put("error", "wrong code"));
                    strike();
                    continue;
                }
                final String token = msg.optString("token", "").trim();
                if (token.isEmpty()) {
                    send(out, new JSONObject().put("ok", false).put("error", "no token on the phone"));
                    continue;
                }
                send(out, new JSONObject().put("ok", true));
                stop();
                main.post(() -> listener.paired(token));
                return;
            } catch (Exception e) {
                if (!running) return;
            }
        }
    }

    private void strike() {
        if (++badAttempts >= 5) {
            stop();
            main.post(() -> listener.failed("Too many wrong codes. Start pairing again for a new code."));
        }
    }

    private static void send(OutputStream out, JSONObject o) throws Exception {
        out.write((o.toString() + "\n").getBytes("UTF-8"));
        out.flush();
    }

    static String nonce() {
        byte[] b = new byte[16];
        new SecureRandom().nextBytes(b);
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    static String hmac(String key, String msg) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(("greenbin-pair:" + key).getBytes("UTF-8"), "HmacSHA256"));
        byte[] r = mac.doFinal(msg.getBytes("UTF-8"));
        StringBuilder sb = new StringBuilder();
        for (byte x : r) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    static String localIp() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address && !a.isLoopbackAddress()) return a.getHostAddress();
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }
}
