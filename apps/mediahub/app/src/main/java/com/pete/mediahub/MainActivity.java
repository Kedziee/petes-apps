package com.pete.mediahub;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputType;
import android.view.KeyEvent;
import android.widget.EditText;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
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
    private Button layoutBtn;

    // ---- layout editing ----
    private LibraryEditor editor;
    private JSONObject doc;              // local copy of the library being shown
    private Library shown;               // parsed version of doc
    private String movingKey = null;     // tile being moved (move mode)
    private String movingRow = null;     // row being moved (row-move mode)
    private String moveFromCat = null;   // where the moving tile started
    private String snapshot = null;      // doc before the move, for Back = cancel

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
        layoutBtn = new Button(this);
        layoutBtn.setText("Layout");
        layoutBtn.setTextSize(16);
        layoutBtn.setAllCaps(false);
        layoutBtn.setTextColor(Color.WHITE);
        layoutBtn.setBackground(focusBg(CARD, false));
        layoutBtn.setPadding(dp(20), dp(8), dp(20), dp(8));
        layoutBtn.setOnFocusChangeListener((v, f) -> v.setBackground(focusBg(f ? CARD_FOCUS : CARD, f)));
        layoutBtn.setOnClickListener(v -> layoutMenu());
        LinearLayout.LayoutParams lbl = new LinearLayout.LayoutParams(-2, -2);
        lbl.rightMargin = dp(10);
        header.addView(layoutBtn, lbl);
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

        editor = new LibraryEditor(this);
        Library cached = Library.loadCached(this);
        if (cached != null) show(cached.raw, null);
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
                    if (!j.equals(shownJson) && movingKey == null && movingRow == null) {
                        show(j, focusedKey());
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

    /** Shows a library JSON text, keeping focus on the tile with focusKey if it's still there. */
    private void show(String json, String focusKey) {
        try {
            doc = new JSONObject(json);
            shown = Library.parse(json);
            shownJson = json;
            render(shown, focusKey);
        } catch (Exception ignored) {
        }
    }

    /** Re-renders the local doc after a local edit. */
    private void showLocal(String focusKey) {
        try {
            String text = doc.toString();
            shown = Library.parse(text);
            render(shown, focusKey);
        } catch (Exception ignored) {
        }
    }

    private String focusedKey() {
        View f = getCurrentFocus();
        return f != null && f.getTag() instanceof String ? (String) f.getTag() : null;
    }

    private void render(Library lib, String focusKey) {
        title.setText(lib.title);
        rows.removeAllViews();
        View first = null, wanted = null;
        int colorIndex = 0;
        boolean any = false;
        for (Library.Category cat : lib.categories) {
            boolean rowMoving = cat.name.equals(movingRow);
            if (cat.items.isEmpty() && movingKey == null && !rowMoving) {
                // empty rows only show their name, so tiles can be moved into them
                TextView name = rowTitle(cat.name + "  (empty – move tiles here, or delete it under Layout)", false);
                name.setAlpha(0.6f);
                rows.addView(name);
                continue;
            }
            any = true;
            rows.addView(rowTitle((rowMoving ? "▲ ▼  " : "") + cat.name, rowMoving));

            HorizontalScrollView hs = new HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            hs.setClipChildren(false);
            hs.setClipToPadding(false);
            hs.setPadding(dp(8), dp(12), dp(8), dp(12));
            LinearLayout strip = new LinearLayout(this);
            strip.setOrientation(LinearLayout.HORIZONTAL);
            strip.setClipChildren(false);
            strip.setMinimumHeight(dp(40));
            hs.addView(strip);
            for (Library.Item item : cat.items) {
                View card = card(item, cat, TILE_COLORS[colorIndex++ % TILE_COLORS.length]);
                strip.addView(card);
                if (first == null) first = card;
                if (item.key().equals(focusKey)) wanted = card;
            }
            rows.addView(hs, new LinearLayout.LayoutParams(-1, -2));
        }
        if (!any) {
            TextView empty = new TextView(this);
            empty.setText("Your library is empty. Ask Claude to add something!");
            empty.setTextColor(Color.WHITE);
            empty.setTextSize(20);
            empty.setPadding(0, dp(40), 0, 0);
            rows.addView(empty);
            detailTitle.setText("");
            detailBody.setText("");
            refresh.requestFocus();
        } else if (wanted != null) {
            wanted.requestFocus();
        } else if (first != null && (focusKey != null || getCurrentFocus() == null
                || !(getCurrentFocus() instanceof Button))) {
            first.requestFocus();
        }
    }

    private TextView rowTitle(String text, boolean highlight) {
        TextView name = new TextView(this);
        name.setText(text);
        name.setTextColor(highlight ? ACCENT : Color.WHITE);
        name.setTextSize(22);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setShadowLayer(6, 0, 1, 0xAA000000);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(-1, -2);
        nl.topMargin = dp(18);
        name.setLayoutParams(nl);
        return name;
    }

    /** Tile width/height in dp for a row's style and size. */
    private static int[] dims(String style, String size) {
        boolean poster = "poster".equals(style);
        switch (size) {
            case "small": return poster ? new int[]{120, 180} : new int[]{200, 112};
            case "large": return poster ? new int[]{210, 315} : new int[]{352, 198};
            default: return poster ? new int[]{160, 240} : new int[]{264, 148};
        }
    }

    private View card(final Library.Item item, final Library.Category cat, int tileColor) {
        int[] d = dims(cat.style, cat.size);
        boolean small = "small".equals(cat.size);
        final boolean moving = item.key().equals(movingKey);
        final LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setFocusable(true);
        card.setClickable(true);
        card.setLongClickable(true);
        card.setTag(item.key());
        card.setBackground(moving ? movingBg() : focusBg(CARD, false));
        int pad = dp(4);
        card.setPadding(pad, pad, pad, dp(8));
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(dp(d[0]), -2);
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
        letter.setTextSize(small ? 16 : 24);
        letter.setTypeface(Typeface.DEFAULT_BOLD);
        letter.setGravity(Gravity.CENTER);
        letter.setPadding(dp(10), 0, dp(10), 0);
        letter.setMaxLines(3);
        letter.setEllipsize(TextUtils.TruncateAt.END);
        thumb.addView(letter, new FrameLayout.LayoutParams(-1, -1));
        ImageView img = new ImageView(this);
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.addView(img, new FrameLayout.LayoutParams(-1, -1));
        TextView type = new TextView(this);
        type.setText(moving ? "MOVING" : item.typeLabel());
        type.setTextColor(moving ? 0xFF14241A : Color.WHITE);
        type.setTextSize(small ? 10 : 12);
        type.setBackgroundColor(moving ? 0xFF7FD69A : 0xB0000000);
        type.setPadding(dp(8), dp(3), dp(8), dp(3));
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        tl.setMargins(0, 0, dp(6), dp(6));
        thumb.addView(type, tl);
        card.addView(thumb, new LinearLayout.LayoutParams(-1, dp(d[1])));

        String t = item.thumbnail();
        if (t != null) images.load(t, img);

        TextView name = new TextView(this);
        name.setText(item.title);
        name.setTextColor(Color.WHITE);
        name.setTextSize(small ? 13 : 16);
        name.setMaxLines(2);
        name.setMinLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setPadding(dp(6), dp(6), dp(6), 0);
        card.addView(name);

        card.setOnFocusChangeListener((v, focused) -> {
            if (!item.key().equals(movingKey)) v.setBackground(focusBg(focused ? CARD_FOCUS : CARD, focused));
            float s = focused ? 1.07f : 1f;
            v.animate().scaleX(s).scaleY(s).setDuration(120).start();
            v.setElevation(focused ? dp(8) : 0);
            if (focused && movingKey == null && movingRow == null) {
                detailTitle.setText(item.title);
                String fallback = "series".equals(item.type)
                        ? item.seasons.size() + " season(s) • " + item.episodeCount() + " episode(s)"
                        : item.typeLabel() + " • " + item.url;
                detailBody.setText((item.description.isEmpty() ? fallback : item.description)
                        + "\n(Hold OK or press ≡ for Move / Remove / Row options)");
            }
        });
        card.setOnClickListener(v -> {
            if (movingKey == null && movingRow == null) Launcher.open(this, item);
        });
        card.setOnLongClickListener(v -> {
            if (movingKey == null && movingRow == null) tileMenu(item, cat.name);
            return true;
        });
        return card;
    }

    // =====================================================================
    // Layout editing
    // =====================================================================

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (movingKey != null || movingRow != null) {
            boolean ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
                    || code == KeyEvent.KEYCODE_NUMPAD_ENTER || code == KeyEvent.KEYCODE_BUTTON_A;
            boolean arrow = code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT
                    || code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN;
            if (code == KeyEvent.KEYCODE_BACK) {
                if (down && e.getRepeatCount() == 0) cancelMove();
                return true;
            }
            if (ok) {
                if (!down && e.getRepeatCount() == 0) finishMove(); // on release, so the press isn't a click
                return true;
            }
            if (arrow) {
                if (down) {
                    if (movingKey != null) nudgeTile(code);
                    else nudgeRow(code);
                }
                return true;
            }
            return true; // ignore other keys while moving
        }
        if (code == KeyEvent.KEYCODE_MENU && down && e.getRepeatCount() == 0) {
            String key = focusedKey();
            Library.Category cat = key == null ? null : catOf(key);
            if (cat != null) {
                for (Library.Item it : cat.items) if (it.key().equals(key)) { tileMenu(it, cat.name); return true; }
            }
            layoutMenu();
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    private Library.Category catOf(String key) {
        if (shown == null) return null;
        for (Library.Category c : shown.categories)
            for (Library.Item it : c.items) if (it.key().equals(key)) return c;
        return null;
    }

    private int indexOf(Library.Category c, String key) {
        for (int i = 0; i < c.items.size(); i++) if (c.items.get(i).key().equals(key)) return i;
        return -1;
    }

    private int rowIndex(String name) {
        for (int i = 0; i < shown.categories.size(); i++) if (shown.categories.get(i).name.equals(name)) return i;
        return -1;
    }

    private void tileMenu(final Library.Item item, final String catName) {
        final List<String> labels = new ArrayList<>();
        final List<Runnable> actions = new ArrayList<>();
        labels.add("Move this tile (arrows)");           actions.add(() -> startMove(item, catName));
        labels.add("Move to row…");                      actions.add(() -> moveToRowMenu(item, catName));
        labels.add("Remove from The Green Bin…");        actions.add(() -> confirmRemove(item, catName));
        labels.add("Row “" + catName + "” options…");    actions.add(() -> rowMenu(catName));
        labels.add("Add a new row…");                    actions.add(this::addRowPrompt);
        labels.add("Editing setup (GitHub token)…");     actions.add(() -> tokenSetup(null));
        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle(item.title)
                .setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run())
                .show();
    }

    private void layoutMenu() {
        final List<String> labels = new ArrayList<>();
        final List<Runnable> actions = new ArrayList<>();
        labels.add("Row options…");                   actions.add(this::pickRowForOptions);
        labels.add("Add a new row…");                 actions.add(this::addRowPrompt);
        labels.add("Editing setup (GitHub token)…");  actions.add(() -> tokenSetup(null));
        labels.add("How to edit");                    actions.add(this::help);
        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle("Layout")
                .setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run())
                .show();
    }

    private void help() {
        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle("How to edit")
                .setMessage("Hold OK on a tile (or press ≡ Menu) to move it, send it to another row, remove it, "
                        + "or change its row.\n\nMove mode: ◀ ▶ move the tile along the row, ▲ ▼ move it to the row "
                        + "above or below, OK places it, Back cancels.\n\nRow options: move the row up or down, rename it, "
                        + "wide or poster tiles, small / medium / large, or delete it.\n\nChanges save to your online "
                        + "library, so your phone and Claude see them too.")
                .setPositiveButton("OK", null)
                .show();
    }

    private void pickRowForOptions() {
        if (shown == null || shown.categories.isEmpty()) return;
        final String[] names = new String[shown.categories.size()];
        for (int i = 0; i < names.length; i++) names[i] = shown.categories.get(i).name;
        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle("Which row?")
                .setItems(names, (d, which) -> rowMenu(names[which]))
                .show();
    }

    private void rowMenu(final String catName) {
        final List<String> labels = new ArrayList<>();
        final List<Runnable> actions = new ArrayList<>();
        Library.Category cat = shown.categories.get(Math.max(0, rowIndex(catName)));
        if (!cat.items.isEmpty()) { labels.add("Move this row (▲ ▼)"); actions.add(() -> startRowMove(catName)); }
        labels.add("Move row to the top");    actions.add(() -> edit(LibraryEditor.placeRow(catName, 0), null));
        labels.add("Move row to the bottom"); actions.add(() -> edit(LibraryEditor.placeRow(catName, 9999), null));
        labels.add("Rename row…");            actions.add(() -> askText("Rename row", catName, name -> {
            if (!name.equals(catName) && rowIndex(name) < 0) edit(LibraryEditor.renameRow(catName, name), focusedKey());
        }));
        labels.add("Tile style: Wide " + ("wide".equals(cat.style) ? "✓" : ""));
        actions.add(() -> edit(LibraryEditor.setRowLook(catName, "wide", null), focusedKey()));
        labels.add("Tile style: Poster (tall) " + ("poster".equals(cat.style) ? "✓" : ""));
        actions.add(() -> edit(LibraryEditor.setRowLook(catName, "poster", null), focusedKey()));
        for (final String sz : new String[]{"small", "medium", "large"}) {
            labels.add("Tile size: " + Character.toUpperCase(sz.charAt(0)) + sz.substring(1) + (sz.equals(cat.size) ? " ✓" : ""));
            actions.add(() -> edit(LibraryEditor.setRowLook(catName, null, sz), focusedKey()));
        }
        labels.add("Delete row…");            actions.add(() -> confirmDeleteRow(catName));
        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle("Row: " + catName)
                .setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run())
                .show();
    }

    private void moveToRowMenu(final Library.Item item, final String fromCat) {
        final List<String> names = new ArrayList<>();
        for (Library.Category c : shown.categories) if (!c.name.equals(fromCat)) names.add(c.name);
        names.add("+ New row…");
        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle("Move “" + item.title + "” to")
                .setItems(names.toArray(new String[0]), (d, which) -> {
                    if (which == names.size() - 1) {
                        askText("New row name", "", name -> {
                            if (rowIndex(name) < 0)
                                edit(LibraryEditor.placeItem(fromCat, item.key(), name, 9999, item.title), item.key());
                        });
                    } else {
                        edit(LibraryEditor.placeItem(fromCat, item.key(), names.get(which), 9999, item.title), item.key());
                    }
                })
                .show();
    }

    private void confirmRemove(final Library.Item item, final String catName) {
        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle("Remove “" + item.title + "”?")
                .setMessage("It comes out of your Green Bin library (from row “" + catName + "”).")
                .setPositiveButton("Remove", (d, w) -> edit(LibraryEditor.removeItem(catName, item.key(), item.title), null))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void confirmDeleteRow(final String catName) {
        int n = shown.categories.get(Math.max(0, rowIndex(catName))).items.size();
        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle("Delete row “" + catName + "”?")
                .setMessage(n == 0 ? "The row is empty." : "This also removes its " + n + " tile(s) from your library. "
                        + "To keep them, move them to another row first.")
                .setPositiveButton("Delete", (d, w) -> edit(LibraryEditor.deleteRow(catName), null))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void addRowPrompt() {
        askText("New row name", "", name -> {
            if (rowIndex(name) >= 0) { toast("There's already a row called " + name); return; }
            edit(LibraryEditor.addRow(name, 9999), focusedKey());
            toast("Row added at the bottom. Move tiles into it with Move to row…");
        });
    }

    interface TextResult { void got(String s); }

    private void askText(String title, String initial, final TextResult r) {
        final EditText field = new EditText(this);
        field.setSingleLine(true);
        field.setText(initial);
        field.setSelection(field.getText().length());
        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle(title)
                .setView(field)
                .setPositiveButton("OK", (d, w) -> {
                    String s = field.getText().toString().trim();
                    if (!s.isEmpty()) r.got(s);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void tokenSetup(final Runnable then) {
        final List<String> labels = new ArrayList<>();
        labels.add("Pair with my phone (Green Bin: Add) – easiest");
        labels.add("Paste the token myself…");
        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle(editor.hasToken() ? "Editing setup (already set up – this replaces it)" : "Editing setup")
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    if (which == 0) pairWithPhone(then);
                    else pasteToken(then);
                })
                .show();
    }

    /** Phone app sends its saved token over the home Wi-Fi after both sides prove the 4-digit code. */
    private void pairWithPhone(final Runnable then) {
        final AlertDialog[] dlg = new AlertDialog[1];
        final PairServer server = new PairServer(this, new PairServer.Listener() {
            public void paired(String token) {
                if (dlg[0] != null) dlg[0].dismiss();
                editor.saveToken(token);
                toast("Got the key from your phone. Testing…");
                editor.test((x, err) -> {
                    if (err != null) { toast(err); return; }
                    toast("✓ Paired. You can edit the layout now.");
                    if (then != null) then.run();
                });
            }
            public void failed(String why) {
                if (dlg[0] != null) dlg[0].dismiss();
                toast(why);
            }
        });
        String addr = server.start();
        if (addr == null && PairServer.localIp() == null) {
            toast("Couldn't start pairing – is the TV on Wi-Fi/Ethernet?");
            server.stop();
            return;
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(8), dp(24), dp(8));
        TextView how = new TextView(this);
        how.setTextColor(0xFFE4EDE0);
        how.setTextSize(17);
        how.setText("On your phone, open Green Bin: Add and tap “Send key to TV”, then type this code:");
        box.addView(how);
        TextView big = new TextView(this);
        big.setText(server.code.charAt(0) + " " + server.code.charAt(1) + " " + server.code.charAt(2) + " " + server.code.charAt(3));
        big.setTextColor(ACCENT);
        big.setTextSize(56);
        big.setTypeface(Typeface.DEFAULT_BOLD);
        big.setGravity(Gravity.CENTER);
        big.setPadding(0, dp(12), 0, dp(12));
        box.addView(big);
        TextView small = new TextView(this);
        small.setTextColor(0xFFA9BDA4);
        small.setTextSize(14);
        small.setText("Phone and TV must be on the same home network.\nIf the phone can't find the TV, type this address there: "
                + (addr == null ? "(unknown)" : addr));
        box.addView(small);
        dlg[0] = new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle("Pair with your phone")
                .setView(box)
                .setNegativeButton("Cancel", null)
                .setOnDismissListener(d -> server.stop())
                .show();
    }

    private void pasteToken(final Runnable then) {
        final EditText field = new EditText(this);
        field.setSingleLine(true);
        field.setHint("github_pat_…");
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle("Paste your GitHub token")
                .setMessage("Tip: open the Fire TV or Google TV remote app on your phone, select the box below, "
                        + "and paste with the phone's keyboard.")
                .setView(field)
                .setPositiveButton("Save & test", (d, w) -> {
                    String t = field.getText().toString().trim();
                    if (t.isEmpty()) return;
                    editor.saveToken(t);
                    toast("Testing token…");
                    editor.test((x, err) -> {
                        if (err != null) { toast(err); return; }
                        toast("✓ Connected. You can edit the layout now.");
                        if (then != null) then.run();
                    });
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Applies an edit locally right away, then saves it online. */
    private void edit(final LibraryEditor.Op op, final String focusKey) {
        if (!editor.hasToken()) { tokenSetup(() -> edit(op, focusKey)); return; }
        if (doc == null) { toast("Library isn't loaded yet – press Refresh first."); return; }
        try {
            op.apply(doc);
        } catch (Exception e) {
            toast("Couldn't do that: " + e.getMessage());
            return;
        }
        showLocal(focusKey);
        save(op);
    }

    private void save(LibraryEditor.Op op) {
        status.setText("Saving…");
        editor.submit(op, (json, err) -> {
            if (isFinishing()) return;
            if (err != null) {
                status.setText("Not saved: " + err);
                toast("Not saved: " + err);
                fetch(false); // put the screen back to what's really saved
                return;
            }
            Library.saveCache(this, json);
            String key = focusedKey();
            boolean same;
            try { same = new JSONObject(json).toString().equals(doc.toString()); } catch (Exception e) { same = false; }
            if (movingKey == null && movingRow == null) {
                if (same) { shownJson = json; try { doc = new JSONObject(json); } catch (Exception ignored) { } }
                else show(json, key);
            }
            status.setText("Saved ✓ " + DateFormat.getTimeFormat(this).format(new Date()));
        });
    }

    // ---- move mode: tile ----

    private void startMove(Library.Item item, String catName) {
        if (!editor.hasToken()) { tokenSetup(() -> startMove(item, catName)); return; }
        if (doc == null) return;
        snapshot = doc.toString();
        movingKey = item.key();
        moveFromCat = catName;
        detailTitle.setText("Moving “" + item.title + "”");
        detailBody.setText("◀ ▶ along the row   ▲ ▼ to another row   OK = place it   Back = cancel");
        showLocal(movingKey);
    }

    private void nudgeTile(int code) {
        Library.Category cat = catOf(movingKey);
        if (cat == null) return;
        int i = indexOf(cat, movingKey);
        int r = rowIndex(cat.name);
        String toCat = cat.name;
        int toIndex = i;
        if (code == KeyEvent.KEYCODE_DPAD_LEFT) toIndex = Math.max(0, i - 1);
        else if (code == KeyEvent.KEYCODE_DPAD_RIGHT) toIndex = Math.min(cat.items.size() - 1, i + 1);
        else {
            int nr = r + (code == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1);
            if (nr < 0 || nr >= shown.categories.size()) return;
            toCat = shown.categories.get(nr).name;
            toIndex = Math.min(i, shown.categories.get(nr).items.size());
        }
        if (toCat.equals(cat.name) && toIndex == i) return;
        Library.Item item = cat.items.get(i);
        try {
            LibraryEditor.placeItem(cat.name, movingKey, toCat, toIndex, item.title).apply(doc);
        } catch (Exception ignored) {
        }
        showLocal(movingKey);
    }

    private void finishMove() {
        if (movingRow != null) { finishRowMove(); return; }
        Library.Category cat = catOf(movingKey);
        String key = movingKey, from = moveFromCat, title = "";
        int index = 0;
        if (cat != null) {
            index = indexOf(cat, key);
            title = cat.items.get(index).title;
        }
        boolean changed = !doc.toString().equals(snapshot);
        movingKey = null;
        moveFromCat = null;
        snapshot = null;
        showLocal(key);
        if (changed && cat != null) save(LibraryEditor.placeItem(from, key, cat.name, index, title));
        else status.setText("Nothing moved");
    }

    private void cancelMove() {
        String key = movingKey;
        try { doc = new JSONObject(snapshot); } catch (Exception ignored) { }
        movingKey = null;
        movingRow = null;
        moveFromCat = null;
        snapshot = null;
        showLocal(key != null ? key : focusedKey());
        status.setText("Move cancelled");
    }

    // ---- move mode: row ----

    private void startRowMove(String catName) {
        if (!editor.hasToken()) { tokenSetup(() -> startRowMove(catName)); return; }
        snapshot = doc.toString();
        movingRow = catName;
        detailTitle.setText("Moving row “" + catName + "”");
        detailBody.setText("▲ ▼ move the row   OK = place it   Back = cancel");
        showLocal(focusedKey());
    }

    private void nudgeRow(int code) {
        if (code != KeyEvent.KEYCODE_DPAD_UP && code != KeyEvent.KEYCODE_DPAD_DOWN) return;
        int r = rowIndex(movingRow);
        int nr = r + (code == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1);
        if (r < 0 || nr < 0 || nr >= shown.categories.size()) return;
        String key = focusedKey();
        try { LibraryEditor.placeRow(movingRow, nr).apply(doc); } catch (Exception ignored) { }
        showLocal(key);
        View f = getCurrentFocus();
        if (f != null) f.post(() -> f.requestRectangleOnScreen(new android.graphics.Rect(0, -dp(80), f.getWidth(), f.getHeight() + dp(40))));
    }

    private void finishRowMove() {
        String name = movingRow;
        int index = rowIndex(name);
        boolean changed = !doc.toString().equals(snapshot);
        movingRow = null;
        snapshot = null;
        showLocal(focusedKey());
        if (changed) save(LibraryEditor.placeRow(name, index));
        else status.setText("Nothing moved");
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private GradientDrawable movingBg() {
        GradientDrawable d = new GradientDrawable();
        d.setColor(0xF02C5139);
        d.setCornerRadius(dp(12));
        d.setStroke(dp(4), 0xFF7FD69A, dp(10), dp(6));
        return d;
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
