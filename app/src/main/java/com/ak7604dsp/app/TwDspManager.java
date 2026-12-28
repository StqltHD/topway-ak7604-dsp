package com.ak7604dsp.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Shared reflection wrapper around android.tw.john.TWUtil and live AK7604 DSP state.
 * - Dynamic Loudness up to +20.0 dB Bass (stacks EQ 0..+12 dB with Hardware Loudness cmd 37=0/1/2, NO headroom shift)
 * - High-Volume Protection (Dynamic HPF 40..125 Hz + Sub-Bass Cut + Mid-Bass Boost)
 * - Separate Bass / Treble Tone offset (-12..+12 dB) merged into unified EQ calculation
 * - Boot persistence and wake-from-sleep MCU resynchronization
 */
public final class TwDspManager {
    private static final String TAG = "ak7604dsp";
    private static final String PREFS = "ts18_dsp_prefs";

    // Dynamic Loudness keys
    private static final String KEY_LOUD_ON = "dyn_loud_on";
    private static final String KEY_MAX_BASS_HALF = "dyn_max_bass_half";     // 0..40 -> 0.0..20.0 dB
    private static final String KEY_MAX_TREBLE_HALF = "dyn_max_treble_half"; // 0..40 -> 0.0..20.0 dB
    private static final String KEY_VOL_START = "dyn_vol_start";             // 1..25
    private static final String KEY_VOL_END = "dyn_vol_end";                 // 5..30
    private static final String KEY_CUSTOM_SLOPE_ON = "dyn_custom_slope_on";
    private static final String KEY_STEP_PCT_HALF = "dyn_step_pct_half";     // 2..40 -> 1.0..20.0%
    private static final String KEY_GAMMA_TENTH = "dyn_gamma_tenth";         // 3..30 -> 0.3..3.0
    private static final String KEY_LOW_SLOPE_ON = "dyn_low_slope_on";
    private static final String KEY_VOL1_BASS_HALF = "dyn_vol1_bass_half";   // 0..40 -> 0.0..20.0 dB
    private static final String KEY_VOL1_TREBLE_HALF = "dyn_vol1_treb_half"; // 0..40 -> 0.0..20.0 dB

    // High-Volume Protection keys
    private static final String KEY_PROT_ON = "hv_prot_on";
    private static final String KEY_PROT_TARGET_HPF = "hv_prot_target_hpf";  // 30..80 (40..125 Hz)
    private static final String KEY_PROT_SUB_CUT_HALF = "hv_prot_sub_half";  // 0..18 -> 0.0..-9.0 dB
    private static final String KEY_PROT_MID_HALF = "hv_prot_mid_half";      // 0..12 -> 0.0..+6.0 dB

    // Tone (Bas / Tiz) offset keys
    private static final String KEY_TONE_BASS_HALF = "tone_bass_half";       // -24..+24 -> -12.0..+12.0 dB
    private static final String KEY_TONE_TREBLE_HALF = "tone_treble_half";   // -24..+24 -> -12.0..+12.0 dB

    // Auto-start & full DSP parameter persistence keys
    private static final String KEY_AUTO_START = "auto_start_boot";
    private static final String KEY_BASE_FRONT_HPF = "base_front_hpf";
    private static final String KEY_BASE_REAR_HPF = "base_rear_hpf";
    private static final String KEY_SUB_MGMT_ON = "sub_mgmt_on";             // default false (OFF)
    private static final String KEY_SUB_MUTED = "sub_out_muted";             // default false (cmd 49: 0=Mute, 1..9=Active)
    private static final String KEY_SUB_OUT_LEVEL = "sub_out_level";         // 1..9, default 9
    private static final String KEY_SUB_LPF = "saved_sub_lpf";
    private static final String KEY_SUB_GAIN = "saved_sub_gain";
    private static final String KEY_PHASE_MASK = "saved_phase_mask";
    private static final String KEY_DYN_SUB_ON = "dyn_sub_boost_on";         // default false (OFF)
    private static final String KEY_DYN_SUB_BOOST = "dyn_sub_boost_max";     // 0..60 (cmd 38 units)
    private static final String KEY_DELAY_PREFIX = "saved_delay_";
    private static final String KEY_DAC_FILTER = "saved_dac_filter";

    // Stock AK7604 16-band EQ centers (com.tw.eq.a.a.PL / VL)
    private static final int[] MANAGED_BANDS = {1, 2, 3, 4, 15, 16};
    private static final int[] MANAGED_FREQS = {35, 50, 80, 125, 12500, 16000};
    private static final double LOUD_Q = 1.4d;
    private static final int LOUD_Q10 = 14;

    // Stock AK7604 HPF 1/3-octave anchor points (b.b.q.Qa: 0..110 step 10)
    public static final double[] HPF_ANCHOR_HZ = {
            0.0d, 25.0d, 31.5d, 40.0d, 50.0d, 63.0d, 80.0d, 100.0d, 125.0d, 160.0d, 200.0d, 250.0d
    };
    public static final int[] SUB_LPF_HZ = {
            25, 32, 40, 50, 63, 80, 100, 125, 160, 200, 250
    };

    private static final long DEBOUNCE_MS = 65L;

    public interface StateListener {
        void onStateChanged();
    }

    private static volatile TwDspManager instance;

    public static TwDspManager get(Context ctx) {
        if (instance == null) {
            synchronized (TwDspManager.class) {
                if (instance == null) {
                    instance = new TwDspManager(ctx.getApplicationContext());
                }
            }
        }
        return instance;
    }

    private final SharedPreferences prefs;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final CopyOnWriteArrayList<StateListener> listeners = new CopyOnWriteArrayList<StateListener>();

    private Object tw;
    private Method mWrite2;
    private Method mWrite3;
    private Method mWrite4;
    private boolean opened = false;
    private String statusText = "Bağlanıyor...";
    private String mcuVersion = "";
    private int chipCode = -1;

    // Auto-start preference (default ON)
    public volatile boolean autoStartEnabled = true;

    // Live DSP state (AK7604)
    public volatile boolean subMgmtEnabled = false; // Master guard: when false, NO Sub commands are sent to MCU
    public volatile boolean subMuted = false;       // cmd 49 (bArr[48]): 0 = Mute, subOutLevel (1..9) = Unmuted
    public volatile int subOutLevel = 9;            // cmd 49 (bArr[48]), 1..9 (stock default 9)
    public volatile int subGain = 60;               // Base Sub Gain: cmd 38 (bArr[37]), 0..120 (stock default 60)
    public volatile int activeSubGain = 60;         // Actual Sub Gain sent to MCU (base + dynamic boost, 0..120)
    public volatile int appliedSubBoost = 0;        // Active dynamic sub boost (+0..+60)
    public volatile boolean dynSubEnabled = false;  // Optional low-volume dynamic sub boost (default OFF)
    public volatile int dynSubBoostMax = 20;        // 0..60 units on cmd 38 (default +20)
    public volatile int subLpfIdx = 5;              // cmd 39 (bArr[38]), 0..10 (default 5 = 80 Hz)
    public volatile int baseFrontHpf = 0;           // User baseline Front HPF (0..110)
    public volatile int baseRearHpf = 0;            // User baseline Rear HPF (0..110)
    public volatile int activeFrontHpf = 0;         // Actual Front HPF applied to MCU (cmd 42)
    public volatile int activeRearHpf = 0;          // Actual Rear HPF applied to MCU (cmd 43)
    public volatile int phaseBitmask = 0;           // cmd 44 (bArr[43]), Bit5 (32) = Sub 180°
    public final int[] delays = new int[5];         // cmd 50..54 (bArr[49..53]), 0..12
    public volatile int dacFilter = 0;              // cmd 55 (bArr[54]), 0..3

