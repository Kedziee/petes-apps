package com.pete.earthcamdream;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** TV-friendly settings screen (D-pad navigable). Also the screensaver's settings page. */
public class SettingsActivity extends Activity {

    private static final int ORANGE = 0xFFE8642C;

    private CamStore store;
    private EditText cams, rotate, station;
    private CheckBox shuffle, crop, clock, radar;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new CamStore(this);
        int pad = dp(32);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad * 2, pad, pad * 2, pad);
        root.setBackgroundColor(0xFF121212);

        TextView title = text("EarthCam Live", 34, true);
        title.setTextColor(ORANGE);
        root.addView(title);
        root.addView(text("Live EarthCam views as your screensaver. Sound is always off.", 18, false));

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setPadding(0, dp(16), 0, dp(8));
        Button watch = button("▶  Watch now");
        watch.setOnClickListener(v -> { saveFromUi(false); startActivity(new Intent(this, PlayerActivity.class)); });
        Button save = button("Save");
        save.setOnClickListener(v -> saveFromUi(true));
        Button reset = button("Reset cam list");
        reset.setOnClickListener(v -> cams.setText(CamStore.DEFAULT_CAMS));
        Button saver = button("Screensaver settings");
        saver.setOnClickListener(v -> openScreensaverSettings());
        buttons.addView(watch);
        buttons.addView(save);
        buttons.addView(reset);
        buttons.addView(saver);
        root.addView(buttons);

        root.addView(text("Cams (Name | EarthCam URL, one per line). With one cam it stays on that view.", 18, true));
        cams = new EditText(this);
        cams.setText(store.camText());
        cams.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        cams.setTextColor(Color.WHITE);
        cams.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_VARIATION_URI);
        cams.setMinLines(4);
        cams.setGravity(Gravity.TOP | Gravity.START);
        cams.setBackground(box());
        cams.setPadding(dp(14), dp(12), dp(14), dp(12));
        root.addView(cams);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(16), 0, 0);
        row.addView(text("Switch cams every (minutes): ", 18, false));
        rotate = new EditText(this);
        rotate.setText(String.valueOf(store.rotateMinutes()));
        rotate.setInputType(InputType.TYPE_CLASS_NUMBER);
        rotate.setTextColor(Color.WHITE);
        rotate.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        rotate.setMinEms(3);
        rotate.setBackground(box());
        rotate.setPadding(dp(12), dp(8), dp(12), dp(8));
        row.addView(rotate);
        root.addView(row);

        shuffle = check("Shuffle order", store.shuffle());
        crop = check("Crop video to fill the screen", store.crop());
        clock = check("Show cam name and time now and then", store.clock());
        root.addView(shuffle);
        root.addView(crop);
        root.addView(clock);

        radar = check("Show weather radar in the lower right corner", store.radar());
        root.addView(radar);
        LinearLayout srow = new LinearLayout(this);
        srow.setOrientation(LinearLayout.HORIZONTAL);
        srow.setGravity(Gravity.CENTER_VERTICAL);
        srow.addView(text("Radar station (KLOT Chicago, KMKX Milwaukee, KARX La Crosse): ", 18, false));
        station = new EditText(this);
        station.setText(store.radarStation());
        station.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        station.setTextColor(Color.WHITE);
        station.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        station.setMinEms(4);
        station.setSingleLine(true);
        station.setBackground(box());
        station.setPadding(dp(12), dp(8), dp(12), dp(8));
        srow.addView(station);
        root.addView(srow);

        root.addView(text("In Watch now, D-pad right skips to the next cam. Back exits.", 15, false));

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(0xFF121212);
        sv.addView(root);
        setContentView(sv);
        watch.requestFocus();
    }

    private void saveFromUi(boolean toast) {
        int minutes;
        try { minutes = Integer.parseInt(rotate.getText().toString().trim()); }
        catch (NumberFormatException e) { minutes = 10; }
        store.save(cams.getText().toString(), minutes,
                shuffle.isChecked(), crop.isChecked(), clock.isChecked());
        store.saveRadar(radar.isChecked(), station.getText().toString());
        if (toast) Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
    }

    private void openScreensaverSettings() {
        saveFromUi(false);
        String[] actions = {"android.settings.DREAM_SETTINGS", "android.settings.DISPLAY_SETTINGS",
                "android.settings.SETTINGS"};
        for (String a : actions) {
            try {
                startActivity(new Intent(a));
                return;
            } catch (Exception ignored) { }
        }
        Toast.makeText(this, "Couldn't open settings on this device", Toast.LENGTH_LONG).show();
    }

    private TextView text(String s, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(0xFFE6E6E6);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(6), 0, dp(6));
        return t;
    }

    private Button button(String s) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        b.setTextColor(Color.WHITE);
        b.setFocusable(true);
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused}, rounded(ORANGE, Color.WHITE));
        bg.addState(new int[]{android.R.attr.state_pressed}, rounded(ORANGE, Color.WHITE));
        bg.addState(new int[]{}, rounded(0xFF2A2A2A, 0xFF2A2A2A));
        b.setBackground(bg);
        b.setPadding(dp(20), dp(10), dp(20), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(dp(12));
        b.setLayoutParams(lp);
        return b;
    }

    private CheckBox check(String s, boolean checked) {
        CheckBox c = new CheckBox(this);
        c.setText(s);
        c.setChecked(checked);
        c.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        c.setTextColor(0xFFE6E6E6);
        c.setButtonTintList(ColorStateList.valueOf(ORANGE));
        c.setPadding(dp(8), dp(10), dp(8), dp(10));
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused}, rounded(0xFF2A2A2A, ORANGE));
        bg.addState(new int[]{}, rounded(Color.TRANSPARENT, Color.TRANSPARENT));
        c.setBackground(bg);
        return c;
    }

    private StateListDrawable box() {
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused}, rounded(0xFF1E1E1E, ORANGE));
        bg.addState(new int[]{}, rounded(0xFF1E1E1E, 0xFF444444));
        return bg;
    }

    private GradientDrawable rounded(int fill, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(10));
        d.setStroke(dp(3), stroke);
        return d;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
