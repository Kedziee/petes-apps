package com.pete.mediahub;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Date;

/** Home screen: one row per category, one card per item, all from the online library. */
public class MainActivity extends Activity {

    private static final int BG = 0xFF14241A;
    private static final int CARD = 0xCC1C3325;
    private static final int CARD_FOCUS = 0xF02C5139;
    private static final int ACCENT = 0xFFF2D38A;
    private static final int[] TILE_COLORS = {0xFF3E6B4A, 0xFF5A7A3A, 0xFF2F6B66, 0xFF7A6A3A, 0xFF4A5E6E, 0xFF6B4A3A};

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ImageLoader images = new ImageLoader();

    private TextView title, status, clock, inbox, detailTitle, detailBody;
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            clock.setText("Current time: " + DateFormat.getTimeFormat(MainActivity.this).format(new Date()));
            long now = System.currentTimeMillis();
            main.postDelayed(this, 1000 - (now % 1000) + 5);
        }
    };
    private LinearLayout rows;
    private Button refresh;
    private ScrollView scroll;
    private String shownJson = null;
    private boolean fetching = false;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);

        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(BG);
        frame.addView(new LandscapeView(this), new FrameLayout.LayoutParams(-1, -1));
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipChildren(false);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(48), dp(24), dp(48), dp(40));
        content.setClipChildren(false);
        scroll.addView(content, new ViewGroup.LayoutParams(-1, -2));

        // Header: title, status, refresh
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        title = new TextView(this);
        title.setTextColor(Color.WHITE);
        title.setTextSize(30);
        title.setShadowLayer(8, 0, 2, 0xAA000000);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setText("The Green Bin");
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout times = new LinearLayout(this);
        times.setOrientation(LinearLayout.VERTICAL);
        times.setGravity(Gravity.END);
        times.setPadding(0, 0, dp(16), 0);
        status = new TextView(this);
        status.setTextColor(0xFFC9D8C4);
        status.setTextSize(14);
        status.setGravity(Gravity.END);
        times.addView(status);
        clock = new TextView(this);
        clock.setTextColor(0xFFF2D38A);
        clock.setTextSize(16);
        clock.setGravity(Gravity.END);
        clock.setShadowLayer(6, 0, 1, 0xAA000000);
        times.addView(clock);
        inbox = new TextView(this);
        inbox.setTextColor(0xFFC9D8C4);
        inbox.setTextSize(13);
        inbox.setGravity(Gravity.END);
        inbox.setMaxLines(1);
        inbox.setEllipsize(TextUtils.TruncateAt.END);
        inbox.setMaxWidth(dp(560));
        inbox.setVisibility(View.GONE);
        times.addView(inbox);
        header.addView(times);
        refresh = new Button(this);
        refresh.setText("Refresh");
        refresh.setTextSize(16);
        refresh.setAllCaps(false);
        refresh.setTextColor(Color.WHITE);
        refresh.setBackground(focusBg(CARD, false));
        refresh.setPadding(dp(20), dp(8), dp(20), dp(8));
        refresh.setOnFocusChangeListener((v, f) -> v.setBackground(focusBg(f ? CARD_FOCUS : CARD, f)));
        refresh.setOnClickListener(v -> fetch(true));
        header.addView(refresh);
        content.addView(header);

        // Detail of the focused item
        detailTitle = new TextView(this);
        detailTitle.setTextColor(ACCENT);
        detailTitle.setTextSize(20);
        detailTitle.setTypeface(Typeface.DEFAULT_BOLD);
        detailTitle.setSingleLine(true);
        detailTitle.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams dtl = new LinearLayout.LayoutParams(-1, -2);
        dtl.topMargin = dp(10);
        content.addView(detailTitle, dtl);
        detailBody = new TextView(this);
        detailBody.setTextColor(0xFFE4EDE0);
        detailBody.setTextSize(15);
        detailBody.setMaxLines(2);
        detailBody.setMinLines(2);
        detailBody.setEllipsize(TextUtils.TruncateAt.END);
        content.addView(detailBody, new LinearLayout.LayoutParams(-1, -2));

        rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setClipChildren(false);
        content.addView(rows, new LinearLayout.LayoutParams(-1, -2));

        frame.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        setContentView(frame);

        Library cached = Library.loadCached(this);
        if (cached != null) render(cached);
        else status.setText("Loading your library…");
    }

    @Override
    protected void onResume() {
        super.onResume();
        main.removeCallbacks(tick);
        tick.run();
        fetch(false);
    }

    @Override
    protected void onPause() {
        super.onPause();
        main.removeCallbacks(tick);
    }

    private void fetch(boolean manual) {
        if (fetching) return;
        fetching = true;
        if (manual) status.setText("Refreshing…");
        new Thread(() -> {
            String json = null;
            String error = null;
            try {
                json = Library.fetch();
            } catch (Exception e) {
                error = e.getMessage();
            }
            final String inboxLine = Library.fetchInboxSummary();
            final String j = json, err = error;
            main.post(() -> {
                fetching = false;
                if (isFinishing()) return;
                if (inboxLine != null) {
                    inbox.setText(inboxLine);
                    inbox.setVisibility(View.VISIBLE);
                }
                if (j != null) {
                    Library.saveCache(this, j);
                    if (!j.equals(shownJson)) {
                        try { render(Library.parse(j)); } catch (Exception ignored) { }
                    }
                    status.setText("Updated " + DateFormat.getTimeFormat(this).format(new Date()));
                } else {
                    long at = Library.cachedAt(this);
                    status.setText(at > 0
                            ? "Offline – showing library from " + DateFormat.getTimeFormat(this).format(new Date(at))
                            : "Couldn't load library (" + err + "). Press Refresh to retry.");
                    if (shownJson == null) refresh.requestFocus();
                }
            });
        }).start();
    }

    private void render(Library lib) {
        shownJson = lib.raw;
        title.setText(lib.title);
        rows.removeAllViews();
        View first = null;
        int colorIndex = 0;
        for (Library.Category cat : lib.categories) {
            TextView name = new TextView(this);
            name.setText(cat.name);
            name.setTextColor(Color.WHITE);
            name.setTextSize(22);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(-1, -2);
            nl.topMargin = dp(18);
            rows.addView(name, nl);

            HorizontalScrollView hs = new HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            hs.setClipChildren(false);
            hs.setClipToPadding(false);
            hs.setPadding(dp(8), dp(12), dp(8), dp(12));
            LinearLayout strip = new LinearLayout(this);
            strip.setOrientation(LinearLayout.HORIZONTAL);
            strip.setClipChildren(false);
            hs.addView(strip);
            for (Library.Item item : cat.items) {
                View card = card(item, TILE_COLORS[colorIndex++ % TILE_COLORS.length]);
                strip.addView(card);
                if (first == null) first = card;
            }
            rows.addView(hs, new LinearLayout.LayoutParams(-1, -2));
        }
        if (lib.categories.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("Your library is empty. Ask Claude to add something!");
            empty.setTextColor(Color.WHITE);
            empty.setTextSize(20);
            empty.setPadding(0, dp(40), 0, 0);
            rows.addView(empty);
            detailTitle.setText("");
            detailBody.setText("");
            refresh.requestFocus();
        } else if (first != null) {
            first.requestFocus();
        }
    }

    private View card(final Library.Item item, int tileColor) {
        final LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setFocusable(true);
        card.setClickable(true);
        card.setBackground(focusBg(CARD, false));
        int pad = dp(4);
        card.setPadding(pad, pad, pad, dp(8));
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(dp(264), -2);
        cl.setMargins(dp(8), 0, dp(8), 0);
        card.setLayoutParams(cl);

        FrameLayout thumb = new FrameLayout(this);
        GradientDrawable tile = new GradientDrawable();
        tile.setColor(tileColor);
        tile.setCornerRadius(dp(8));
        thumb.setBackground(tile);
        TextView letter = new TextView(this);
        letter.setText(badge(item));
        letter.setTextColor(0xCCFFFFFF);
        letter.setTextSize(26);
        letter.setTypeface(Typeface.DEFAULT_BOLD);
        letter.setGravity(Gravity.CENTER);
        letter.setPadding(dp(12), 0, dp(12), 0);
        letter.setMaxLines(2);
        letter.setEllipsize(TextUtils.TruncateAt.END);
        thumb.addView(letter, new FrameLayout.LayoutParams(-1, -1));
        ImageView img = new ImageView(this);
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.addView(img, new FrameLayout.LayoutParams(-1, -1));
        TextView type = new TextView(this);
        type.setText(item.typeLabel());
        type.setTextColor(Color.WHITE);
        type.setTextSize(12);
        type.setBackgroundColor(0xB0000000);
        type.setPadding(dp(8), dp(3), dp(8), dp(3));
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        tl.setMargins(0, 0, dp(6), dp(6));
        thumb.addView(type, tl);
        card.addView(thumb, new LinearLayout.LayoutParams(-1, dp(144)));

        String t = item.thumbnail();
        if (t != null) images.load(t, img);

        TextView name = new TextView(this);
        name.setText(item.title);
        name.setTextColor(Color.WHITE);
        name.setTextSize(16);
        name.setMaxLines(2);
        name.setMinLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setPadding(dp(6), dp(6), dp(6), 0);
        card.addView(name);

        card.setOnFocusChangeListener((v, focused) -> {
            v.setBackground(focusBg(focused ? CARD_FOCUS : CARD, focused));
            float s = focused ? 1.07f : 1f;
            v.animate().scaleX(s).scaleY(s).setDuration(120).start();
            v.setElevation(focused ? dp(8) : 0);
            if (focused) {
                detailTitle.setText(item.title);
                String fallback = "series".equals(item.type)
                        ? item.seasons.size() + " season(s) • " + item.episodeCount() + " episode(s)"
                        : item.typeLabel() + " • " + item.url;
                detailBody.setText(item.description.isEmpty() ? fallback : item.description);
            }
        });
        card.setOnClickListener(v -> Launcher.open(this, item));
        return card;
    }

    private static String badge(Library.Item item) {
        if (item.title == null || item.title.isEmpty()) return "▶";
        return item.title;
    }

    private GradientDrawable focusBg(int color, boolean focused) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(12));
        if (focused) d.setStroke(dp(3), ACCENT);
        return d;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
