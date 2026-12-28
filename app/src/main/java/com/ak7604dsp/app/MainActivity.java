package com.ak7604dsp.app;

import android.app.Activity;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.Locale;

public class MainActivity extends Activity implements TwDspManager.StateListener {
    // Dark automotive palette
    private static final int COL_BG = 0xFF0D1117;
    private static final int COL_CARD = 0xFF161B22;
    private static final int COL_BORDER = 0xFF2B3340;
    private static final int COL_BTN = 0xFF21262D;
    private static final int COL_CYAN = 0xFF00C8F0;
    private static final int COL_GREEN = 0xFF22C55E;
    private static final int COL_AMBER = 0xFFFF9800;
    private static final int COL_RED = 0xFFEF4444;
    private static final int COL_TEXT = 0xFFF0F6FC;
    private static final int COL_SUB = 0xFF8B949E;
    private static final int COL_DARK_TXT = 0xFF081018;

    private static final String[] DELAY_NAMES = {
            "Ön Sol (FL)", "Ön Sağ (FR)", "Arka Sol (RL)", "Arka Sağ (RR)", "Subwoofer (SUB)"
    };
    private static final String[] DAC_LABELS = {
            "Sharp Roll-Off", "Slow Roll-Off", "Short Delay Sharp", "Short Delay Slow"
    };

    private TwDspManager mgr;
    private boolean updatingControls = false;

    // Header & Tabs (5 tabs: Kesim, Subwoofer, Loudness, Bas / Tiz, Zaman & DAC)
    private TextView tvStatus;
    private TextView tvHeaderVol;
    private final TextView[] tabBtns = new TextView[5];
    private final View[] tabPages = new View[5];

    // Tab 0: Crossover SeekBars (Front & Rear HPF)
    private SeekBar sbFrontHpf;
    private TextView tvFrontHpf;
    private SeekBar sbRearHpf;
    private TextView tvRearHpf;

    // Tab 1: Subwoofer Management (Default OFF)
    private Switch swSubMgmt;
    private TextView tvSubLiveStatus;
    private LinearLayout subControlsWrap;
    private TextView btnSubMute;
    private TextView btnSubPhase;
    private SeekBar sbSubGain;
    private TextView tvSubGain;
    private SeekBar sbSubLpf;
    private TextView tvSubLpf;
    private Switch swDynSub;
    private LinearLayout dynSubSliderWrap;
    private SeekBar sbDynSubBoost;
    private TextView tvDynSubBoost;

    // Tab 1: Customizable Dynamic Loudness + High-Volume Protection
    private TextView tvLoudVol;
    private TextView tvLoudBass;
    private TextView tvLoudTreble;
    private TextView tvLoudZone;
    private TextView tvLiveApplied;
    private TextView btnLoudToggle;
    private SeekBar sbMaxBass;
    private TextView tvMaxBass;
    private SeekBar sbMaxTreble;
    private TextView tvMaxTreble;
    private Switch swLowSlope;
    private LinearLayout lowSlopeContainer;
    private SeekBar sbVol1Bass;
    private TextView tvVol1Bass;
    private SeekBar sbVol1Treble;
    private TextView tvVol1Treble;
    private SeekBar sbVolStart;
    private TextView tvVolStart;
    private SeekBar sbVolEnd;
    private TextView tvVolEnd;
    private TextView btnSlopeAuto;
    private TextView btnSlopeCustom;
    private LinearLayout stepPctContainer;
    private SeekBar sbStepPct;
    private TextView tvStepPct;
    private SeekBar sbGamma;
    private TextView tvGamma;
    private LoudnessCurveView curveView;

    // High-Volume Protection & Auto-Start cards
    private Switch swHighVolProt;
    private SeekBar sbProtTargetHpf;
    private TextView tvProtTargetHpf;
    private SeekBar sbProtSubCut;
    private TextView tvProtSubCut;
    private SeekBar sbProtMidBass;
    private TextView tvProtMidBass;
    private Switch swAutoStart;

    // Tab 2: Tone (Bas / Tiz)
    private SeekBar sbToneBass;
    private TextView tvToneBass;
    private SeekBar sbToneTreble;
    private TextView tvToneTreble;

    // Tab 4: Time Alignment & DAC
    private final TextView[] delayValTexts = new TextView[5];
    private final TextView[] dacBtns = new TextView[4];

    private interface SliderCallback {
        void onStep(int delta);
        void onProgress(int progress, boolean isStop);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mgr = TwDspManager.get(this);
        mgr.loadPrefs();

        buildUi();
        mgr.addListener(this);

        new Thread(new Runnable() {
            @Override
            public void run() {
                mgr.ensureOpen();
            }
        }).start();

        if (mgr.shouldKeepServiceRunning()) {
            DspService.start(this);
        }
        refreshUi();
        UpdateChecker.checkAutoOnce(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        mgr.addListener(this);
        if (mgr.isOpened()) {
            mgr.requestSync();
        }
        refreshUi();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (mgr != null) {
            mgr.removeListener(this);
        }
    }

    @Override
    public void onStateChanged() {
        refreshUi();
    }

    private void syncForegroundService() {
        if (mgr.shouldKeepServiceRunning()) {
            if (Build.VERSION.SDK_INT >= 33) {
                if (checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                        != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 101);
                }
            }
            DspService.start(this);
        } else {
            DspService.stop(this);
        }
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(COL_BG);
        root.setPadding(dp(12), dp(10), dp(12), dp(10));

        // 1. Header bar
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(4), 0, dp(4), dp(8));

        TextView title = new TextView(this);
        title.setText("ak7604dsp  v" + UpdateChecker.getCurrentVersionName(this));
        title.setTextColor(COL_CYAN);
        title.setTextSize(19f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title);

        tvStatus = makeBadge("Bağlanıyor...", COL_BTN, COL_SUB);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.leftMargin = dp(12);
        header.addView(tvStatus, stLp);

        header.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

        tvHeaderVol = makeBadge("Ses: --/30", COL_CARD, COL_TEXT);
        LinearLayout.LayoutParams volLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        volLp.rightMargin = dp(8);
        header.addView(tvHeaderVol, volLp);

