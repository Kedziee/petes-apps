package com.pete.mediahub;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Layout edits from the TV. Every edit is an Op that is applied to the local copy right away
 * (so the screen updates instantly) and then to the latest copy on GitHub (so anything the inbox
 * or phone added in the meantime is kept).
 */
public class LibraryEditor {

    static final String REPO = "Kedziee/petes-apps";
    static final String PATH = "media/library.json";

    public interface Op {
        void apply(JSONObject doc) throws Exception;
        String message();
    }

    public interface Done {
        void done(String newJson, String error);
    }

    private final Context app;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    public LibraryEditor(Context c) {
        app = c.getApplicationContext();
    }

    // ---------------- token ----------------

    private SharedPreferences prefs() {
        return app.getSharedPreferences("editor", Context.MODE_PRIVATE);
    }

    public boolean hasToken() {
        return !prefs().getString("token", "").isEmpty();
    }

    public void saveToken(String t) {
        prefs().edit().putString("token", t == null ? "" : t.trim()).apply();
    }

    /** Checks the token can read the library; reports null on success or an error message. */
    public void test(final Done done) {
        worker.execute(() -> {
            String err = null;
            try { read(); } catch (Exception e) { err = e.getMessage(); }
            final String e2 = err;
            main.post(() -> done.done(null, e2));
        });
    }

    // ---------------- saving ----------------

    public void submit(final Op op, final Done done) {
        worker.execute(() -> {
            String result = null, err = null;
            try {
                for (int attempt = 0; attempt < 4 && result == null; attempt++) {
                    String[] f = read();
                    JSONObject doc = new JSONObject(f[1]);
                    op.apply(doc);
                    String text = doc.toString(2) + "\n";
                    int code = write(text, f[0], op.message());
                    if (code == 200 || code == 201) result = text;
                    else if (code == 409 || code == 422) Thread.sleep(700L * (attempt + 1));
                    else throw new Exception("GitHub save failed (HTTP " + code + ")");
                }
                if (result == null) throw new Exception("The library kept changing; try again.");
            } catch (Exception e) {
                err = e.getMessage();
            }
            final String r = result, e2 = err;
            main.post(() -> done.done(r, e2));
        });
    }

    private String[] read() throws Exception {
        HttpURLConnection c = open("https://api.github.com/repos/" + REPO + "/contents/" + PATH + "?ref=main", "GET");
        try {
            int code = c.getResponseCode();
            check(code);
            if (code != 200) throw new Exception("GitHub read failed (HTTP " + code + ")");
            JSONObject o = new JSONObject(readAll(c.getInputStream()));
            String text = new String(Base64.decode(o.getString("content").replace("\n", ""), Base64.DEFAULT), "UTF-8");
            return new String[]{o.getString("sha"), text};
        } finally {
            c.disconnect();
        }
    }

    private int write(String text, String sha, String message) throws Exception {
        HttpURLConnection c = open("https://api.github.com/repos/" + REPO + "/contents/" + PATH, "PUT");
        try {
            JSONObject body = new JSONObject();
            body.put("message", message);
            body.put("content", Base64.encodeToString(text.getBytes("UTF-8"), Base64.NO_WRAP));
            body.put("sha", sha);
            body.put("branch", "main");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            OutputStream out = c.getOutputStream();
            out.write(body.toString().getBytes("UTF-8"));
            out.close();
            int code = c.getResponseCode();
            check(code);
            return code;
        } finally {
            c.disconnect();
        }
    }

    private static void check(int code) throws Exception {
        if (code == 401) throw new Exception("GitHub rejected the token. Re-enter it under Editing setup.");
        if (code == 403 || code == 404)
            throw new Exception("GitHub refused (" + code + "). The token needs Contents: Read and write on petes-apps.");
    }

