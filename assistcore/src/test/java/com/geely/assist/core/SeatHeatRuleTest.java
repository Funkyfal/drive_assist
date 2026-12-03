package com.geely.assist.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class SeatHeatRuleTest {
    private long t = 0;

    /** Ticks once a second, n times, with the same inputs; returns the first write or null. */
    private Integer run(SeatHeatRule r, int n, Boolean present, Integer cur, boolean en, int lvl) {
        Integer first = null;
        for (int i = 0; i < n; i++) {
            Integer w = r.step(present, cur, en, lvl, t);
            t += 1_000;
            if (first == null) first = w;
        }
        return first;
    }

    private static SeatHeatRule.Plan strongMediumWeak() {
        return SeatHeatRule.Plan.adaptive(new int[] {3, 2, 1}, new long[] {120_000, 120_000});
    }

    // ---------------------------------------------------------------- constant level

    @Test public void appliesAfterTheSitDebounce() {
        SeatHeatRule r = new SeatHeatRule();
        assertNull(run(r, 3, true, 0, true, 2));                       // t = 0, 1, 2 s
        assertEquals(Integer.valueOf(2), run(r, 1, true, 0, true, 2)); // t = 3 s
    }

    @Test public void aBriefSitDoesNotApply() {
        SeatHeatRule r = new SeatHeatRule();
        assertNull(run(r, 2, true, 0, true, 2));
        assertNull(run(r, 10, false, 0, true, 2));
        assertFalse(r.isSitting());
    }

    @Test public void disabledNeverWritesUntilEnabled() {
        SeatHeatRule r = new SeatHeatRule();
        assertNull(run(r, 10, true, 0, false, 2));
        assertTrue(r.isSitting());
        assertEquals(Integer.valueOf(2), run(r, 1, true, 0, true, 2));
    }

    @Test public void alreadyHeatingIsLeftAlone() {
        SeatHeatRule r = new SeatHeatRule();
        assertNull(run(r, 5, true, 1, true, 2));
        assertNull(run(r, 5, true, 0, true, 2));       // switched off by hand later: still hands off
    }

    @Test public void appliesAgainAfterStandingAndSittingAgain() {
        SeatHeatRule r = new SeatHeatRule();
        run(r, 3, true, 0, true, 2);
        assertEquals(Integer.valueOf(2), run(r, 1, true, 0, true, 2));
        assertNull(run(r, 1, true, 2, true, 2));        // it took
        assertNull(run(r, 6, false, 0, true, 2));       // stood up for 5+ s, heating already off
        assertFalse(r.isSitting());
        assertNull(run(r, 3, true, 0, true, 2));
        assertEquals(Integer.valueOf(2), run(r, 1, true, 0, true, 2));
    }

    @Test public void aLaterLevelChangeIsNotPushed() {
        SeatHeatRule r = new SeatHeatRule();
        run(r, 3, true, 0, true, 2);
        assertEquals(Integer.valueOf(2), run(r, 1, true, 0, true, 2));
        assertNull(run(r, 5, true, 2, true, 3));
    }

    @Test public void retriesAreLimited() {
        SeatHeatRule r = new SeatHeatRule();
        int writes = 0;
        for (int i = 0; i < 40; i++) {
            Integer w = r.step(true, 0, true, 2, t);
            t += 1_000;
            if (w != null) writes++;
        }
        assertEquals(SeatHeatRule.MAX_WRITES, writes);
    }

    @Test public void unreadableLevelWaits() {
        SeatHeatRule r = new SeatHeatRule();
        assertNull(run(r, 10, true, null, true, 2));
        assertEquals(Integer.valueOf(2), run(r, 1, true, 0, true, 2));
    }

    @Test public void aShortStandDoesNotEndTheSit() {
        SeatHeatRule r = new SeatHeatRule();
        run(r, 3, true, 0, true, 2);
        assertEquals(Integer.valueOf(2), run(r, 1, true, 0, true, 2));
        assertNull(run(r, 1, true, 2, true, 2));
        assertNull(run(r, 3, false, 0, true, 2));
        assertTrue(r.isSitting());
        assertNull(run(r, 5, true, 0, true, 2));        // same sit: no second write
    }

    @Test public void ignitionOnAllowsAnotherApply() {
        SeatHeatRule r = new SeatHeatRule();
        run(r, 3, true, 0, true, 2);
        assertEquals(Integer.valueOf(2), run(r, 1, true, 0, true, 2));
        assertNull(run(r, 1, true, 2, true, 2));
        r.onIgnitionOn();
        assertEquals(Integer.valueOf(2), run(r, 1, true, 0, true, 2));
    }

    @Test public void unreadablePresenceKeepsTheState() {
        SeatHeatRule r = new SeatHeatRule();
        run(r, 4, true, 0, false, 2);
        assertTrue(r.isSitting());
        run(r, 20, null, 0, false, 2);
        assertTrue(r.isSitting());
    }

    @Test public void invalidLevelsAreIgnored() {
        SeatHeatRule r = new SeatHeatRule();
        assertNull(run(r, 10, true, 0, true, 0));
        assertNull(run(r, 5, true, 0, true, 4));
        assertEquals(Integer.valueOf(2), run(r, 1, true, 0, true, 2));
    }

    // ---------------------------------------------------------------- switching off on leaving

    @Test public void leavingSwitchesOffWhatWeSwitchedOn() {
        SeatHeatRule r = new SeatHeatRule();
        run(r, 3, true, 0, true, 2);
        assertEquals(Integer.valueOf(2), run(r, 1, true, 0, true, 2));    // t = 3 s: on
        assertNull(run(r, 1, true, 2, true, 2));                          // t = 4 s: it took
        assertNull(run(r, 5, false, 2, true, 2));                         // t = 5..9 s: not gone yet
        assertEquals(Integer.valueOf(0), run(r, 1, false, 2, true, 2));   // t = 10 s: gone, off
        assertNull(run(r, 1, false, 2, true, 2));                         // t = 11 s: waiting
        assertNull(run(r, 1, false, 0, true, 2));                         // t = 12 s: it is off
        assertNull(run(r, 20, false, 0, true, 2));
    }

    @Test public void aLevelChangedByHandIsKeptWhenLeaving() {
        SeatHeatRule r = new SeatHeatRule();
        run(r, 3, true, 0, true, 2);
        assertEquals(Integer.valueOf(2), run(r, 1, true, 0, true, 2));
        assertNull(run(r, 1, true, 3, true, 2));                          // the driver picked 3
        assertNull(run(r, 8, false, 3, true, 2));
        assertFalse(r.isSitting());
    }

    @Test public void heatingThatWasAlreadyOnIsNotSwitchedOffWhenLeaving() {
        SeatHeatRule r = new SeatHeatRule();
        assertNull(run(r, 5, true, 1, true, 2));
        assertNull(run(r, 10, false, 1, true, 2));
        assertFalse(r.isSitting());
    }

    @Test public void aDisabledFunctionDoesNotSwitchOff() {
        SeatHeatRule r = new SeatHeatRule();
        run(r, 3, true, 0, true, 2);
        assertEquals(Integer.valueOf(2), run(r, 1, true, 0, true, 2));
        assertNull(run(r, 1, true, 2, true, 2));
        assertNull(run(r, 12, false, 2, false, 2));
    }

    @Test public void switchOffRetriesAreLimited() {
        SeatHeatRule r = new SeatHeatRule();
        run(r, 3, true, 0, true, 2);
        assertEquals(Integer.valueOf(2), run(r, 1, true, 0, true, 2));
        assertNull(run(r, 1, true, 2, true, 2));
        int offs = 0;
        for (int i = 0; i < 60; i++) {
            Integer w = r.step(false, 2, true, 2, t);   // the car ignores every off write
            t += 1_000;
            if (w != null && w == 0) offs++;
        }
        assertEquals(SeatHeatRule.MAX_WRITES, offs);
    }

    @Test public void sittingAgainCancelsTheSwitchOff() {
        SeatHeatRule r = new SeatHeatRule();
        run(r, 3, true, 0, true, 2);
        assertEquals(Integer.valueOf(2), run(r, 1, true, 0, true, 2));
        assertNull(run(r, 1, true, 2, true, 2));
        assertNull(run(r, 5, false, 2, true, 2));
        assertEquals(Integer.valueOf(0), run(r, 1, false, 2, true, 2));   // first off write
        assertNull(run(r, 4, true, 2, true, 2));                          // back before a retry
        assertTrue(r.isSitting());
    }

    // ---------------------------------------------------------------- adaptive plan

    @Test public void adaptiveStepsDownThenSwitchesOffOnLeaving() {
        SeatHeatRule r = new SeatHeatRule();
        SeatHeatRule.Plan plan = strongMediumWeak();
        int cur = 0;
        List<Integer> writes = new ArrayList<>();
        for (int sec = 0; sec < 600; sec++) {
            boolean present = sec < 400;
            Integer w = r.step(present, cur, true, plan, sec * 1000L);
            if (w != null) {
                writes.add(w);
                cur = w;
            }
        }
        assertEquals(Arrays.asList(3, 2, 1, 0), writes);
    }

    @Test public void adaptiveStopsWhenTheLevelIsChangedByHand() {
        SeatHeatRule r = new SeatHeatRule();
        SeatHeatRule.Plan plan = strongMediumWeak();
        int cur = 0;
        List<Integer> writes = new ArrayList<>();
        for (int sec = 0; sec < 500; sec++) {
            if (sec == 30) cur = 1;                       // the driver picks weak by hand
            Integer w = r.step(true, cur, true, plan, sec * 1000L);
            if (w != null) {
                writes.add(w);
                cur = w;
            }
        }
        assertEquals(Arrays.asList(3), writes);
    }

    @Test public void adaptiveStopsWhenSwitchedOffByHand() {
        SeatHeatRule r = new SeatHeatRule();
        SeatHeatRule.Plan plan = strongMediumWeak();
        int cur = 0;
        List<Integer> writes = new ArrayList<>();
        for (int sec = 0; sec < 500; sec++) {
            if (sec == 30) cur = 0;                       // switched off by hand or by the car
            Integer w = r.step(true, cur, true, plan, sec * 1000L);
            if (w != null) {
                writes.add(w);
                cur = w;
            }
        }
        assertEquals(Arrays.asList(3), writes);
    }

    @Test public void aStageThatNeverLandsStopsRetryingButStillSwitchesOff() {
        SeatHeatRule r = new SeatHeatRule();
        SeatHeatRule.Plan plan = strongMediumWeak();
        int cur = 0;
        List<Integer> writes = new ArrayList<>();
        for (int sec = 0; sec < 600; sec++) {
            boolean present = sec < 400;
            Integer w = r.step(present, cur, true, plan, sec * 1000L);
            if (w != null) {
                writes.add(w);
                if (w == 3 || w == 0) cur = w;            // the car ignores levels 2 and 1
            }
        }
        assertEquals(Arrays.asList(3, 2, 2, 2, 0), writes);
    }

    @Test public void plansAreValidated() {
        assertNull(SeatHeatRule.Plan.constant(0));
        assertNull(SeatHeatRule.Plan.constant(4));
        assertNull(SeatHeatRule.Plan.adaptive(new int[] {3, 2, 1}, new long[] {120_000}));
        assertNull(SeatHeatRule.Plan.adaptive(new int[] {3, 5}, new long[] {120_000}));
        assertNull(SeatHeatRule.Plan.adaptive(new int[] {3, 2}, new long[] {10}));
        assertNull(SeatHeatRule.Plan.adaptive(new int[0], new long[0]));
    }
}