        TextView btnRefresh = makeButton("Yenile", 14f, dp(42));
        btnRefresh.setPadding(dp(16), 0, dp(16), 0);
        btnRefresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        if (mgr.ensureOpen()) {
                            mgr.requestSync();
                        }
                    }
                }).start();
            }
        });
        header.addView(btnRefresh);
        root.addView(header);

        // 2. Top Navigation Tabs
        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tabRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tabRowLp.bottomMargin = dp(10);

        String[] tabTitles = {"Kesim", "Subwoofer", "Loudness", "Bas / Tiz", "Zaman & DAC"};
        for (int i = 0; i < 5; i++) {
            final int idx = i;
            TextView tb = makeButton(tabTitles[i], 14f, dp(50));
            tb.setSingleLine(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(50), 1f);
            if (i > 0) lp.leftMargin = dp(5);
            tb.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectTab(idx);
                }
            });
            tabBtns[i] = tb;
            tabRow.addView(tb, lp);
        }
        root.addView(tabRow, tabRowLp);

        // 3. Tab Pages
        FrameLayout content = new FrameLayout(this);
        tabPages[0] = wrapScroll(buildCrossoverPage());
        tabPages[1] = wrapScroll(buildSubwooferPage());
        tabPages[2] = wrapScroll(buildLoudnessPage());
        tabPages[3] = wrapScroll(buildTonePage());
        tabPages[4] = wrapScroll(buildTimeDacPage());
        for (int i = 0; i < 5; i++) {
            content.addView(tabPages[i], new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        root.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        selectTab(0);
    }

    private ScrollView wrapScroll(View inner) {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.addView(inner, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return sv;
    }

    private void selectTab(int idx) {
        for (int i = 0; i < 5; i++) {
            tabPages[i].setVisibility(i == idx ? View.VISIBLE : View.GONE);
            styleButton(tabBtns[i], i == idx, COL_CYAN);
        }
    }

    // ==================== TAB 0: CROSSOVER (FRONT & REAR HPF) ====================

    private View buildCrossoverPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        // Front HPF (0..110) — sets baseFrontHpf
        LinearLayout cFront = makeCard(null);
        TextView[] fOut = new TextView[1];
        sbFrontHpf = addSliderBlock(cFront, "Ön Hoparlör Temel HPF (Yüksek Geçiren — cmd 42)", 110, COL_CYAN, fOut, new SliderCallback() {
            @Override
            public void onStep(int delta) {
                mgr.setFrontHpf(mgr.baseFrontHpf + delta, true);
            }

            @Override
            public void onProgress(int progress, boolean isStop) {
                mgr.setFrontHpf(progress, isStop);
            }
        });
        tvFrontHpf = fOut[0];
        page.addView(cFront, cardLp());

        // Rear HPF (0..110) — sets baseRearHpf
        LinearLayout cRear = makeCard(null);
        TextView[] rOut = new TextView[1];
        sbRearHpf = addSliderBlock(cRear, "Arka Hoparlör Temel HPF (Yüksek Geçiren — cmd 43)", 110, COL_CYAN, rOut, new SliderCallback() {
            @Override
            public void onStep(int delta) {
                mgr.setRearHpf(mgr.baseRearHpf + delta, true);
            }

            @Override
            public void onProgress(int progress, boolean isStop) {
                mgr.setRearHpf(progress, isStop);
            }
        });
        tvRearHpf = rOut[0];

        TextView hpfNote = new TextView(this);
        hpfNote.setText("Not: Topway AK7604 MCU protokolünde kesim eğimi (12/24 dB/oct slope) sabit donanım filtresidir. "
                + "Subwoofer LPF, seviye ve faz kontrolleri üstteki \"Subwoofer\" sekmesindedir.");
        hpfNote.setTextColor(COL_SUB);
        hpfNote.setTextSize(12.5f);
        hpfNote.setPadding(dp(4), dp(10), dp(4), 0);
        cRear.addView(hpfNote);
        page.addView(cRear, cardLp());

        return page;
    }

    // ==================== TAB 1: SUBWOOFER MANAGEMENT (DEFAULT OFF) ====================

    private View buildSubwooferPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        // Card 1: Master Subwoofer Management Toggle (Default OFF)
        LinearLayout cMaster = makeCard(null);
        LinearLayout mRow = new LinearLayout(this);
        mRow.setOrientation(LinearLayout.HORIZONTAL);
        mRow.setGravity(Gravity.CENTER_VERTICAL);
        mRow.setPadding(dp(4), dp(2), dp(4), dp(6));

        LinearLayout mCol = new LinearLayout(this);
        mCol.setOrientation(LinearLayout.VERTICAL);

        TextView mTitle = new TextView(this);
        mTitle.setText("Subwoofer Yönetimi Aktif");
        mTitle.setTextColor(COL_TEXT);
        mTitle.setTextSize(16.5f);
        mTitle.setTypeface(Typeface.DEFAULT_BOLD);
        mCol.addView(mTitle);

        TextView mSub = new TextView(this);
        mSub.setText("Varsayılan olarak kapalıdır. Siz açana kadar (açılış ve uyku dönüşü dahil) MCU'ya hiçbir SUB komutu gönderilmez.");
        mSub.setTextColor(COL_SUB);
        mSub.setTextSize(12.5f);
        mSub.setPadding(0, dp(3), dp(8), 0);
        mCol.addView(mSub);

        mRow.addView(mCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        swSubMgmt = new Switch(this);
        swSubMgmt.setScaleX(1.35f);
        swSubMgmt.setScaleY(1.35f);
        swSubMgmt.setPadding(dp(8), dp(8), dp(8), dp(8));
        swSubMgmt.setTrackTintList(ColorStateList.valueOf(COL_BORDER));
        swSubMgmt.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (!updatingControls) {
                    mgr.setSubMgmtEnabled(isChecked);
                    syncForegroundService();
                }
            }
        });
        mRow.addView(swSubMgmt);
        cMaster.addView(mRow);

        tvSubLiveStatus = new TextView(this);
        tvSubLiveStatus.setTextColor(COL_SUB);
        tvSubLiveStatus.setTextSize(13f);
        tvSubLiveStatus.setTypeface(Typeface.DEFAULT_BOLD);
        tvSubLiveStatus.setGravity(Gravity.CENTER);
        tvSubLiveStatus.setPadding(dp(10), dp(8), dp(10), dp(8));
        tvSubLiveStatus.setBackground(makeRounded(COL_BG, COL_BORDER, 8));
        cMaster.addView(tvSubLiveStatus);

        page.addView(cMaster, cardLp());

        // Container for controls below master toggle
        subControlsWrap = new LinearLayout(this);
        subControlsWrap.setOrientation(LinearLayout.VERTICAL);

        // Card 2: Sub Output Mute, Phase, Base Gain & LPF
        LinearLayout cSub = makeCard("AK7604 Subwoofer Çıkışı, Kazanç, LPF & Faz");

        LinearLayout actionRow = makeRow(dp(10));
        btnSubMute = makeButton("SUB Çıkışı: AÇIK (9/9)", 14.5f, dp(50));
        btnSubMute.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!mgr.subMgmtEnabled) return;
                mgr.setSubMuted(!mgr.subMuted);
            }
        });
        actionRow.addView(btnSubMute, weightLp(0, dp(50)));

        btnSubPhase = makeButton("Faz: 0° (Normal)", 14.5f, dp(50));
        btnSubPhase.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!mgr.subMgmtEnabled) return;
                mgr.setSubPhaseInverted(!mgr.isSubPhaseInverted());
            }
        });
        actionRow.addView(btnSubPhase, weightLp(dp(8), dp(50)));
        cSub.addView(actionRow);

        TextView[] gOut = new TextView[1];
        sbSubGain = addSliderBlock(cSub, "Subwoofer Temel Seviyesi (0..120 — cmd 38)", 120, COL_AMBER, gOut, new SliderCallback() {
            @Override
            public void onStep(int delta) {
                if (!mgr.subMgmtEnabled) return;
                mgr.setSubGain(mgr.subGain + delta, true);
            }

            @Override
            public void onProgress(int progress, boolean isStop) {
                if (!mgr.subMgmtEnabled) return;
                mgr.setSubGain(progress, isStop);
            }
        });
        tvSubGain = gOut[0];
        addDivider(cSub);

        TextView[] lpfOut = new TextView[1];
        sbSubLpf = addSliderBlock(cSub, "Subwoofer LPF Kesim Frekansı (25–250 Hz — cmd 39)", 10, COL_CYAN, lpfOut, new SliderCallback() {
            @Override
            public void onStep(int delta) {
                if (!mgr.subMgmtEnabled) return;
                mgr.setSubLpf(mgr.subLpfIdx + delta, true);
            }

            @Override
            public void onProgress(int progress, boolean isStop) {
                if (!mgr.subMgmtEnabled) return;
                mgr.setSubLpf(progress, isStop);
            }
        });
        tvSubLpf = lpfOut[0];
        subControlsWrap.addView(cSub, cardLp());

        // Card 3: Optional Dynamic Sub Boost (Default OFF)
        LinearLayout cDynSub = makeCard(null);
        LinearLayout dsRow = new LinearLayout(this);
        dsRow.setOrientation(LinearLayout.HORIZONTAL);
        dsRow.setGravity(Gravity.CENTER_VERTICAL);
        dsRow.setPadding(dp(4), dp(2), dp(4), dp(8));

        LinearLayout dsCol = new LinearLayout(this);
        dsCol.setOrientation(LinearLayout.VERTICAL);

        TextView dsTitle = new TextView(this);
        dsTitle.setText("Dinamik Sub Artışı (Düşük Ses Desteği)");
        dsTitle.setTextColor(COL_TEXT);
        dsTitle.setTextSize(15.5f);
        dsTitle.setTypeface(Typeface.DEFAULT_BOLD);
        dsCol.addView(dsTitle);

        TextView dsSub = new TextView(this);
        dsSub.setText("Düşük seslerde (0..Vol Başlangıç) Dinamik Loudness eğrisine paralel olarak SUB kazancını artırır, ses yükseldikçe temel seviyeye indirir.");
        dsSub.setTextColor(COL_SUB);
        dsSub.setTextSize(12f);
        dsSub.setPadding(0, dp(2), dp(8), 0);
        dsCol.addView(dsSub);

        dsRow.addView(dsCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        swDynSub = new Switch(this);
        swDynSub.setScaleX(1.35f);
        swDynSub.setScaleY(1.35f);
        swDynSub.setPadding(dp(8), dp(8), dp(8), dp(8));
        swDynSub.setTrackTintList(ColorStateList.valueOf(COL_BORDER));
        swDynSub.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (!updatingControls && mgr.subMgmtEnabled) {
                    mgr.setDynSubEnabled(isChecked);
                    syncForegroundService();
                }
            }
        });
        dsRow.addView(swDynSub);
        cDynSub.addView(dsRow);

        dynSubSliderWrap = new LinearLayout(this);
        dynSubSliderWrap.setOrientation(LinearLayout.VERTICAL);
        TextView[] dsbOut = new TextView[1];
        sbDynSubBoost = addSliderBlock(dynSubSliderWrap, "Maks. Dinamik Sub Artışı (+0 .. +60 Birim)", 60, COL_GREEN, dsbOut, new SliderCallback() {
            @Override
            public void onStep(int delta) {
                if (!mgr.subMgmtEnabled || !mgr.dynSubEnabled) return;
                mgr.setDynSubBoostMax(mgr.dynSubBoostMax + delta, true);
            }

            @Override
            public void onProgress(int progress, boolean isStop) {
                if (!mgr.subMgmtEnabled || !mgr.dynSubEnabled) return;
                mgr.setDynSubBoostMax(progress, isStop);
            }
        });
        tvDynSubBoost = dsbOut[0];
        cDynSub.addView(dynSubSliderWrap);

        subControlsWrap.addView(cDynSub, cardLp());
        page.addView(subControlsWrap);

        return page;
    }

    // ==================== TAB 2: DYNAMIC LOUDNESS + HIGH-VOLUME PROTECTION ====================

    private View buildLoudnessPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        // Live telemetry card
        LinearLayout cLive = makeCard("Canlı MCU Ses & Aktif DSP Durumu");
        LinearLayout metrics = makeRow(dp(8));
        tvLoudVol = makeMetricBox(metrics, "MCU SES SEVİYESİ", "-- / 30", COL_CYAN, false);
        tvLoudBass = makeMetricBox(metrics, "LOUDNESS BAS", "+0.0 dB", COL_GREEN, true);
        tvLoudTreble = makeMetricBox(metrics, "LOUDNESS TİZ", "+0.0 dB", COL_AMBER, true);
        cLive.addView(metrics);

        // Real-time MCU applied protection & HPF readout line
        tvLiveApplied = new TextView(this);
        tvLiveApplied.setTextColor(COL_TEXT);
        tvLiveApplied.setTextSize(14f);
        tvLiveApplied.setTypeface(Typeface.DEFAULT_BOLD);
        tvLiveApplied.setGravity(Gravity.CENTER);
        tvLiveApplied.setPadding(dp(8), dp(8), dp(8), dp(8));
        tvLiveApplied.setBackground(makeRounded(COL_BG, COL_BORDER, 8));
        LinearLayout.LayoutParams laLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        laLp.bottomMargin = dp(6);
        cLive.addView(tvLiveApplied, laLp);

        tvLoudZone = new TextView(this);
        tvLoudZone.setTextColor(COL_SUB);
        tvLoudZone.setTextSize(13f);
        tvLoudZone.setGravity(Gravity.CENTER);
        cLive.addView(tvLoudZone);
        page.addView(cLive, cardLp());

        // Card A: Customizable Dynamic Loudness
        LinearLayout cCtrl = makeCard("Özelleştirilebilir Dinamik Loudness (Arka Plan Servisi)");
        btnLoudToggle = makeButton("DİNAMİK LOUDNESS: KAPALI", 16.5f, dp(54));
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(54));
        tLp.bottomMargin = dp(12);
        btnLoudToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                mgr.setDynamicLoudnessEnabled(!mgr.dynLoudEnabled);
                syncForegroundService();
            }
        });
        cCtrl.addView(btnLoudToggle, tLp);

        TextView[] bassOut = new TextView[1];
        sbMaxBass = addSliderBlock(cCtrl, "Maks. Bas Artışı (0.0 – +20.0 dB)", 40, COL_GREEN, bassOut, new SliderCallback() {
            @Override
            public void onStep(int delta) {
                mgr.setMaxBassHalfDb(mgr.maxBassHalfDb + delta, true);
            }

            @Override
            public void onProgress(int progress, boolean isStop) {
                mgr.setMaxBassHalfDb(progress, isStop);
            }
        });
        tvMaxBass = bassOut[0];
        addDivider(cCtrl);

        TextView[] trebOut = new TextView[1];
        sbMaxTreble = addSliderBlock(cCtrl, "Maks. Tiz Artışı (0.0 – +20.0 dB)", 40, COL_AMBER, trebOut, new SliderCallback() {
            @Override
            public void onStep(int delta) {
                mgr.setMaxTrebleHalfDb(mgr.maxTrebleHalfDb + delta, true);
            }

            @Override
            public void onProgress(int progress, boolean isStop) {
                mgr.setMaxTrebleHalfDb(progress, isStop);
            }
        });
        tvMaxTreble = trebOut[0];
        addDivider(cCtrl);

        // Low-Volume Slope (Vol 1 -> Vol Start) Switch + 2 Peak SeekBars
        LinearLayout lowSwRow = new LinearLayout(this);
        lowSwRow.setOrientation(LinearLayout.HORIZONTAL);
        lowSwRow.setGravity(Gravity.CENTER_VERTICAL);
        lowSwRow.setPadding(dp(2), dp(2), dp(2), dp(6));

        TextView lowSwTitle = new TextView(this);
        lowSwTitle.setText("Düşük Ses Eğimi (Vol 1 → Başlangıç)");
        lowSwTitle.setTextColor(COL_TEXT);
        lowSwTitle.setTextSize(15f);
        lowSwTitle.setTypeface(Typeface.DEFAULT_BOLD);
        lowSwRow.addView(lowSwTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        swLowSlope = new Switch(this);
        swLowSlope.setScaleX(1.3f);
        swLowSlope.setScaleY(1.3f);
        swLowSlope.setPadding(dp(8), dp(6), dp(8), dp(6));
        swLowSlope.setTrackTintList(ColorStateList.valueOf(COL_BORDER));
        swLowSlope.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (!updatingControls) {
                    mgr.setLowSlopeEnabled(isChecked);
                }
            }
        });
        lowSwRow.addView(swLowSlope);
        cCtrl.addView(lowSwRow);

        lowSlopeContainer = new LinearLayout(this);
        lowSlopeContainer.setOrientation(LinearLayout.VERTICAL);

        TextView[] v1BassOut = new TextView[1];
        sbVol1Bass = addSliderBlock(lowSlopeContainer, "Vol 1 Tepe Bas (0.0 – +20.0 dB)", 40, COL_GREEN, v1BassOut, new SliderCallback() {
            @Override
            public void onStep(int delta) {
                if (mgr.lowSlopeEnabled) {
                    mgr.setVol1BassHalfDb(mgr.vol1BassHalfDb + delta, true);
                }
            }

            @Override
            public void onProgress(int progress, boolean isStop) {
                if (mgr.lowSlopeEnabled) {
                    mgr.setVol1BassHalfDb(progress, isStop);
                }
            }
        });
        tvVol1Bass = v1BassOut[0];
        addDivider(lowSlopeContainer);

        TextView[] v1TrebOut = new TextView[1];
        sbVol1Treble = addSliderBlock(lowSlopeContainer, "Vol 1 Tepe Tiz (0.0 – +20.0 dB)", 40, COL_AMBER, v1TrebOut, new SliderCallback() {
            @Override
            public void onStep(int delta) {
                if (mgr.lowSlopeEnabled) {
                    mgr.setVol1TrebleHalfDb(mgr.vol1TrebleHalfDb + delta, true);
                }
            }

            @Override
            public void onProgress(int progress, boolean isStop) {
                if (mgr.lowSlopeEnabled) {
                    mgr.setVol1TrebleHalfDb(progress, isStop);
                }
            }
        });
        tvVol1Treble = v1TrebOut[0];

        cCtrl.addView(lowSlopeContainer);
        addDivider(cCtrl);

        TextView[] startOut = new TextView[1];
        sbVolStart = addSliderBlock(cCtrl, "Tam Destek Ses Sınırı (Vol Başlangıç: 1 – 25)", 24, COL_CYAN, startOut, new SliderCallback() {
            @Override
            public void onStep(int delta) {
                mgr.setVolStart(mgr.volStart + delta, true);
            }

            @Override
            public void onProgress(int progress, boolean isStop) {
                mgr.setVolStart(progress + 1, isStop);
            }
        });
        tvVolStart = startOut[0];
        addDivider(cCtrl);

        TextView[] endOut = new TextView[1];
        sbVolEnd = addSliderBlock(cCtrl, "Sıfırlanma Ses Sınırı (Vol Bitiş: 5 – 30)", 25, COL_CYAN, endOut, new SliderCallback() {
            @Override
            public void onStep(int delta) {
                mgr.setVolEnd(mgr.volEnd + delta, true);
            }

            @Override
            public void onProgress(int progress, boolean isStop) {
                mgr.setVolEnd(progress + 5, isStop);
            }
        });
        tvVolEnd = endOut[0];
        addDivider(cCtrl);

        // 5) Slope Mode Selector: Auto vs Custom %/step
        TextView slopeLbl = new TextView(this);
        slopeLbl.setText("Düşüş Hızı Modu");
        slopeLbl.setTextColor(COL_SUB);
        slopeLbl.setTextSize(13.5f);
        slopeLbl.setTypeface(Typeface.DEFAULT_BOLD);
        slopeLbl.setPadding(0, 0, 0, dp(6));
        cCtrl.addView(slopeLbl);

        LinearLayout slopeRow = makeRow(dp(10));
        btnSlopeAuto = makeButton("Otomatik (Başlangıç–Bitiş)", 13.5f, dp(46));
        btnSlopeAuto.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                mgr.setCustomSlopeEnabled(false);
            }
        });
        slopeRow.addView(btnSlopeAuto, weightLp(0, dp(46)));

        btnSlopeCustom = makeButton("Özel Eğim (% / Kademe)", 13.5f, dp(46));
        btnSlopeCustom.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                mgr.setCustomSlopeEnabled(true);
            }
        });
        slopeRow.addView(btnSlopeCustom, weightLp(dp(8), dp(46)));
        cCtrl.addView(slopeRow);

        // 6) Step Drop %: 1.0% .. 20.0% (0.5% step -> progress 0..38, val = progress + 2)
        stepPctContainer = new LinearLayout(this);
        stepPctContainer.setOrientation(LinearLayout.VERTICAL);
        TextView[] stepOut = new TextView[1];
        sbStepPct = addSliderBlock(stepPctContainer, "Kademe Başına Düşüş (%1.0 – %20.0)", 38, COL_CYAN, stepOut, new SliderCallback() {
            @Override
            public void onStep(int delta) {
                if (mgr.customSlopeEnabled) {
                    mgr.setStepPctHalf(mgr.stepPctHalf + delta, true);
                }
            }

            @Override
            public void onProgress(int progress, boolean isStop) {
                if (mgr.customSlopeEnabled) {
                    mgr.setStepPctHalf(progress + 2, isStop);
                }
            }
        });
        tvStepPct = stepOut[0];
        cCtrl.addView(stepPctContainer);
        addDivider(cCtrl);

        // 7) Curve Shape / Gamma: 0.3 .. 3.0 (0.1 step -> progress 0..27, val = progress + 3)
        TextView[] gammaOut = new TextView[1];
        sbGamma = addSliderBlock(cCtrl, "Eğri Şekli / Gamma (0.3 – 3.0)", 27, COL_AMBER, gammaOut, new SliderCallback() {
            @Override
            public void onStep(int delta) {
                mgr.setGammaTenth(mgr.gammaTenth + delta, true);
            }

            @Override
            public void onProgress(int progress, boolean isStop) {
                mgr.setGammaTenth(progress + 3, isStop);
            }
        });
        tvGamma = gammaOut[0];
        addDivider(cCtrl);

        // 8) Live Loudness Curve Graph (Canvas View, 120 dp height, 0..+20 dB)
        TextView graphLbl = new TextView(this);
        graphLbl.setText("Canlı Loudness Eğrisi (Ses 0–30  •  Bas: Mavi / Tiz: Turuncu  •  0..+20 dB)");
        graphLbl.setTextColor(COL_SUB);
        graphLbl.setTextSize(12.5f);
        graphLbl.setTypeface(Typeface.DEFAULT_BOLD);
        graphLbl.setPadding(0, 0, 0, dp(6));
        cCtrl.addView(graphLbl);

        curveView = new LoudnessCurveView(this);
        curveView.setManager(mgr);
        cCtrl.addView(curveView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(120)));

        page.addView(cCtrl, cardLp());

        // Card B: High-Volume Protection (Dynamic HPF + Mid-Bass / Harman Mode)
        LinearLayout cProt = makeCard(null);

        LinearLayout swRow = new LinearLayout(this);
        swRow.setOrientation(LinearLayout.HORIZONTAL);
        swRow.setGravity(Gravity.CENTER_VERTICAL);
        swRow.setPadding(dp(4), dp(2), dp(4), dp(10));

        TextView swTitle = new TextView(this);
        swTitle.setText("Yüksek Ses Koruması (Vol Bitiş Üstü)");
        swTitle.setTextColor(COL_TEXT);
        swTitle.setTextSize(16f);
        swTitle.setTypeface(Typeface.DEFAULT_BOLD);
        swRow.addView(swTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        swHighVolProt = new Switch(this);
        swHighVolProt.setScaleX(1.35f);
        swHighVolProt.setScaleY(1.35f);
        swHighVolProt.setPadding(dp(8), dp(8), dp(8), dp(8));
        swHighVolProt.setThumbTintList(ColorStateList.valueOf(COL_AMBER));
        swHighVolProt.setTrackTintList(ColorStateList.valueOf(COL_BORDER));
        swHighVolProt.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (!updatingControls) {
                    mgr.setHighVolProtEnabled(isChecked);
                    syncForegroundService();
                }
            }
        });
        swRow.addView(swHighVolProt);
        cProt.addView(swRow);

        // 1) Max Dynamic HPF Target: 40 Hz (30) .. 125 Hz (80) -> progress 0..50
        TextView[] protHpfOut = new TextView[1];
        sbProtTargetHpf = addSliderBlock(cProt, "Maks. Dinamik HPF Hedefi (40 – 125 Hz)", 50, COL_AMBER, protHpfOut, new SliderCallback() {
            @Override
            public void onStep(int delta) {
                mgr.setProtTargetHpf(mgr.protTargetHpf + delta, true);
            }

            @Override
            public void onProgress(int progress, boolean isStop) {
                mgr.setProtTargetHpf(progress + 30, isStop);
            }
        });
        tvProtTargetHpf = protHpfOut[0];
        addDivider(cProt);

        // 2) Sub-Bass Cut (31-50 Hz): 0.0 dB .. -9.0 dB (0.5 dB step -> progress 0..18)
        TextView[] protSubOut = new TextView[1];
        sbProtSubCut = addSliderBlock(cProt, "Alt Bas Kısma (31–50 Hz: 0.0 – -9.0 dB)", 18, COL_RED, protSubOut, new SliderCallback() {
            @Override
            public void onStep(int delta) {
                mgr.setProtSubCutHalfDb(mgr.protSubCutHalfDb + delta, true);
            }

            @Override
            public void onProgress(int progress, boolean isStop) {
                mgr.setProtSubCutHalfDb(progress, isStop);
            }
        });
        tvProtSubCut = protSubOut[0];
        addDivider(cProt);

        // 3) Mid-Bass Boost (80-125 Hz): 0.0 dB .. +6.0 dB (0.5 dB step -> progress 0..12)
        TextView[] protMidOut = new TextView[1];
        sbProtMidBass = addSliderBlock(cProt, "Mid-Bass Artışı (80–125 Hz: 0.0 – +6.0 dB)", 12, COL_GREEN, protMidOut, new SliderCallback() {
            @Override
            public void onStep(int delta) {
                mgr.setProtMidBassHalfDb(mgr.protMidBassHalfDb + delta, true);
            }

            @Override
            public void onProgress(int progress, boolean isStop) {
                mgr.setProtMidBassHalfDb(progress, isStop);
            }
        });
        tvProtMidBass = protMidOut[0];

        page.addView(cProt, cardLp());

        // Card C: Auto-Start & Wake Resync
        LinearLayout cAuto = makeCard(null);
        LinearLayout autoRow = new LinearLayout(this);
        autoRow.setOrientation(LinearLayout.HORIZONTAL);
        autoRow.setGravity(Gravity.CENTER_VERTICAL);
        autoRow.setPadding(dp(4), dp(2), dp(4), dp(4));

        LinearLayout autoTextCol = new LinearLayout(this);
        autoTextCol.setOrientation(LinearLayout.VERTICAL);

        TextView autoTitle = new TextView(this);
        autoTitle.setText("Açılışta Otomatik Başlat");
        autoTitle.setTextColor(COL_TEXT);
        autoTitle.setTextSize(16f);
        autoTitle.setTypeface(Typeface.DEFAULT_BOLD);
        autoTextCol.addView(autoTitle);

        TextView autoSub = new TextView(this);
        autoSub.setText("Teyp açıldığında ve uykudan uyandığında (1.5 sn sonra) DSP ayarlarını MCU'ya otomatik senkronize eder.");
        autoSub.setTextColor(COL_SUB);
        autoSub.setTextSize(12.5f);
        autoSub.setPadding(0, dp(3), dp(8), 0);
        autoTextCol.addView(autoSub);

        autoRow.addView(autoTextCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        swAutoStart = new Switch(this);
        swAutoStart.setScaleX(1.35f);
        swAutoStart.setScaleY(1.35f);
        swAutoStart.setPadding(dp(8), dp(8), dp(8), dp(8));
        swAutoStart.setTrackTintList(ColorStateList.valueOf(COL_BORDER));
        swAutoStart.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (!updatingControls) {
                    mgr.setAutoStartEnabled(isChecked);
                    syncForegroundService();
                }
            }
        });
        autoRow.addView(swAutoStart);
        cAuto.addView(autoRow);
        addDivider(cAuto);

        LinearLayout updRow = new LinearLayout(this);
        updRow.setOrientation(LinearLayout.HORIZONTAL);
        updRow.setGravity(Gravity.CENTER_VERTICAL);
        updRow.setPadding(dp(4), dp(2), dp(4), dp(2));

        TextView tvVer = new TextView(this);
        tvVer.setText("Yüklü Sürüm: v" + UpdateChecker.getCurrentVersionName(this));
        tvVer.setTextColor(COL_SUB);
        tvVer.setTextSize(14f);
        tvVer.setTypeface(Typeface.DEFAULT_BOLD);
        updRow.addView(tvVer, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView btnCheckUpd = makeButton("Güncelleme Kontrol Et", 14f, dp(46));
        btnCheckUpd.setPadding(dp(18), 0, dp(18), 0);
        btnCheckUpd.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                UpdateChecker.checkManual(MainActivity.this);
            }
        });
        updRow.addView(btnCheckUpd);
        cAuto.addView(updRow);

        page.addView(cAuto, cardLp());

        return page;
    }

    private TextView makeMetricBox(LinearLayout parent, String label, String initVal, int valColor, boolean leftGap) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(8), dp(10), dp(8), dp(10));
        box.setBackground(makeRounded(COL_BG, COL_BORDER, 10));

        TextView lbl = new TextView(this);
        lbl.setText(label);
        lbl.setTextColor(COL_SUB);
        lbl.setTextSize(11.5f);
        lbl.setGravity(Gravity.CENTER);
        box.addView(lbl);

        TextView val = new TextView(this);
        val.setText(initVal);
        val.setTextColor(valColor);
        val.setTextSize(22f);
        val.setTypeface(Typeface.DEFAULT_BOLD);
        val.setGravity(Gravity.CENTER);
        val.setPadding(0, dp(4), 0, 0);
        box.addView(val);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (leftGap) lp.leftMargin = dp(8);
        parent.addView(box, lp);
        return val;
    }

    // ==================== TAB 3: TONE (BAS / TİZ) ====================

    private View buildTonePage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        LinearLayout cTone = makeCard("Bas / Tiz Ton Kontrolü (−12.0 – +12.0 dB)");

        TextView[] tbOut = new TextView[1];
        sbToneBass = addSliderBlock(cTone, "Bas (−12.0 – +12.0 dB)", 48, COL_GREEN, tbOut, new SliderCallback() {
            @Override
            public void onStep(int delta) {
                mgr.setToneBassHalfDb(mgr.toneBassHalfDb + delta, true);
            }

            @Override
            public void onProgress(int progress, boolean isStop) {
                mgr.setToneBassHalfDb(progress - 24, isStop);
            }
        });
        tvToneBass = tbOut[0];
        addDivider(cTone);

        TextView[] ttOut = new TextView[1];
        sbToneTreble = addSliderBlock(cTone, "Tiz (−12.0 – +12.0 dB)", 48, COL_AMBER, ttOut, new SliderCallback() {
            @Override
            public void onStep(int delta) {
                mgr.setToneTrebleHalfDb(mgr.toneTrebleHalfDb + delta, true);
            }

            @Override
            public void onProgress(int progress, boolean isStop) {
                mgr.setToneTrebleHalfDb(progress - 24, isStop);
            }
        });
        tvToneTreble = ttOut[0];

        TextView btnResetTone = makeButton("Sıfırla (0.0 dB)", 15f, dp(48));
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        rLp.topMargin = dp(14);
        btnResetTone.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                mgr.resetTone();
            }
        });
        cTone.addView(btnResetTone, rLp);

        TextView note = new TextView(this);
        note.setText("Bu ofsetler Dinamik Loudness ve Yüksek Ses Koruması ile tek merkezi EQ hesabında birleşir "
                + "(orta frekanslar kısılmaz, AK7604 ±12 dB sınırında kırpılır).");
        note.setTextColor(COL_SUB);
        note.setTextSize(12.5f);
        note.setPadding(dp(4), dp(10), dp(4), 0);
        cTone.addView(note);

        page.addView(cTone, cardLp());
        return page;
    }

    // ==================== TAB 4: TIME ALIGNMENT & DAC ====================

    private View buildTimeDacPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        LinearLayout cDelay = makeCard("Zaman Hizalama (0..12 Adım  •  1 Adım = 0.5 ms / 17 cm)");
        for (int i = 0; i < 5; i++) {
            final int ch = i;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rLp.bottomMargin = dp(8);

            TextView name = new TextView(this);
            name.setText(DELAY_NAMES[i]);
            name.setTextColor(COL_TEXT);
            name.setTextSize(15f);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            row.addView(name, new LinearLayout.LayoutParams(dp(150), ViewGroup.LayoutParams.WRAP_CONTENT));

            TextView btnMinus = makeButton("−", 22f, dp(48));
            btnMinus.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    mgr.setDelay(ch, mgr.delays[ch] - 1);
                }
            });
            row.addView(btnMinus, new LinearLayout.LayoutParams(dp(64), dp(48)));

            TextView valTv = new TextView(this);
            valTv.setTextColor(COL_CYAN);
            valTv.setTextSize(15f);
            valTv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            valTv.setGravity(Gravity.CENTER);
            delayValTexts[i] = valTv;
            row.addView(valTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView btnPlus = makeButton("+", 22f, dp(48));
            btnPlus.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    mgr.setDelay(ch, mgr.delays[ch] + 1);
                }
            });
            row.addView(btnPlus, new LinearLayout.LayoutParams(dp(64), dp(48)));

            cDelay.addView(row, rLp);
        }

        TextView btnReset = makeButton("Tüm Gecikmeleri Sıfırla (0 ms)", 14.5f, dp(46));
        btnReset.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                mgr.resetAllDelays();
            }
        });
        cDelay.addView(btnReset, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));
        page.addView(cDelay, cardLp());

        // DAC Filter Card
        LinearLayout cDac = makeCard("AK7604 DAC Dijital Filtre (cmd 55)");
        LinearLayout dRow = makeRow(0);
        for (int i = 0; i < 4; i++) {
            final int mode = i;
            TextView b = makeButton(DAC_LABELS[i], 13.5f, dp(52));
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    mgr.setDacFilter(mode);
                }
            });
            dacBtns[i] = b;
            dRow.addView(b, weightLp(i > 0 ? dp(6) : 0, dp(52)));
        }
        cDac.addView(dRow);
        page.addView(cDac, cardLp());

        return page;
    }

    // ==================== REFRESH UI ====================

    private void refreshUi() {
        updatingControls = true;
        try {
            // Header
            tvStatus.setText(mgr.getStatusText());
            tvStatus.setBackground(makeRounded(mgr.isOpened() ? 0xFF132F23 : COL_BTN,
                    mgr.isOpened() ? COL_GREEN : COL_BORDER, 8));
            tvStatus.setTextColor(mgr.isOpened() ? COL_GREEN : COL_SUB);

            String volText = (mgr.mcuVol >= 0) ? (mgr.mcuVol + " / " + mgr.mcuMaxVol) : ("-- / " + mgr.mcuMaxVol);
            tvHeaderVol.setText("Ses: " + volText);

            // Tab 0: Crossover SeekBars (Front & Rear HPF)
            sbFrontHpf.setProgress(mgr.baseFrontHpf);
            String fLabel = TwDspManager.formatHpfLabel(mgr.baseFrontHpf);
            if (mgr.activeFrontHpf != mgr.baseFrontHpf) {
                fLabel += " → Aktif: " + TwDspManager.formatHpfHzShort(mgr.activeFrontHpf);
            }
            tvFrontHpf.setText(fLabel);

            sbRearHpf.setProgress(mgr.baseRearHpf);
            String rLabel = TwDspManager.formatHpfLabel(mgr.baseRearHpf);
            if (mgr.activeRearHpf != mgr.baseRearHpf) {
                rLabel += " → Aktif: " + TwDspManager.formatHpfHzShort(mgr.activeRearHpf);
            }
            tvRearHpf.setText(rLabel);

            // Tab 1: Subwoofer Management (Default OFF)
            boolean subOn = mgr.subMgmtEnabled;
            swSubMgmt.setChecked(subOn);
            swSubMgmt.setThumbTintList(ColorStateList.valueOf(subOn ? COL_GREEN : COL_SUB));
            subControlsWrap.setAlpha(subOn ? 1.0f : 0.40f);

            boolean muted = mgr.subMuted;
            btnSubMute.setText(muted
                    ? "SUB Çıkışı: MUTE (cmd 49 = 0)"
                    : ("SUB Çıkışı: AÇIK (cmd 49 = " + mgr.subOutLevel + "/9)"));
            styleButton(btnSubMute, muted, COL_RED);

            boolean inv = mgr.isSubPhaseInverted();
            btnSubPhase.setText(inv ? "Faz: 180° (Ters)" : "Faz: 0° (Normal)");
            styleButton(btnSubPhase, inv, COL_AMBER);

            sbSubGain.setEnabled(subOn);
            sbSubGain.setProgress(mgr.subGain);
            if (subOn && mgr.dynSubEnabled && mgr.appliedSubBoost > 0) {
                tvSubGain.setText(mgr.subGain + " + " + mgr.appliedSubBoost + " → " + mgr.activeSubGain + " / 120");
            } else {
                tvSubGain.setText(mgr.subGain + " / 120");
            }

            sbSubLpf.setEnabled(subOn);
            sbSubLpf.setProgress(mgr.subLpfIdx);
            tvSubLpf.setText(TwDspManager.formatSubLpfLabel(mgr.subLpfIdx));

            swDynSub.setEnabled(subOn);
            swDynSub.setChecked(mgr.dynSubEnabled);
            swDynSub.setThumbTintList(ColorStateList.valueOf(
                    (subOn && mgr.dynSubEnabled) ? COL_GREEN : COL_SUB));
            dynSubSliderWrap.setAlpha((subOn && mgr.dynSubEnabled) ? 1.0f : 0.42f);
            sbDynSubBoost.setEnabled(subOn && mgr.dynSubEnabled);
            sbDynSubBoost.setProgress(mgr.dynSubBoostMax);
            tvDynSubBoost.setText("+" + mgr.dynSubBoostMax + " birim");

            if (!subOn) {
                tvSubLiveStatus.setText("Durum: Kapalı — MCU'ya hiçbir Subwoofer komutu gönderilmiyor");
                tvSubLiveStatus.setTextColor(COL_SUB);
            } else {
                String outTxt = muted ? "MUTE (0)" : ("Açık (" + mgr.subOutLevel + "/9)");
                String lpfTxt = TwDspManager.SUB_LPF_HZ[mgr.subLpfIdx] + " Hz";
                String phTxt = inv ? "180°" : "0°";
                tvSubLiveStatus.setText(String.format(Locale.US,
                        "Aktif  |  Çıkış: %s  |  SUB Kazanç: %d / 120  |  LPF: %s  |  Faz: %s",
                        outTxt, mgr.activeSubGain, lpfTxt, phTxt));
                tvSubLiveStatus.setTextColor(muted ? COL_RED : COL_GREEN);
            }

            // Tab 1: Live Telemetry & Active MCU Values
            tvLoudVol.setText(volText);
            tvLoudBass.setText(String.format(Locale.US, "+%.1f dB", mgr.appliedBassDb));
            tvLoudTreble.setText(String.format(Locale.US, "+%.1f dB", mgr.appliedTrebleDb));

            String hpfShort = (mgr.activeFrontHpf == mgr.activeRearHpf)
                    ? TwDspManager.formatHpfHzShort(mgr.activeFrontHpf)
                    : ("Ön " + TwDspManager.formatHpfHzShort(mgr.activeFrontHpf)
                    + " / Arka " + TwDspManager.formatHpfHzShort(mgr.activeRearHpf));
            tvLiveApplied.setText(String.format(Locale.US,
                    "Aktif HPF: %s  |  Alt Bas: %.1f dB  |  Mid-Bass: +%.1f dB",
                    hpfShort, mgr.appliedSubCutDb, mgr.appliedMidBassDb));
            tvLiveApplied.setTextColor(mgr.isHighVolProtectionEngaged() ? COL_AMBER : COL_TEXT);

            if (!mgr.isAnyDynamicFeatureEnabled()) {
                tvLoudZone.setText("Durum: Dinamik Loudness ve Yüksek Ses Koruması kapalı");
            } else if (mgr.mcuVol < 0) {
                tvLoudZone.setText("Durum: Aktif — MCU ses bilgisi (what=515) bekleniyor... (Başlangıç: "
                        + mgr.volStart + ", Bitiş: " + mgr.getEffectiveEndVol() + ")");
            } else if (mgr.isHighVolProtectionEngaged()) {
                int protPct = (int) Math.round(mgr.protectionRatioForVolume(mgr.mcuVol) * 100.0d);
                tvLoudZone.setText(String.format(Locale.US,
                        "Ses: %d/%d  |  Yüksek Ses Koruması: %%%d  |  Loudness: %%0",
                        mgr.mcuVol, mgr.mcuMaxVol, protPct));
            } else {
                int loudPct = mgr.dynLoudEnabled
                        ? (int) Math.round(mgr.loudnessFactorForVolume(mgr.mcuVol) * 100.0d)
                        : 0;
                String hwTag = (mgr.appliedHwLoudLevel > 0)
                        ? ("  |  " + TwDspManager.formatHwLoudLabel(mgr.appliedHwLoudLevel)) : "";
                tvLoudZone.setText(String.format(Locale.US,
                        "Ses: %d/%d  |  Loudness: %%%d  |  Bas: +%.1f dB  |  Tiz: +%.1f dB%s",
                        mgr.mcuVol, mgr.mcuMaxVol, loudPct, mgr.appliedBassDb, mgr.appliedTrebleDb, hwTag));
            }

            // Dynamic Loudness controls
            btnLoudToggle.setText(mgr.dynLoudEnabled
                    ? "DİNAMİK LOUDNESS: AÇIK (Kapatmak için dokun)"
                    : "DİNAMİK LOUDNESS: KAPALI (Açmak için dokun)");
            styleButton(btnLoudToggle, mgr.dynLoudEnabled, COL_GREEN);

            sbMaxBass.setProgress(mgr.maxBassHalfDb);
            tvMaxBass.setText(String.format(Locale.US, "+%.1f dB", mgr.getMaxBassDb()));

            sbMaxTreble.setProgress(mgr.maxTrebleHalfDb);
            tvMaxTreble.setText(String.format(Locale.US, "+%.1f dB", mgr.getMaxTrebleDb()));

            // Low-Volume Slope controls
            swLowSlope.setChecked(mgr.lowSlopeEnabled);
            swLowSlope.setThumbTintList(ColorStateList.valueOf(
                    mgr.lowSlopeEnabled ? COL_GREEN : COL_SUB));
            lowSlopeContainer.setAlpha(mgr.lowSlopeEnabled ? 1.0f : 0.42f);
            sbVol1Bass.setEnabled(mgr.lowSlopeEnabled);
            sbVol1Treble.setEnabled(mgr.lowSlopeEnabled);
            sbVol1Bass.setProgress(mgr.vol1BassHalfDb);
            tvVol1Bass.setText(String.format(Locale.US, "+%.1f dB", mgr.getVol1BassDb()));
            sbVol1Treble.setProgress(mgr.vol1TrebleHalfDb);
            tvVol1Treble.setText(String.format(Locale.US, "+%.1f dB", mgr.getVol1TrebleDb()));

            sbVolStart.setProgress(mgr.volStart - 1);
            tvVolStart.setText("Vol " + mgr.volStart);

            sbVolEnd.setProgress(mgr.volEnd - 5);
            tvVolEnd.setText("Vol " + mgr.volEnd);

            // Slope Mode, Step % and Gamma controls
            styleButton(btnSlopeAuto, !mgr.customSlopeEnabled, COL_CYAN);
            styleButton(btnSlopeCustom, mgr.customSlopeEnabled, COL_CYAN);

            sbStepPct.setProgress(mgr.stepPctHalf - 2);
            sbStepPct.setEnabled(mgr.customSlopeEnabled);
            stepPctContainer.setAlpha(mgr.customSlopeEnabled ? 1.0f : 0.42f);
            int zeroVol = mgr.volStart + (int) Math.ceil(100.0d / mgr.getStepPercent());
            if (zeroVol <= 30) {
                tvStepPct.setText(String.format(Locale.US, "%%%.1f / kademe (Vol %d'de %%0)",
                        mgr.getStepPercent(), zeroVol));
            } else {
                int remAt30 = (int) Math.round(mgr.loudnessFactorForVolume(30.0d) * 100.0d);
                tvStepPct.setText(String.format(Locale.US, "%%%.1f / kademe (Vol 30'da %%%d)",
                        mgr.getStepPercent(), remAt30));
            }

            sbGamma.setProgress(mgr.gammaTenth - 3);
            double g = mgr.getGamma();
            String gDesc = (mgr.gammaTenth == 10) ? "Tam Doğrusal"
                    : (mgr.gammaTenth < 10 ? "Başta Hızlı" : "Başta Yavaş");
            tvGamma.setText(String.format(Locale.US, "%.1f (%s)", g, gDesc));

            if (curveView != null) {
                curveView.invalidate();
            }

            // High-Volume Protection controls
            swHighVolProt.setChecked(mgr.highVolProtEnabled);
            swHighVolProt.setThumbTintList(ColorStateList.valueOf(
                    mgr.highVolProtEnabled ? COL_AMBER : COL_SUB));

            sbProtTargetHpf.setProgress(mgr.protTargetHpf - 30);
            tvProtTargetHpf.setText(TwDspManager.formatHpfLabel(mgr.protTargetHpf));

            sbProtSubCut.setProgress(mgr.protSubCutHalfDb);
            tvProtSubCut.setText(String.format(Locale.US, "-%.1f dB", mgr.getProtSubCutDb()));

            sbProtMidBass.setProgress(mgr.protMidBassHalfDb);
            tvProtMidBass.setText(String.format(Locale.US, "+%.1f dB", mgr.getProtMidBassDb()));

            swAutoStart.setChecked(mgr.autoStartEnabled);
            swAutoStart.setThumbTintList(ColorStateList.valueOf(
                    mgr.autoStartEnabled ? COL_CYAN : COL_SUB));

            // Tab 2: Tone (Bas / Tiz)
            sbToneBass.setProgress(mgr.toneBassHalfDb + 24);
            tvToneBass.setText(String.format(Locale.US, "%+.1f dB", mgr.getToneBassDb()));
            sbToneTreble.setProgress(mgr.toneTrebleHalfDb + 24);
            tvToneTreble.setText(String.format(Locale.US, "%+.1f dB", mgr.getToneTrebleDb()));

            // Tab 2: Delays & DAC
            for (int i = 0; i < 5; i++) {
                int step = mgr.delays[i];
                double ms = step * 0.5d;
                int cm = step * 17;
                delayValTexts[i].setText(String.format(Locale.US, "%2d adım  |  %.1f ms  |  %3d cm", step, ms, cm));
            }
            for (int i = 0; i < 4; i++) {
                styleButton(dacBtns[i], mgr.dacFilter == i, COL_CYAN);
            }
        } finally {
            updatingControls = false;
        }
    }

    // ==================== REUSABLE CAR-FRIENDLY SLIDER BLOCK ====================

    private SeekBar addSliderBlock(LinearLayout parent, String title, int max, int accentColor,
                                   TextView[] valueOut, final SliderCallback cb) {
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams topLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        topLp.bottomMargin = dp(4);

        TextView tvTitle = new TextView(this);
        tvTitle.setText(title);
        tvTitle.setTextColor(COL_SUB);
        tvTitle.setTextSize(13.5f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        topRow.addView(tvTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvVal = new TextView(this);
        tvVal.setTextColor(accentColor);
        tvVal.setTextSize(17.5f);
        tvVal.setTypeface(Typeface.DEFAULT_BOLD);
        tvVal.setGravity(Gravity.END);
        valueOut[0] = tvVal;
        topRow.addView(tvVal);
        parent.addView(topRow, topLp);

        LinearLayout ctrlRow = new LinearLayout(this);
        ctrlRow.setOrientation(LinearLayout.HORIZONTAL);
        ctrlRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView btnMinus = makeButton("−", 22f, dp(50));
        btnMinus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cb.onStep(-1);
            }
        });
        ctrlRow.addView(btnMinus, new LinearLayout.LayoutParams(dp(56), dp(50)));

        SeekBar sb = new SeekBar(this);
        sb.setMax(max);
        sb.setMinimumHeight(dp(52));
        sb.setPadding(dp(16), dp(12), dp(16), dp(12));
        sb.setThumb(makeThumb(accentColor));
        sb.setProgressTintList(ColorStateList.valueOf(accentColor));
        sb.setProgressBackgroundTintList(ColorStateList.valueOf(COL_BORDER));
        sb.setSplitTrack(false);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser && !updatingControls) {
                    cb.onProgress(progress, false);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (!updatingControls) {
                    cb.onProgress(seekBar.getProgress(), true);
                }
            }
        });
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(0, dp(52), 1f);
        sbLp.leftMargin = dp(6);
        sbLp.rightMargin = dp(6);
        ctrlRow.addView(sb, sbLp);

        TextView btnPlus = makeButton("+", 22f, dp(50));
        btnPlus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cb.onStep(1);
            }
        });
        ctrlRow.addView(btnPlus, new LinearLayout.LayoutParams(dp(56), dp(50)));

        parent.addView(ctrlRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return sb;
    }

    private GradientDrawable makeThumb(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setSize(dp(26), dp(26));
        d.setColor(color);
        d.setStroke(dp(2), COL_TEXT);
        return d;
    }

    private void addDivider(LinearLayout parent) {
        View v = new View(this);
        v.setBackgroundColor(COL_BORDER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        lp.topMargin = dp(8);
        lp.bottomMargin = dp(8);
        parent.addView(v, lp);
    }

    // ==================== UI HELPERS ====================

    private LinearLayout makeCard(String headerTitle) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(makeRounded(COL_CARD, COL_BORDER, 12));
        card.setPadding(dp(12), dp(10), dp(12), dp(12));

        if (headerTitle != null) {
            TextView h = new TextView(this);
            h.setText(headerTitle);
            h.setTextColor(COL_SUB);
            h.setTextSize(13f);
            h.setTypeface(Typeface.DEFAULT_BOLD);
            h.setPadding(dp(2), 0, 0, dp(8));
            card.addView(h);
        }
        return card;
    }

    private LinearLayout makeRow(int bottomMargin) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = bottomMargin;
        r.setLayoutParams(lp);
        return r;
    }

    private TextView makeButton(String text, float sp, int heightPx) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(sp);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setMinHeight(heightPx);
        tv.setPadding(dp(6), dp(4), dp(6), dp(4));
        styleButton(tv, false, COL_CYAN);
        return tv;
    }

    private TextView makeBadge(String text, int bg, int fg) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(13f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(fg);
        tv.setPadding(dp(10), dp(6), dp(10), dp(6));
        tv.setBackground(makeRounded(bg, COL_BORDER, 8));
        return tv;
    }

    private void styleButton(TextView tv, boolean active, int activeBg) {
        if (active) {
            tv.setBackground(makeRounded(activeBg, activeBg, 10));
            tv.setTextColor(COL_DARK_TXT);
        } else {
            tv.setBackground(makeRounded(COL_BTN, COL_BORDER, 10));
            tv.setTextColor(COL_TEXT);
        }
    }

    private GradientDrawable makeRounded(int fillColor, int strokeColor, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fillColor);
        d.setCornerRadius(dp(radiusDp));
        d.setStroke(dp(1), strokeColor);
        return d;
    }

    private LinearLayout.LayoutParams cardLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        return lp;
    }

    private LinearLayout.LayoutParams weightLp(int leftMargin, int heightPx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, heightPx, 1f);
        lp.leftMargin = leftMargin;
        return lp;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
