package com.ak7604dsp.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

import java.util.Locale;

/**
 * Compact dark-themed live Canvas graph showing real Dynamic Loudness Bass & Treble curves
 * on a 0..+12 dB scale across MCU volume 0..30, clearly displaying both the Vol 1 -> Vol Start
 * low-volume slope knee and the Vol Start -> Vol End decay, plus High-Volume Protection zone.
 */
public class LoudnessCurveView extends View {
    private static final int COL_BG = 0xFF0D1117;
    private static final int COL_BORDER = 0xFF2B3340;
    private static final int COL_GRID = 0xFF1F2733;
    private static final int COL_TEXT = 0xFF8B949E;
    private static final int COL_CYAN = 0xFF00C8F0;
    private static final int COL_CYAN_FILL = 0x2E00C8F0;
    private static final int COL_AMBER = 0xFFFF9800;
    private static final int COL_AMBER_FILL = 0x24FF9800;
    private static final int COL_GREEN = 0xFF22C55E;
    private static final int COL_WHITE = 0xFFF0F6FC;

    private final Paint pBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pBorder = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pGrid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pBassCurve = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pTrebleCurve = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pProtFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pDashAmber = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pDashCyan = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pDotHalo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pDot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pDotRing = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path bassPath = new Path();
    private final Path treblePath = new Path();
    private final Path fillPath = new Path();
    private final RectF bgRect = new RectF();

    private TwDspManager mgr;

    public LoudnessCurveView(Context context) {
        super(context);
        float d = getResources().getDisplayMetrics().density;

        pBg.setColor(COL_BG);
        pBg.setStyle(Paint.Style.FILL);

        pBorder.setColor(COL_BORDER);
        pBorder.setStyle(Paint.Style.STROKE);
        pBorder.setStrokeWidth(1f * d);

        pGrid.setColor(COL_GRID);
        pGrid.setStyle(Paint.Style.STROKE);
        pGrid.setStrokeWidth(1f * d);

        pText.setColor(COL_TEXT);
        pText.setTextSize(10.5f * d);

        pBassCurve.setColor(COL_CYAN);
        pBassCurve.setStyle(Paint.Style.STROKE);
        pBassCurve.setStrokeWidth(2.6f * d);
        pBassCurve.setStrokeCap(Paint.Cap.ROUND);
        pBassCurve.setStrokeJoin(Paint.Join.ROUND);

        pTrebleCurve.setColor(COL_AMBER);
        pTrebleCurve.setStyle(Paint.Style.STROKE);
        pTrebleCurve.setStrokeWidth(1.8f * d);
        pTrebleCurve.setStrokeCap(Paint.Cap.ROUND);
        pTrebleCurve.setStrokeJoin(Paint.Join.ROUND);

        pFill.setColor(COL_CYAN_FILL);
        pFill.setStyle(Paint.Style.FILL);

        pProtFill.setColor(COL_AMBER_FILL);
        pProtFill.setStyle(Paint.Style.FILL);

        pDashAmber.setColor(COL_AMBER);
        pDashAmber.setStyle(Paint.Style.STROKE);
        pDashAmber.setStrokeWidth(1.2f * d);
        pDashAmber.setPathEffect(new DashPathEffect(new float[]{5f * d, 4f * d}, 0f));

        pDashCyan.setColor(0x6600C8F0);
        pDashCyan.setStyle(Paint.Style.STROKE);
        pDashCyan.setStrokeWidth(1.0f * d);
        pDashCyan.setPathEffect(new DashPathEffect(new float[]{4f * d, 4f * d}, 0f));

        pDotHalo.setColor(0x5522C55E);
        pDotHalo.setStyle(Paint.Style.FILL);

        pDot.setColor(COL_GREEN);
        pDot.setStyle(Paint.Style.FILL);

        pDotRing.setColor(COL_WHITE);
        pDotRing.setStyle(Paint.Style.STROKE);
        pDotRing.setStrokeWidth(1.8f * d);
    }

