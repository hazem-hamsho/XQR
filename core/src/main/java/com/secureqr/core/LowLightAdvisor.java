package com.secureqr.core;

/** Uses image luminance and unsuccessful scan duration as a low-light heuristic, not lux. */
public final class LowLightAdvisor {
    private long lastObservationMillis = -1L;
    private long scanStartedMillis = -1L;
    private long darkStartedMillis = -1L;

    /**
     * Returns whether a light suggestion is warranted; never controls the flashlight.
     * Timestamps must be nonnegative and nondecreasing. A decoded frame clears both
     * timers, so the next unsuccessful observation begins a new scan interval.
     */
    public boolean observe(int luminance, long nowMillis, boolean decoded) {
        if (luminance < 0 || luminance > 255 || nowMillis < 0L
                || nowMillis < lastObservationMillis) {
            throw new IllegalArgumentException();
        }
        lastObservationMillis = nowMillis;

        if (decoded) {
            scanStartedMillis = -1L;
            darkStartedMillis = -1L;
            return false;
        }
        if (scanStartedMillis < 0L) {
            scanStartedMillis = nowMillis;
        }
        if (luminance < 50) {
            if (darkStartedMillis < 0L) {
                darkStartedMillis = nowMillis;
            }
        } else if (luminance >= 75) {
            darkStartedMillis = -1L;
        }

        return nowMillis - scanStartedMillis >= 3_000L
                && darkStartedMillis >= 0L
                && nowMillis - darkStartedMillis >= 2_000L;
    }
}