    private HttpURLConnection open(String url, String method) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        c.setRequestProperty("User-Agent", "TheGreenBin");
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
        c.setRequestProperty("Authorization", "Bearer " + prefs().getString("token", ""));
        return c;
    }

    private static String readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return out.toString("UTF-8");
    }

    // ---------------- operations ----------------

    static JSONArray cats(JSONObject doc) throws Exception {
        JSONArray a = doc.optJSONArray("categories");
        if (a == null) { a = new JSONArray(); doc.put("categories", a); }
        return a;
    }

    static int catIndex(JSONObject doc, String name) throws Exception {
        JSONArray a = cats(doc);
        for (int i = 0; i < a.length(); i++) {
            JSONObject c = a.optJSONObject(i);
            if (c != null && name.equals(c.optString("name"))) return i;
        }
        return -1;
    }

    static JSONArray items(JSONObject cat) throws Exception {
        JSONArray a = cat.optJSONArray("items");
        if (a == null) { a = new JSONArray(); cat.put("items", a); }
        return a;
    }

    static String key(JSONObject item) {
        return item.optString("url") + "|" + item.optString("title");
    }

    static int itemIndex(JSONArray items, String key) {
        for (int i = 0; i < items.length(); i++) {
            JSONObject o = items.optJSONObject(i);
            if (o != null && key.equals(key(o))) return i;
        }
        return -1;
    }

    /** JSONArray.remove needs API 19+; this works everywhere and returns a new array. */
    static JSONArray without(JSONArray a, int index) throws Exception {
        JSONArray b = new JSONArray();
        for (int i = 0; i < a.length(); i++) if (i != index) b.put(a.get(i));
        return b;
    }

    static JSONArray insert(JSONArray a, int index, Object value) throws Exception {
        JSONArray b = new JSONArray();
        index = Math.max(0, Math.min(index, a.length()));
        for (int i = 0; i < a.length(); i++) {
            if (i == index) b.put(value);
            b.put(a.get(i));
        }
        if (index == a.length()) b.put(value);
        return b;
    }

    static Op removeItem(final String cat, final String key, final String title) {
        return new Op() {
            public void apply(JSONObject doc) throws Exception {
                int ci = catIndex(doc, cat);
                if (ci < 0) return;
                JSONObject c = cats(doc).getJSONObject(ci);
                int ii = itemIndex(items(c), key);
                if (ii >= 0) c.put("items", without(items(c), ii));
            }
            public String message() { return "The Green Bin: remove " + title; }
        };
    }

    /** Moves an item to a row (created if missing) at a position. */
    static Op placeItem(final String fromCat, final String key, final String toCat, final int index, final String title) {
        return new Op() {
            public void apply(JSONObject doc) throws Exception {
                int fi = catIndex(doc, fromCat);
                if (fi < 0) return;
                JSONObject from = cats(doc).getJSONObject(fi);
                int ii = itemIndex(items(from), key);
                if (ii < 0) return;
                JSONObject item = items(from).getJSONObject(ii);
                from.put("items", without(items(from), ii));
                int ti = catIndex(doc, toCat);
                if (ti < 0) {
                    JSONObject c = new JSONObject();
                    c.put("name", toCat);
                    c.put("items", new JSONArray());
                    doc.put("categories", insert(cats(doc), fi + 1, c));
                    ti = catIndex(doc, toCat);
                }
                JSONObject to = cats(doc).getJSONObject(ti);
                to.put("items", insert(items(to), index, item));
            }
            public String message() { return "The Green Bin: move " + title + " to " + toCat; }
        };
    }

    static Op placeRow(final String cat, final int index) {
        return new Op() {
            public void apply(JSONObject doc) throws Exception {
                int ci = catIndex(doc, cat);
                if (ci < 0) return;
                JSONObject c = cats(doc).getJSONObject(ci);
                doc.put("categories", insert(without(cats(doc), ci), index, c));
            }
            public String message() { return "The Green Bin: move row " + cat; }
        };
    }

    static Op addRow(final String name, final int index) {
        return new Op() {
            public void apply(JSONObject doc) throws Exception {
                if (catIndex(doc, name) >= 0) return;
                JSONObject c = new JSONObject();
                c.put("name", name);
                c.put("items", new JSONArray());
                doc.put("categories", insert(cats(doc), index, c));
            }
            public String message() { return "The Green Bin: add row " + name; }
        };
    }

    static Op renameRow(final String from, final String to) {
        return new Op() {
            public void apply(JSONObject doc) throws Exception {
                int ci = catIndex(doc, from);
                if (ci >= 0 && catIndex(doc, to) < 0) cats(doc).getJSONObject(ci).put("name", to);
            }
            public String message() { return "The Green Bin: rename row " + from + " to " + to; }
        };
    }

    static Op deleteRow(final String name) {
        return new Op() {
            public void apply(JSONObject doc) throws Exception {
                int ci = catIndex(doc, name);
                if (ci >= 0) doc.put("categories", without(cats(doc), ci));
            }
            public String message() { return "The Green Bin: delete row " + name; }
        };
    }

    static Op setRowLook(final String name, final String style, final String size) {
        return new Op() {
            public void apply(JSONObject doc) throws Exception {
                int ci = catIndex(doc, name);
                if (ci < 0) return;
                JSONObject c = cats(doc).getJSONObject(ci);
                if (style != null) c.put("style", style);
                if (size != null) c.put("size", size);
            }
            public String message() { return "The Green Bin: change look of row " + name; }
        };
    }
}
