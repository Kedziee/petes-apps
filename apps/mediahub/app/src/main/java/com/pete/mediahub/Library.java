package com.pete.mediahub;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The online library: a JSON file in Kedziee/petes-apps (media/library.json). */
public class Library {

    static final String API_URL =
            "https://api.github.com/repos/Kedziee/petes-apps/contents/media/library.json?ref=main";
    static final String RAW_URL =
            "https://raw.githubusercontent.com/Kedziee/petes-apps/main/media/library.json";

    public static class Item {
        public String title = "";
        public String type = "web";
        public String url = "";
        public String description = "";
        public String image = "";
        public String pkg = "";
        public String json = "";
        public List<Season> seasons = new ArrayList<>();

        /** Same key LibraryEditor uses to find this item in the JSON. */
        public String key() {
            return url + "|" + title;
        }

        public int episodeCount() {
            int n = 0;
            for (Season s : seasons) n += s.episodes.size();
            return n;
        }

        public String thumbnail() {
            if (image != null && !image.isEmpty()) return image;
            if ("series".equals(type)) {
                for (Season s : seasons)
                    for (Item e : s.episodes) {
                        String t = e.thumbnail();
                        if (t != null) return t;
                    }
                return null;
            }
            if ("youtube".equals(type)) {
                String id = youtubeId(url);
                if (id != null) return "https://img.youtube.com/vi/" + id + "/hqdefault.jpg";
            }
            return null;
        }

        public String typeLabel() {
            switch (type) {
                case "youtube": return "YouTube";
                case "video": return "Video stream";
                case "app": return "App";
                case "series": return "Series";
                default: return "Website";
            }
        }
    }

    public static class Season {
        public String name = "";
        public List<Item> episodes = new ArrayList<>();
    }

    public static class Category {
        public String name = "";
        public String style = "wide";   // wide | poster
        public String size = "medium";  // small | medium | large
        public List<Item> items = new ArrayList<>();
    }

    public String title = "The Green Bin";
    public List<Category> categories = new ArrayList<>();
    public String raw = "";

    private static final Pattern YT_ID = Pattern.compile(
            "(?:v=|youtu\\.be/|/live/|/shorts/|/embed/)([A-Za-z0-9_-]{11})");

    public static String youtubeId(String url) {
        if (url == null) return null;
        Matcher m = YT_ID.matcher(url);
        return m.find() ? m.group(1) : null;
    }

    static String inferType(String url, String pkg) {
        if (pkg != null && !pkg.isEmpty()) return "app";
        String u = url == null ? "" : url.toLowerCase();
        if (u.contains("youtube.com") || u.contains("youtu.be")) return "youtube";
        String path = u.split("\\?")[0];
        if (path.endsWith(".m3u8") || path.endsWith(".mp4") || path.endsWith(".mkv")
                || path.endsWith(".webm") || path.endsWith(".mp3") || path.endsWith(".ts")
                || path.endsWith(".mpd") || path.endsWith(".aac")) return "video";
        return "web";
    }

    public static Library parse(String json) throws Exception {
        Library lib = new Library();
        lib.raw = json;
        JSONObject root = new JSONObject(json);
        lib.title = root.optString("title", "The Green Bin");
        JSONArray cats = root.optJSONArray("categories");
        if (cats == null) return lib;
        for (int i = 0; i < cats.length(); i++) {
            JSONObject c = cats.optJSONObject(i);
            if (c == null) continue;
            Category cat = new Category();
            cat.name = c.optString("name", "");
            cat.style = c.optString("style", "wide");
            cat.size = c.optString("size", "medium");
            JSONArray items = c.optJSONArray("items");
            if (items != null) {
                for (int j = 0; j < items.length(); j++) {
                    JSONObject o = items.optJSONObject(j);
                    if (o == null) continue;
                    cat.items.add(parseItem(o));
                }
            }
            lib.categories.add(cat); // empty rows are kept so tiles can be moved into them
        }
        return lib;
    }

