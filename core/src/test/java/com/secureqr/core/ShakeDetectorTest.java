package com.secureqr.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class ShakeDetectorTest {
    @Test public void walkingAndOneJoltDoNotOpenReport() {
        ShakeDetector detector = new ShakeDetector();
        for (int i = 0; i < 100; i++) assertFalse(detector.sample(i * 100L, 3, 2, 12));
        assertFalse(detector.sample(11000, 30, 0, 0));
        assertFalse(detector.sample(11200, 30, 0, 0)); // Held high is one peak.
        assertFalse(detector.sample(12000, 0, 0, 9.81f));
    }

    @Test public void threeDistinctPeaksTriggerOnceAndCooldownSuppressesRepeatedShaking() {
        ShakeDetector d = new ShakeDetector();
        assertFalse(d.sample(100, 30, 0, 0));
        d.sample(250, 0, 0, 9.81f);
        assertFalse(d.sample(400, -30, 0, 0));
        d.sample(550, 0, 0, 9.81f);
        assertTrue(d.sample(700, 30, 0, 0));
        for (int i = 0; i < 10; i++) {
            d.sample(800 + i * 300L, 0, 0, 9.81f);
            assertFalse(d.sample(950 + i * 300L, 30, 0, 0));
        }
        d.sample(11000, 0, 0, 9.81f);
        assertFalse(d.sample(11200, 30, 0, 0));
        d.sample(11350, 0, 0, 9.81f);
        assertFalse(d.sample(11500, -30, 0, 0));
        d.sample(11650, 0, 0, 9.81f);
        assertTrue(d.sample(11800, 30, 0, 0));
    }

    @Test public void stalePeaksInvalidNumbersAndLifecycleResetCannotTrigger() {
        ShakeDetector d = new ShakeDetector();
        assertFalse(d.sample(100, Float.NaN, 0, 0));
        d.sample(200, 30, 0, 0); d.sample(350, 0, 0, 9.81f);
        assertFalse(d.sample(2000, -30, 0, 0));
        d.reset();
        d.sample(2200, 0, 0, 9.81f);
        assertFalse(d.sample(2400, 30, 0, 0));
    }
}