    // Live MCU volume from what=515
    public volatile int mcuVol = -1;
    public volatile int mcuMaxVol = 30;

    // Customizable Dynamic Loudness state
    public volatile boolean dynLoudEnabled;
    public volatile int maxBassHalfDb;         // 0..40 (0.0..20.0 dB in 0.5 dB steps)
    public volatile int maxTrebleHalfDb;       // 0..40 (0.0..20.0 dB in 0.5 dB steps)
    public volatile int volStart;              // 1..25
    public volatile int volEnd;                // 5..30 (always >= volStart)
    public volatile boolean customSlopeEnabled;
    public volatile int stepPctHalf;           // 2..40 (1.0%..20.0%)
    public volatile int gammaTenth;            // 3..30 (0.3..3.0)
    public volatile boolean lowSlopeEnabled;
    public volatile int vol1BassHalfDb;        // 0..40 (>= maxBassHalfDb)
    public volatile int vol1TrebleHalfDb;      // 0..40 (>= maxTrebleHalfDb)

    // High-Volume Protection (Dynamic HPF + Mid-Bass / Harman Mode)
    public volatile boolean highVolProtEnabled;
    public volatile int protTargetHpf;         // 30..80 (40..125 Hz), default 60 (80 Hz)
    public volatile int protSubCutHalfDb;      // 0..18 (0.0..-9.0 dB), default 6 (-3.0 dB)
    public volatile int protMidBassHalfDb;     // 0..12 (0.0..+6.0 dB), default 5 (+2.5 dB)

    // Tone (Bas / Tiz) offset (-12.0..+12.0 dB)
    public volatile int toneBassHalfDb;        // -24..+24
    public volatile int toneTrebleHalfDb;      // -24..+24

    // Live applied telemetry
    public volatile double appliedLoudRatio = 0.0d;
    public volatile double appliedBassDb = 0.0d;     // total loudness bass target (0..20 dB)
    public volatile double appliedTrebleDb = 0.0d;   // total loudness treble target (0..12 dB)
    public volatile double appliedSubCutDb = 0.0d;
    public volatile double appliedMidBassDb = 0.0d;
    public volatile int appliedHwLoudLevel = 0;      // 0=OFF, 1=Low (~+4 dB), 2=High (~+8 dB)

    // Spam guards for MCU writes
    private int lastSentFrontHpf = Integer.MIN_VALUE;
    private int lastSentRearHpf = Integer.MIN_VALUE;
    private int lastSentHwLoud = Integer.MIN_VALUE;
    private int lastSentSubGain = Integer.MIN_VALUE;
    private final int[] lastSentBandTenths = {
            Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE,
            Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE
    };
    private boolean eqModeForced = false;
    private boolean hadActiveManagedEq = false;
    private volatile boolean pendingWakeApply = false;

    // Debounced write runnables
    private final Runnable sendFrontHpfTask = new Runnable() {
        @Override
        public void run() {
            applyHpfForCurrentVolume(false);
        }
    };
    private final Runnable sendRearHpfTask = new Runnable() {
        @Override
        public void run() {
            applyHpfForCurrentVolume(false);
        }
    };
    private final Runnable sendSubLpfTask = new Runnable() {
        @Override
        public void run() {
            if (subMgmtEnabled) {
                write3(257, 39, subLpfIdx);
            }
        }
    };
    private final Runnable sendSubGainTask = new Runnable() {
        @Override
        public void run() {
            if (subMgmtEnabled) {
                applySubGainForCurrentVolume(false);
            }
        }
    };
    private final Runnable sendDynamicTask = new Runnable() {
        @Override
        public void run() {
            int vol = (mcuVol >= 0) ? mcuVol : volStart;
            applyDynamicAudio(vol, false);
            notifyListeners();
        }
    };

    private final Handler twHandler = new Handler(Looper.getMainLooper()) {
        @Override
        public void handleMessage(Message msg) {
            handleTwMessage(msg);
        }
    };

    private TwDspManager(Context ctx) {
        this.prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        loadPrefs();
    }

