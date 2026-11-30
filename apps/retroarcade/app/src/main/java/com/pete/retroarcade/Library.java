package com.pete.retroarcade;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Favorites and recently played, stored on the device. */
public final class Library {

    private static final int MAX_RECENT = 40;
    private final SharedPreferences p;

    public Library(Context c) { p = c.getSharedPreferences("library", Context.MODE_PRIVATE); }

    public List<Archive.Game> favorites() { return read("fav"); }
    public List<Archive.Game> recent() { return read("recent"); }

    public boolean isFavorite(String id) {
        for (Archive.Game g : favorites()) if (g.id.equals(id)) return true;
        return false;
    }

    /** Returns true if it is now a favorite. */
    public boolean toggleFavorite(Archive.Game game) {
        List<Archive.Game> list = favorites();
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(game.id)) {
                list.remove(i);
                write("fav", list);
                return false;
            }
        }
        list.add(0, game);
        write("fav", list);
        return true;
    }

    public void played(Archive.Game game) {
        List<Archive.Game> list = recent();
        for (int i = list.size() - 1; i >= 0; i--) if (list.get(i).id.equals(game.id)) list.remove(i);
        list.add(0, game);
        while (list.size() > MAX_RECENT) list.remove(list.size() - 1);
        write("recent", list);
    }

    private List<Archive.Game> read(String key) {
        List<Archive.Game> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(p.getString(key, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Archive.Game(o.getString("id"), o.optString("title"), o.optString("year")));
            }
        } catch (Exception ignored) { }
        return out;
    }

    private void write(String key, List<Archive.Game> list) {
        JSONArray a = new JSONArray();
        try {
            for (Archive.Game g : list) {
                a.put(new JSONObject().put("id", g.id).put("title", g.title).put("year", g.year));
            }
        } catch (Exception ignored) { }
        p.edit().putString(key, a.toString()).apply();
    }
}
