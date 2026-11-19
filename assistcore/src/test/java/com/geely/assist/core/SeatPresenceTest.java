package com.geely.assist.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class SeatPresenceTest {
    @Test public void nothingReadableGivesNull() {
        assertNull(SeatPresence.of(null, null));
    }

    @Test public void zerosMeanNobody() {
        assertEquals(Boolean.FALSE, SeatPresence.of(0, 0));
        assertEquals(Boolean.FALSE, SeatPresence.of(0, null));
        assertEquals(Boolean.FALSE, SeatPresence.of(null, 0));
    }

    @Test public void aBeltValueMeansSomeoneIsThere() {
        assertEquals(Boolean.TRUE, SeatPresence.of(1, null));
        assertEquals(Boolean.TRUE, SeatPresence.of(2, 0));
    }

    @Test public void theOccupancySensorAloneIsEnough() {
        assertEquals(Boolean.TRUE, SeatPresence.of(0, 1));
        assertEquals(Boolean.TRUE, SeatPresence.of(null, 1));
    }

    @Test public void oneReadableSignalDecides() {
        assertEquals(Boolean.FALSE, SeatPresence.of(null, 0));
        assertEquals(Boolean.TRUE, SeatPresence.of(1, 0));
    }
}