    public void loadPrefs() {
        autoStartEnabled = prefs.getBoolean(KEY_AUTO_START, true);

        dynLoudEnabled = prefs.getBoolean(KEY_LOUD_ON, false);
        maxBassHalfDb = clamp(prefs.getInt(KEY_MAX_BASS_HALF, 12), 0, 40);
        maxTrebleHalfDb = clamp(prefs.getInt(KEY_MAX_TREBLE_HALF, 7), 0, 40);
        volStart = clamp(prefs.getInt(KEY_VOL_START, 10), 1, 25);
        volEnd = clamp(prefs.getInt(KEY_VOL_END, 22), 5, 30);
        if (volEnd < volStart) {
            volEnd = volStart;
        }
        customSlopeEnabled = prefs.getBoolean(KEY_CUSTOM_SLOPE_ON, false);
        stepPctHalf = clamp(prefs.getInt(KEY_STEP_PCT_HALF, 12), 2, 40);
        gammaTenth = clamp(prefs.getInt(KEY_GAMMA_TENTH, 10), 3, 30);

        lowSlopeEnabled = prefs.getBoolean(KEY_LOW_SLOPE_ON, false);
        int defVol1Treble = Math.min(40, maxTrebleHalfDb + 4);
        vol1BassHalfDb = clamp(prefs.getInt(KEY_VOL1_BASS_HALF, 24), 0, 40);
        vol1TrebleHalfDb = clamp(prefs.getInt(KEY_VOL1_TREBLE_HALF, defVol1Treble), 0, 40);
        if (vol1BassHalfDb < maxBassHalfDb) {
            vol1BassHalfDb = maxBassHalfDb;
        }
        if (vol1TrebleHalfDb < maxTrebleHalfDb) {
            vol1TrebleHalfDb = maxTrebleHalfDb;
        }

        highVolProtEnabled = prefs.getBoolean(KEY_PROT_ON, false);
        protTargetHpf = clamp(prefs.getInt(KEY_PROT_TARGET_HPF, 60), 30, 80); // 40..125 Hz
        protSubCutHalfDb = clamp(prefs.getInt(KEY_PROT_SUB_CUT_HALF, 6), 0, 18);
        protMidBassHalfDb = clamp(prefs.getInt(KEY_PROT_MID_HALF, 5), 0, 12);

        toneBassHalfDb = clamp(prefs.getInt(KEY_TONE_BASS_HALF, 0), -24, 24);
        toneTrebleHalfDb = clamp(prefs.getInt(KEY_TONE_TREBLE_HALF, 0), -24, 24);

        subMgmtEnabled = prefs.getBoolean(KEY_SUB_MGMT_ON, false);
        subMuted = prefs.getBoolean(KEY_SUB_MUTED, false);
        subOutLevel = clamp(prefs.getInt(KEY_SUB_OUT_LEVEL, 9), 1, 9);
        dynSubEnabled = prefs.getBoolean(KEY_DYN_SUB_ON, false);
        dynSubBoostMax = clamp(prefs.getInt(KEY_DYN_SUB_BOOST, 20), 0, 60);

        if (prefs.contains(KEY_BASE_FRONT_HPF)) {
            baseFrontHpf = clamp(prefs.getInt(KEY_BASE_FRONT_HPF, 0), 0, 110);
            activeFrontHpf = baseFrontHpf;
        }
        if (prefs.contains(KEY_BASE_REAR_HPF)) {
            baseRearHpf = clamp(prefs.getInt(KEY_BASE_REAR_HPF, 0), 0, 110);
            activeRearHpf = baseRearHpf;
        }
        if (prefs.contains(KEY_SUB_LPF)) {
            subLpfIdx = clamp(prefs.getInt(KEY_SUB_LPF, 5), 0, 10);
        }
        if (prefs.contains(KEY_SUB_GAIN)) {
            subGain = clamp(prefs.getInt(KEY_SUB_GAIN, 60), 0, 120);
            activeSubGain = subGain;
        }
        if (prefs.contains(KEY_PHASE_MASK)) {
            phaseBitmask = prefs.getInt(KEY_PHASE_MASK, 0) & 0xFF;
        }
        for (int i = 0; i < 5; i++) {
            if (prefs.contains(KEY_DELAY_PREFIX + i)) {
                delays[i] = clamp(prefs.getInt(KEY_DELAY_PREFIX + i, 0), 0, 12);
            }
        }
        if (prefs.contains(KEY_DAC_FILTER)) {
            dacFilter = clamp(prefs.getInt(KEY_DAC_FILTER, 0), 0, 3);
        }
    }

    private void savePrefs() {
        prefs.edit()
                .putBoolean(KEY_AUTO_START, autoStartEnabled)
                .putBoolean(KEY_LOUD_ON, dynLoudEnabled)
                .putInt(KEY_MAX_BASS_HALF, maxBassHalfDb)
                .putInt(KEY_MAX_TREBLE_HALF, maxTrebleHalfDb)
                .putInt(KEY_VOL_START, volStart)
                .putInt(KEY_VOL_END, volEnd)
                .putBoolean(KEY_CUSTOM_SLOPE_ON, customSlopeEnabled)
                .putInt(KEY_STEP_PCT_HALF, stepPctHalf)
                .putInt(KEY_GAMMA_TENTH, gammaTenth)
                .putBoolean(KEY_LOW_SLOPE_ON, lowSlopeEnabled)
                .putInt(KEY_VOL1_BASS_HALF, vol1BassHalfDb)
                .putInt(KEY_VOL1_TREBLE_HALF, vol1TrebleHalfDb)
                .putBoolean(KEY_PROT_ON, highVolProtEnabled)
                .putInt(KEY_PROT_TARGET_HPF, protTargetHpf)
                .putInt(KEY_PROT_SUB_CUT_HALF, protSubCutHalfDb)
                .putInt(KEY_PROT_MID_HALF, protMidBassHalfDb)
                .putInt(KEY_TONE_BASS_HALF, toneBassHalfDb)
                .putInt(KEY_TONE_TREBLE_HALF, toneTrebleHalfDb)
                .putBoolean(KEY_SUB_MGMT_ON, subMgmtEnabled)
                .putBoolean(KEY_SUB_MUTED, subMuted)
                .putInt(KEY_SUB_OUT_LEVEL, subOutLevel)
                .putBoolean(KEY_DYN_SUB_ON, dynSubEnabled)
                .putInt(KEY_DYN_SUB_BOOST, dynSubBoostMax)
                .apply();
    }

    private void saveDspParamInt(String key, int val) {
        prefs.edit().putInt(key, val).apply();
    }

    public void setAutoStartEnabled(boolean enabled) {
        autoStartEnabled = enabled;
        savePrefs();
        notifyListeners();
    }

    public boolean hasToneOffset() {
        return toneBassHalfDb != 0 || toneTrebleHalfDb != 0;
    }

    public boolean isAnyDynamicFeatureEnabled() {
        return dynLoudEnabled || highVolProtEnabled || (subMgmtEnabled && dynSubEnabled);
    }

    public boolean shouldKeepServiceRunning() {
        return isAnyDynamicFeatureEnabled() || autoStartEnabled;
    }

    public boolean isHighVolProtectionEngaged() {
        return highVolProtEnabled && mcuVol > volEnd;
    }

    public double getMaxBassDb() {
        return maxBassHalfDb * 0.5d;
    }

    public double getMaxTrebleDb() {
        return maxTrebleHalfDb * 0.5d;
    }

    public double getVol1BassDb() {
        return vol1BassHalfDb * 0.5d;
    }

    public double getVol1TrebleDb() {
        return vol1TrebleHalfDb * 0.5d;
    }

    public double getToneBassDb() {
        return toneBassHalfDb * 0.5d;
    }

    public double getToneTrebleDb() {
        return toneTrebleHalfDb * 0.5d;
    }

    public double getStepPercent() {
        return stepPctHalf * 0.5d;
    }

    public double getGamma() {
        return gammaTenth * 0.1d;
    }

    public int getEffectiveEndVol() {
        if (!customSlopeEnabled) {
            return volEnd;
        }
        int zeroVol = volStart + (int) Math.ceil(100.0d / getStepPercent());
        return Math.min(30, zeroVol);
    }

    public double getProtSubCutDb() {
        return protSubCutHalfDb * 0.5d;
    }

    public double getProtMidBassDb() {
        return protMidBassHalfDb * 0.5d;
    }

    public void addListener(StateListener l) {
        if (l != null && !listeners.contains(l)) {
            listeners.add(l);
        }
    }

    public void removeListener(StateListener l) {
        listeners.remove(l);
    }

    private void notifyListeners() {
        uiHandler.post(new Runnable() {
            @Override
            public void run() {
                for (StateListener l : listeners) {
                    l.onStateChanged();
                }
            }
        });
    }

