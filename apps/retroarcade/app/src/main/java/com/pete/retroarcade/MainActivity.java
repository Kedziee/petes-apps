package com.pete.retroarcade;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** Category list on the left, searchable game grid on the right. D-pad / controller friendly. */
public class MainActivity extends Activity {

    static final int ORANGE = 0xFFE8642C, BG = 0xFF14101F, PANEL = 0xFF1F1830, CARD = 0xFF2A2140;

    /** Label, Internet Archive collection id. Special ids: _fav, _recent. */
    private static final String[][] CATEGORIES = {
            {"★ Favorites", "_fav"},
            {"⟲ Recently played", "_recent"},
            {"Arcade", "internetarcade"},
            {"Sega Genesis", "sega_genesis_library"},
            {"Sega Master System", "sega_sms_library"},
            {"Game Gear", "gamegear_library"},
            {"Atari 2600", "atari_2600_library"},
            {"Atari 5200", "atari_5200_library"},
            {"Atari 7800", "atari_7800_library"},
            {"Atari Lynx", "lynx-library"},
            {"TurboGrafx-16", "tg16_library"},
            {"ColecoVision", "coleco_colecovision_library"},
            {"Intellivision", "intellivision"},
            {"Neo Geo Pocket", "ngp_library"},
            {"WonderSwan", "wonderswan-library"},
            {"Vectrex", "vectrex"},
            {"Odyssey²", "library_magnavox_odyssey2"},
            {"MS-DOS (keyboard)", "softwarelibrary_msdos_games"},
    };

    private final List<Archive.Game> games = new ArrayList<>();
    private final List<Button> categoryButtons = new ArrayList<>();
    private GameAdapter adapter;
    private GridView grid;
    private TextView heading, status;
    private EditText search;
    private Library library;

    private String collection = "internetarcade";
    private String categoryLabel = "Arcade";
    private String query = "";
    private int page = 1;
    private boolean loading = false, hasMore = true;
    private int requestToken = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        library = new Library(this);
        getWindow().setBackgroundDrawable(new ColorDrawable(BG));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(BG);

