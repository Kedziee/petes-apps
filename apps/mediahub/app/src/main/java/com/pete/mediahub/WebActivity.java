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
 * Built-in browser for web links, driven by the remote: the arrows move an
 * on-screen pointer (it scrolls the page at the edges), OK clicks, Back goes back.
 */
public class WebActivity extends Activity {

    private FrameLayout root;
    private WebView web;
    private PointerView pointer;
    private TextView hint;
    private ProgressBar progress;
    private View customView;
    private WebChromeClient.CustomViewCallback customCallback;
    private final Handler main = new Handler(Looper.getMainLooper());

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
                root.addView(view, new FrameLayout.LayoutParams(-1, -1));
                web.setVisibility(View.GONE);
                pointer.setVisibility(View.GONE);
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
        hint.setText("Arrows move the pointer  •  OK clicks  •  Back goes back");
        hint.setTextColor(Color.WHITE);
        hint.setTextSize(18);
        hint.setBackgroundColor(0xCC000000);
        hint.setPadding(dp(16), dp(8), dp(16), dp(8));
        FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        hl.bottomMargin = dp(30);
        root.addView(hint, hl);
        main.postDelayed(() -> hint.setVisibility(View.GONE), 5000);

        setContentView(root);
        web.loadUrl(url);
    }

    private void exitFullscreen() {
        if (customView == null) return;
        root.removeView(customView);
        customView = null;
        web.setVisibility(View.VISIBLE);
        pointer.setVisibility(View.VISIBLE);
        if (customCallback != null) customCallback.onCustomViewHidden();
        customCallback = null;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;

        if (code == KeyEvent.KEYCODE_BACK) {
            if (down && e.getRepeatCount() == 0) {
                if (customView != null) exitFullscreen();
                else if (web.canGoBack()) web.goBack();
                else finish();
            }
            return true;
        }
        if (customView != null) return super.dispatchKeyEvent(e);

        int dx = 0, dy = 0;
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT: dx = -1; break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: dx = 1; break;
            case KeyEvent.KEYCODE_DPAD_UP: dy = -1; break;
            case KeyEvent.KEYCODE_DPAD_DOWN: dy = 1; break;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_BUTTON_A:
                if (down && e.getRepeatCount() == 0) click();
                return true;
            default:
                return super.dispatchKeyEvent(e);
        }
        if (down) {
            int step = dp(14) + Math.min(e.getRepeatCount(), 15) * dp(4);
            pointer.move(dx * step, dy * step);
        }
        return true;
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

    @Override
    protected void onPause() {
        super.onPause();
        web.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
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
            fill.setColor(0xEEFFFFFF);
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