    private synchronized void resetSendCaches() {
        lastSentFrontHpf = Integer.MIN_VALUE;
        lastSentRearHpf = Integer.MIN_VALUE;
        lastSentHwLoud = Integer.MIN_VALUE;
        lastSentSubGain = Integer.MIN_VALUE;
        for (int i = 0; i < lastSentBandTenths.length; i++) {
            lastSentBandTenths[i] = Integer.MIN_VALUE;
        }
        eqModeForced = false;
    }

    public synchronized void closeTw() {
        if (tw != null) {
            try {
                tw.getClass().getMethod("removeHandler", String.class).invoke(tw, "ak7604dsp");
            } catch (Throwable ignored) {
            }
            try {
                tw.getClass().getMethod("stop").invoke(tw);
            } catch (Throwable ignored) {
            }
            try {
                tw.getClass().getMethod("close").invoke(tw);
            } catch (Throwable ignored) {
            }
        }
        tw = null;
        mWrite2 = null;
        mWrite3 = null;
        mWrite4 = null;
        opened = false;
    }

    public synchronized boolean ensureOpen() {
        if (opened && tw != null) {
            return true;
        }
        try {
            Class<?> cls = Class.forName("android.tw.john.TWUtil");
            Object obj = cls.getConstructor().newInstance();
            Method openM = cls.getMethod("open", short[].class);
            Object ret = openM.invoke(obj, (Object) new short[]{257, 266, 515});
            int rc = (ret instanceof Integer) ? (Integer) ret : -1;
            if (rc != 0) {
                statusText = "TWUtil open hata: " + rc;
                notifyListeners();
                return false;
            }
            cls.getMethod("addHandler", String.class, Handler.class)
                    .invoke(obj, "ak7604dsp", twHandler);
            cls.getMethod("start").invoke(obj);

            mWrite2 = cls.getMethod("write", int.class, int.class);
            mWrite3 = cls.getMethod("write", int.class, int.class, int.class);
            mWrite4 = cls.getMethod("write", int.class, int.class, int.class, Object.class);
            tw = obj;
            opened = true;
            statusText = "TWUtil Bağlı";
            requestSync();
            if ((isAnyDynamicFeatureEnabled() || hasToneOffset()) && mcuVol >= 0) {
                applyDynamicAudio(mcuVol, true);
            }
            notifyListeners();
            return true;
        } catch (Throwable t) {
            Throwable e = (t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null)
                    ? t.getCause() : t;
            statusText = "TWUtil yok: " + e.getClass().getSimpleName();
            Log.w(TAG, "ensureOpen failed", e);
            notifyListeners();
            return false;
        }
    }

    public synchronized void reopenAndResyncOnWake() {
        Log.i(TAG, "reopenAndResyncOnWake: TWUtil kontrol ediliyor ve DSP senkronize ediliyor");
        loadPrefs();
        resetSendCaches();

        boolean alive = false;
        if (opened && tw != null && mWrite2 != null) {
            try {
                Object r = mWrite2.invoke(tw, 257, 255);
                alive = !(r instanceof Integer && ((Integer) r) < 0);
            } catch (Throwable t) {
                alive = false;
            }
        }
        if (!alive) {
            closeTw();
            if (!ensureOpen()) {
                return;
            }
        }

        write2(266, 255);
        write2(257, 255);
        write2(515, 255);

        reapplySavedDspParams();

        pendingWakeApply = true;
        int vol = (mcuVol >= 0) ? mcuVol : volStart;
        applyDynamicAudio(vol, true);
        notifyListeners();
    }

    public synchronized void reapplySavedDspParams() {
        if (!opened || tw == null) return;
        if (subMgmtEnabled) {
            write3(257, 49, subMuted ? 0 : clamp(subOutLevel, 1, 9));
            write3(257, 39, subLpfIdx);
            write3(257, 44, phaseBitmask & 0xFF);
            applySubGainForCurrentVolume(true);
        }
        int delayCount = subMgmtEnabled ? 5 : 4;
        for (int i = 0; i < delayCount; i++) {
            if (prefs.contains(KEY_DELAY_PREFIX + i)) {
                write3(257, 50 + i, delays[i]);
            }
        }
        if (prefs.contains(KEY_DAC_FILTER)) {
            write3(257, 55, dacFilter);
        }
        if (prefs.contains(KEY_BASE_FRONT_HPF) || prefs.contains(KEY_BASE_REAR_HPF)) {
            applyHpfForCurrentVolume(true);
        }
    }

    public void requestSync() {
        write2(266, 255);
        write2(257, 255);
        write2(515, 255);
    }

    public boolean isOpened() {
        return opened;
    }

    public String getStatusText() {
        if (opened && chipCode == 8) {
            return "AK7604 Bağlı";
        }
        return statusText;
    }

    public String getMcuVersion() {
        return mcuVersion;
    }

    private void handleTwMessage(Message msg) {
        if (msg.what == 266 && msg.arg1 == 0 && msg.obj instanceof String) {
            mcuVersion = (String) msg.obj;
            try {
                String[] parts = mcuVersion.split("-");
                if (parts.length > 3 && parts[3].length() >= 4) {
                    chipCode = Integer.parseInt(parts[3].substring(3, 4), 16);
                }
            } catch (Throwable ignored) {
            }
            notifyListeners();
        } else if (msg.what == 257 && msg.obj instanceof byte[]) {
            byte[] b = (byte[]) msg.obj;
            if (b.length >= 55) {
                if (!pendingWakeApply) {
                    int mcuSubGain = clamp(b[37] & 0xFF, 0, 120);
                    int mcuSubLpf = clamp(b[38] & 0xFF, 0, 10);
                    int mcuPhase = b[43] & 0xFF;
                    int mcuSubChLvl = clamp(b[48] & 0xFF, 0, 9);
                    if (mcuSubChLvl > 0) {
                        subOutLevel = mcuSubChLvl;
                    }
                    if (subMgmtEnabled) {
                        activeSubGain = mcuSubGain;
                        if (!dynSubEnabled || appliedSubBoost == 0) {
                            subGain = mcuSubGain;
                        }
                        subLpfIdx = mcuSubLpf;
                        phaseBitmask = (mcuPhase & ~32) | (phaseBitmask & 32);
                    } else {
                        if (!prefs.contains(KEY_SUB_GAIN)) {
                            subGain = mcuSubGain;
                            activeSubGain = mcuSubGain;
                        }
                        if (!prefs.contains(KEY_SUB_LPF)) {
                            subLpfIdx = mcuSubLpf;
                        }
                        if (prefs.contains(KEY_PHASE_MASK)) {
                            phaseBitmask = (mcuPhase & ~32) | (phaseBitmask & 32);
                        } else {
                            phaseBitmask = mcuPhase;
                        }
                    }

                    int mcuF = clamp(b[41] & 0xFF, 0, 110);
                    int mcuR = clamp(b[42] & 0xFF, 0, 110);
                    activeFrontHpf = mcuF;
                    activeRearHpf = mcuR;
                    if (!isHighVolProtectionEngaged()) {
                        baseFrontHpf = mcuF;
                        baseRearHpf = mcuR;
                        lastSentFrontHpf = mcuF;
                        lastSentRearHpf = mcuR;
                    }
                    for (int i = 0; i < 5; i++) {
                        delays[i] = clamp(b[49 + i] & 0xFF, 0, 12);
                    }
                    dacFilter = clamp(b[54] & 0xFF, 0, 3);
                }
                notifyListeners();
            }
        } else if (msg.what == 515) {
            int max = (msg.arg2 > 0) ? msg.arg2 : 30;
            int vol = clamp(msg.arg1, 0, max);
            mcuMaxVol = max;
            mcuVol = vol;
            boolean forceWake = pendingWakeApply;
            pendingWakeApply = false;
            if (isAnyDynamicFeatureEnabled() || hasToneOffset() || hadActiveManagedEq || forceWake) {
                applyDynamicAudio(vol, forceWake);
            }
            notifyListeners();
        }
    }

