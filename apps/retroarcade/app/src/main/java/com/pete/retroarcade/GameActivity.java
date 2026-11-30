package com.pete.retroarcade;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Runs an Internet Archive game in a WebView (archive.org/embed/ID) and translates
 * controller / remote buttons into the keyboard keys the Archive's MAME/DOSBox emulators expect.
 */
public class GameActivity extends Activity {

    private static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";

    private final Handler main = new Handler(Looper.getMainLooper());
    private WebView web;
    private TextView help;
    private long lastBack = 0;

    // Analog stick -> arrow keys state
    private int stickX = 0, stickY = 0;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        String id = getIntent().getStringExtra("id");
        String title = getIntent().getStringExtra("title");

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUserAgentString(DESKTOP_UA);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                // The Archive shows a "click to start" screen; press it for the user.
                main.postDelayed(GameActivity.this::tapCenter, 2500);
                main.postDelayed(GameActivity.this::tapCenter, 6000);
            }
        });
        root.addView(web, new FrameLayout.LayoutParams(-1, -1));

        help = new TextView(this);
        help.setText((title == null ? "" : title + "\n")
                + "A / OK = button 1   B = button 2   X = button 3   Y = button 4\n"
                + "START or ▶❚❚ = start   SELECT or ◀◀ = insert coin   L1 / R1 = Z / X\n"
                + "R3 or MENU = click/start game   L2 = Enter   Back twice = exit");
        help.setTextColor(Color.WHITE);
        help.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        help.setLineSpacing(0, 1.2f);
        int pad = dp(18);
        help.setPadding(pad, pad / 2, pad, pad / 2);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xCC14101F);
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(2), 0xFFE8642C);
        help.setBackground(bg);
        FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        hp.bottomMargin = dp(28);
        root.addView(help, hp);
        main.postDelayed(() -> help.setVisibility(View.GONE), 9000);

        setContentView(root);
        hideSystemUi();
        web.loadUrl("https://archive.org/embed/" + id);
        web.requestFocus();
    }

    private void hideSystemUi() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    /** Synthetic tap in the middle of the game, to start it and give the emulator keyboard focus. */
    private void tapCenter() {
        if (web == null) return;
        float x = web.getWidth() / 2f, y = web.getHeight() / 2f;
        long t = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0);
        MotionEvent up = MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, x, y, 0);
        down.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        web.dispatchTouchEvent(down);
        web.dispatchTouchEvent(up);
        down.recycle();
        up.recycle();
        web.requestFocus();
    }

    /** Controller / remote key -> keyboard key the emulator understands (MAME defaults). 0 = not mapped. */
    private static int map(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP: return KeyEvent.KEYCODE_DPAD_UP;
            case KeyEvent.KEYCODE_DPAD_DOWN: return KeyEvent.KEYCODE_DPAD_DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT: return KeyEvent.KEYCODE_DPAD_LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return KeyEvent.KEYCODE_DPAD_RIGHT;
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_DPAD_CENTER: return KeyEvent.KEYCODE_CTRL_LEFT;
            case KeyEvent.KEYCODE_BUTTON_B:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD: return KeyEvent.KEYCODE_ALT_LEFT;
            case KeyEvent.KEYCODE_BUTTON_X: return KeyEvent.KEYCODE_SPACE;
            case KeyEvent.KEYCODE_BUTTON_Y: return KeyEvent.KEYCODE_SHIFT_LEFT;
            case KeyEvent.KEYCODE_BUTTON_L1: return KeyEvent.KEYCODE_Z;
            case KeyEvent.KEYCODE_BUTTON_R1: return KeyEvent.KEYCODE_X;
            case KeyEvent.KEYCODE_BUTTON_START:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY: return KeyEvent.KEYCODE_1;
            case KeyEvent.KEYCODE_BUTTON_SELECT:
            case KeyEvent.KEYCODE_MEDIA_REWIND: return KeyEvent.KEYCODE_5;
            case KeyEvent.KEYCODE_BUTTON_L2: return KeyEvent.KEYCODE_ENTER;
            case KeyEvent.KEYCODE_BUTTON_R2: return KeyEvent.KEYCODE_2;
            default: return 0;
        }
    }

    private static int metaFor(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_CTRL_LEFT: return KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON;
            case KeyEvent.KEYCODE_ALT_LEFT: return KeyEvent.META_ALT_ON | KeyEvent.META_ALT_LEFT_ON;
            case KeyEvent.KEYCODE_SHIFT_LEFT: return KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON;
            default: return 0;
        }
    }

    private void sendKey(int action, int code) {
        long t = SystemClock.uptimeMillis();
        web.dispatchKeyEvent(new KeyEvent(t, t, action, code, 0, metaFor(code)));
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();

        if (code == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP) {
                long now = SystemClock.elapsedRealtime();
                if (now - lastBack < 2000) {
                    finish();
                } else {
                    lastBack = now;
                    Toast.makeText(this, "Press Back again to exit", Toast.LENGTH_SHORT).show();
                }
            }
            return true;
        }

        if (code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_BUTTON_THUMBR) {
            if (e.getAction() == KeyEvent.ACTION_UP) tapCenter();
            return true;
        }

        if (code == KeyEvent.KEYCODE_BUTTON_THUMBL) {
            if (e.getAction() == KeyEvent.ACTION_UP) {
                help.setVisibility(help.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
            }
            return true;
        }

        int mapped = map(code);
        if (mapped != 0) {
            if (e.getRepeatCount() > 0) return true; // emulator handles held keys itself
            sendKey(e.getAction(), mapped);
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    /** Left analog stick and hat switch -> arrow keys. */
    @Override
    public boolean onGenericMotionEvent(MotionEvent ev) {
        if ((ev.getSource() & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
                && ev.getAction() == MotionEvent.ACTION_MOVE) {
            float x = ev.getAxisValue(MotionEvent.AXIS_X);
            float y = ev.getAxisValue(MotionEvent.AXIS_Y);
            float hx = ev.getAxisValue(MotionEvent.AXIS_HAT_X);
            float hy = ev.getAxisValue(MotionEvent.AXIS_HAT_Y);
            if (Math.abs(hx) > Math.abs(x)) x = hx;
            if (Math.abs(hy) > Math.abs(y)) y = hy;
            int nx = x > 0.5f ? 1 : (x < -0.5f ? -1 : 0);
            int ny = y > 0.5f ? 1 : (y < -0.5f ? -1 : 0);
            if (nx != stickX) {
                if (stickX != 0) sendKey(KeyEvent.ACTION_UP, stickX > 0 ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT);
                if (nx != 0) sendKey(KeyEvent.ACTION_DOWN, nx > 0 ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT);
                stickX = nx;
            }
            if (ny != stickY) {
                if (stickY != 0) sendKey(KeyEvent.ACTION_UP, stickY > 0 ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP);
                if (ny != 0) sendKey(KeyEvent.ACTION_DOWN, ny > 0 ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP);
                stickY = ny;
            }
            return true;
        }
        return super.onGenericMotionEvent(ev);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUi();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (web != null) web.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) web.onResume();
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        if (web != null) {
            web.loadUrl("about:blank");
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
