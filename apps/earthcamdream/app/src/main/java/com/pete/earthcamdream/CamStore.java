package com.pete.earthcamdream;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/** Saved settings: the cam list and display options. */
public final class CamStore {

    public static final String DEFAULT_CAMS =
            "# One cam per line:  Name | EarthCam page URL\n"
            + "# With more than one line, it switches cams on the timer below.\n"
            + "Skydeck Chicago | https://www.earthcam.com/usa/illinois/chicago/skydeck/?cam=chicagoskydeck\n"
            + "Skydeck Chicago - North View | https://www.earthcam.com/usa/illinois/chicago/skydeck/?cam=chicagoskydeck2\n"
            + "Skydeck Chicago - West View | https://www.earthcam.com/usa/illinois/chicago/skydeck/?cam=chicagoskydeck3\n";

    /** Default from the first version; saved copies of it get upgraded to the new default. */
    private static final String OLD_DEFAULT_CAMS =
            "# One cam per line:  Name | EarthCam page URL\n"
            + "# Add more lines to rotate between cams.\n"
            + "Skydeck Chicago - North View | https://www.earthcam.com/usa/illinois/chicago/skydeck/?cam=chicagoskydeck2\n";

    public static final class Cam {
        public final String name;
        public final String url;
        Cam(String name, String url) { this.name = name; this.url = url; }
    }

    private final SharedPreferences p;

    public CamStore(Context c) {
        p = c.getSharedPreferences("cams", Context.MODE_PRIVATE);
    }

    public String camText() {
        String saved = p.getString("cams", DEFAULT_CAMS);
        return saved.trim().equals(OLD_DEFAULT_CAMS.trim()) ? DEFAULT_CAMS : saved;
    }
    public int rotateMinutes() { return p.getInt("rotate", 10); }
    public boolean shuffle() { return p.getBoolean("shuffle", false); }
    public boolean crop() { return p.getBoolean("crop", true); }
    public boolean clock() { return p.getBoolean("clock", true); }
    public boolean radar() { return p.getBoolean("radar", true); }
    /** NWS radar site ID, e.g. KLOT (Chicago), KMKX (Milwaukee), KARX (La Crosse). */
    public String radarStation() {
        String s = p.getString("radarStation", "KLOT").trim().toUpperCase();
        return s.matches("[A-Z]{4}") ? s : "KLOT";
    }

    public void saveRadar(boolean on, String station) {
        p.edit().putBoolean("radar", on).putString("radarStation", station.trim().toUpperCase()).apply();
    }

    public void save(String cams, int rotate, boolean shuffle, boolean crop, boolean clock) {
        p.edit()
                .putString("cams", cams)
                .putInt("rotate", Math.max(1, rotate))
                .putBoolean("shuffle", shuffle)
                .putBoolean("crop", crop)
                .putBoolean("clock", clock)
                .apply();
    }

    public List<Cam> cams() {
        List<Cam> out = new ArrayList<>();
        for (String raw : camText().split("\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String name, url;
            int bar = line.indexOf('|');
            if (bar >= 0) {
                name = line.substring(0, bar).trim();
                url = line.substring(bar + 1).trim();
            } else {
                name = line;
                url = line;
            }
            if (!url.startsWith("http")) continue;
            out.add(new Cam(name.isEmpty() ? url : name, url));
        }
        if (out.isEmpty()) {
            out.add(new Cam("Skydeck Chicago - North View",
                    "https://www.earthcam.com/usa/illinois/chicago/skydeck/?cam=chicagoskydeck2"));
        }
        return out;
    }
}