    // --- HPF frequency formatter ---

    public static String formatHpfHzShort(int val) {
        val = clamp(val, 0, 110);
        if (val == 0) return "PASS";
        if (val < 10) return "<25 Hz";
        int bucket = val / 10;
        int rem = val % 10;
        if (rem == 0) {
            double hz = HPF_ANCHOR_HZ[bucket];
            return (hz == 31.5d) ? "31.5 Hz" : (((int) hz) + " Hz");
        }
        double fLo = HPF_ANCHOR_HZ[bucket];
        double fHi = HPF_ANCHOR_HZ[Math.min(11, bucket + 1)];
        double interp = fLo * Math.pow(fHi / fLo, rem / 10.0d);
        return "~" + Math.round(interp) + " Hz";
    }

    public static String formatHpfLabel(int val) {
        val = clamp(val, 0, 110);
        if (val == 0) {
            return "PASS (0)";
        }
        if (val < 10) {
            return "PASS / <25 Hz (" + val + ")";
        }
        return formatHpfHzShort(val) + " (" + val + ")";
    }

    public static String formatSubLpfLabel(int idx) {
        idx = clamp(idx, 0, 10);
        return SUB_LPF_HZ[idx] + " Hz (" + idx + ")";
    }

    public static String formatHwLoudLabel(int level) {
        if (level == 1) return "HW Düşük";
        if (level == 2) return "HW Yüksek";
        return "HW Kapalı";
    }

    // --- Crossover & Sub controls ---

    public void setSubMgmtEnabled(boolean enabled) {
        subMgmtEnabled = enabled;
        savePrefs();
        uiHandler.removeCallbacks(sendSubLpfTask);
        uiHandler.removeCallbacks(sendSubGainTask);
        if (enabled) {
            saveDspParamInt(KEY_SUB_LPF, subLpfIdx);
            saveDspParamInt(KEY_SUB_GAIN, subGain);
            saveDspParamInt(KEY_PHASE_MASK, phaseBitmask);
            write3(257, 49, subMuted ? 0 : clamp(subOutLevel, 1, 9));
            write3(257, 39, subLpfIdx);
            write3(257, 44, phaseBitmask & 0xFF);
            applySubGainForCurrentVolume(true);
        } else {
            appliedSubBoost = 0;
            activeSubGain = subGain;
            lastSentSubGain = Integer.MIN_VALUE;
        }
        notifyListeners();
    }

    public void setSubMuted(boolean muted) {
        subMuted = muted;
        savePrefs();
        if (subMgmtEnabled) {
            write3(257, 49, subMuted ? 0 : clamp(subOutLevel, 1, 9));
        }
        notifyListeners();
    }

    public void setDynSubEnabled(boolean enabled) {
        dynSubEnabled = enabled;
        savePrefs();
        int vol = (mcuVol >= 0) ? mcuVol : volStart;
        updateSubPreview(vol);
        if (subMgmtEnabled) {
            applySubGainForCurrentVolume(true);
        }
        notifyListeners();
    }

    public void setDynSubBoostMax(int boostUnits, boolean immediate) {
        dynSubBoostMax = clamp(boostUnits, 0, 60);
        savePrefs();
        int vol = (mcuVol >= 0) ? mcuVol : volStart;
        updateSubPreview(vol);
        if (subMgmtEnabled) {
            uiHandler.removeCallbacks(sendSubGainTask);
            if (immediate) {
                applySubGainForCurrentVolume(false);
            } else {
                uiHandler.postDelayed(sendSubGainTask, DEBOUNCE_MS);
            }
        }
        notifyListeners();
    }

    public void setSubLpf(int idx, boolean immediate) {
        idx = clamp(idx, 0, 10);
        subLpfIdx = idx;
        saveDspParamInt(KEY_SUB_LPF, idx);
        uiHandler.removeCallbacks(sendSubLpfTask);
        if (subMgmtEnabled) {
            if (immediate) {
                write3(257, 39, idx);
            } else {
                uiHandler.postDelayed(sendSubLpfTask, DEBOUNCE_MS);
            }
        }
        notifyListeners();
    }

    public void setFrontHpf(int val, boolean immediate) {
        val = clamp(val, 0, 110);
        baseFrontHpf = val;
        saveDspParamInt(KEY_BASE_FRONT_HPF, val);
        uiHandler.removeCallbacks(sendFrontHpfTask);
        if (immediate) {
            applyHpfForCurrentVolume(false);
        } else {
            activeFrontHpf = computeDesiredHpf(baseFrontHpf, mcuVol);
            uiHandler.postDelayed(sendFrontHpfTask, DEBOUNCE_MS);
        }
        notifyListeners();
    }

    public void setRearHpf(int val, boolean immediate) {
        val = clamp(val, 0, 110);
        baseRearHpf = val;
        saveDspParamInt(KEY_BASE_REAR_HPF, val);
        uiHandler.removeCallbacks(sendRearHpfTask);
        if (immediate) {
            applyHpfForCurrentVolume(false);
        } else {
            activeRearHpf = computeDesiredHpf(baseRearHpf, mcuVol);
            uiHandler.postDelayed(sendRearHpfTask, DEBOUNCE_MS);
        }
        notifyListeners();
    }

    public void setSubGain(int val, boolean immediate) {
        val = clamp(val, 0, 120);
        subGain = val;
        saveDspParamInt(KEY_SUB_GAIN, val);
        int vol = (mcuVol >= 0) ? mcuVol : volStart;
        updateSubPreview(vol);
        uiHandler.removeCallbacks(sendSubGainTask);
        if (subMgmtEnabled) {
            if (immediate) {
                applySubGainForCurrentVolume(false);
            } else {
                uiHandler.postDelayed(sendSubGainTask, DEBOUNCE_MS);
            }
        }
        notifyListeners();
    }

    public boolean isSubPhaseInverted() {
        return (phaseBitmask & 32) != 0;
    }

