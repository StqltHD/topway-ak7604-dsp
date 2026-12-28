package com.ak7604dsp.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.IBinder;
import android.util.Log;

import java.util.Locale;

/**
 * Foreground service (START_STICKY, IMPORTANCE_LOW) that keeps TWUtil what=515 listener alive,
 * starts automatically on boot, and resyncs all DSP parameters 1500 ms after wake/screen-on.
 */
public class DspService extends Service implements TwDspManager.StateListener {
    private static final String TAG = "ak7604dsp";
    private static final String CHANNEL_ID = "ts18_dsp_loudness";
    private static final int NOTIF_ID = 1001;
    private static final String EXTRA_FROM_BOOT = "from_boot";
    private static final long WAKE_RESYNC_DELAY_MS = 1500L;

    private TwDspManager mgr;
    private NotificationManager nm;
    private final Handler wakeHandler = new Handler(Looper.getMainLooper());
    private boolean receiverRegistered = false;

    private final Runnable wakeSyncTask = new Runnable() {
        @Override
        public void run() {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    if (mgr != null) {
                        mgr.reopenAndResyncOnWake();
                    }
                }
            }).start();
        }
    };

    private final BroadcastReceiver wakeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || intent.getAction() == null) return;
            String act = intent.getAction();
            if (Intent.ACTION_SCREEN_ON.equals(act) || Intent.ACTION_USER_PRESENT.equals(act)) {
                Log.i(TAG, "Wake event (" + act + "): 1500 ms sonra MCU senkronize edilecek");
                scheduleWakeResync();
            }
        }
    };

    public static void start(Context ctx) {
        start(ctx, false);
    }

    public static void start(Context ctx, boolean fromBoot) {
        Intent i = new Intent(ctx, DspService.class);
        if (fromBoot) {
            i.putExtra(EXTRA_FROM_BOOT, true);
        }
        if (Build.VERSION.SDK_INT >= 26) {
            ctx.startForegroundService(i);
        } else {
            ctx.startService(i);
        }
    }

    public static void stop(Context ctx) {
        ctx.stopService(new Intent(ctx, DspService.class));
    }

    private void scheduleWakeResync() {
        wakeHandler.removeCallbacks(wakeSyncTask);
        wakeHandler.postDelayed(wakeSyncTask, WAKE_RESYNC_DELAY_MS);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        mgr = TwDspManager.get(this);
        mgr.loadPrefs();
        ensureChannel();
        startForeground(NOTIF_ID, buildNotification());
        mgr.addListener(this);

        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        registerReceiver(wakeReceiver, filter);
        receiverRegistered = true;

        new Thread(new Runnable() {
            @Override
            public void run() {
                mgr.ensureOpen();
            }
        }).start();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        mgr.loadPrefs();
        if (!mgr.shouldKeepServiceRunning()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        boolean fromBoot = (intent != null && intent.getBooleanExtra(EXTRA_FROM_BOOT, false));
        if (fromBoot) {
            scheduleWakeResync();
        } else {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    if (mgr.ensureOpen() && mgr.mcuVol >= 0) {
                        mgr.applyDynamicAudio(mgr.mcuVol, true);
                    }
                }
            }).start();
        }
        updateNotification();
        return START_STICKY;
    }

    @Override
    public void onStateChanged() {
        if (!mgr.shouldKeepServiceRunning()) {
            stopSelf();
            return;
        }
        updateNotification();
    }

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT >= 26 && nm != null) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, "ak7604dsp Dinamik DSP", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("MCU ses seviyesine gore dinamik loudness ve yuksek ses korumasi");
            ch.setSound(null, null);
            ch.enableVibration(false);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) {
            piFlags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, piFlags);

        String volStr = (mgr.mcuVol >= 0) ? (mgr.mcuVol + "/" + mgr.mcuMaxVol) : "--/" + mgr.mcuMaxVol;
        String text;
        if (mgr.isHighVolProtectionEngaged()) {
            text = String.format(Locale.US,
                    "Ses: %s | HPF: %s | Alt Bas: %.1f dB | Mid-Bass: +%.1f dB",
                    volStr,
                    TwDspManager.formatHpfHzShort(mgr.activeFrontHpf),
                    mgr.appliedSubCutDb,
                    mgr.appliedMidBassDb);
        } else {
            int loudPct = (int) Math.round(mgr.appliedLoudRatio * 100.0d);
            String hwTag = (mgr.appliedHwLoudLevel > 0)
                    ? (" | " + TwDspManager.formatHwLoudLabel(mgr.appliedHwLoudLevel)) : "";
            String subTag = (mgr.subMgmtEnabled && mgr.dynSubEnabled)
                    ? (" | Sub: " + mgr.activeSubGain) : "";
            text = String.format(Locale.US,
                    "Ses: %s | Loudness: %%%d | Bas: +%.1f dB | Tiz: +%.1f dB%s%s",
                    volStr,
                    loudPct,
                    mgr.appliedBassDb,
                    mgr.appliedTrebleDb,
                    hwTag,
                    subTag);
        }

        Notification.Builder b = (Build.VERSION.SDK_INT >= 26)
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        b.setContentTitle("ak7604dsp — Arka Plan Servisi Aktif")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
                .setOngoing(true)
                .setContentIntent(pi);
        return b.build();
    }

    private void updateNotification() {
        if (nm != null) {
            nm.notify(NOTIF_ID, buildNotification());
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        wakeHandler.removeCallbacks(wakeSyncTask);
        if (receiverRegistered) {
            try {
                unregisterReceiver(wakeReceiver);
            } catch (Throwable ignored) {
            }
            receiverRegistered = false;
        }
        if (mgr != null) {
            mgr.removeListener(this);
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
