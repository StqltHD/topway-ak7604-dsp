package com.ak7604dsp.app;

/**
 * AK7604 16-band Parametric EQ fixed-point IIR biquad coefficient generator.
 * Exact port of stock com.tw.eq (EQService.a / b.c.g.a):
 * - Bands 1..8:  double-precision (hl = 2) -> 5 coeffs x (3B high + 3B low) = 30 bytes
 * - Bands 9..16: single-precision (hl = 1) -> 5 coeffs x 3B = 15 bytes (in 30-byte buffer)
 */
public final class Ak7604Biquad {
    public static final int SAMPLE_RATE = 48000;

    private Ak7604Biquad() {
    }

    private static long quantSingle(double d, int shift) {
        double v = Math.max(-8388608.0d, Math.min(8388607.0d, Math.pow(2.0d, 23 - shift) * d));
        if (v < 0.0d) {
            v += 1.6777216E7d;
        }
        return (int) Math.max(Math.min(v + 0.5d, 1.6777215E7d), 0.0d);
    }

    private static long quantDoubleHigh(double d, long shift) {
        double v = Math.max(-32768.0d, Math.min(32767.99998474d, Math.pow(2.0d, 15 - shift) * d));
        if (v < 0.0d) {
            v += 65536.0d;
        }
        return ((int) Math.max(Math.min(v, 65535.0d), 0.0d)) * 256L;
    }

    private static long quantDoubleLow(double d, long shift) {
        double v = Math.max(-32768.0d, Math.min(32767.99998474d, Math.pow(2.0d, 15 - shift) * d));
        if (v < 0.0d) {
            v += 65536.0d;
        }
        return (long) Math.max(Math.min(((v - ((long) v)) * 8388608.0d) + 0.5d, 8388607.0d), 0.0d);
    }

    public static byte[] compute(int sampleRate, double gainDb, double q, int freqHz, int band1To16) {
        long hl = (band1To16 <= 8) ? 2L : 1L;
        byte[] out = new byte[30];

        double w0 = (6.283185307179586d * freqHz) / (double) sampleRate;
        double sinW = Math.sin(w0);
        double cosW = Math.cos(w0);
        double alpha = sinW / (q * 2.0d);
        double a = Math.pow(10.0d, gainDb / 40.0d);
        double norm = (alpha / a) + 1.0d;

        double cl = (1.0d - (a * alpha)) / norm;
        double dl = (cosW * -2.0d) / norm;
        double el = (-(1.0d - (alpha / a))) / norm;
        double fl = (cosW * 2.0d) / norm;
        double gl = ((a * alpha) + 1.0d) / norm;

        if (hl == 1L) {
            put3(out, 0, quantSingle(cl, 1));
            put3(out, 3, quantSingle(dl, 1));
            put3(out, 6, quantSingle(el, 1));
            put3(out, 9, quantSingle(fl, 1));
            put3(out, 12, quantSingle(gl, 1));
        } else {
            put3(out, 0, quantDoubleHigh(cl, 1L));
            put3(out, 3, quantDoubleLow(cl, 1L));
            put3(out, 6, quantDoubleHigh(dl, 1L));
            put3(out, 9, quantDoubleLow(dl, 1L));
            put3(out, 12, quantDoubleHigh(el, 1L));
            put3(out, 15, quantDoubleLow(el, 1L));
            put3(out, 18, quantDoubleHigh(fl, 1L));
            put3(out, 21, quantDoubleLow(fl, 1L));
            put3(out, 24, quantDoubleHigh(gl, 1L));
            put3(out, 27, quantDoubleLow(gl, 1L));
        }
        return out;
    }

    private static void put3(byte[] dst, int offset, long val) {
        dst[offset] = (byte) (val >> 16);
        dst[offset + 1] = (byte) (val >> 8);
        dst[offset + 2] = (byte) val;
    }

    public static int dbToMcuGain(double gainDb) {
        int val = (int) Math.round(120.0d + (gainDb * 10.0d));
        if (val < 0) return 0;
        if (val > 240) return 240;
        return val;
    }
}