    public void setSubPhaseInverted(boolean inverted) {
        int next = inverted ? (phaseBitmask | 32) : (phaseBitmask & ~32);
        phaseBitmask = next & 0xFF;
        saveDspParamInt(KEY_PHASE_MASK, phaseBitmask);
        if (subMgmtEnabled) {
            write3(257, 44, phaseBitmask);
        }
        notifyListeners();
    }

    // --- Time Alignment & DAC ---

    public void setDelay(int channelIdx, int step) {
        if (channelIdx < 0 || channelIdx >= 5) return;
        step = clamp(step, 0, 12);
        delays[channelIdx] = step;
        saveDspParamInt(KEY_DELAY_PREFIX + channelIdx, step);
        if (channelIdx != 4 || subMgmtEnabled) {
            write3(257, 50 + channelIdx, step);
        }
        notifyListeners();
    }

    public void resetAllDelays() {
        SharedPreferences.Editor ed = prefs.edit();
        for (int i = 0; i < 5; i++) {
            delays[i] = 0;
            ed.putInt(KEY_DELAY_PREFIX + i, 0);
            if (i != 4 || subMgmtEnabled) {
                write3(257, 50 + i, 0);
            }
        }
        ed.apply();
        notifyListeners();
    }

    public void setDacFilter(int mode) {
        mode = clamp(mode, 0, 3);
        dacFilter = mode;
        saveDspParamInt(KEY_DAC_FILTER, mode);
        write3(257, 55, mode);
        notifyListeners();
    }

    // --- Tone (Bas / Tiz) offset setters ---

    public void setToneBassHalfDb(int halfDb, boolean immediate) {
        toneBassHalfDb = clamp(halfDb, -24, 24);
        savePrefs();
        scheduleDynamicApply(immediate);
    }

    public void setToneTrebleHalfDb(int halfDb, boolean immediate) {
        toneTrebleHalfDb = clamp(halfDb, -24, 24);
        savePrefs();
        scheduleDynamicApply(immediate);
    }

    public void resetTone() {
        toneBassHalfDb = 0;
        toneTrebleHalfDb = 0;
        savePrefs();
        scheduleDynamicApply(true);
    }

    // --- Dynamic Loudness setters ---

    public void setDynamicLoudnessEnabled(boolean enabled) {
        dynLoudEnabled = enabled;
        savePrefs();
        uiHandler.removeCallbacks(sendDynamicTask);
        if (enabled) {
            write3(257, 0, 1);
            eqModeForced = true;
        }
        int vol = (mcuVol >= 0) ? mcuVol : volStart;
        applyDynamicAudio(vol, true);
        notifyListeners();
    }

    public void setMaxBassHalfDb(int halfDb, boolean immediate) {
        maxBassHalfDb = clamp(halfDb, 0, 40);
        if (vol1BassHalfDb < maxBassHalfDb) {
            vol1BassHalfDb = maxBassHalfDb;
        }
        savePrefs();
        scheduleDynamicApply(immediate);
    }

    public void setMaxTrebleHalfDb(int halfDb, boolean immediate) {
        maxTrebleHalfDb = clamp(halfDb, 0, 40);
        if (vol1TrebleHalfDb < maxTrebleHalfDb) {
            vol1TrebleHalfDb = maxTrebleHalfDb;
        }
        savePrefs();
        scheduleDynamicApply(immediate);
    }

    public void setLowSlopeEnabled(boolean enabled) {
        lowSlopeEnabled = enabled;
        if (enabled) {
            if (vol1BassHalfDb < maxBassHalfDb) vol1BassHalfDb = maxBassHalfDb;
            if (vol1TrebleHalfDb < maxTrebleHalfDb) vol1TrebleHalfDb = maxTrebleHalfDb;
        }
        savePrefs();
        scheduleDynamicApply(true);
    }

    public void setVol1BassHalfDb(int halfDb, boolean immediate) {
        int v = clamp(halfDb, 0, 40);
        if (v < maxBassHalfDb) {
            v = maxBassHalfDb;
        }
        vol1BassHalfDb = v;
        savePrefs();
        scheduleDynamicApply(immediate);
    }

    public void setVol1TrebleHalfDb(int halfDb, boolean immediate) {
        int v = clamp(halfDb, 0, 40);
        if (v < maxTrebleHalfDb) {
            v = maxTrebleHalfDb;
        }
        vol1TrebleHalfDb = v;
        savePrefs();
        scheduleDynamicApply(immediate);
    }

    public void setVolStart(int start, boolean immediate) {
        volStart = clamp(start, 1, 25);
        if (volEnd < volStart) {
            volEnd = Math.max(5, volStart);
        }
        savePrefs();
        scheduleDynamicApply(immediate);
    }

    public void setVolEnd(int end, boolean immediate) {
        end = clamp(end, 5, 30);
        if (end < volStart) {
            end = volStart;
        }
        volEnd = end;
        savePrefs();
        scheduleDynamicApply(immediate);
    }

    public void setCustomSlopeEnabled(boolean custom) {
        customSlopeEnabled = custom;
        savePrefs();
        scheduleDynamicApply(true);
    }

    public void setStepPctHalf(int halfPct, boolean immediate) {
        stepPctHalf = clamp(halfPct, 2, 40);
        savePrefs();
        scheduleDynamicApply(immediate);
    }

    public void setGammaTenth(int tenth, boolean immediate) {
        gammaTenth = clamp(tenth, 3, 30);
        savePrefs();
        scheduleDynamicApply(immediate);
    }

    // --- High-Volume Protection setters ---

    public void setHighVolProtEnabled(boolean enabled) {
        highVolProtEnabled = enabled;
        savePrefs();
        uiHandler.removeCallbacks(sendDynamicTask);
        if (enabled) {
            write3(257, 0, 1);
            eqModeForced = true;
        }
        int vol = (mcuVol >= 0) ? mcuVol : volStart;
        applyDynamicAudio(vol, true);
        notifyListeners();
    }

    public void setProtTargetHpf(int val, boolean immediate) {
        protTargetHpf = clamp(val, 30, 80); // 40..125 Hz
        savePrefs();
        scheduleDynamicApply(immediate);
    }

    public void setProtSubCutHalfDb(int halfDb, boolean immediate) {
        protSubCutHalfDb = clamp(halfDb, 0, 18);
        savePrefs();
        scheduleDynamicApply(immediate);
    }

    public void setProtMidBassHalfDb(int halfDb, boolean immediate) {
        protMidBassHalfDb = clamp(halfDb, 0, 12);
        savePrefs();
        scheduleDynamicApply(immediate);
    }

    private void scheduleDynamicApply(boolean immediate) {
        int vol = (mcuVol >= 0) ? mcuVol : volStart;
        updateTelemetryPreview(vol);
        uiHandler.removeCallbacks(sendDynamicTask);
        if (immediate) {
            applyDynamicAudio(vol, false);
        } else {
            uiHandler.postDelayed(sendDynamicTask, DEBOUNCE_MS);
        }
        notifyListeners();
    }

    // --- Core Curves & Hardware Loudness Stacking (NO Headroom Shift) ---

