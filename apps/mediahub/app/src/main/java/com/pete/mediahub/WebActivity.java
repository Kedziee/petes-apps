package com.pete.mediahub;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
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
import android.widget.ProgressBar;
import android.widget.TextView;

/**
 * Built-in browser for web links, driven by the remote.
 *
 * Pointer mode: arrows move an on-screen pointer (it scrolls at the edges), OK clicks.
 * The pointer hides itself after a few seconds without movement.
 *
 * Player mode (automatic while a big video is playing): OK = play/pause,
 * Left/Right = skip 10s back/forward, Up/Down = bring the pointer back.
 * Media keys (play/pause, rewind, fast-forward) always control the video.
 */
public class WebActivity extends Activity {

    private static final long POINTER_IDLE_MS = 3000;
    private static final long POINTER_GRACE_MS = 6000;
    private static final long POLL_MS = 1000;

    // JS that finds the biggest <video> on the page (or null).
    private static final String BIG_VIDEO =
            "(function(){var vs=document.querySelectorAll('video'),b=null,ba=0;"
            + "for(var i=0;i<vs.length;i++){var r=vs[i].getBoundingClientRect(),a=r.width*r.height;"
            + "if(a>ba){ba=a;b=vs[i];}}return b;})()";

    private FrameLayout root;
    private WebView web;
    private PointerView pointer;
    private TextView hint, osd;
    private ProgressBar progress;
    private View customView;
    private WebChromeClient.CustomViewCallback customCallback;
    private final Handler main = new Handler(Looper.getMainLooper());

    private boolean videoBig = false;     // a large video is on screen
    private boolean playerMode = false;   // remote is acting as video controls
    private boolean playerHintShown = false;
    private long lastPointerUse = 0;

