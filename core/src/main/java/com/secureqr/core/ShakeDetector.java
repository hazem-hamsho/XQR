package com.secureqr.core;

/** Three separated peaks, not one sustained jolt. No sensor samples are retained. */
public final class ShakeDetector {
    private long first = -1, lastPeak = -1, lastSample = -1, cooldownUntil;
    private int peaks;
    private boolean armed = true;
    public boolean sample(long timeMs, float x, float y, float z) {
        if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z) || timeMs < 0) return false;
        if (timeMs < lastSample) { reset(); return false; }
        lastSample = timeMs;
        double g = Math.sqrt((double)x*x + (double)y*y + (double)z*z) / 9.80665;
        if (g < 1.5) armed = true;
        if (timeMs < cooldownUntil || g < 2.6 || !armed) return false;
        armed = false;
        if (lastPeak >= 0 && timeMs - lastPeak < 120) return false;
        if (first < 0 || timeMs - first > 1200) { first = timeMs; peaks = 0; }
        lastPeak = timeMs;
        if (++peaks < 3) return false;
        cooldownUntil = timeMs + 10000; peaks = 0; first = -1;
        return true;
    }
    public void reset() { first = lastPeak = lastSample = -1; peaks = 0; armed = true; }
}
