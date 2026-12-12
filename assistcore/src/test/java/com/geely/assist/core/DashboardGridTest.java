package com.geely.assist.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.geely.assist.core.DashboardGrid.Placed;
import com.geely.assist.core.DashboardGrid.Spec;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class DashboardGridTest {
    @Test public void encodeAndDecodeRoundTrip() {
        List<Spec> specs = Arrays.asList(
                new Spec("car_status", 0, 0, 4, 2),
                new Spec("seat_heat", 4, 0, 4, 2),
                new Spec("hvac_ac", 8, 1, 2, 1)
        );
        String encoded = DashboardGrid.encode(specs);
        assertEquals("car_status@0,0:4x2;seat_heat@4,0:4x2;hvac_ac@8,1:2x1", encoded);

        List<Spec> decoded = DashboardGrid.decode(encoded);
        assertEquals(3, decoded.size());
        assertEquals("hvac_ac", decoded.get(2).id);
        assertEquals(8, decoded.get(2).col);
        assertEquals(1, decoded.get(2).row);
        assertEquals(2, decoded.get(2).spanX);
        assertEquals(1, decoded.get(2).spanY);
    }

    @Test public void decodeNullReturnsDefaultsAndEmptyReturnsEmpty() {
        assertEquals(6, DashboardGrid.decode(null).size());
        assertTrue(DashboardGrid.decode("").isEmpty());
    }

    @Test public void placesExplicitAndAutoWidgetsWithoutOverlap() {
        List<Placed> placed = DashboardGrid.place(Arrays.asList(
                new Spec("a", 2, 1, 4, 2),
                new Spec("b", 2, 1)
        ));
        assertEquals(2, placed.size());
        assertEquals(2, placed.get(0).col);
        assertEquals(1, placed.get(0).row);

        assertEquals(0, placed.get(1).col);
        assertEquals(0, placed.get(1).row);
    }

    @Test public void moveHopsOverOccupiedCells() {
        List<Spec> specs = Arrays.asList(
                new Spec("a", 0, 0, 2, 1),
                new Spec("b", 2, 0, 2, 1)
        );
        List<Spec> moved = DashboardGrid.move(specs, "a", 1, 0);
        List<Placed> placed = DashboardGrid.place(moved);
        Placed a = placed.get(0).id.equals("a") ? placed.get(0) : placed.get(1);
        assertEquals(4, a.col);
        assertEquals(0, a.row);
    }

    @Test public void dropsWidgetWhenGridIsFull() {
        List<Placed> placed = DashboardGrid.place(Arrays.asList(
                new Spec("a", 0, 0, 10, 5),
                new Spec("overflow", 1, 1)
        ));
        assertEquals(1, placed.size());
        assertEquals("a", placed.get(0).id);
    }

    @Test public void upsertAndRemove() {
        List<Spec> s = DashboardGrid.defaultSpecs();
        int before = s.size();
        s = DashboardGrid.upsert(s, "quick_actions", 4, 2);
        assertEquals(before + 1, s.size());
        s = DashboardGrid.upsert(s, "car_status", 3, 2);
        assertEquals(before + 1, s.size());
        s = DashboardGrid.remove(s, "seat_heat");
        assertEquals(before, s.size());
    }

    @Test public void canPlaceAtAndPlaceAt() {
        List<Spec> specs = Arrays.asList(
                new Spec("a", 0, 0, 2, 2),
                new Spec("b", 2, 0, 2, 1)
        );
        assertTrue(DashboardGrid.canPlaceAt(specs, "a", 5, 3));
        assertTrue(!DashboardGrid.canPlaceAt(specs, "a", 1, 0));
        assertTrue(!DashboardGrid.canPlaceAt(specs, "a", 9, 0));

        List<Spec> moved = DashboardGrid.placeAt(specs, "a", 5, 3);
        List<Placed> placed = DashboardGrid.place(moved);
        Placed a = placed.get(0).id.equals("a") ? placed.get(0) : placed.get(1);
        assertEquals(5, a.col);
        assertEquals(3, a.row);
    }

    @Test public void canResizeAtAndResizeAt() {
        List<Spec> specs = Arrays.asList(
                new Spec("a", 0, 0, 2, 2),
                new Spec("b", 3, 0, 2, 2)
        );
        // Fits horizontally up to col 3 (spanX=3) and vertically up to row 5
        assertTrue(DashboardGrid.canResizeAt(specs, "a", 3, 3));
        // Overlaps "b" at col 3
        assertTrue(!DashboardGrid.canResizeAt(specs, "a", 4, 2));
        // Exceeds grid bounds
        assertTrue(!DashboardGrid.canResizeAt(specs, "b", 8, 2));

        List<Spec> resized = DashboardGrid.resizeAt(specs, "a", 3, 3);
        List<Placed> placed = DashboardGrid.place(resized);
        Placed a = placed.get(0).id.equals("a") ? placed.get(0) : placed.get(1);
        assertEquals(3, a.spanX);
        assertEquals(3, a.spanY);
    }
}