    public double loudnessFactorForVolume(double vol) {
        if (highVolProtEnabled && vol > volEnd) {
            return 0.0d;
        }
        if (vol <= volStart) {
            return 1.0d;
        }
        double t;
        if (customSlopeEnabled) {
            t = ((vol - volStart) * getStepPercent()) / 100.0d;
        } else {
            int span = volEnd - volStart;
            if (span <= 0) {
                return 0.0d;
            }
            t = (vol - volStart) / (double) span;
        }
        if (t <= 0.0d) return 1.0d;
        if (t >= 1.0d) return 0.0d;
        double ratio = 1.0d - Math.pow(t, getGamma());
        if (ratio < 0.0d) return 0.0d;
        if (ratio > 1.0d) return 1.0d;
        return ratio;
    }

    public double computeLoudnessBassDb(double vol) {
        if (highVolProtEnabled && vol > volEnd) {
            return 0.0d;
        }
        double maxB = getMaxBassDb();
        if (vol <= volStart) {
            if (!lowSlopeEnabled) {
                return maxB;
            }
            double peakB = Math.max(maxB, getVol1BassDb());
            if (vol <= 1.0d || volStart <= 1) {
                return peakB;
            }
            double altOran = (vol - 1.0d) / (double) (volStart - 1);
            if (altOran < 0.0d) altOran = 0.0d;
            if (altOran > 1.0d) altOran = 1.0d;
            return peakB - ((peakB - maxB) * altOran);
        }
        return maxB * loudnessFactorForVolume(vol);
    }

    public double computeLoudnessTrebleDb(double vol) {
        if (highVolProtEnabled && vol > volEnd) {
            return 0.0d;
        }
        double maxT = getMaxTrebleDb();
        if (vol <= volStart) {
            if (!lowSlopeEnabled) {
                return maxT;
            }
            double peakT = Math.max(maxT, getVol1TrebleDb());
            if (vol <= 1.0d || volStart <= 1) {
                return peakT;
            }
            double altOran = (vol - 1.0d) / (double) (volStart - 1);
            if (altOran < 0.0d) altOran = 0.0d;
            if (altOran > 1.0d) altOran = 1.0d;
            return peakT - ((peakT - maxT) * altOran);
        }
        return maxT * loudnessFactorForVolume(vol);
    }

    /**
     * Determines AK7604 hardware loudness state (cmd 37: 0=OFF, 1=Low ~+4dB, 2=High ~+8dB)
     * from peakTarget = max(targetBass, targetTreble) when either exceeds EQ's +12.0 dB limit.
     * The hardware offset is subtracted from both Bass and Treble EQ targets without shifting mids.
     */
    private static int hwLoudLevelForPeakTarget(double peakTargetDb) {
        if (peakTargetDb > 16.0d) return 2; // High (~+8 dB HW)
        if (peakTargetDb > 12.0d) return 1; // Low  (~+4 dB HW)
        return 0;                           // OFF  (0 dB HW)
    }

    private static double eqTargetAfterHwLoud(double targetDb, int hwLevel) {
        if (hwLevel == 2) return clampDb(targetDb - 8.0d);
        if (hwLevel == 1) return clampDb(targetDb - 4.0d);
        return clampDb(targetDb);
    }

    public double protectionRatioForVolume(int vol) {
        if (!highVolProtEnabled || vol <= volEnd) return 0.0d;
        double denom = Math.max(1.0d, (double) (30 - volEnd));
        double r = (vol - volEnd) / denom;
        if (r < 0.0d) return 0.0d;
        if (r > 1.0d) return 1.0d;
        return r;
    }

    private int computeDesiredHpf(int baseHpf, int vol) {
        if (!highVolProtEnabled || vol <= volEnd) {
            return baseHpf;
        }
        double ratio = protectionRatioForVolume(vol);
        int calc = baseHpf + (int) Math.round((protTargetHpf - baseHpf) * ratio);
        return clamp(Math.max(baseHpf, calc), 0, 110);
    }

    private int computeDesiredSubGain(int vol) {
        if (!subMgmtEnabled || !dynSubEnabled || dynSubBoostMax <= 0) {
            return subGain;
        }
        if (highVolProtEnabled && vol > volEnd) {
            return subGain;
        }
        double factor = loudnessFactorForVolume(vol);
        int boost = (int) Math.round(dynSubBoostMax * factor);
        return clamp(subGain + boost, 0, 120);
    }

    private void updateSubPreview(int vol) {
        int want = computeDesiredSubGain(vol);
        activeSubGain = want;
        appliedSubBoost = subMgmtEnabled ? (want - subGain) : 0;
    }

    private synchronized void applySubGainForCurrentVolume(boolean force) {
        int vol = (mcuVol >= 0) ? mcuVol : volStart;
        updateSubPreview(vol);
        if (!subMgmtEnabled) {
            return;
        }
        int want = activeSubGain;
        if (force || want != lastSentSubGain) {
            lastSentSubGain = want;
            write3(257, 38, want);
        }
    }

    private void updateTelemetryPreview(int vol) {
        activeFrontHpf = computeDesiredHpf(baseFrontHpf, vol);
        activeRearHpf = computeDesiredHpf(baseRearHpf, vol);
        updateSubPreview(vol);
        if (highVolProtEnabled && vol > volEnd) {
            appliedLoudRatio = 0.0d;
            appliedBassDb = 0.0d;
            appliedTrebleDb = 0.0d;
            appliedHwLoudLevel = 0;
            double r = protectionRatioForVolume(vol);
            appliedSubCutDb = -getProtSubCutDb() * r;
            appliedMidBassDb = getProtMidBassDb() * r;
        } else {
            appliedSubCutDb = 0.0d;
            appliedMidBassDb = 0.0d;
            if (dynLoudEnabled) {
                appliedLoudRatio = loudnessFactorForVolume(vol);
                appliedBassDb = computeLoudnessBassDb(vol);
                appliedTrebleDb = computeLoudnessTrebleDb(vol);
                appliedHwLoudLevel = hwLoudLevelForPeakTarget(Math.max(appliedBassDb, appliedTrebleDb));
            } else {
                appliedLoudRatio = 0.0d;
                appliedBassDb = 0.0d;
                appliedTrebleDb = 0.0d;
                appliedHwLoudLevel = 0;
            }
        }
    }

    private synchronized void applyHpfForCurrentVolume(boolean force) {
        int vol = (mcuVol >= 0) ? mcuVol : 0;
        int wantF = computeDesiredHpf(baseFrontHpf, vol);
        int wantR = computeDesiredHpf(baseRearHpf, vol);
        activeFrontHpf = wantF;
        activeRearHpf = wantR;
        if (force || wantF != lastSentFrontHpf) {
            lastSentFrontHpf = wantF;
            write3(257, 42, wantF);
        }
        if (force || wantR != lastSentRearHpf) {
            lastSentRearHpf = wantR;
            write3(257, 43, wantR);
        }
    }

