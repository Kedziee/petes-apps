package com.pete.greenbinadd;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Setup (GitHub token), inbox status, and add-by-hand. */
public class MainActivity extends Activity {

    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView tokenStatus, inboxText;
    private EditText tokenField, linkField;
    private LinearLayout col;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF14241A);
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int p = dp(20);
        col.setPadding(p, p, p, p);
        scroll.addView(col);

        heading("Green Bin: Add", 26);
        text("Share any link from Chrome, YouTube, TikTok, the Archive… and pick one of these in the share menu:\n\n"
                + "• Green Bin: find it – Claude finds the full movie or show (free, legit sources) and adds it with cover art. "
                + "If only clips exist, it's skipped.\n"
                + "• Green Bin: add page – adds the web page to your Web row right now.", 15);

        heading("1. GitHub token", 20);
        text("One-time setup. Create a fine-grained token limited to petes-apps:\n"
                + "Repository access → Only select repositories → petes-apps\n"
                + "Permissions → Repository → Contents → Read and write\n"
                + "Then copy the token and paste it below. It stays on this phone.", 14);
        Button open = button("Open GitHub token page");
        open.setOnClickListener(v -> startActivity(new Intent(Intent.ACTION_VIEW,
                Uri.parse("https://github.com/settings/personal-access-tokens/new"))));
        tokenField = new EditText(this);
        tokenField.setHint("github_pat_…");
        tokenField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        tokenField.setTextColor(Color.WHITE);
        tokenField.setHintTextColor(0xFF7F9A84);
        tokenField.setSingleLine(true);
        col.addView(tokenField);
        Button save = button("Save & test");
        save.setOnClickListener(v -> {
            String t = tokenField.getText().toString().trim();
            if (!t.isEmpty()) GitHub.saveToken(this, t);
            tokenField.setText("");
            test();
        });
        tokenStatus = text(GitHub.hasToken(this) ? "Token saved." : "No token yet.", 14);

        heading("2. Inbox", 20);
        inboxText = text("…", 14);
        Button refresh = button("Refresh inbox");
        refresh.setOnClickListener(v -> loadInbox());

        heading("Add a link by hand", 20);
        linkField = new EditText(this);
        linkField.setHint("Paste a link");
        linkField.setTextColor(Color.WHITE);
        linkField.setHintTextColor(0xFF7F9A84);
        linkField.setSingleLine(true);
        col.addView(linkField);
        Button find = button("Find it (Claude)");
        find.setOnClickListener(v -> handLink(false));
        Button page = button("Add page to Web");
        page.setOnClickListener(v -> handLink(true));

        setContentView(scroll);
        if (GitHub.hasToken(this)) loadInbox();
        else inboxText.setText("Save a token first.");
    }

    private void test() {
        if (!GitHub.hasToken(this)) { tokenStatus.setText("No token yet."); return; }
        tokenStatus.setText("Testing…");
        new Thread(() -> {
            String msg;
            try {
                GitHub.read(this, GitHub.INBOX);
                msg = "✓ Connected to petes-apps. You're set – use Share → Green Bin.";
            } catch (Exception e) {
                msg = "✗ " + e.getMessage();
            }
            final String m = msg;
            main.post(() -> { tokenStatus.setText(m); loadInbox(); });
        }).start();
    }

    private void loadInbox() {
        if (!GitHub.hasToken(this)) return;
        inboxText.setText("Loading…");
        new Thread(() -> {
            String s;
            try { s = GitHub.inboxStatus(this); } catch (Exception e) { s = "Couldn't load: " + e.getMessage(); }
            final String r = s;
            main.post(() -> inboxText.setText(r));
        }).start();
    }

    private void handLink(boolean addPage) {
        String typed = linkField.getText().toString().trim();
        String url = PageInfo.firstUrl(typed);
        if (url == null) { ShareActivity.toast(this, "That doesn't look like a link"); return; }
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setClassName(this, addPage ? "com.pete.greenbinadd.AddPage" : "com.pete.greenbinadd.FindIt");
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TEXT, typed);
        startActivity(i);
        linkField.setText("");
        main.postDelayed(this::loadInbox, 4000);
    }

    // ---- tiny UI helpers ----

    private TextView heading(String s, int size) {
        TextView t = text(s, size);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(0xFFF2D38A);
        t.setPadding(0, dp(18), 0, dp(6));
        return t;
    }

    private TextView text(String s, int size) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(0xFFE4EDE0);
        t.setTextIsSelectable(true);
        col.addView(t);
        return t;
    }

    private Button button(String s) {
        Button btn = new Button(this);
        btn.setText(s);
        btn.setAllCaps(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(6);
        col.addView(btn, lp);
        return btn;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
