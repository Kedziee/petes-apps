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
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;


/**
 * Runs an Internet Archive game (archive.org/embed/ID) in a WebView and turns up to two
 * controllers into the keyboard keys MAME uses for Player 1 and Player 2.
 */
public class GameActivity extends Activity {

    private static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";

    // Button slots
    private static final int UP = 0, DOWN = 1, LEFT = 2, RIGHT = 3, B1 = 4, B2 = 5, B3 = 6, B4 = 7,
            B5 = 8, B6 = 9, START = 10, COIN = 11;

    /** [player][slot] = {android keycode, linux scancode}. MAME default keyboard layout. */
    private static final int[][][] KEYS = {
            { // Player 1: arrows, LCtrl LAlt Space LShift Z X, 1 = start, 5 = coin
                    {KeyEvent.KEYCODE_DPAD_UP, 103}, {KeyEvent.KEYCODE_DPAD_DOWN, 108},
                    {KeyEvent.KEYCODE_DPAD_LEFT, 105}, {KeyEvent.KEYCODE_DPAD_RIGHT, 106},
                    {KeyEvent.KEYCODE_CTRL_LEFT, 29}, {KeyEvent.KEYCODE_ALT_LEFT, 56},
                    {KeyEvent.KEYCODE_SPACE, 57}, {KeyEvent.KEYCODE_SHIFT_LEFT, 42},
                    {KeyEvent.KEYCODE_Z, 44}, {KeyEvent.KEYCODE_X, 45},
                    {KeyEvent.KEYCODE_1, 2}, {KeyEvent.KEYCODE_5, 6}},
            { // Player 2: R F D G, A S Q W I K, 2 = start, 6 = coin
                    {KeyEvent.KEYCODE_R, 19}, {KeyEvent.KEYCODE_F, 33},
                    {KeyEvent.KEYCODE_D, 32}, {KeyEvent.KEYCODE_G, 34},
                    {KeyEvent.KEYCODE_A, 30}, {KeyEvent.KEYCODE_S, 31},
                    {KeyEvent.KEYCODE_Q, 16}, {KeyEvent.KEYCODE_W, 17},
                    {KeyEvent.KEYCODE_I, 23}, {KeyEvent.KEYCODE_K, 37},
                    {KeyEvent.KEYCODE_2, 3}, {KeyEvent.KEYCODE_6, 7}},
    };
    private static final int[] ENTER = {KeyEvent.KEYCODE_ENTER, 28};
    private static final int[] ESC_SAFE_TAB = {KeyEvent.KEYCODE_TAB, 15};

    /** Fixes layout (full-screen centered canvas, hides the page's skip link), unmutes audio, focuses the game. */
    private static final String FIX_JS = "(function(){"
            + "var st=document.getElementById('__pete');"
            + "if(!st){st=document.createElement('style');st.id='__pete';"
            + "st.textContent='a[href=\"#maincontent\"],a[href=\"#main-content\"]{display:none!important}'"
            + "+'html,body{margin:0!important;padding:0!important;background:#000!important;overflow:hidden!important}'"
            + "+'canvas{position:fixed!important;left:0!important;top:0!important;right:0!important;bottom:0!important;'"
            + "+'width:100vw!important;height:100vh!important;max-width:none!important;max-height:none!important;'"
            + "+'margin:0!important;object-fit:contain!important;z-index:2147483646!important;background:#000!important;outline:none!important}';"
            + "(document.head||document.documentElement).appendChild(st);}"
            + "if(!window.__peteAudio){window.__peteAudio=1;window.__acs=[];"
            + " ['AudioContext','webkitAudioContext'].forEach(function(n){var O=window[n];if(!O)return;"
            + "  var W=function(a){var c=(a===undefined)?new O():new O(a);window.__acs.push(c);return c;};"
            + "  W.prototype=O.prototype;try{Object.setPrototypeOf(W,O);}catch(e){}window[n]=W;});}"
            + "try{var M=window.Module;if(M&&M.cwrap&&document.querySelector('canvas')){M.cwrap('SDL_PauseAudio','',['number'])(0);}}catch(e){}"
            + "(window.__acs||[]).forEach(function(c){try{if(c.state!=='running')c.resume();}catch(e){}});"
            + "var a=document.activeElement;if(a&&a.tagName==='A'){try{a.blur();}catch(e){}}"
            + "try{if(document.cookie.indexOf('unmute=1')<0)document.cookie='unmute=1; path=/; max-age=31536000';}catch(e){}"
            + "var c=document.querySelector('canvas');"
            // position:fixed is relative to any ancestor with a transform/filter (the Archive centers its
            // player box with one), which pushed the game down. Strip those so the canvas fills the screen.
            + "if(c){var n=c;while(n&&n.style){['transform','filter','perspective','backdrop-filter'].forEach(function(k){n.style.setProperty(k,'none','important');});"
            + " n.style.setProperty('will-change','auto','important');n.style.setProperty('contain','none','important');n=n.parentElement;}"
            + " var s=c.style;s.setProperty('position','fixed','important');s.setProperty('left','0','important');s.setProperty('top','0','important');"
            + " s.setProperty('width','100vw','important');s.setProperty('height','100vh','important');s.setProperty('margin','0','important');}"
            + "if(c){if(!c.hasAttribute('tabindex'))c.setAttribute('tabindex','-1');"
            + " if(document.activeElement!==c){try{c.focus({preventScroll:true});}catch(e){}}}"
            + "window.scrollTo(0,0);"
            + "return c?'GAME':'MENU';})()";

