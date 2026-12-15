package com.pete.mediahub;

import android.app.Activity;
import android.graphics.Color;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.VideoView;

/** Full-screen player for direct streams (HLS .m3u8, .mp4, ...). */
public class PlayerActivity extends Activity {

    private VideoView video;
    private ProgressBar spinner;
    private TextView osd;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable hideOsd = () -> osd.setVisibility(View.GONE);
    private String[] urls, titles;
    private int index = 0;
    private boolean prepared = false;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        urls = getIntent().getStringArrayExtra("urls");
        titles = getIntent().getStringArrayExtra("titles");
        if (urls == null || urls.length == 0) {
            urls = new String[]{getIntent().getStringExtra("url")};
            titles = new String[]{getIntent().getStringExtra("title")};
        }
        if (titles == null || titles.length != urls.length) titles = new String[urls.length];

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        video = new VideoView(this);
        root.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));

        spinner = new ProgressBar(this);
        root.addView(spinner, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));

        osd = new TextView(this);
        osd.setTextColor(Color.WHITE);
        osd.setTextSize(20);
        osd.setBackgroundColor(0xAA000000);
        int p = dp(16);
        osd.setPadding(p, p / 2, p, p / 2);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        lp.setMargins(dp(40), dp(30), 0, 0);
        root.addView(osd, lp);
        setContentView(root);

        video.setOnPreparedListener(mp -> {
            prepared = true;
            spinner.setVisibility(View.GONE);
            int resume = Watch.position(this, urls[index]);
            int dur = video.getDuration();
            if (resume > 0 && (dur <= 0 || resume < dur - 30000)) {
                video.seekTo(resume);
                showOsd("Resuming at " + fmt(resume));
            }
            mp.setOnInfoListener((m, what, extra) -> {
                if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) spinner.setVisibility(View.VISIBLE);
                if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END) spinner.setVisibility(View.GONE);
                return false;
            });
            video.start();
        });
        video.setOnErrorListener((mp, what, extra) -> {
            spinner.setVisibility(View.GONE);
            showOsd("Can't play this stream (error " + what + "/" + extra + ")");
            main.removeCallbacks(hideOsd);
            return true;
        });
        video.setOnCompletionListener(mp -> {
            Watch.setWatched(this, urls[index], true);
            if (index + 1 < urls.length) play(index + 1);
            else finish();
        });
        play(0);
    }

    private void play(int i) {
        index = i;
        prepared = false;
        spinner.setVisibility(View.VISIBLE);
        String t = titles[i] == null ? "" : titles[i];
        showOsd(urls.length > 1 ? "Up now: " + t : t);
        video.setVideoURI(Uri.parse(urls[i]));
    }

    private void savePosition() {
        if (!prepared) return;
        try {
            Watch.savePosition(this, urls[index], video.getCurrentPosition(), video.getDuration());
        } catch (Exception ignored) {
        }
    }

    private void showOsd(String text) {
        osd.setText(text);
        osd.setVisibility(View.VISIBLE);
        main.removeCallbacks(hideOsd);
        main.postDelayed(hideOsd, 4000);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent e) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_SPACE:
                if (video.isPlaying()) { video.pause(); showOsd("Paused"); }
                else { video.start(); showOsd("Playing"); }
                return true;
            case KeyEvent.KEYCODE_MEDIA_PLAY:
                video.start(); showOsd("Playing"); return true;
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
                video.pause(); showOsd("Paused"); return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                seek(10000); return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_MEDIA_REWIND:
                seek(-10000); return true;
            case KeyEvent.KEYCODE_MEDIA_NEXT:
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (index + 1 < urls.length) {
                    savePosition();
                    play(index + 1);
                } else {
                    showOsd("Last episode");
                }
                return true;
        }
        return super.onKeyDown(keyCode, e);
    }

    private void seek(int delta) {
        if (!video.canSeekForward() && delta > 0) return;
        if (!video.canSeekBackward() && delta < 0) return;
        int pos = Math.max(0, video.getCurrentPosition() + delta);
        video.seekTo(pos);
        showOsd((delta > 0 ? "+10s  " : "-10s  ") + fmt(pos) + (video.getDuration() > 0 ? " / " + fmt(video.getDuration()) : ""));
    }

    private static String fmt(int ms) {
        int s = ms / 1000;
        return s / 3600 > 0
                ? String.format("%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
                : String.format("%d:%02d", s / 60, s % 60);
    }

    @Override
    protected void onPause() {
        super.onPause();
        savePosition();
        video.pause();
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        video.stopPlayback();
        super.onDestroy();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
