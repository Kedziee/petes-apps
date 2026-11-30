package com.pete.retroarcade;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Internet Archive search + thumbnail loading. */
public final class Archive {

    public static final class Game {
        public final String id, title, year;
        public Game(String id, String title, String year) {
            this.id = id; this.title = title; this.year = year == null ? "" : year;
        }
    }

    public interface Callback<T> { void done(T result, Exception error); }

    private static final ExecutorService NET = Executors.newFixedThreadPool(4);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final LruCache<String, Bitmap> THUMBS = new LruCache<String, Bitmap>(24 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };

    public static final int PAGE_SIZE = 48;

    /** collection = IA collection id; query may be empty. */
    public static void search(String collection, String query, int page, Callback<List<Game>> cb) {
        NET.execute(() -> {
            try {
                StringBuilder q = new StringBuilder("collection:" + collection + " AND mediatype:software");
                if (query != null && !query.trim().isEmpty()) {
                    q.append(" AND title:(").append(query.trim().replace("(", " ").replace(")", " ")).append(")");
                }
                String url = "https://archive.org/advancedsearch.php?q=" + URLEncoder.encode(q.toString(), "UTF-8")
                        + "&fl%5B%5D=identifier&fl%5B%5D=title&fl%5B%5D=year"
                        + "&sort%5B%5D=" + URLEncoder.encode("downloads desc", "UTF-8")
                        + "&rows=" + PAGE_SIZE + "&page=" + page + "&output=json";
                JSONObject json = new JSONObject(new String(get(url), "UTF-8"));
                JSONArray docs = json.getJSONObject("response").getJSONArray("docs");
                List<Game> out = new ArrayList<>();
                for (int i = 0; i < docs.length(); i++) {
                    JSONObject d = docs.getJSONObject(i);
                    String id = d.optString("identifier");
                    if (id.isEmpty()) continue;
                    out.add(new Game(id, cleanTitle(d.optString("title", id)), d.optString("year", "")));
                }
                MAIN.post(() -> cb.done(out, null));
            } catch (Exception e) {
                MAIN.post(() -> cb.done(null, e));
            }
        });
    }

    /** Strips " : Company : Year" style suffixes IA titles often carry. */
    static String cleanTitle(String t) {
        int i = t.indexOf(" : ");
        return (i > 0 ? t.substring(0, i) : t).trim();
    }

    public static void thumb(String id, ImageView into) {
        into.setTag(id);
        Bitmap cached = THUMBS.get(id);
        if (cached != null) { into.setImageBitmap(cached); return; }
        into.setImageDrawable(null);
        NET.execute(() -> {
            try {
                byte[] data = get("https://archive.org/services/img/" + URLEncoder.encode(id, "UTF-8"));
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(data, 0, data.length, o);
                int sample = 1;
                while (o.outWidth / (sample * 2) >= 320) sample *= 2;
                o = new BitmapFactory.Options();
                o.inSampleSize = sample;
                Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length, o);
                if (b == null) return;
                THUMBS.put(id, b);
                MAIN.post(() -> { if (id.equals(into.getTag())) into.setImageBitmap(b); });
            } catch (Exception ignored) { }
        });
    }

    private static byte[] get(String url) throws Exception {
        HttpURLConnection c = null;
        for (int redirects = 0; redirects < 5; redirects++) {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent", "PetesRetroArcade/1.0 (Android TV)");
            c.setInstanceFollowRedirects(true);
            int code = c.getResponseCode();
            if (code >= 300 && code < 400 && c.getHeaderField("Location") != null) {
                url = new URL(new URL(url), c.getHeaderField("Location")).toString();
                c.disconnect();
                continue;
            }
            if (code != 200) throw new Exception("HTTP " + code);
            break;
        }
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        } finally {
            c.disconnect();
        }
    }
}
