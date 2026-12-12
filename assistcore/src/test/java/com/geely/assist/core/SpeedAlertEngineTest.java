package com.geely.assist.core;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SpeedAlertEngineTest {

    @Test
    public void firesOnceOnCrossingAndDoesNotSpamWhileCruisingAboveLimit() {
        SpeedAlertEngine eng = new SpeedAlertEngine();
        assertFalse(eng.update(true, 65f, 70, 12_000L, 1_000L));
        assertTrue(eng.update(true, 71f, 70, 12_000L, 2_000L));
        // Staying above 70 even after cooldown elapsed should NOT re-fire
        assertFalse(eng.update(true, 85f, 70, 12_000L, 20_000L));
        assertFalse(eng.update(true, 90f, 70, 12_000L, 40_000L));
    }

    @Test
    public void cooldownSuppressesTrafficOscillationAroundThreshold() {
        SpeedAlertEngine eng = new SpeedAlertEngine();
        // First crossing at t=1000 -> fires
        assertTrue(eng.update(true, 72f, 70, 12_000L, 1_000L));
        // Drops to 66 at t=3000 -> re-arms, then spikes to 73 at t=5000 (within 12s cooldown) -> suppressed!
        assertFalse(eng.update(true, 66f, 70, 12_000L, 3_000L));
        assertFalse(eng.update(true, 73f, 70, 12_000L, 5_000L));
        // Drops again at t=7000, spikes at t=10000 -> still suppressed!
        assertFalse(eng.update(true, 65f, 70, 12_000L, 7_000L));
        assertFalse(eng.update(true, 71f, 70, 12_000L, 10_000L));
        // Drops at t=12000, crosses at t=14000 (13s > 12s cooldown) -> fires again!
        assertFalse(eng.update(true, 65f, 70, 12_000L, 12_000L));
        assertTrue(eng.update(true, 71f, 70, 12_000L, 14_000L));
    }

    @Test
    public void disabledOrInvalidReadingsNeverFire() {
        SpeedAlertEngine eng = new SpeedAlertEngine();
        assertFalse(eng.update(false, 120f, 70, 12_000L, 1_000L));
        assertFalse(eng.update(true, Float.NaN, 70, 12_000L, 2_000L));
        assertFalse(eng.update(true, -5f, 70, 12_000L, 3_000L));
    }
}