    /**
     * Unified central EQ + Hardware Loudness + Dynamic HPF calculation.
     * Merges Dynamic Loudness / High-Volume Protection with Tone (Bass/Treble) offsets
     * and clamps every EQ band strictly to MCU's +-12.0 dB range without headroom shifting mids.
     */
    public synchronized void applyDynamicAudio(int vol, boolean force) {
        // 0. Optional Dynamic Subwoofer Gain (strictly skipped unless subMgmtEnabled is ON)
        applySubGainForCurrentVolume(force);

        // 1. Dynamic HPF (or restore to baseFrontHpf / baseRearHpf)
        int wantF = computeDesiredHpf(baseFrontHpf, vol);
        int wantR = computeDesiredHpf(baseRearHpf, vol);
        activeFrontHpf = wantF;
        activeRearHpf = wantR;
        if (force || wantF != lastSentFrontHpf) {
            lastSentFrontHpf = wantF;
            write3(257, 42, wantF);
        }
        if (force || wantR != lastSentRearHpf) {
            lastSentRearHpf = wantR;
            write3(257, 43, wantR);
        }

        // 2. Dynamic Loudness / High-Volume Protection + Hardware Loudness stacking
        double[] gains = new double[6];
        int wantHwLoud = 0;
        boolean managedActive = isAnyDynamicFeatureEnabled() || hasToneOffset();

        if (highVolProtEnabled && vol > volEnd) {
            appliedLoudRatio = 0.0d;
            appliedBassDb = 0.0d;
            appliedTrebleDb = 0.0d;
            wantHwLoud = 0;
            double r = protectionRatioForVolume(vol);
            double subCut = -getProtSubCutDb() * r;
            double midBoost = getProtMidBassDb() * r;
            gains[0] = subCut;   // 35 Hz
            gains[1] = subCut;   // 50 Hz
            gains[2] = midBoost; // 80 Hz
            gains[3] = midBoost; // 125 Hz
            gains[4] = 0.0d;     // 12.5 kHz
            gains[5] = 0.0d;     // 16 kHz
            appliedSubCutDb = subCut;
            appliedMidBassDb = midBoost;
        } else {
            appliedSubCutDb = 0.0d;
            appliedMidBassDb = 0.0d;
            if (dynLoudEnabled) {
                double f = loudnessFactorForVolume(vol);
                double totalBass = computeLoudnessBassDb(vol);
                double totalTreb = computeLoudnessTrebleDb(vol);
                double peakTarget = Math.max(totalBass, totalTreb);
                wantHwLoud = hwLoudLevelForPeakTarget(peakTarget);
                double eqBass = eqTargetAfterHwLoud(totalBass, wantHwLoud);
                double eqTreb = eqTargetAfterHwLoud(totalTreb, wantHwLoud);
                gains[0] = eqBass * 1.00d; // 35 Hz
                gains[1] = eqBass * 0.85d; // 50 Hz
                gains[2] = eqBass * 0.50d; // 80 Hz
                gains[3] = 0.0d;           // 125 Hz
                gains[4] = eqTreb * 0.70d; // 12.5 kHz
                gains[5] = eqTreb * 1.00d; // 16 kHz
                appliedLoudRatio = f;
                appliedBassDb = totalBass;
                appliedTrebleDb = totalTreb;
            } else {
                appliedLoudRatio = 0.0d;
                appliedBassDb = 0.0d;
                appliedTrebleDb = 0.0d;
                wantHwLoud = 0;
            }
        }

        // 3. Merge Tone (Bas / Tiz) offsets into central EQ (no mid attenuation, clamped +-12 dB)
        double toneB = getToneBassDb();
        double toneT = getToneTrebleDb();
        if (toneB != 0.0d) {
            gains[0] += toneB * 1.00d; // 35 Hz
            gains[1] += toneB * 0.85d; // 50 Hz
            gains[2] += toneB * 0.50d; // 80 Hz
        }
        if (toneT != 0.0d) {
            gains[4] += toneT * 0.70d; // 12.5 kHz
            gains[5] += toneT * 1.00d; // 16 kHz
        }
        for (int i = 0; i < gains.length; i++) {
            gains[i] = clampDb(gains[i]);
        }

        appliedHwLoudLevel = wantHwLoud;

        if (!managedActive && !hadActiveManagedEq && !force) {
            return;
        }

        // Ensure Custom EQ mode
        if (managedActive && (force || !eqModeForced)) {
            write3(257, 0, 1);
            eqModeForced = true;
        }

        // Cached Hardware Loudness toggle (cmd 37: 0=OFF, 1=Low, 2=High)
        if (force || wantHwLoud != lastSentHwLoud) {
            lastSentHwLoud = wantHwLoud;
            write3(257, 37, wantHwLoud);
        }

        // Send only changed EQ bands
        for (int i = 0; i < MANAGED_BANDS.length; i++) {
            int tenths = (int) Math.round(gains[i] * 10.0d);
            if (force || tenths != lastSentBandTenths[i]) {
                lastSentBandTenths[i] = tenths;
                writeEqBand(MANAGED_BANDS[i], MANAGED_FREQS[i], tenths / 10.0d, LOUD_Q, LOUD_Q10);
            }
        }

        hadActiveManagedEq = managedActive;
        if (!managedActive) {
            eqModeForced = false;
        }
    }

    private void writeEqBand(int band1To16, int freqHz, double gainDb, double q, int q10) {
        int mcuGain = Ak7604Biquad.dbToMcuGain(gainDb);
        byte[] coeffs = Ak7604Biquad.compute(Ak7604Biquad.SAMPLE_RATE, gainDb, q, freqHz, band1To16);
        write4(257, band1To16, mcuGain, coeffs);
        write3(257, band1To16 + 16, q10);
    }

    // --- Low-level TWUtil reflection writes ---

    private void write2(int what, int arg1) {
        if (!opened || tw == null || mWrite2 == null) return;
        try {
            mWrite2.invoke(tw, what, arg1);
        } catch (Throwable t) {
            Log.w(TAG, "write2 failed: " + what + "," + arg1, t);
        }
    }

    private void write3(int what, int arg1, int arg2) {
        if (!opened || tw == null || mWrite3 == null) return;
        try {
            mWrite3.invoke(tw, what, arg1, arg2);
        } catch (Throwable t) {
            Log.w(TAG, "write3 failed: " + what + "," + arg1 + "," + arg2, t);
        }
    }

    private void write4(int what, int arg1, int arg2, Object obj) {
        if (!opened || tw == null || mWrite4 == null) return;
        try {
            mWrite4.invoke(tw, what, arg1, arg2, obj);
        } catch (Throwable t) {
            Log.w(TAG, "write4 failed: " + what + "," + arg1 + "," + arg2, t);
        }
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private static double clampDb(double db) {
        if (db < -12.0d) return -12.0d;
        if (db > 12.0d) return 12.0d;
        return db;
    }
}
