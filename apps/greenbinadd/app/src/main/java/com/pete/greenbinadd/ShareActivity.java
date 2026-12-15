package com.pete.greenbinadd;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

/**
 * Invisible share target. Shown twice in the share sheet through activity-aliases:
 *  "Green Bin: find it"  -> puts the link in the inbox for Claude
 *  "Green Bin: add page" -> adds the page to the Web row right now
 */
public class ShareActivity extends Activity {

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        final Context app = getApplicationContext();
        final boolean addPage = getComponentName().getClassName().endsWith("AddPage");
        Intent in = getIntent();
        final String text = in.getStringExtra(Intent.EXTRA_TEXT);
        final String subject = in.getStringExtra(Intent.EXTRA_SUBJECT);
        String found = PageInfo.firstUrl(text);
        if (found == null && in.getData() != null) found = in.getData().toString();
        final String url = found;
        finish();

        if (!GitHub.hasToken(app)) {
            toast(app, "Set up Green Bin: Add first (paste your GitHub token).");
            Intent setup = new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(setup);
            return;
        }
        if (url == null) {
            toast(app, "Green Bin: no link found in what you shared.");
            return;
        }
        toast(app, addPage ? "Green Bin: adding page…" : "Green Bin: sending to Claude…");
        new Thread(() -> {
            try {
                if (addPage) {
                    PageInfo.Info info = PageInfo.fetch(url, subject);
                    boolean added = GitHub.addPage(app, info, "Web");
                    toast(app, added ? "Added to Web: " + info.title : "Already in your Web row");
                } else {
                    String note = text == null ? "" : text;
                    if (subject != null && !subject.isEmpty() && !note.contains(subject)) note = subject + "\n" + note;
                    boolean added = GitHub.addToInbox(app, url, note, "phone");
                    toast(app, added ? "In the inbox. Claude will look for the full movie or show."
                            : "That link is already waiting in the inbox");
                }
            } catch (Exception e) {
                toast(app, "Green Bin failed: " + e.getMessage());
            }
        }).start();
    }

    static void toast(final Context c, final String msg) {
        new Handler(Looper.getMainLooper()).post(() -> Toast.makeText(c, msg, Toast.LENGTH_LONG).show());
    }
}
