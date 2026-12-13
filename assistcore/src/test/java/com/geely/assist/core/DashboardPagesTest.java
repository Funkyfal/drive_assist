package com.geely.assist.core;

import com.geely.assist.core.DashboardGrid.Spec;
import com.geely.assist.core.DashboardPages.State;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class DashboardPagesTest {

    @Test
    public void migratesLegacySinglePageWhenRawIsNull() {
        State s = DashboardPages.decode(null, "speed@0,0:2x2;clock@2,0:3x2");
        assertEquals(1, s.count());
        assertEquals(0, s.homeIndex);
        assertEquals(2, s.page(0).size());
        assertEquals("speed", s.page(0).get(0).id);
        assertEquals("clock", s.page(0).get(1).id);
    }

    @Test
    public void addRemoveAndHomeIndexAdjustment() {
        State s = DashboardPages.decode(null, "speed@0,0:2x2");
        s = DashboardPages.addPage(s);
        s = DashboardPages.addPage(s);
        assertEquals(3, s.count());

        s = DashboardPages.setHome(s, 2);
        assertEquals(2, s.homeIndex);

        // Removing page before home shifts homeIndex down
        s = DashboardPages.removePage(s, 0);
        assertEquals(2, s.count());
        assertEquals(1, s.homeIndex);

        // Removing home page itself clamps homeIndex to last valid page
        s = DashboardPages.removePage(s, 1);
        assertEquals(1, s.count());
        assertEquals(0, s.homeIndex);

        // Cannot remove the last remaining page
        State unchanged = DashboardPages.removePage(s, 0);
        assertEquals(1, unchanged.count());
    }

    @Test
    public void enforcesMaxPagesLimit() {
        State s = DashboardPages.decode(null, "");
        for (int i = 0; i < 20; i++) {
            s = DashboardPages.addPage(s);
        }
        assertEquals(DashboardPages.MAX_PAGES, s.count());
    }

    @Test
    public void roundTripPreservesEmptyPagesAndHomeIndex() {
        State s = DashboardPages.decode(null, "speed@0,0:2x2");
        s = DashboardPages.addPage(s);
        s = DashboardPages.addPage(s);
        s = DashboardPages.updatePage(s, 2, Arrays.asList(new Spec("clock", 1, 1, 3, 2)));
        s = DashboardPages.setHome(s, 1);

        String encoded = DashboardPages.encode(s);
        State decoded = DashboardPages.decode(encoded, null);
        assertEquals(3, decoded.count());
        assertEquals(1, decoded.homeIndex);
        assertEquals(1, decoded.page(0).size());
        assertTrue(decoded.page(1).isEmpty());
        assertEquals(1, decoded.page(2).size());
        assertEquals("clock", decoded.page(2).get(0).id);
    }

    @Test
    public void movePageReordersAndTracksHomeIndex() {
        State s = DashboardPages.decode(null, "speed@0,0:2x2");
        s = DashboardPages.addPage(s);
        s = DashboardPages.addPage(s);
        s = DashboardPages.updatePage(s, 1, Arrays.asList(new Spec("clock", 0, 0, 3, 2)));
        s = DashboardPages.setHome(s, 1);

        // Move home page (1) to index 2
        s = DashboardPages.movePage(s, 1, 2);
        assertEquals(2, s.homeIndex);
        assertEquals("clock", s.page(2).get(0).id);

        // Move page 0 to index 2 -> home (was 2) shifts left to 1
        s = DashboardPages.movePage(s, 0, 2);
        assertEquals(1, s.homeIndex);
        assertEquals("clock", s.page(1).get(0).id);
        assertEquals("speed", s.page(2).get(0).id);
    }

    @Test
    public void protectsOnlyLastSettingsWidgetAndItsPage() {
        State s = DashboardPages.decode(null, "settings@0,0:1x1;speed@2,0:2x2");
        s = DashboardPages.addPage(s);
        // Only page 0 has settings: cannot remove settings from page 0, cannot remove page 0
        assertEquals(1, DashboardPages.countPagesWithWidget(s, "settings"));
        assertTrue(!DashboardPages.canRemoveWidget(s, 0, "settings"));
        assertTrue(DashboardPages.canRemoveWidget(s, 0, "speed"));
        assertTrue(!DashboardPages.canRemovePage(s, 0));
        assertTrue(DashboardPages.canRemovePage(s, 1));

        // Add settings to page 1 as well: now BOTH pages can remove settings and BOTH can be deleted
        s = DashboardPages.updatePage(s, 1, Collections.singletonList(new Spec("settings", 0, 0, 1, 1)));
        assertEquals(2, DashboardPages.countPagesWithWidget(s, "settings"));
        assertTrue(DashboardPages.canRemoveWidget(s, 0, "settings"));
        assertTrue(DashboardPages.canRemoveWidget(s, 1, "settings"));
        assertTrue(DashboardPages.canRemovePage(s, 0));
        assertTrue(DashboardPages.canRemovePage(s, 1));
    }
}