    private final Runnable hidePointer = () -> pointer.setVisibility(View.INVISIBLE);
    private final Runnable hideOsd = () -> osd.setVisibility(View.GONE);
    private final Runnable hideHint = () -> hint.setVisibility(View.GONE);
    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            pollVideo();
            main.postDelayed(this, POLL_MS);
        }
    };

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        String url = getIntent().getStringExtra("url");

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setBuiltInZoomControls(false);
        web.setFocusable(false);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String u) {
                return !(u.startsWith("http://") || u.startsWith("https://"));
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int p) {
                progress.setProgress(p);
                progress.setVisibility(p >= 100 ? View.GONE : View.VISIBLE);
            }

            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (customView != null) { callback.onCustomViewHidden(); return; }
                customView = view;
                customCallback = callback;
                root.addView(view, 0, new FrameLayout.LayoutParams(-1, -1));
                web.setVisibility(View.GONE);
                pointer.setVisibility(View.INVISIBLE);
                setPlayerMode(true);
            }

            @Override
            public void onHideCustomView() {
                exitFullscreen();
            }
        });
        root.addView(web, new FrameLayout.LayoutParams(-1, -1));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        root.addView(progress, new FrameLayout.LayoutParams(-1, dp(4), Gravity.TOP));

        pointer = new PointerView(this);
        root.addView(pointer, new FrameLayout.LayoutParams(-1, -1));

        hint = new TextView(this);
        hint.setTextColor(Color.WHITE);
        hint.setTextSize(18);
        hint.setBackgroundColor(0xCC000000);
        hint.setPadding(dp(16), dp(8), dp(16), dp(8));
        FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        hl.bottomMargin = dp(30);
        root.addView(hint, hl);

        osd = new TextView(this);
        osd.setTextColor(Color.WHITE);
        osd.setTextSize(22);
        osd.setBackgroundColor(0xAA000000);
        osd.setPadding(dp(18), dp(8), dp(18), dp(8));
        osd.setVisibility(View.GONE);
        FrameLayout.LayoutParams ol = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        ol.setMargins(dp(40), dp(30), 0, 0);
        root.addView(osd, ol);

        setContentView(root);
        showHint("Arrows move the pointer  •  OK clicks  •  Back goes back");
        nudgePointer();
        web.loadUrl(url);
    }

    // ---------------- video detection ----------------

    private void pollVideo() {
        web.evaluateJavascript("(function(){var b=" + BIG_VIDEO + ";if(!b)return '';"
                + "var r=b.getBoundingClientRect();"
                + "return (b.paused?'p':'g')+':'+(r.width*r.height/(innerWidth*innerHeight)).toFixed(2);})()",
                value -> {
                    String v = value == null ? "" : value.replace("\"", "");
                    boolean big = false;
                    if (v.length() > 2) {
                        try { big = Float.parseFloat(v.substring(2)) > 0.45f; } catch (Exception ignored) { }
                    }
                    videoBig = big || customView != null;
                    boolean wantPlayer = videoBig
                            && SystemClock.uptimeMillis() - lastPointerUse > POINTER_GRACE_MS;
                    if (wantPlayer != playerMode) setPlayerMode(wantPlayer);
                });
    }

    private void setPlayerMode(boolean on) {
        playerMode = on;
        if (on) {
            main.removeCallbacks(hidePointer);
            pointer.setVisibility(View.INVISIBLE);
            if (!playerHintShown) {
                playerHintShown = true;
                showHint("OK play/pause  •  ◀ ▶ skip 10s  •  ▲ ▼ pointer  •  Back exits");
            }
        }
    }

    // ---------------- keys ----------------

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        boolean first = down && e.getRepeatCount() == 0;

        switch (code) {
            case KeyEvent.KEYCODE_BACK:
                if (first) {
                    if (customView != null) exitFullscreen();
                    else if (web.canGoBack()) web.goBack();
                    else finish();
                }
                return true;

            // Media keys always control the video.
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_HEADSETHOOK:
                if (first) togglePlay();
                return true;
            case KeyEvent.KEYCODE_MEDIA_PLAY:
                if (first) videoJs("v.play();return 'Playing';");
                return true;
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_STOP:
                if (first) videoJs("v.pause();return 'Paused';");
                return true;
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
            case KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD:
                if (down) seek(e.getRepeatCount() > 3 ? 30 : 10);
                return true;
            case KeyEvent.KEYCODE_MEDIA_REWIND:
            case KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD:
                if (down) seek(e.getRepeatCount() > 3 ? -30 : -10);
                return true;
        }

        boolean ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
                || code == KeyEvent.KEYCODE_NUMPAD_ENTER || code == KeyEvent.KEYCODE_BUTTON_A;
        int dx = 0, dy = 0;
        if (code == KeyEvent.KEYCODE_DPAD_LEFT) dx = -1;
        else if (code == KeyEvent.KEYCODE_DPAD_RIGHT) dx = 1;
        else if (code == KeyEvent.KEYCODE_DPAD_UP) dy = -1;
        else if (code == KeyEvent.KEYCODE_DPAD_DOWN) dy = 1;
        else if (!ok) return super.dispatchKeyEvent(e);

        if (playerMode) {
            if (ok) {
                if (first) togglePlay();
            } else if (dx != 0) {
                if (down) seek(dx * (e.getRepeatCount() > 3 ? 30 : 10));
            } else if (first && customView == null) {
                // Up/Down: back to the pointer (e.g. to click the site's own buttons).
                lastPointerUse = SystemClock.uptimeMillis();
                setPlayerMode(false);
                nudgePointer();
                showOsd("Pointer – it goes away after a few seconds");
            }
            return true;
        }

        if (ok) {
            if (first) {
                lastPointerUse = SystemClock.uptimeMillis();
                if (pointer.getVisibility() != View.VISIBLE) nudgePointer(); // first press just shows it
                else click();
            }
            return true;
        }
        if (down) {
            lastPointerUse = SystemClock.uptimeMillis();
            int step = dp(14) + Math.min(e.getRepeatCount(), 15) * dp(4);
            nudgePointer();
            pointer.move(dx * step, dy * step);
        }
        return true;
    }

    /** Show the pointer and restart its idle timer. */
    private void nudgePointer() {
        if (customView != null) return;
        pointer.setVisibility(View.VISIBLE);
        main.removeCallbacks(hidePointer);
        main.postDelayed(hidePointer, POINTER_IDLE_MS);
    }

    private void togglePlay() {
        videoJs("if(v.paused){v.play();return 'Playing';}else{v.pause();return 'Paused';}");
    }

    private void seek(int seconds) {
        videoJs("var t=Math.max(0,v.currentTime+(" + seconds + "));"
                + "if(isFinite(v.duration))t=Math.min(t,v.duration-1);v.currentTime=t;"
                + "function f(s){s=Math.floor(s);var h=Math.floor(s/3600),m=Math.floor(s/60)%60,x=s%60;"
                + "return (h?h+':'+(m<10?'0':''):'')+m+':'+(x<10?'0':'')+x;}"
                + "return '" + (seconds > 0 ? "+" : "") + seconds + "s   '+f(t)+(isFinite(v.duration)?' / '+f(v.duration):'');");
    }

    /** Runs JS with `v` bound to the page's biggest video; shows the returned text. */
    private void videoJs(String body) {
        web.evaluateJavascript("(function(){var v=" + BIG_VIDEO + ";if(!v)return '';" + body + "})()",
                value -> {
                    String v = value == null ? "" : value.replace("\"", "");
                    if (!v.isEmpty() && !v.equals("null")) showOsd(v);
                });
    }

    private void click() {
        float x = pointer.x, y = pointer.y;
        long t = SystemClock.uptimeMillis();
        MotionEvent d = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0);
        d.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        MotionEvent u = MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, x, y, 0);
        u.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        web.dispatchTouchEvent(d);
        web.dispatchTouchEvent(u);
        d.recycle();
        u.recycle();
        pointer.flash();
    }

    private void scrollPage(int dx, int dy) {
        float density = getResources().getDisplayMetrics().density;
        int cx = Math.round(dx / density), cy = Math.round(dy / density);
        web.evaluateJavascript("(function(x,y){var e=document.scrollingElement||document.body;"
                + "var b=e.scrollTop,l=e.scrollLeft;window.scrollBy(x,y);"
                + "if(e.scrollTop===b&&e.scrollLeft===l){var el=document.elementFromPoint("
                + Math.round(pointer.x / density) + "," + Math.round(pointer.y / density) + ");"
                + "while(el&&el!==document.body){if(el.scrollHeight>el.clientHeight+2||el.scrollWidth>el.clientWidth+2){"
                + "var s=getComputedStyle(el);if(/(auto|scroll)/.test(s.overflow+s.overflowY+s.overflowX)){el.scrollBy(x,y);break;}}"
                + "el=el.parentElement;}}})(" + cx + "," + cy + ")", null);
    }

    private void exitFullscreen() {
        if (customView == null) return;
        root.removeView(customView);
        customView = null;
        web.setVisibility(View.VISIBLE);
        if (customCallback != null) customCallback.onCustomViewHidden();
        customCallback = null;
    }

    private void showHint(String text) {
        hint.setText(text);
        hint.setVisibility(View.VISIBLE);
        main.removeCallbacks(hideHint);
        main.postDelayed(hideHint, 5000);
    }

    private void showOsd(String text) {
        osd.setText(text);
        osd.setVisibility(View.VISIBLE);
        main.removeCallbacks(hideOsd);
        main.postDelayed(hideOsd, 2500);
    }

    @Override
    protected void onPause() {
        super.onPause();
        main.removeCallbacks(poll);
        web.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        main.removeCallbacks(poll);
        main.postDelayed(poll, POLL_MS);
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        web.destroy();
        super.onDestroy();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    /** The on-screen pointer. */
    private class PointerView extends View {
        float x = -1, y = -1;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private long flashUntil = 0;

        PointerView(Context c) {
            super(c);
            setFocusable(false);
            ring.setColor(0xFF000000);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(dp(2));
        }

        void move(int dx, int dy) {
            ensure();
            int edge = dp(8);
            float nx = x + dx, ny = y + dy;
            int sx = 0, sy = 0;
            if (nx < edge) { sx = (int) (nx - edge); nx = edge; }
            if (nx > getWidth() - edge) { sx = (int) (nx - (getWidth() - edge)); nx = getWidth() - edge; }
            if (ny < edge) { sy = (int) (ny - edge); ny = edge; }
            if (ny > getHeight() - edge) { sy = (int) (ny - (getHeight() - edge)); ny = getHeight() - edge; }
            x = nx;
            y = ny;
            if (sx != 0 || sy != 0) scrollPage(sx * 4, sy * 4);
            invalidate();
        }

        void flash() {
            flashUntil = SystemClock.uptimeMillis() + 200;
            invalidate();
            postDelayed(this::invalidate, 220);
        }

        private void ensure() {
            if (x < 0) { x = getWidth() / 2f; y = getHeight() / 2f; }
        }

        @Override
        protected void onDraw(Canvas c) {
            if (getWidth() == 0) return;
            ensure();
            boolean flashing = SystemClock.uptimeMillis() < flashUntil;
            float r = dp(flashing ? 16 : 11);
            fill.setColor(flashing ? 0xEEFFC83D : 0xEEFFFFFF);
            c.drawCircle(x, y, r, fill);
            c.drawCircle(x, y, r, ring);
            c.drawCircle(x, y, dp(2), ring);
        }
    }
}