        // Left: categories
        LinearLayout cats = new LinearLayout(this);
        cats.setOrientation(LinearLayout.VERTICAL);
        cats.setPadding(dp(20), dp(24), dp(12), dp(24));
        TextView logo = text("RETRO ARCADE", 26, true);
        logo.setTextColor(0xFFFFD23F);
        logo.setPadding(dp(8), 0, 0, dp(16));
        cats.addView(logo);
        for (String[] c : CATEGORIES) {
            Button b = new Button(this);
            b.setText(c[0]);
            b.setAllCaps(false);
            b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
            b.setTextColor(Color.WHITE);
            b.setBackground(states(Color.TRANSPARENT, ORANGE, true));
            b.setPadding(dp(14), dp(6), dp(14), dp(6));
            b.setMinHeight(dp(44));
            b.setMinimumHeight(dp(44));
            final String id = c[1], label = c[0];
            b.setOnClickListener(v -> selectCategory(id, label, true));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(250), ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(4);
            cats.addView(b, lp);
            categoryButtons.add(b);
        }
        ScrollView catScroll = new ScrollView(this);
        catScroll.setBackgroundColor(PANEL);
        catScroll.addView(cats);
        root.addView(catScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Right: heading, search, grid
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setPadding(dp(24), dp(20), dp(24), 0);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        heading = text("", 28, true);
        top.addView(heading, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        search = new EditText(this);
        search.setHint("Search this category…");
        search.setHintTextColor(0xFF8A80A0);
        search.setTextColor(Color.WHITE);
        search.setSingleLine(true);
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.setBackground(states(CARD, ORANGE, false));
        search.setPadding(dp(16), dp(10), dp(16), dp(10));
        search.setOnEditorActionListener((v, actionId, ev) -> {
            boolean enter = ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER && ev.getAction() == KeyEvent.ACTION_DOWN;
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE || enter) {
                runSearch();
                return true;
            }
            return false;
        });
        top.addView(search, new LinearLayout.LayoutParams(dp(360), ViewGroup.LayoutParams.WRAP_CONTENT));
        right.addView(top);

        status = text("", 16, false);
        status.setTextColor(0xFFB8AFCC);
        status.setPadding(0, dp(6), 0, dp(10));
        right.addView(status);

        grid = new GridView(this);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(dp(210));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setHorizontalSpacing(dp(16));
        grid.setVerticalSpacing(dp(16));
        grid.setSelector(new ColorDrawable(Color.TRANSPARENT));
        grid.setDrawSelectorOnTop(false);
        grid.setClipToPadding(false);
        grid.setPadding(dp(6), dp(6), dp(6), dp(24));
        adapter = new GameAdapter();
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((parent, view, pos, id) -> play(games.get(pos)));
        grid.setOnItemLongClickListener((parent, view, pos, id) -> {
            Archive.Game g = games.get(pos);
            boolean fav = library.toggleFavorite(g);
            Toast.makeText(this, fav ? "Added to Favorites" : "Removed from Favorites", Toast.LENGTH_SHORT).show();
            if ("_fav".equals(collection)) selectCategory("_fav", categoryLabel, false);
            else adapter.notifyDataSetChanged();
            return true;
        });
        grid.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView v, int state) { }
            @Override public void onScroll(AbsListView v, int first, int visible, int total) {
                if (total > 0 && first + visible >= total - 12) loadMore();
            }
        });
        right.addView(grid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        root.addView(right, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        setContentView(root);

        selectCategory("internetarcade", "Arcade", false);
        categoryButtons.get(2).requestFocus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (collection.startsWith("_")) selectCategory(collection, categoryLabel, false);
        else adapter.notifyDataSetChanged();
    }

    private void selectCategory(String id, String label, boolean focusGrid) {
        collection = id;
        categoryLabel = label;
        query = "";
        search.setText("");
        heading.setText(label.replace("★ ", "").replace("⟲ ", ""));
        search.setVisibility(id.startsWith("_") ? View.INVISIBLE : View.VISIBLE);
        games.clear();
        adapter.notifyDataSetChanged();
        page = 1;
        hasMore = true;
        loading = false;
        requestToken++;
        if (id.equals("_fav") || id.equals("_recent")) {
            games.addAll(id.equals("_fav") ? library.favorites() : library.recent());
            hasMore = false;
            adapter.notifyDataSetChanged();
            status.setText(games.isEmpty()
                    ? (id.equals("_fav") ? "No favorites yet. Hold OK (or A) on a game to add it." : "Nothing played yet.")
                    : games.size() + " games · hold OK to add/remove favorites");
        } else {
            loadMore();
        }
        if (focusGrid && !games.isEmpty()) grid.requestFocus();
    }

    private void runSearch() {
        query = search.getText().toString().trim();
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(search.getWindowToken(), 0);
        games.clear();
        adapter.notifyDataSetChanged();
        page = 1;
        hasMore = true;
        loading = false;
        requestToken++;
        loadMore();
    }

    private void loadMore() {
        if (loading || !hasMore || collection.startsWith("_")) return;
        loading = true;
        final int token = requestToken;
        status.setText(games.isEmpty() ? "Loading…" : games.size() + " games · loading more…");
        Archive.search(collection, query, page, (result, error) -> {
            if (token != requestToken) return;
            loading = false;
            if (error != null) {
                status.setText("Couldn't reach the Internet Archive. Pick the category again to retry.");
                return;
            }
            games.addAll(result);
            hasMore = result.size() >= Archive.PAGE_SIZE;
            page++;
            adapter.notifyDataSetChanged();
            if (games.isEmpty()) {
                status.setText(TextUtils.isEmpty(query) ? "No games found." : "No games match \"" + query + "\".");
            } else {
                status.setText(games.size() + (hasMore ? "+" : "") + " games"
                        + (TextUtils.isEmpty(query) ? "" : " matching \"" + query + "\"")
                        + " · OK to play · hold OK to favorite");
            }
        });
    }

    private void play(Archive.Game g) {
        library.played(g);
        Intent i = new Intent(this, GameActivity.class);
        i.putExtra("id", g.id);
        i.putExtra("title", g.title);
        startActivity(i);
    }

    private class GameAdapter extends BaseAdapter {
        @Override public int getCount() { return games.size(); }
        @Override public Object getItem(int i) { return games.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int pos, View convert, ViewGroup parent) {
            LinearLayout card;
            ImageView img;
            TextView title, sub;
            if (convert == null) {
                card = new LinearLayout(MainActivity.this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackground(cardStates());
                card.setPadding(dp(8), dp(8), dp(8), dp(10));
                img = new ImageView(MainActivity.this);
                img.setScaleType(ImageView.ScaleType.FIT_CENTER);
                img.setBackgroundColor(Color.BLACK);
                card.addView(img, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(140)));
                title = text("", 16, true);
                title.setMaxLines(2);
                title.setEllipsize(TextUtils.TruncateAt.END);
                title.setPadding(dp(4), dp(8), dp(4), 0);
                card.addView(title);
                sub = text("", 13, false);
                sub.setTextColor(0xFFB8AFCC);
                sub.setPadding(dp(4), dp(2), dp(4), 0);
                card.addView(sub);
                card.setTag(new View[]{img, title, sub});
            } else {
                card = (LinearLayout) convert;
                View[] v = (View[]) card.getTag();
                img = (ImageView) v[0];
                title = (TextView) v[1];
                sub = (TextView) v[2];
            }
            Archive.Game g = games.get(pos);
            title.setText(g.title);
            String meta = g.year;
            if (library.isFavorite(g.id)) meta = (meta.isEmpty() ? "" : meta + "  ") + "★";
            sub.setText(meta);
            Archive.thumb(g.id, img);
            return card;
        }
    }

    private StateListDrawable cardStates() {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_selected}, rounded(CARD, ORANGE));
        s.addState(new int[]{android.R.attr.state_pressed}, rounded(CARD, ORANGE));
        s.addState(new int[]{}, rounded(CARD, CARD));
        return s;
    }

    private StateListDrawable states(int fill, int focus, boolean fillOnFocus) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, rounded(fillOnFocus ? focus : fill, focus));
        s.addState(new int[]{android.R.attr.state_pressed}, rounded(fillOnFocus ? focus : fill, focus));
        s.addState(new int[]{}, rounded(fill, fill));
        return s;
    }

    private GradientDrawable rounded(int fill, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(10));
        d.setStroke(dp(3), stroke);
        return d;
    }

    TextView text(String s, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(Color.WHITE);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
