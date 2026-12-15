package com.pete.earthcamdream;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.format.DateFormat;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Random;

/**
 * Loads an EarthCam page in a WebView, then repeatedly runs a script that makes the
 * page's video player fill the screen and hides everything else. Watches the video's
 * playback position and reloads if the stream stalls.
 */
public class CamPlayerView extends FrameLayout {

    private static final long TICK_MS = 3000;
    private static final long START_TIMEOUT_MS = 45000;
    private static final long STALL_TIMEOUT_MS = 30000;
    private static final long LABEL_EVERY_MS = 5 * 60 * 1000;
    private static final long LABEL_SHOW_MS = 8000;
    private static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private final WebView web;
    private final TextView label;
    private final WebView radar;
    private final FrameLayout radarBox;
    private final CamStore store;

    private List<CamStore.Cam> cams = new ArrayList<>();
    private int index = 0;
    private int loadToken = 0;
    private long loadStartedAt, lastProgressAt, lastLabelAt;
    private double lastTime = -1;
    private boolean started = false;
    private boolean running = false;

    @SuppressLint("SetJavaScriptEnabled")
    public CamPlayerView(Context c) {
        super(c);
        store = new CamStore(c);
        setBackgroundColor(Color.BLACK);
        setKeepScreenOn(true);

        web = new WebView(c);
        web.setBackgroundColor(Color.BLACK);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUserAgentString(DESKTOP_UA);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        web.setFocusable(false);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                inject();
            }
        });
        addView(web, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // Small weather radar loop in the lower right corner (NWS animated GIF).
        radarBox = new FrameLayout(c);
        GradientDrawable rbg = new GradientDrawable();
        rbg.setColor(0xFF000000);
        rbg.setCornerRadius(dp(10));
        rbg.setStroke(dp(2), 0x66FFFFFF);
        radarBox.setBackground(rbg);
        radarBox.setPadding(dp(3), dp(3), dp(3), dp(3));
        radarBox.setClipToOutline(true);
        radar = new WebView(c);
        radar.setBackgroundColor(Color.BLACK);
        radar.setFocusable(false);
        radar.setVerticalScrollBarEnabled(false);
        radar.setHorizontalScrollBarEnabled(false);
        radar.getSettings().setJavaScriptEnabled(true);
        radar.setWebViewClient(new WebViewClient());
        radarBox.addView(radar, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        radarBox.setVisibility(View.GONE);
        addView(radarBox, new LayoutParams(1, 1, Gravity.BOTTOM | Gravity.END));

        label = new TextView(c);
        label.setTextColor(Color.WHITE);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        int pad = dp(14);
        label.setPadding(pad, pad / 2, pad, pad / 2);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x99000000);
        bg.setCornerRadius(dp(10));
        label.setBackground(bg);
        label.setVisibility(View.GONE);
        addView(label, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
    }

    public void start() {
        cams = store.cams();
        if (store.shuffle()) Collections.shuffle(cams);
        index = 0;
        running = true;
        startRadar();
        load();
        main.postDelayed(tick, TICK_MS);
    }

    public void stop() {
        running = false;
        main.removeCallbacksAndMessages(null);
        web.stopLoading();
        web.loadUrl("about:blank");
        radar.loadUrl("about:blank");
        radarBox.setVisibility(View.GONE);
    }

    public void destroy() {
        stop();
        web.destroy();
        radar.destroy();
    }

    private void startRadar() {
        if (!store.radar()) {
            radarBox.setVisibility(View.GONE);
            return;
        }
        // About 28% of the screen width, keeping the NWS image's 600x550 shape.
        int w = Math.round(getResources().getDisplayMetrics().widthPixels * 0.28f);
        int h = Math.round(w * 550f / 600f);
        LayoutParams lp = new LayoutParams(w, h, Gravity.BOTTOM | Gravity.END);
        int m = dp(24);
        lp.setMargins(m, m, m, m);
        radarBox.setLayoutParams(lp);
        radar.loadDataWithBaseURL("https://radar.weather.gov/", radarHtml(store.radarStation()),
                "text/html", "utf-8", null);
        radarBox.setVisibility(View.VISIBLE);
    }

    /** Shows the station's radar loop, refreshes it every 5 min, falls back to the Great Lakes loop. */
    static String radarHtml(String station) {
        return "<!DOCTYPE html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'>"
            + "<style>html,body{margin:0;padding:0;background:#000;width:100%;height:100%;overflow:hidden}"
            + "img{width:100%;height:100%;object-fit:fill;display:block}</style></head><body>"
            + "<img id='r' alt=''>"
            + "<script>"
            + "var urls=['https://radar.weather.gov/ridge/standard/" + station + "_loop.gif',"
            + "'https://radar.weather.gov/ridge/standard/CENTGRLAKES_loop.gif'];"
            + "var i=0,img=document.getElementById('r');"
            + "function load(){img.src=urls[i]+'?t='+Date.now();}"
            + "img.onerror=function(){if(i<urls.length-1){i++;load();}else{setTimeout(function(){i=0;load();},60000);}};"
            + "load();setInterval(function(){i=0;load();},300000);"
            + "</script></body></html>";
    }

    public void next() {
        if (cams.isEmpty()) return;
        index = (index + 1) % cams.size();
        load();
    }

    private void load() {
        CamStore.Cam cam = cams.get(index);
        final int token = ++loadToken;
        started = false;
        lastTime = -1;
        loadStartedAt = lastProgressAt = SystemClock.elapsedRealtime();
        web.loadUrl(cam.url);
        showLabel("Loading " + cam.name + "…", 0);
        if (cams.size() > 1) {
            long rotateMs = store.rotateMinutes() * 60_000L;
            main.postDelayed(() -> { if (running && token == loadToken) next(); }, rotateMs);
        }
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            inject();
            long now = SystemClock.elapsedRealtime();
            if (!started && now - loadStartedAt > START_TIMEOUT_MS) {
                if (cams.size() > 1) next(); else load();
            } else if (started && now - lastProgressAt > STALL_TIMEOUT_MS) {
                load();
            } else if (started && store.clock() && now - lastLabelAt > LABEL_EVERY_MS) {
                showLabel(cams.get(index).name + "  ·  " + time(), LABEL_SHOW_MS);
            }
            main.postDelayed(this, TICK_MS);
        }
    };

    private void inject() {
        web.evaluateJavascript(script(store.crop()), value -> onReport(value));
    }

    /** The script returns "VIDEO:<currentTime>", "FRAME" or "NONE". */
    private void onReport(String value) {
        if (value == null) return;
        String v = value.replace("\"", "");
        long now = SystemClock.elapsedRealtime();
        if (v.startsWith("VIDEO:")) {
            double t;
            try { t = Double.parseDouble(v.substring(6)); } catch (NumberFormatException e) { return; }
            if (t > lastTime + 0.05) {
                lastTime = t;
                lastProgressAt = now;
                if (!started) {
                    started = true;
                    label.setVisibility(View.GONE);
                    if (store.clock()) showLabel(cams.get(index).name + "  ·  " + time(), LABEL_SHOW_MS);
                }
            }
        } else if (v.equals("FRAME")) {
            // Player is in a cross-origin frame: can't watch playback, assume it's fine.
            lastProgressAt = now;
            if (!started) {
                started = true;
                label.setVisibility(View.GONE);
            }
        }
    }

    private void showLabel(String text, long forMs) {
        label.setText(text);
        int[] corners = {
                Gravity.TOP | Gravity.START, Gravity.TOP | Gravity.END,
                Gravity.BOTTOM | Gravity.START, Gravity.BOTTOM | Gravity.END};
        LayoutParams lp = (LayoutParams) label.getLayoutParams();
        int n = radarBox.getVisibility() == View.VISIBLE ? corners.length - 1 : corners.length;
        lp.gravity = corners[random.nextInt(n)];
        int m = dp(32);
        lp.setMargins(m, m, m, m);
        label.setLayoutParams(lp);
        label.setVisibility(View.VISIBLE);
        lastLabelAt = SystemClock.elapsedRealtime();
        if (forMs > 0) {
            main.postDelayed(() -> { if (started) label.setVisibility(View.GONE); }, forMs);
        }
    }

    private String time() {
        return DateFormat.getTimeFormat(getContext()).format(new Date());
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    /** Finds the biggest video (or player iframe), pins it full screen, hides everything else. */
    static String script(boolean crop) {
        return "(function(){"
            + "function area(e){var r=e.getBoundingClientRect();return Math.max(r.width,e.offsetWidth||0)*Math.max(r.height,e.offsetHeight||0);}"
            + "var target=null,kind='NONE';"
            + "var vids=document.querySelectorAll('video');"
            + "for(var i=0;i<vids.length;i++){var v=vids[i];if(v.readyState>0||v.currentSrc){if(!target||area(v)>area(target))target=v;}}"
            + "if(!target&&vids.length)target=vids[0];"
            + "if(target){kind='VIDEO';}else{"
            + " var fr=document.querySelectorAll('iframe');"
            + " for(var j=0;j<fr.length;j++){var f=fr[j];var src=(f.src||'').toLowerCase();"
            + "  if(area(f)>40000&&(src.indexOf('player')>=0||src.indexOf('earthcam')>=0||src.indexOf('embed')>=0)){if(!target||area(f)>area(target))target=f;}}"
            + " if(target)kind='FRAME';}"
            + "if(!target)return 'NONE';"
            + "function imp(el,k,val){el.style.setProperty(k,val,'important');}"
            + "imp(target,'position','fixed');imp(target,'top','0');imp(target,'left','0');"
            + "imp(target,'width','100vw');imp(target,'height','100vh');"
            + "imp(target,'max-width','none');imp(target,'max-height','none');imp(target,'margin','0');"
            + "imp(target,'z-index','2147483647');imp(target,'background','#000');imp(target,'transform','none');"
            + "imp(target,'visibility','visible');imp(target,'display','block');"
            + "imp(target,'object-fit','" + (crop ? "cover" : "contain") + "');"
            + "var node=target;"
            + "while(node&&node.parentElement){var par=node.parentElement;"
            + " for(var k=0;k<par.children.length;k++){var sib=par.children[k];if(sib!==node&&sib.tagName!=='SCRIPT'&&sib.tagName!=='STYLE')imp(sib,'visibility','hidden');}"
            + " if(par!==document.documentElement){imp(par,'transform','none');imp(par,'filter','none');imp(par,'contain','none');imp(par,'overflow','visible');imp(par,'visibility','visible');}"
            + " node=par;}"
            + "imp(document.documentElement,'overflow','hidden');imp(document.documentElement,'background','#000');"
            + "if(document.body){imp(document.body,'overflow','hidden');imp(document.body,'background','#000');}"
            + "if(kind==='VIDEO'){target.muted=true;target.volume=0;target.controls=false;"
            + " if(target.paused){try{var pr=target.play();if(pr&&pr.catch)pr.catch(function(){});}catch(e){}}"
            + " return 'VIDEO:'+target.currentTime;}"
            + "return 'FRAME';"
            + "})()";
    }
}
