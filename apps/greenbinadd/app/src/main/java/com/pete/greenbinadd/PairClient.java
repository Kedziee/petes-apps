package com.pete.greenbinadd;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Finds The Green Bin TVs on the home network and hands them this phone's GitHub token. */
public class PairClient {

    static final String SERVICE_TYPE = "_greenbin._tcp.";

    static class Tv {
        String name;
        String host;
        int port;
        public String toString() { return name; }
    }

    /** Looks for TVs that are showing the pairing code (blocks up to ~6 s). */
    static List<Tv> discover(Context c) {
        final List<Tv> found = new ArrayList<>();
        final NsdManager nsd = (NsdManager) c.getApplicationContext().getSystemService(Context.NSD_SERVICE);
        final List<NsdServiceInfo> services = new ArrayList<>();
        NsdManager.DiscoveryListener dl = new NsdManager.DiscoveryListener() {
            public void onStartDiscoveryFailed(String t, int e) { }
            public void onStopDiscoveryFailed(String t, int e) { }
            public void onDiscoveryStarted(String t) { }
            public void onDiscoveryStopped(String t) { }
            public void onServiceFound(NsdServiceInfo s) { synchronized (services) { services.add(s); } }
            public void onServiceLost(NsdServiceInfo s) { }
        };
        try {
            nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, dl);
            Thread.sleep(4000);
        } catch (Exception ignored) {
        } finally {
            try { nsd.stopServiceDiscovery(dl); } catch (Exception ignored) { }
        }
        List<NsdServiceInfo> copy;
        synchronized (services) { copy = new ArrayList<>(services); }
        for (NsdServiceInfo s : copy) {
            final CountDownLatch done = new CountDownLatch(1);
            final NsdServiceInfo[] out = new NsdServiceInfo[1];
            try {
                nsd.resolveService(s, new NsdManager.ResolveListener() {
                    public void onResolveFailed(NsdServiceInfo i, int e) { done.countDown(); }
                    public void onServiceResolved(NsdServiceInfo i) { out[0] = i; done.countDown(); }
                });
                done.await(3, TimeUnit.SECONDS);
            } catch (Exception ignored) {
            }
            if (out[0] != null && out[0].getHost() != null) {
                Tv tv = new Tv();
                tv.name = out[0].getServiceName();
                tv.host = out[0].getHost().getHostAddress();
                tv.port = out[0].getPort();
                found.add(tv);
            }
        }
        return found;
    }

    /** Sends the token; returns null on success or a message saying what went wrong. */
    static String send(String host, int port, String code, String token) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(host, port), 6000);
            s.setSoTimeout(15000);
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), "UTF-8"));
            OutputStream out = s.getOutputStream();
            String n1 = nonce();
            write(out, new JSONObject().put("hello", "greenbin").put("nonce", n1));
            JSONObject r = new JSONObject(in.readLine());
            String n2 = r.getString("nonce");
            if (!hmac(code, "tv|" + n1 + "|" + n2).equals(r.optString("proof"))) {
                return "Wrong code – check the 4 digits on the TV.";
            }
            write(out, new JSONObject().put("proof", hmac(code, "phone|" + n1 + "|" + n2)).put("token", token));
            JSONObject done = new JSONObject(in.readLine());
            return done.optBoolean("ok") ? null : "TV said: " + done.optString("error", "no");
        } catch (Exception e) {
            return "Couldn't reach the TV (" + e.getMessage() + "). Same Wi-Fi? Is the code still showing?";
        }
    }

    private static void write(OutputStream out, JSONObject o) throws Exception {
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
}
