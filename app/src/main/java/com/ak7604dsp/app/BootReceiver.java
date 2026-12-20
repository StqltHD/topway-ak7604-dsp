package com.ak7604dsp.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * Starts DspService silently on boot / quickboot if auto-start is enabled.
 */
public class BootReceiver extends BroadcastReceiver {
    private static final String TAG = "ak7604dsp";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) {
            return;
        }
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action)
                || "android.intent.action.QUICKBOOT_POWERON".equals(action)) {
            try {
                TwDspManager mgr = TwDspManager.get(context);
                mgr.loadPrefs();
                if (mgr.autoStartEnabled) {
                    Log.i(TAG, "BootReceiver (" + action + "): DspService baslatiliyor");
                    DspService.start(context, true);
                }
            } catch (IllegalStateException ise) {
                // Credential-encrypted SharedPreferences not unlocked yet on LOCKED_BOOT_COMPLETED;
                // BOOT_COMPLETED will fire right after unlock.
                Log.w(TAG, "BootReceiver deferred until user unlock: " + action);
            } catch (Throwable t) {
                Log.w(TAG, "BootReceiver error", t);
            }
        }
    }
}
