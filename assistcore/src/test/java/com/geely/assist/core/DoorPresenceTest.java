package com.geely.assist.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class DoorPresenceTest {
    private static final int OPEN = DoorPresence.OPEN, CLOSED = DoorPresence.CLOSED;

    @Test public void gettingInMakesSomeonePresent() {
        DoorPresence d = new DoorPresence();
        assertEquals(Boolean.FALSE, d.update(CLOSED));
        assertEquals(Boolean.FALSE, d.update(OPEN));
        assertEquals(Boolean.TRUE, d.update(CLOSED));
    }

    @Test public void openingTheDoorWhileSittingMeansLeaving() {
        DoorPresence d = new DoorPresence();
        d.update(CLOSED);
        d.update(OPEN);
        d.update(CLOSED);
        assertEquals(Boolean.FALSE, d.update(OPEN));    // gone at once
        assertEquals(Boolean.FALSE, d.update(CLOSED));  // and closing the door does not bring anyone back
    }

    @Test public void theCycleRepeats() {
        DoorPresence d = new DoorPresence();
        d.update(CLOSED);
        d.update(OPEN);
        assertEquals(Boolean.TRUE, d.update(CLOSED));
        d.update(OPEN);
        assertEquals(Boolean.FALSE, d.update(CLOSED));
        d.update(OPEN);
        assertEquals(Boolean.TRUE, d.update(CLOSED));
    }

    @Test public void aBagLooksLikeSomeone() {
        DoorPresence d = new DoorPresence();
        d.update(CLOSED);
        d.update(OPEN);                                  // the bag goes in
        assertEquals(Boolean.TRUE, d.update(CLOSED));   // known limitation, documented
    }

    @Test public void unreadableKeepsTheState() {
        DoorPresence d = new DoorPresence();
        assertNull(d.update(null));
        d.update(CLOSED);
        d.update(OPEN);
        d.update(CLOSED);
        assertEquals(Boolean.TRUE, d.update(null));
    }
}