    public static Item parseItem(JSONObject o) {
        Item it = new Item();
        it.json = o.toString();
        it.title = o.optString("title", "");
        it.url = o.optString("url", "");
        it.description = o.optString("description", "");
        it.image = o.optString("image", "");
        it.pkg = o.optString("package", "");
        String t = o.optString("type", "");
        JSONArray seasons = o.optJSONArray("seasons");
        if (seasons != null) {
            for (int i = 0; i < seasons.length(); i++) {
                JSONObject so = seasons.optJSONObject(i);
                if (so == null) continue;
                Season s = new Season();
                s.name = so.optString("name", "Season " + (i + 1));
                String playlist = so.optString("playlist", "");
                if (!playlist.isEmpty()) {
                    Item p = new Item();
                    p.title = "Play all of " + s.name + " (YouTube playlist)";
                    p.url = playlist;
                    p.type = "youtube";
                    s.episodes.add(p);
                }
                JSONArray eps = so.optJSONArray("episodes");
                if (eps != null) {
                    for (int k = 0; k < eps.length(); k++) {
                        JSONObject eo = eps.optJSONObject(k);
                        if (eo != null) s.episodes.add(parseItem(eo));
                    }
                }
                if (!s.episodes.isEmpty()) it.seasons.add(s);
            }
        }
        if (!t.isEmpty()) it.type = t.toLowerCase();
        else if (seasons != null) it.type = "series";
        else it.type = inferType(it.url, it.pkg);
        return it;
    }

    // ---- storage ----

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("library", Context.MODE_PRIVATE);
    }

    public static Library loadCached(Context c) {
        String s = prefs(c).getString("json", null);
        if (s == null) return null;
        try { return parse(s); } catch (Exception e) { return null; }
    }

    public static void saveCache(Context c, String json) {
        prefs(c).edit().putString("json", json).putLong("at", System.currentTimeMillis()).apply();
    }

    public static long cachedAt(Context c) {
        return prefs(c).getLong("at", 0);
    }

    /** Blocking network fetch. Tries the GitHub API (no CDN delay), then raw. */
    public static String fetch() throws Exception {
        Exception last = null;
        try {
            return get(API_URL, true);
        } catch (Exception e) {
            last = e;
        }
        try {
            return get(RAW_URL + "?t=" + System.currentTimeMillis(), false);
        } catch (Exception e) {
            throw last != null ? last : e;
        }
    }

    static final String INBOX_API =
            "https://api.github.com/repos/Kedziee/petes-apps/contents/media/inbox.json?ref=main";
    static final String INBOX_RAW =
            "https://raw.githubusercontent.com/Kedziee/petes-apps/main/media/inbox.json";

    /** One-line inbox summary for the home screen, or null if there's nothing to say. */
    public static String fetchInboxSummary() {
        String s;
        try {
            s = get(INBOX_API, true, false);
        } catch (Exception e) {
            try {
                s = get(INBOX_RAW + "?t=" + System.currentTimeMillis(), false, false);
            } catch (Exception e2) {
                return null;
            }
        }
        try {
            JSONObject o = new JSONObject(s);
            JSONArray pending = o.optJSONArray("pending");
            JSONArray log = o.optJSONArray("log");
            int waiting = pending == null ? 0 : pending.length();
            StringBuilder b = new StringBuilder("Inbox: ");
            b.append(waiting == 0 ? "nothing waiting" : waiting + " waiting");
            if (log != null && log.length() > 0) {
                JSONObject last = log.optJSONObject(log.length() - 1);
                if (last != null) {
                    boolean added = "added".equals(last.optString("result"));
                    String title = last.optString("title", "");
                    String note = last.optString("note", "");
                    b.append("  •  Last: ").append(added ? "Added " : "Skipped ");
                    b.append(title.isEmpty() ? "an item" : title);
                    if (!added && !note.isEmpty()) b.append(" (").append(note).append(")");
                }
            }
            return b.toString();
        } catch (Exception e) {
            return null;
        }
    }

    private static String get(String url, boolean api) throws Exception {
        return get(url, api, true);
    }

    private static String get(String url, boolean api, boolean validateLibrary) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(15000);
        conn.setRequestProperty("User-Agent", "PetesMediaHub");
        conn.setRequestProperty("Cache-Control", "no-cache");
        if (api) conn.setRequestProperty("Accept", "application/vnd.github.raw");
        try {
            int code = conn.getResponseCode();
            if (code != 200) throw new Exception("HTTP " + code);
            InputStream in = conn.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            in.close();
            String s = out.toString("UTF-8");
            if (validateLibrary) parse(s); // validate before accepting
            return s;
        } finally {
            conn.disconnect();
        }
    }
}
