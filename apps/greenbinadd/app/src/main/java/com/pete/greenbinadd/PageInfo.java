package com.pete.greenbinadd;

import android.text.Html;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pulls a page's title, preview image and description from its HTML (Open Graph tags first). */
public class PageInfo {

    static class Info {
        String url = "";
        String title = "";
        String image = "";
        String description = "";
    }

    private static final Pattern URL = Pattern.compile("https?://[^\\s<>\"']+");

    /** First link in shared text (TikTok etc. share "caption … https://…"). */
    static String firstUrl(String text) {
        if (text == null) return null;
        Matcher m = URL.matcher(text);
        if (!m.find()) return null;
        return m.group().replaceAll("[).,!?]+$", "");
    }

    static Info fetch(String url, String fallbackTitle) {
        Info info = new Info();
        info.url = url;
        String html = "";
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(15000);
            conn.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36");
            conn.setRequestProperty("Accept-Language", "en-US,en");
            InputStream in = conn.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n, total = 0;
            while ((n = in.read(buf)) > 0 && total < 600_000) { out.write(buf, 0, n); total += n; }
            in.close();
            info.url = conn.getURL().toString().equals(url) ? url : url; // keep what was shared
            html = out.toString("UTF-8");
            conn.disconnect();
        } catch (Exception ignored) {
        }
        info.title = first(html, "og:title", "twitter:title");
        if (info.title.isEmpty()) info.title = tag(html, "title");
        if (info.title.isEmpty() && fallbackTitle != null) info.title = fallbackTitle;
        if (info.title.isEmpty()) info.title = url.replaceFirst("^https?://(www\\.)?", "").replaceAll("/.*$", "");
        info.image = absolute(url, first(html, "og:image", "twitter:image"));
        info.description = first(html, "og:description", "description", "twitter:description");
        if (info.description.length() > 240) info.description = info.description.substring(0, 237) + "…";
        return info;
    }

    private static String first(String html, String... names) {
        for (String name : names) {
            String q = Pattern.quote(name);
            Matcher m = Pattern.compile("<meta[^>]+(?:property|name)=[\"']" + q + "[\"'][^>]*content=[\"']([^\"']*)[\"']",
                    Pattern.CASE_INSENSITIVE).matcher(html);
            if (m.find()) return clean(m.group(1));
            m = Pattern.compile("<meta[^>]+content=[\"']([^\"']*)[\"'][^>]*(?:property|name)=[\"']" + q + "[\"']",
                    Pattern.CASE_INSENSITIVE).matcher(html);
            if (m.find()) return clean(m.group(1));
        }
        return "";
    }

    private static String tag(String html, String tag) {
        Matcher m = Pattern.compile("<" + tag + "[^>]*>([^<]*)</" + tag + ">", Pattern.CASE_INSENSITIVE).matcher(html);
        return m.find() ? clean(m.group(1)) : "";
    }

    @SuppressWarnings("deprecation")
    private static String clean(String s) {
        return Html.fromHtml(s).toString().replaceAll("\\s+", " ").trim();
    }

    private static String absolute(String base, String img) {
        if (img == null || img.isEmpty()) return "";
        try {
            return new URL(new URL(base), img).toString();
        } catch (Exception e) {
            return img;
        }
    }
}
