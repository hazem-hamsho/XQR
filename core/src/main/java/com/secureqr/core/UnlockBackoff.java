package com.secureqr.core;

/** Computes the waiting period from the number of failed unlock attempts. */
public final class UnlockBackoff {
    private static final int FREE_FAILURES = 4;
    private static final long DELAY_INCREMENT_MILLIS = 30_000L;

    private UnlockBackoff() {}

    public static int nextFailureCount(int failures) {
        return failures == Integer.MAX_VALUE ? failures : Math.max(0, failures) + 1;
    }

    public static long delayMillis(int failures) {
        return Math.max(0L, (long) failures - FREE_FAILURES) * DELAY_INCREMENT_MILLIS;
    }
}
