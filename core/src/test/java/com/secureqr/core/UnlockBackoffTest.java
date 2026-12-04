package com.secureqr.core;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class UnlockBackoffTest {
    @Test
    public void firstFourFailuresAreFree() {
        assertEquals(0L, UnlockBackoff.delayMillis(0));
        assertEquals(0L, UnlockBackoff.delayMillis(1));
        assertEquals(0L, UnlockBackoff.delayMillis(2));
        assertEquals(0L, UnlockBackoff.delayMillis(3));
        assertEquals(0L, UnlockBackoff.delayMillis(4));
    }

    @Test
    public void addsThirtySecondsPerFailureStartingAtFive() {
        assertEquals(30_000L, UnlockBackoff.delayMillis(5));
        assertEquals(60_000L, UnlockBackoff.delayMillis(6));
        assertEquals(90_000L, UnlockBackoff.delayMillis(7));
    }

    @Test
    public void failureCountAdvancesAndSaturatesWithoutOverflow() {
        assertEquals(1, UnlockBackoff.nextFailureCount(0));
        assertEquals(5, UnlockBackoff.nextFailureCount(4));
        assertEquals(Integer.MAX_VALUE, UnlockBackoff.nextFailureCount(Integer.MAX_VALUE - 1));
        assertEquals(Integer.MAX_VALUE, UnlockBackoff.nextFailureCount(Integer.MAX_VALUE));
        assertEquals(64_424_509_290_000L, UnlockBackoff.delayMillis(Integer.MAX_VALUE));
    }

    @Test
    public void negativeCountIsTreatedAsZero() {
        assertEquals(1, UnlockBackoff.nextFailureCount(Integer.MIN_VALUE));
        assertEquals(0L, UnlockBackoff.delayMillis(Integer.MIN_VALUE));
    }
}
