package com.pete.mediahub;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.widget.Toast;

/** Opens a library item the right way for its type. */
public class Launcher {

    // YouTube apps, in order of preference: Android TV / Shield, Fire TV, phone.
    private static final String[] YOUTUBE_PACKAGES = {
            "com.google.android.youtube.tv",
            "com.amazon.firetv.youtube",
            "com.google.android.youtube"
    };

    public static void open(Activity a, Library.Item item) {
        try {
            switch (item.type) {
                case "youtube": openYouTube(a, item); break;
                case "video": openVideo(a, item); break;
                case "app": openApp(a, item); break;
                case "series": openSeries(a, item); break;
                default: openWeb(a, item.url, item.title); break;
            }
        } catch (Exception e) {
            toast(a, "Couldn't open: " + e.getMessage());
        }
    }

    private static void openYouTube(Activity a, Library.Item item) {
        Uri uri = Uri.parse(item.url);
        for (String pkg : YOUTUBE_PACKAGES) {
            try {
                Intent i = new Intent(Intent.ACTION_VIEW, uri);
                i.setPackage(pkg);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                a.startActivity(i);
                return;
            } catch (Exception ignored) {
            }
        }
        // No YouTube app: play it in the built-in browser.
        String id = Library.youtubeId(item.url);
        String url = id != null ? "https://www.youtube.com/embed/" + id + "?autoplay=1" : item.url;
        openWeb(a, url, item.title);
    }

    private static void openSeries(Activity a, Library.Item item) {
        Intent i = new Intent(a, SeriesActivity.class);
        i.putExtra("json", item.json);
        a.startActivity(i);
    }

    private static void openVideo(Activity a, Library.Item item) {
        Intent i = new Intent(a, PlayerActivity.class);
        i.putExtra("url", item.url);
        i.putExtra("title", item.title);
        a.startActivity(i);
    }

    private static void openApp(Activity a, Library.Item item) {
        PackageManager pm = a.getPackageManager();
        boolean hasUrl = item.url != null && !item.url.isEmpty();
        // 1) deep link straight into the app
        if (hasUrl) {
            try {
                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(item.url));
                i.setPackage(item.pkg);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                a.startActivity(i);
                return;
            } catch (Exception ignored) {
            }
        }
        // 2) app installed but no deep link: just open the app
        Intent launch = pm.getLeanbackLaunchIntentForPackage(item.pkg);
        if (launch == null) launch = pm.getLaunchIntentForPackage(item.pkg);
        if (launch != null) {
            try {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                a.startActivity(launch);
                return;
            } catch (Exception ignored) {
            }
        }
        // 3) app missing: play the web version in the built-in browser
        if (hasUrl && (item.url.startsWith("http://") || item.url.startsWith("https://"))) {
            openWeb(a, item.url, item.title);
        } else {
            toast(a, item.title + ": the app isn't installed on this device");
        }
    }

    static void openWeb(Activity a, String url, String title) {
        Intent i = new Intent(a, WebActivity.class);
        i.putExtra("url", url);
        i.putExtra("title", title);
        a.startActivity(i);
    }

    private static void toast(Activity a, String msg) {
        Toast.makeText(a, msg, Toast.LENGTH_LONG).show();
    }
}
