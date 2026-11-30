package com.pete.forcelandscape;

import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.os.Build;
import android.provider.Settings;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick Settings tile: tap to toggle forced landscape on/off. */
public class LandscapeTileService extends TileService {

    @Override
    public void onStartListening() {
        updateTile();
    }

    @Override
    public void onClick() {
        if (OrientationService.running) {
            OrientationService.stop(this);
        } else if (!Settings.canDrawOverlays(this)) {
            openApp();
        } else {
            int mode = OrientationService.savedMode(this);
            if (mode == ActivityInfo.SCREEN_ORIENTATION_PORTRAIT) {
                mode = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE;
            }
            try {
                OrientationService.start(this, mode);
            } catch (Exception e) {
                // Some Android versions block starting from the tile; fall back to the app.
                openApp();
            }
        }
        updateTile();
    }

    private void openApp() {
        Intent i = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, i,
                    PendingIntent.FLAG_IMMUTABLE));
        } else {
            startActivityAndCollapse(i);
        }
    }

    private void updateTile() {
        Tile t = getQsTile();
        if (t == null) return;
        t.setState(OrientationService.running ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        t.setLabel("Landscape");
        t.updateTile();
    }
}