    private final Handler main = new Handler(Looper.getMainLooper());
    private WebView web;
    private TextView help;
    private long lastBack = 0;
    private final int[][] stick = new int[2][2]; // [player][x,y]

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
        s.setUseWideViewPort(false);
        s.setLoadWithOverviewMode(false);
        s.setSupportZoom(false);
        web.setVerticalScrollBarEnabled(false);
        web.setHorizontalScrollBarEnabled(false);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                fixPage();
                // The Archive shows a "Click to Begin" button in the middle; press it for the user.
                main.postDelayed(GameActivity.this::tapCenter, 2000);
            }
        });
        root.addView(web, new FrameLayout.LayoutParams(-1, -1));

        help = new TextView(this);
        help.setText((title == null ? "" : title + "\n")
                + "A B X Y LB RB = buttons 1–6     ☰ Menu = start     ⧉ View = insert coin\n"
                + "Second controller = Player 2     Right stick click = restart click     Xbox button or Back twice = exit");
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
        main.postDelayed(() -> help.setVisibility(View.GONE), 10000);

        setContentView(root);
        hideSystemUi();
        // The Archive's emulator starts muted (SDL audio paused) unless this cookie is set.
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setCookie("https://archive.org", "unmute=1; path=/; max-age=31536000");
        cm.flush();
        web.loadUrl("https://archive.org/embed/" + id);
        web.requestFocus();
        main.postDelayed(fixLoop, 3000);
    }

    /** Re-applies the page fixes every couple of seconds (the emulator rebuilds its canvas and audio). */
    private final Runnable fixLoop = new Runnable() {
        @Override public void run() {
            fixPage();
            main.postDelayed(this, 2000);
        }
    };

    private void fixPage() {
        if (web != null) web.evaluateJavascript(FIX_JS, null);
    }

    private void hideSystemUi() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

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
        main.postDelayed(this::fixPage, 300);
    }

    // ---------- Players ----------

    /** A real controller: has a gamepad A button and a left stick. Remotes (even ones that call themselves gamepads) don't. */
    private static boolean isRealPad(InputDevice d) {
        if (d == null || d.isVirtual()) return false;
        int s = d.getSources();
        boolean pad = (s & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                || (s & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK;
        if (!pad) return false;
        boolean hasA = d.hasKeys(KeyEvent.KEYCODE_BUTTON_A)[0];
        boolean hasStick = d.getMotionRange(MotionEvent.AXIS_X) != null;
        return hasA && hasStick;
    }

    private final java.util.HashMap<Integer, Integer> padPlayer = new java.util.HashMap<>(); // deviceId -> player

    /**
     * 0 = Player 1, 1 = Player 2. The first controller that presses anything is Player 1, the next one is
     * Player 2. Remotes and anything that isn't a real controller always count as Player 1.
     */
    private int playerFor(int deviceId) {
        Integer known = padPlayer.get(deviceId);
        if (known != null) return known;
        InputDevice dev = InputDevice.getDevice(deviceId);
        if (!isRealPad(dev)) return 0;
        // Forget controllers that have disconnected.
        java.util.Iterator<Integer> it = padPlayer.keySet().iterator();
        while (it.hasNext()) if (InputDevice.getDevice(it.next()) == null) it.remove();
        boolean p1Taken = padPlayer.containsValue(0);
        int p = p1Taken ? 1 : 0;
        if (padPlayer.containsValue(0) && padPlayer.containsValue(1)) p = 0; // 3rd+ pad shares Player 1
        padPlayer.put(deviceId, p);
        Toast.makeText(this, "Player " + (p + 1) + " controller ready", Toast.LENGTH_SHORT).show();
        return p;
    }

    /** Controller / remote key -> button slot, or -1. */
    private static int slotFor(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP: return UP;
            case KeyEvent.KEYCODE_DPAD_DOWN: return DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT: return LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return RIGHT;
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_DPAD_CENTER: return B1;
            case KeyEvent.KEYCODE_BUTTON_B:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD: return B2;
            case KeyEvent.KEYCODE_BUTTON_X: return B3;
            case KeyEvent.KEYCODE_BUTTON_Y: return B4;
            case KeyEvent.KEYCODE_BUTTON_L1: return B5;
            case KeyEvent.KEYCODE_BUTTON_R1: return B6;
            case KeyEvent.KEYCODE_BUTTON_START:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY: return START;
            case KeyEvent.KEYCODE_BUTTON_SELECT:
            case KeyEvent.KEYCODE_MEDIA_REWIND: return COIN;
            default: return -1;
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

    /** Sends a real-looking keyboard key (with hardware scancode, so the page gets KeyboardEvent.code). */
    private void sendKey(int action, int[] key) {
        if (web == null) return;
        long t = SystemClock.uptimeMillis();
        KeyEvent k = new KeyEvent(t, t, action, key[0], 0, action == KeyEvent.ACTION_DOWN ? metaFor(key[0]) : 0,
                KeyCharacterMap.VIRTUAL_KEYBOARD, key[1],
                KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_KEYBOARD);
        web.dispatchKeyEvent(k);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        int action = e.getAction();

        if (code == KeyEvent.KEYCODE_BACK) {
            if (action == KeyEvent.ACTION_UP) {
                long now = SystemClock.elapsedRealtime();
                if (now - lastBack < 2000) finish();
                else {
                    lastBack = now;
                    Toast.makeText(this, "Press Back again to exit", Toast.LENGTH_SHORT).show();
                }
            }
            return true;
        }
        if (code == KeyEvent.KEYCODE_BUTTON_MODE) { // Xbox / guide button
            if (action == KeyEvent.ACTION_UP) finish();
            return true;
        }
        if (code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_BUTTON_THUMBR) {
            if (action == KeyEvent.ACTION_UP) tapCenter();
            return true;
        }
        if (code == KeyEvent.KEYCODE_BUTTON_THUMBL) {
            if (action == KeyEvent.ACTION_UP)
                help.setVisibility(help.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
            return true;
        }
        if (code == KeyEvent.KEYCODE_BUTTON_L2) {
            if (e.getRepeatCount() == 0) sendKey(action, ENTER);
            return true;
        }
        if (code == KeyEvent.KEYCODE_BUTTON_R2) {
            if (e.getRepeatCount() == 0) sendKey(action, ESC_SAFE_TAB);
            return true;
        }

        int slot = slotFor(code);
        if (slot >= 0) {
            if (e.getRepeatCount() > 0) return true; // MAME handles held keys itself
            sendKey(action, KEYS[playerFor(e.getDeviceId())][slot]);
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    /** Left stick + d-pad hat -> that player's directions. */
    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent ev) {
        if ((ev.getSource() & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
                && ev.getAction() == MotionEvent.ACTION_MOVE) {
            int p = playerFor(ev.getDeviceId());
            float x = ev.getAxisValue(MotionEvent.AXIS_X);
            float y = ev.getAxisValue(MotionEvent.AXIS_Y);
            float hx = ev.getAxisValue(MotionEvent.AXIS_HAT_X);
            float hy = ev.getAxisValue(MotionEvent.AXIS_HAT_Y);
            if (Math.abs(hx) > Math.abs(x)) x = hx;
            if (Math.abs(hy) > Math.abs(y)) y = hy;
            int nx = x > 0.5f ? 1 : (x < -0.5f ? -1 : 0);
            int ny = y > 0.5f ? 1 : (y < -0.5f ? -1 : 0);
            int[][] k = KEYS[p];
            if (nx != stick[p][0]) {
                if (stick[p][0] != 0) sendKey(KeyEvent.ACTION_UP, stick[p][0] > 0 ? k[RIGHT] : k[LEFT]);
                if (nx != 0) sendKey(KeyEvent.ACTION_DOWN, nx > 0 ? k[RIGHT] : k[LEFT]);
                stick[p][0] = nx;
            }
            if (ny != stick[p][1]) {
                if (stick[p][1] != 0) sendKey(KeyEvent.ACTION_UP, stick[p][1] > 0 ? k[DOWN] : k[UP]);
                if (ny != 0) sendKey(KeyEvent.ACTION_DOWN, ny > 0 ? k[DOWN] : k[UP]);
                stick[p][1] = ny;
            }
            return true;
        }
        return super.dispatchGenericMotionEvent(ev);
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
