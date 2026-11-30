package com.pete.earthcamdream;

import android.service.dreams.DreamService;

/** The Android TV screensaver ("Daydream"). */
public class CamDreamService extends DreamService {

    private CamPlayerView player;

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false);
        setFullscreen(true);
        setScreenBright(true);
        player = new CamPlayerView(this);
        setContentView(player);
    }

    @Override
    public void onDreamingStarted() {
        super.onDreamingStarted();
        if (player != null) player.start();
    }

    @Override
    public void onDreamingStopped() {
        if (player != null) player.stop();
        super.onDreamingStopped();
    }

    @Override
    public void onDetachedFromWindow() {
        if (player != null) {
            player.destroy();
            player = null;
        }
        super.onDetachedFromWindow();
    }
}
