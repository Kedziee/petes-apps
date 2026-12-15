package com.pete.mediahub;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Show page: poster, description, Continue button, season tabs, episode list. */
public class SeriesActivity extends Activity {

    private static final int BG = 0xFF14241A;
    private static final int CARD = 0xCC1C3325;
    private static final int CARD_FOCUS = 0xF02C5139;
    private static final int ACCENT = 0xFFF2D38A;

    private Library.Item series;
    private int season = 0;
    private final List<Button> tabs = new ArrayList<>();
    private LinearLayout episodeList;
    private ScrollView episodeScroll;
    private Button continueBtn;
    private final ImageLoader images = new ImageLoader();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        try {
            series = Library.parseItem(new JSONObject(getIntent().getStringExtra("json")));
        } catch (Exception e) {
            Toast.makeText(this, "Couldn't open this series", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        if (series.seasons.isEmpty()) {
            Toast.makeText(this, "This series has no episodes yet", Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        android.widget.FrameLayout frame = new android.widget.FrameLayout(this);
        frame.setBackgroundColor(BG);
        frame.addView(new LandscapeView(this), new android.widget.FrameLayout.LayoutParams(-1, -1));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        frame.addView(root, new android.widget.FrameLayout.LayoutParams(-1, -1));
        root.setPadding(dp(48), dp(32), dp(48), dp(24));

        // ---- left: poster + info + continue ----
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        root.addView(left, new LinearLayout.LayoutParams(0, -1, 34));

        ImageView poster = new ImageView(this);
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable pbg = new GradientDrawable();
        pbg.setColor(0xFF3E6B4A);
        pbg.setCornerRadius(dp(10));
        poster.setBackground(pbg);
        poster.setClipToOutline(true);
        left.addView(poster, new LinearLayout.LayoutParams(-1, dp(180)));
        String thumb = series.thumbnail();
        if (thumb != null) images.load(thumb, poster);

        TextView title = new TextView(this);
        title.setText(series.title);
        title.setTextColor(Color.WHITE);
        title.setTextSize(26);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(0, dp(12), 0, dp(4));
        left.addView(title);

        TextView meta = new TextView(this);
        meta.setText(series.seasons.size() + (series.seasons.size() == 1 ? " season • " : " seasons • ")
                + series.episodeCount() + " episodes");
        meta.setTextColor(ACCENT);
        meta.setTextSize(14);
        left.addView(meta);

        continueBtn = button("Start watching");
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2);
        cl.topMargin = dp(14);
        left.addView(continueBtn, cl);
        continueBtn.setOnClickListener(v -> playContinue());

        ScrollView descScroll = new ScrollView(this);
        descScroll.setFocusable(false);
        TextView desc = new TextView(this);
        desc.setText(series.description);
        desc.setTextColor(0xFFE4EDE0);
        desc.setTextSize(15);
        desc.setPadding(0, dp(14), 0, 0);
        descScroll.addView(desc);
        left.addView(descScroll, new LinearLayout.LayoutParams(-1, 0, 1));

        // ---- right: season tabs + episodes ----
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(0, -1, 66);
        rl.leftMargin = dp(36);
        root.addView(right, rl);

        HorizontalScrollView tabScroll = new HorizontalScrollView(this);
        tabScroll.setHorizontalScrollBarEnabled(false);
        tabScroll.setClipToPadding(false);
        tabScroll.setPadding(dp(4), dp(4), dp(4), dp(8));
        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        tabScroll.addView(tabRow);
        for (int i = 0; i < series.seasons.size(); i++) {
            final int idx = i;
            Button tab = button(series.seasons.get(i).name);
            tab.setOnFocusChangeListener((v, f) -> {
                styleTab((Button) v, f);
                if (f && season != idx) showSeason(idx, false);
            });
            tab.setOnClickListener(v -> showSeason(idx, true));
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-2, -2);
            tl.rightMargin = dp(10);
            tabRow.addView(tab, tl);
            tabs.add(tab);
        }
        right.addView(tabScroll, new LinearLayout.LayoutParams(-1, -2));

        episodeScroll = new ScrollView(this);
        episodeScroll.setClipToPadding(false);
        episodeScroll.setPadding(dp(4), dp(4), dp(4), dp(4));
        episodeList = new LinearLayout(this);
        episodeList.setOrientation(LinearLayout.VERTICAL);
        episodeScroll.addView(episodeList);
        right.addView(episodeScroll, new LinearLayout.LayoutParams(-1, 0, 1));

        setContentView(frame);

        int[] next = nextUp();
        showSeason(next[0], false);
        continueBtn.requestFocus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (series == null || episodeList == null) return;
        View focused = getCurrentFocus();
        Object tag = focused == null ? null : focused.getTag();
        showSeason(season, false);
        updateContinue();
        if (tag instanceof Integer) {
            View row = episodeList.findViewWithTag(tag);
            if (row != null) row.requestFocus();
        }
    }

    // ---- logic ----

    /** {season, episode} of the first unwatched episode; {0,0} if all watched. */
    private int[] nextUp() {
        for (int s = 0; s < series.seasons.size(); s++) {
            List<Library.Item> eps = series.seasons.get(s).episodes;
            for (int e = 0; e < eps.size(); e++) {
                if (!Watch.isWatched(this, eps.get(e).url)) return new int[]{s, e};
            }
        }
        return new int[]{0, 0};
    }

    private boolean anyWatched() {
        for (Library.Season s : series.seasons)
            for (Library.Item e : s.episodes)
                if (Watch.isWatched(this, e.url) || Watch.position(this, e.url) > 0) return true;
        return false;
    }

    private boolean allWatched() {
        for (Library.Season s : series.seasons)
            for (Library.Item e : s.episodes)
                if (!Watch.isWatched(this, e.url)) return false;
        return true;
    }

    private void updateContinue() {
        int[] n = nextUp();
        Library.Item ep = series.seasons.get(n[0]).episodes.get(n[1]);
        String where = series.seasons.size() > 1 ? "S" + (n[0] + 1) + " E" + (n[1] + 1) : "E" + (n[1] + 1);
        String label;
        if (allWatched()) label = "Watch again from the start";
        else if (!anyWatched()) label = "Start watching: " + where;
        else label = "Continue: " + where + " – " + ep.title;
        continueBtn.setText(label);
    }

    private void playContinue() {
        if (allWatched()) {
            for (Library.Season s : series.seasons)
                for (Library.Item e : s.episodes) Watch.setWatched(this, e.url, false);
        }
        int[] n = nextUp();
        play(n[0], n[1]);
    }

    private void play(int s, int e) {
        Library.Item ep = series.seasons.get(s).episodes.get(e);
        if ("video".equals(ep.type)) {
            // Queue this and the following direct-stream episodes for auto-next.
            ArrayList<String> urls = new ArrayList<>(), titles = new ArrayList<>();
            boolean started = false;
            outer:
            for (int si = 0; si < series.seasons.size(); si++) {
                List<Library.Item> eps = series.seasons.get(si).episodes;
                for (int ei = 0; ei < eps.size(); ei++) {
                    if (si == s && ei == e) started = true;
                    if (!started) continue;
                    Library.Item x = eps.get(ei);
                    if (!"video".equals(x.type)) break outer;
                    urls.add(x.url);
                    titles.add(series.title + " – " + (series.seasons.size() > 1 ? "S" + (si + 1) + " " : "")
                            + "E" + (ei + 1) + " " + x.title);
                }
            }
            Intent i = new Intent(this, PlayerActivity.class);
            i.putExtra("urls", urls.toArray(new String[0]));
            i.putExtra("titles", titles.toArray(new String[0]));
            startActivity(i);
        } else {
            // YouTube / web / app episodes: we can't see when they end, so mark on open.
            Watch.setWatched(this, ep.url, true);
            Launcher.open(this, ep);
        }
    }

    // ---- UI ----

    private void showSeason(int idx, boolean focusFirst) {
        season = idx;
        for (int i = 0; i < tabs.size(); i++) styleTab(tabs.get(i), tabs.get(i).isFocused());
        episodeList.removeAllViews();
        List<Library.Item> eps = series.seasons.get(idx).episodes;
        int[] next = nextUp();
        View firstRow = null;
        for (int e = 0; e < eps.size(); e++) {
            View row = episodeRow(idx, e, eps.get(e), next[0] == idx && next[1] == e);
            if (firstRow == null) firstRow = row;
            episodeList.addView(row);
        }
        episodeScroll.scrollTo(0, 0);
        if (focusFirst && firstRow != null) firstRow.requestFocus();
    }

    private View episodeRow(final int s, final int e, final Library.Item ep, boolean isNext) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setFocusable(true);
        row.setClickable(true);
        row.setTag(s * 10000 + e);
        row.setPadding(dp(16), dp(12), dp(16), dp(12));
        row.setBackground(bg(CARD, false));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(8);
        row.setLayoutParams(lp);

        boolean isPlaylist = ep.title.startsWith("Play all of ");
        TextView num = new TextView(this);
        num.setText(isPlaylist ? "▶" : String.valueOf(e + 1 - (hasPlaylist(s) ? 1 : 0)));
        num.setTextColor(ACCENT);
        num.setTextSize(20);
        num.setTypeface(Typeface.DEFAULT_BOLD);
        num.setGravity(Gravity.CENTER);
        row.addView(num, new LinearLayout.LayoutParams(dp(48), -2));

        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        TextView name = new TextView(this);
        name.setText(ep.title.isEmpty() ? "Episode " + (e + 1) : ep.title);
        name.setTextColor(Color.WHITE);
        name.setTextSize(18);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        text.addView(name);
        if (!ep.description.isEmpty()) {
            TextView d = new TextView(this);
            d.setText(ep.description);
            d.setTextColor(0xFFC9D8C4);
            d.setTextSize(14);
            d.setMaxLines(2);
            d.setEllipsize(TextUtils.TruncateAt.END);
            text.addView(d);
        }
        row.addView(text, new LinearLayout.LayoutParams(0, -2, 1));

        TextView state = new TextView(this);
        state.setTextSize(14);
        state.setPadding(dp(12), 0, 0, 0);
        int pos = Watch.position(this, ep.url);
        if (Watch.isWatched(this, ep.url)) {
            state.setText("✓ Watched");
            state.setTextColor(0xFF7FD69A);
        } else if (pos > 0) {
            state.setText("Resume " + fmt(pos));
            state.setTextColor(ACCENT);
        } else if (isNext) {
            state.setText("Up next");
            state.setTextColor(ACCENT);
        } else {
            state.setText(ep.typeLabel());
            state.setTextColor(0xFFA9BDA4);
        }
        row.addView(state);

        row.setOnFocusChangeListener((v, f) -> v.setBackground(bg(f ? CARD_FOCUS : CARD, f)));
        row.setOnClickListener(v -> play(s, e));
        row.setOnLongClickListener(v -> {
            boolean w = !Watch.isWatched(this, ep.url);
            Watch.setWatched(this, ep.url, w);
            Toast.makeText(this, w ? "Marked watched" : "Marked unwatched", Toast.LENGTH_SHORT).show();
            showSeason(s, false);
            updateContinue();
            View again = episodeList.findViewWithTag(s * 10000 + e);
            if (again != null) again.requestFocus();
            return true;
        });
        return row;
    }