    public void setManager(TwDspManager manager) {
        this.mgr = manager;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float d = getResources().getDisplayMetrics().density;
        float radius = 10f * d;
        bgRect.set(0.5f * d, 0.5f * d, w - 0.5f * d, h - 0.5f * d);
        canvas.drawRoundRect(bgRect, radius, radius, pBg);
        canvas.drawRoundRect(bgRect, radius, radius, pBorder);

        if (mgr == null) return;

        float padL = 42f * d;
        float padR = 14f * d;
        float padT = 16f * d;
        float padB = 22f * d;
        float plotW = Math.max(1f, w - padL - padR);
        float plotH = Math.max(1f, h - padT - padB);

        // Horizontal grid: 0 dB, +10 dB, +20 dB (+ subtle +12 dB HW Loudness threshold)
        int[] dbTicks = {0, 10, 20};
        for (int db : dbTicks) {
            float y = padT + plotH * (1f - (db / 20f));
            canvas.drawLine(padL, y, padL + plotW, y, pGrid);
            String lbl = (db == 0) ? "0 dB" : ("+" + db);
            canvas.drawText(lbl, 5f * d, y + 3.5f * d, pText);
        }
        float yHw = padT + plotH * (1f - (12f / 20f));
        canvas.drawLine(padL, yHw, padL + plotW, yHw, pDashCyan);

        // Vertical grid: 0, 10, 20, 30
        int[] xTicks = {0, 10, 20, 30};
        for (int xv : xTicks) {
            float x = padL + plotW * (xv / 30f);
            canvas.drawLine(x, padT, x, padT + plotH, pGrid);
            String lbl = String.valueOf(xv);
            float tw = pText.measureText(lbl);
            canvas.drawText(lbl, x - (tw / 2f), h - 6f * d, pText);
        }

        // Subtle knee marker at volStart
        if (mgr.volStart > 1 && mgr.volStart < 30) {
            float xStart = padL + plotW * (mgr.volStart / 30f);
            canvas.drawLine(xStart, padT, xStart, padT + plotH, pDashCyan);
        }

        // High-Volume Protection zone shading (> volEnd)
        if (mgr.highVolProtEnabled && mgr.volEnd < 30) {
            float xProt = padL + plotW * (mgr.volEnd / 30f);
            canvas.drawRect(xProt, padT, padL + plotW, padT + plotH, pProtFill);
            canvas.drawLine(xProt, padT, xProt, padT + plotH, pDashAmber);
        }

        // Smooth Bass (cyan) & Treble (amber) dB curves across 0..30 on 0..+20 dB scale
        bassPath.reset();
        treblePath.reset();
        fillPath.reset();
        int steps = 120;
        for (int i = 0; i <= steps; i++) {
            double v = (30.0d * i) / (double) steps;
            double bDb = Math.max(0.0d, Math.min(20.0d, mgr.computeLoudnessBassDb(v)));
            double tDb = Math.max(0.0d, Math.min(20.0d, mgr.computeLoudnessTrebleDb(v)));

            float x = padL + (float) ((v / 30.0d) * plotW);
            float yB = padT + (float) ((1.0d - (bDb / 20.0d)) * plotH);
            float yT = padT + (float) ((1.0d - (tDb / 20.0d)) * plotH);

            if (i == 0) {
                bassPath.moveTo(x, yB);
                treblePath.moveTo(x, yT);
                fillPath.moveTo(x, padT + plotH);
                fillPath.lineTo(x, yB);
            } else {
                bassPath.lineTo(x, yB);
                treblePath.lineTo(x, yT);
                fillPath.lineTo(x, yB);
            }
        }
        fillPath.lineTo(padL + plotW, padT + plotH);
        fillPath.close();

        canvas.drawPath(fillPath, pFill);
        canvas.drawPath(treblePath, pTrebleCurve);
        canvas.drawPath(bassPath, pBassCurve);

        // Live MCU volume marker dots
        if (mgr.mcuVol >= 0) {
            double v = Math.max(0, Math.min(30, mgr.mcuVol));
            double bDb = Math.max(0.0d, Math.min(20.0d, mgr.computeLoudnessBassDb(v)));
            double tDb = Math.max(0.0d, Math.min(20.0d, mgr.computeLoudnessTrebleDb(v)));
            float mx = padL + (float) ((v / 30.0d) * plotW);
            float myB = padT + (float) ((1.0d - (bDb / 20.0d)) * plotH);
            float myT = padT + (float) ((1.0d - (tDb / 20.0d)) * plotH);

            boolean inProt = mgr.isHighVolProtectionEngaged();
            pDot.setColor(inProt ? COL_AMBER : COL_GREEN);
            pDotHalo.setColor(inProt ? 0x55FF9800 : 0x5522C55E);

            // Treble small dot
            canvas.drawCircle(mx, myT, 3.2f * d, pTrebleCurve);
            // Bass main glowing dot
            canvas.drawCircle(mx, myB, 9f * d, pDotHalo);
            canvas.drawCircle(mx, myB, 4.8f * d, pDot);
            canvas.drawCircle(mx, myB, 4.8f * d, pDotRing);

            String badge = String.format(Locale.US, "Vol %d • Bas +%.1f / Tiz +%.1f dB",
                    mgr.mcuVol, bDb, tDb);
            float bw = pText.measureText(badge);
            pText.setColor(inProt ? COL_AMBER : COL_WHITE);
            canvas.drawText(badge, padL + plotW - bw - 4f * d, padT + 10f * d, pText);
            pText.setColor(COL_TEXT);
        }
    }
}
