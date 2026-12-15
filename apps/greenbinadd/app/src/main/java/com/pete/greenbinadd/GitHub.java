package com.pete.greenbinadd;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** Reads and writes The Green Bin's files in Kedziee/petes-apps through the GitHub contents API. */
public class GitHub {

    static final String REPO = "Kedziee/petes-apps";
    static final String INBOX = "media/inbox.json";
    static final String LIBRARY = "media/library.json";

    // ---- token (stays on this phone only) ----

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("greenbin", Context.MODE_PRIVATE);
    }

    static String token(Context c) {
        return prefs(c).getString("token", "");
    }

    static void saveToken(Context c, String t) {
        prefs(c).edit().putString("token", t == null ? "" : t.trim()).apply();
    }

    static boolean hasToken(Context c) {
        return !token(c).isEmpty();
    }

    // ---- low level ----

    static class FileData {
        String sha;
        String text;
    }

    static FileData read(Context c, String path) throws Exception {
        HttpURLConnection conn = open(c, "https://api.github.com/repos/" + REPO + "/contents/" + path + "?ref=main", "GET");
        try {
            int code = conn.getResponseCode();
            if (code == 401) throw new Exception("GitHub rejected the token (401). Check it in Green Bin: Add.");
            if (code == 403) throw new Exception("GitHub refused access (403). The token needs Contents: Read and write on petes-apps.");
            if (code != 200) throw new Exception("GitHub read failed (HTTP " + code + ")");
            JSONObject o = new JSONObject(readAll(conn.getInputStream()));
            FileData f = new FileData();
            f.sha = o.getString("sha");
            byte[] raw = Base64.decode(o.getString("content").replace("\n", ""), Base64.DEFAULT);
            f.text = new String(raw, "UTF-8");
            return f;
        } finally {
            conn.disconnect();
        }
    }

    /** Returns HTTP code; 200/201 = ok, 409/422 = someone else changed the file first. */
    static int write(Context c, String path, String text, String sha, String message) throws Exception {
        HttpURLConnection conn = open(c, "https://api.github.com/repos/" + REPO + "/contents/" + path, "PUT");
        try {
            JSONObject body = new JSONObject();
            body.put("message", message);
            body.put("content", Base64.encodeToString(text.getBytes("UTF-8"), Base64.NO_WRAP));
            body.put("sha", sha);
            body.put("branch", "main");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            OutputStream out = conn.getOutputStream();
            out.write(body.toString().getBytes("UTF-8"));
            out.close();
            int code = conn.getResponseCode();
            if (code == 401) throw new Exception("GitHub rejected the token (401). Check it in Green Bin: Add.");
            if (code == 403 || code == 404) throw new Exception("GitHub refused the change (" + code + "). The token needs Contents: Read and write on petes-apps.");
            return code;
        } finally {
            conn.disconnect();
        }
    }

    interface Edit {
        /** Change the parsed file; return a short commit message. */
        String apply(JSONObject doc) throws Exception;
    }

    /** Read-modify-write with retries if the file changed underneath us. */
    static void update(Context c, String path, Edit edit) throws Exception {
        for (int attempt = 0; attempt < 4; attempt++) {
            FileData f = read(c, path);
            JSONObject doc = new JSONObject(f.text);
            String msg = edit.apply(doc);
            if (msg == null) return; // nothing to do
            int code = write(c, path, doc.toString(2) + "\n", f.sha, msg);
            if (code == 200 || code == 201) return;
            if (code != 409 && code != 422) throw new Exception("GitHub write failed (HTTP " + code + ")");
            Thread.sleep(700L * (attempt + 1));
        }
        throw new Exception("The file kept changing; try again in a minute.");
    }

    // ---- actions ----

    /** Puts a shared link into the inbox for Claude to find the full movie or show. Returns false if already waiting. */
    static boolean addToInbox(Context c, final String url, final String text, final String from) throws Exception {
        final boolean[] added = {false};
        update(c, INBOX, doc -> {
            JSONArray pending = doc.optJSONArray("pending");
            if (pending == null) { pending = new JSONArray(); doc.put("pending", pending); }
            if (doc.optJSONArray("log") == null) doc.put("log", new JSONArray());
            for (int i = 0; i < pending.length(); i++) {
                JSONObject p = pending.optJSONObject(i);
                if (p != null && url.equals(p.optString("url"))) return null;
            }
            JSONObject item = new JSONObject();
            item.put("id", String.valueOf(System.currentTimeMillis()));
            item.put("url", url);
            item.put("text", text == null ? "" : text);
            item.put("from", from);
            item.put("added", isoNow());
            pending.put(item);
            added[0] = true;
            return "Inbox: " + shorten(url);
        });
        return added[0];
    }

    /** Adds a web page card straight to the library. Returns false if it's already there. */
    static boolean addPage(Context c, final PageInfo.Info page, final String category) throws Exception {
        final boolean[] added = {false};
        update(c, LIBRARY, doc -> {
            JSONArray cats = doc.optJSONArray("categories");
            if (cats == null) { cats = new JSONArray(); doc.put("categories", cats); }
            JSONObject cat = null;
            for (int i = 0; i < cats.length(); i++) {
                JSONObject o = cats.optJSONObject(i);
                if (o != null && category.equalsIgnoreCase(o.optString("name"))) { cat = o; break; }
            }
            if (cat == null) {
                cat = new JSONObject();
                cat.put("name", category);
                cat.put("items", new JSONArray());
                cats.put(cat);
            }
            JSONArray items = cat.optJSONArray("items");
            if (items == null) { items = new JSONArray(); cat.put("items", items); }
            for (int i = 0; i < items.length(); i++) {
                JSONObject o = items.optJSONObject(i);
                if (o != null && page.url.equals(o.optString("url"))) return null;
            }
            JSONObject item = new JSONObject();
            item.put("title", page.title);
            item.put("url", page.url);
            if (!page.image.isEmpty()) item.put("image", page.image);
            if (!page.description.isEmpty()) item.put("description", page.description);
            items.put(item);
            added[0] = true;
            return "Library: add " + page.title + " to " + category;
        });
        return added[0];
    }

    /** Small status text for the setup screen. */
    static String inboxStatus(Context c) throws Exception {
        JSONObject doc = new JSONObject(read(c, INBOX).text);
        JSONArray pending = doc.optJSONArray("pending");
        JSONArray log = doc.optJSONArray("log");
        StringBuilder b = new StringBuilder();
        int n = pending == null ? 0 : pending.length();
        b.append(n == 0 ? "Nothing waiting in the inbox." : n + " waiting for Claude:");
        for (int i = 0; pending != null && i < pending.length(); i++) {
            b.append("\n  • ").append(shorten(pending.getJSONObject(i).optString("url")));
        }
        if (log != null && log.length() > 0) {
            b.append("\n\nRecent results:");
            for (int i = log.length() - 1, k = 0; i >= 0 && k < 8; i--, k++) {
                JSONObject l = log.getJSONObject(i);
                boolean ok = "added".equals(l.optString("result"));
                b.append("\n  ").append(ok ? "✓ Added " : "✗ Skipped ")
                        .append(l.optString("title", shorten(l.optString("url"))));
                String note = l.optString("note", "");
                if (!note.isEmpty()) b.append(" – ").append(note);
            }
        }
        return b.toString();
    }

    // ---- helpers ----

    private static HttpURLConnection open(Context c, String url, String method) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(20000);
        conn.setRequestProperty("User-Agent", "GreenBinAdd");
        conn.setRequestProperty("Accept", "application/vnd.github+json");
        conn.setRequestProperty("Authorization", "Bearer " + token(c));
        conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
        return conn;
    }

    static String readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return out.toString("UTF-8");
    }

    static String isoNow() {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date());
    }

    static String shorten(String s) {
        if (s == null) return "";
        s = s.replaceFirst("^https?://(www\\.)?", "");
        return s.length() > 60 ? s.substring(0, 57) + "…" : s;
    }
}