    private boolean hasPlaylist(int s) {
        List<Library.Item> eps = series.seasons.get(s).episodes;
        return !eps.isEmpty() && eps.get(0).title.startsWith("Play all of ");
    }

    private Button button(String text) {
        Button btn = new Button(this);
        btn.setText(text);
        btn.setAllCaps(false);
        btn.setTextSize(16);
        btn.setTextColor(Color.WHITE);
        btn.setSingleLine(true);
        btn.setEllipsize(TextUtils.TruncateAt.END);
        btn.setPadding(dp(18), dp(8), dp(18), dp(8));
        btn.setBackground(bg(CARD, false));
        btn.setOnFocusChangeListener((v, f) -> v.setBackground(bg(f ? CARD_FOCUS : CARD, f)));
        return btn;
    }

    private void styleTab(Button tab, boolean focused) {
        boolean selected = tabs.indexOf(tab) == season;
        tab.setBackground(bg(focused ? CARD_FOCUS : selected ? 0xE0345E44 : CARD, focused));
        tab.setTextColor(selected ? ACCENT : Color.WHITE);
    }

    private GradientDrawable bg(int color, boolean focused) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(10));
        if (focused) d.setStroke(dp(3), ACCENT);
        return d;
    }

    private static String fmt(int ms) {
        int s = ms / 1000;
        return s / 3600 > 0
                ? String.format("%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
                : String.format("%d:%02d", s / 60, s % 60);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
