package com.secureqr.core;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LowLightAdvisorTest {
    @Test
    public void firstDarkFrameNeverSuggestsEvenWithLargeTimestamp() {
        LowLightAdvisor advisor = new LowLightAdvisor();
        assertFalse(advisor.observe(0, 900_000L, false));
    }

    @Test
    public void requiresThreeSecondsOfUnsuccessfulScanning() {
        LowLightAdvisor advisor = new LowLightAdvisor();
        assertFalse(advisor.observe(49, 100L, false));
        assertFalse(advisor.observe(49, 2_100L, false));
        assertFalse(advisor.observe(49, 3_099L, false));
        assertTrue(advisor.observe(49, 3_100L, false));
    }

    @Test
    public void requiresTwoSecondsOfDarknessAfterScanningHasStarted() {
        LowLightAdvisor advisor = new LowLightAdvisor();
        assertFalse(advisor.observe(255, 0L, false));
        assertFalse(advisor.observe(0, 2_500L, false));
        assertFalse(advisor.observe(0, 4_499L, false));
        assertTrue(advisor.observe(0, 4_500L, false));
    }

    @Test
    public void brightThresholdClearsDarkRunWithoutResettingScanTimer() {
        LowLightAdvisor advisor = new LowLightAdvisor();
        assertFalse(advisor.observe(0, 0L, false));
        assertFalse(advisor.observe(75, 2_999L, false));
        assertFalse(advisor.observe(49, 3_000L, false));
        assertFalse(advisor.observe(49, 4_999L, false));
        assertTrue(advisor.observe(49, 5_000L, false));
        assertFalse(advisor.observe(255, 5_001L, false));
    }

    @Test
    public void intermediateLuminanceRetainsAnExistingDarkRun() {
        LowLightAdvisor advisor = new LowLightAdvisor();
        assertFalse(advisor.observe(49, 0L, false));
        assertFalse(advisor.observe(50, 1_000L, false));
        assertTrue(advisor.observe(74, 3_000L, false));
    }

    @Test
    public void intermediateLuminanceCannotStartDarkRun() {
        LowLightAdvisor advisor = new LowLightAdvisor();
        assertFalse(advisor.observe(50, 0L, false));
        assertFalse(advisor.observe(74, 3_000L, false));
        assertFalse(advisor.observe(49, 3_001L, false));
        assertFalse(advisor.observe(50, 5_000L, false));
        assertTrue(advisor.observe(74, 5_001L, false));
    }

    @Test
    public void intermediateLuminanceDoesNotRestartRunAfterBrightFrame() {
        LowLightAdvisor advisor = new LowLightAdvisor();
        assertFalse(advisor.observe(0, 0L, false));
        assertFalse(advisor.observe(75, 3_000L, false));
        assertFalse(advisor.observe(50, 6_000L, false));
        assertFalse(advisor.observe(74, 9_000L, false));
    }

    @Test
    public void decodingResetsBothTimersAndNeverSuggests() {
        LowLightAdvisor advisor = new LowLightAdvisor();
        assertFalse(advisor.observe(0, 0L, false));
        assertTrue(advisor.observe(0, 3_000L, false));
        assertFalse(advisor.observe(0, 4_000L, true));
        assertFalse(advisor.observe(0, 10_000L, false));
        assertFalse(advisor.observe(0, 12_999L, false));
        assertTrue(advisor.observe(0, 13_000L, false));
    }

    @Test
    public void decodedDarkFrameCannotStartNextDarkRun() {
        LowLightAdvisor advisor = new LowLightAdvisor();
        assertFalse(advisor.observe(0, 0L, true));
        assertFalse(advisor.observe(50, 1_000L, false));
        assertFalse(advisor.observe(74, 5_000L, false));
    }

    @Test
    public void repeatedTimestampsAreAllowedAndDoNotAdvanceTimers() {
        LowLightAdvisor advisor = new LowLightAdvisor();
        assertFalse(advisor.observe(0, 0L, false));
        assertFalse(advisor.observe(0, 0L, false));
        assertTrue(advisor.observe(0, 3_000L, false));
        assertTrue(advisor.observe(0, 3_000L, false));
    }

    @Test
    public void rejectsOutOfRangeLuminanceAndNegativeTime() {
        LowLightAdvisor advisor = new LowLightAdvisor();
        assertThrows(IllegalArgumentException.class, () -> advisor.observe(-1, 0L, false));
        assertThrows(IllegalArgumentException.class, () -> advisor.observe(256, 0L, false));
        assertThrows(IllegalArgumentException.class, () -> advisor.observe(0, -1L, false));
        assertFalse(advisor.observe(0, 0L, false));
        assertTrue(advisor.observe(0, 3_000L, false));
    }

    @Test
    public void rejectsDecreasingTimeEvenAfterDecoding() {
        LowLightAdvisor advisor = new LowLightAdvisor();
        assertFalse(advisor.observe(0, 1_000L, false));
        assertThrows(IllegalArgumentException.class, () -> advisor.observe(0, 999L, false));
        assertFalse(advisor.observe(0, 2_000L, true));
        assertThrows(IllegalArgumentException.class, () -> advisor.observe(0, 1_999L, true));
    }

    @Test
    public void invalidObservationDoesNotChangeTimersOrLastTimestamp() {
        LowLightAdvisor advisor = new LowLightAdvisor();
        assertFalse(advisor.observe(0, 0L, false));
        assertThrows(IllegalArgumentException.class, () -> advisor.observe(256, 9_000L, true));
        assertTrue(advisor.observe(0, 3_000L, false));
    }

    @Test
    public void elapsedTimeWorksNearMaximumTimestamp() {
        LowLightAdvisor advisor = new LowLightAdvisor();
        assertFalse(advisor.observe(0, Long.MAX_VALUE - 3_000L, false));
        assertFalse(advisor.observe(0, Long.MAX_VALUE - 1L, false));
        assertTrue(advisor.observe(0, Long.MAX_VALUE, false));
    }
}
