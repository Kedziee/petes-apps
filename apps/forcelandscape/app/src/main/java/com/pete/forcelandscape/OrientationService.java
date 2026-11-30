package com.pete.forcelandscape;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.service.quicksettings.TileService;
import android.view.View;
import android.view.WindowManager;

/**
 * Forces a screen orientation system-wide by holding an invisible 0x0 overlay
 * window that requests that orientation. Same technique as "Rotation Control".
 */
public class OrientationService extends Service {

    public static final String ACTION_STOP = "com.pete.forcelandscape.STOP";
    public static final String EXTRA_MODE = "mode";

    private static final String CHANNEL_ID = "orientation";
    private static final int NOTIF_ID = 1;
    private static final String PREFS = "prefs";
    private static final String KEY_MODE = "mode";

    static volatile boolean running = false;

    private WindowManager windowManager;
    private View overlay;

    public static int savedMode(Context c) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE)
                .getInt(KEY_MODE, ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
    }

    public static void start(Context c, int mode) {
        Intent i = new Intent(c, OrientationService.class).putExtra(EXTRA_MODE, mode);
        c.startForegroundService(i);
    }

    public static void stop(Context c) {
        c.stopService(new Intent(c, OrientationService.class));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        windowManager = getSystemService(WindowManager.class);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }

        int mode = (intent != null && intent.hasExtra(EXTRA_MODE))
                ? intent.getIntExtra(EXTRA_MODE, savedMode(this))
                : savedMode(this);
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt(KEY_MODE, mode).apply();

        startInForeground(mode);

        if (!Settings.canDrawOverlays(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }

        applyOrientation(mode);
        running = true;
        refreshTile();
        return START_STICKY;
    }

    private void applyOrientation(int mode) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                0, 0,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        lp.screenOrientation = mode;

        if (overlay == null) {
            overlay = new View(this);
            windowManager.addView(overlay, lp);
        } else {
            windowManager.updateViewLayout(overlay, lp);
        }
    }

    private void startInForeground(int mode) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, "Orientation lock", NotificationManager.IMPORTANCE_LOW);
            nm.createNotificationChannel(ch);
        }

        PendingIntent stopPi = PendingIntent.getService(this, 0,
                new Intent(this, OrientationService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent openPi = PendingIntent.getActivity(this, 1,
                new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Notification n = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_rotate)
                .setContentTitle("Orientation forced: " + MainActivity.modeName(mode))
                .setContentText("Tap to change. Use Stop to release.")
                .setContentIntent(openPi)
                .addAction(new Notification.Action.Builder(null, "Stop", stopPi).build())
                .setOngoing(true)
                .build();

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, n);
        }
    }

    private void refreshTile() {
        TileService.requestListeningState(this,
                new ComponentName(this, LandscapeTileService.class));
    }

    @Override
    public void onDestroy() {
        if (overlay != null) {
            try { windowManager.removeView(overlay); } catch (Exception ignored) { }
            overlay = null;
        }
        running = false;
        refreshTile();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
