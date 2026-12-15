package com.pete.mediahub;

import android.content.Context;
import android.content.SharedPreferences;

/** Remembers, on this device, which episodes were watched and where playback stopped. */
public class Watch {

    private static SharedPreferences p(Context c) {
        return c.getSharedPreferences("watch", Context.MODE_PRIVATE);
    }

    public static boolean isWatched(Context c, String url) {
        return p(c).getBoolean("w:" + url, false);
    }

    public static void setWatched(Context c, String url, boolean watched) {
        SharedPreferences.Editor e = p(c).edit();
        if (watched) e.putBoolean("w:" + url, true).remove("p:" + url);
        else e.remove("w:" + url);
        e.apply();
    }

    /** Saved resume position in ms, or 0. */
    public static int position(Context c, String url) {
        return p(c).getInt("p:" + url, 0);
    }

    public static void savePosition(Context c, String url, int posMs, int durationMs) {
        if (durationMs > 0 && posMs > durationMs * 0.92) {
            setWatched(c, url, true);
        } else if (posMs > 15000) {
            p(c).edit().putInt("p:" + url, posMs).apply();
        }
    }
}
