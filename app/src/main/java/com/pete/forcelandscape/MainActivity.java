package com.pete.forcelandscape;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity {

    private TextView status;
    private Button grantButton;

    static String modeName(int mode) {
        switch (mode) {
            case ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE: return "Landscape (auto-flip)";
            case ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE: return "Landscape (fixed)";
            case ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE: return "Reverse landscape";
            case ActivityInfo.SCREEN_ORIENTATION_PORTRAIT: return "Portrait";
            default: return "Custom";
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        root.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView title = new TextView(this);
        title.setText("Force Landscape");
        title.setTextSize(24);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        status = new TextView(this);
        status.setTextSize(16);
        status.setPadding(0, pad / 2, 0, pad);
        root.addView(status);

        grantButton = addButton(root, "1. Grant \"Display over other apps\"", () ->
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName()))));

        addButton(root, "Landscape (auto-flip)", () ->
                go(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE));
        addButton(root, "Landscape (fixed)", () ->
                go(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE));
        addButton(root, "Reverse landscape", () ->
                go(ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE));
        addButton(root, "Portrait", () ->
                go(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT));
        addButton(root, "STOP (back to normal)", () -> {
            OrientationService.stop(this);
            status.postDelayed(this::refresh, 300);
        });

        TextView tip = new TextView(this);
        tip.setPadding(0, pad, 0, 0);
        tip.setText("Tip: add the \"Landscape\" tile to Quick Settings "
                + "(pull down twice > pencil/edit) for one-tap on/off.");
        root.addView(tip);

        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        setContentView(sv);

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        }
    }

    private Button addButton(LinearLayout parent, String text, Runnable action) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = 8;
        parent.addView(b, lp);
        return b;
    }

    private void go(int mode) {
        if (!Settings.canDrawOverlays(this)) {
            status.setText("Grant \"Display over other apps\" first (button 1).");
            return;
        }
        OrientationService.start(this, mode);
        status.postDelayed(this::refresh, 300);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        boolean granted = Settings.canDrawOverlays(this);
        grantButton.setEnabled(!granted);
        grantButton.setText(granted ? "Overlay permission granted ✓"
                : "1. Grant \"Display over other apps\"");
        if (!granted) {
            status.setText("Status: needs permission");
        } else if (OrientationService.running) {
            status.setText("Status: ON – " + modeName(OrientationService.savedMode(this)));
        } else {
            status.setText("Status: OFF (normal rotation)");
        }
    }
}
