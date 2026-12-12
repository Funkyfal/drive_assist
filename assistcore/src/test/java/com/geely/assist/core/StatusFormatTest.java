package com.geely.assist.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class StatusFormatTest {
    @Test public void outsideTemperatureFromTheRawValue() {
        assertEquals(5.0f, StatusFormat.outsideCelsius(90), 1e-6);
        assertEquals(-15.0f, StatusFormat.outsideCelsius(50), 1e-6);
        assertEquals(0.5f, StatusFormat.outsideCelsius(81), 1e-6);
    }

    @Test public void absurdOrMissingOutsideValuesAreNull() {
        assertNull(StatusFormat.outsideCelsius(null));
        assertNull(StatusFormat.outsideCelsius(400));
        assertNull(StatusFormat.outsideCelsius(-100));
    }

    @Test public void temperatureText() {
        assertEquals("5°C", StatusFormat.temperatureText(5f, true));
        assertEquals("-3.5°C", StatusFormat.temperatureText(-3.5f, true));
        assertEquals("22°", StatusFormat.temperatureText(22f, false));
        assertEquals("22.5°", StatusFormat.temperatureText(22.4f, false));
        assertEquals("22°", StatusFormat.temperatureText(22.2f, false));
        assertEquals("0°C", StatusFormat.temperatureText(-0.2f, true));
    }

    @Test public void unknownTemperatureText() {
        assertEquals("--", StatusFormat.temperatureText(null, true));
        assertEquals("--", StatusFormat.temperatureText(Float.NaN, false));
    }

    @Test public void percentText() {
        assertEquals("77%", StatusFormat.percentText(77.2f));
        assertEquals("100%", StatusFormat.percentText(130f));
        assertEquals("0%", StatusFormat.percentText(-4f));
        assertEquals("--%", StatusFormat.percentText(null));
        assertEquals("--%", StatusFormat.percentText(Float.NaN));
    }

    @Test public void lowIsDecidedOnTheShownNumber() {
        assertTrue(StatusFormat.isLow(19.4f));
        assertFalse(StatusFormat.isLow(19.6f));   // shown as 20%, so not red
        assertFalse(StatusFormat.isLow(20f));
        assertFalse(StatusFormat.isLow(null));
    }

    @Test public void fillIsClampedAndUnknownIsEmpty() {
        assertEquals(0.5f, StatusFormat.fill(50f), 1e-6);
        assertEquals(1.0f, StatusFormat.fill(150f), 1e-6);
        assertEquals(0.0f, StatusFormat.fill(null), 1e-6);
        assertEquals(0.0f, StatusFormat.fill(Float.NaN), 1e-6);
    }

    @Test public void theCabinNumberShowsWhileTheFanRuns() {
        assertTrue(StatusFormat.cabinNumberVisible(true, 2, 28f, 4));
        assertTrue(StatusFormat.cabinNumberVisible(true, 1, 17f, 8));
    }

    @Test public void theWordOffStaysWhenTheFanIsOff() {
        assertFalse(StatusFormat.cabinNumberVisible(true, 0, 28f, 4));
        assertFalse(StatusFormat.cabinNumberVisible(true, -1, 28f, 4));   // unknown counts as off
    }

    @Test public void withoutTheGateTheNumberAlwaysShows() {
        assertTrue(StatusFormat.cabinNumberVisible(false, 0, 28f, 4));
        assertTrue(StatusFormat.cabinNumberVisible(false, -1, 28f, 4));
    }

    @Test public void noNumberWithoutASetpointOrInReverse() {
        assertFalse(StatusFormat.cabinNumberVisible(false, 3, null, 4));
        assertFalse(StatusFormat.cabinNumberVisible(false, 3, Float.NaN, 4));
        assertFalse(StatusFormat.cabinNumberVisible(false, 3, 22f, StatusFormat.GEAR_REVERSE));
    }

    @Test public void carPlayAndThemeHelpers() {
        assertTrue(StatusFormat.isCarPlayPackage("com.njda.adapter"));
        assertTrue(StatusFormat.isCarPlayPackage("com.njda.carplay"));
        assertFalse(StatusFormat.isCarPlayPackage("com.flyme.auto.launcher"));
        assertFalse(StatusFormat.isCarPlayPackage(null));
        assertEquals(0xFF111111, StatusFormat.themeColor(true, 0xFFEEEEEE, 0xFF111111));
        assertEquals(0xFFEEEEEE, StatusFormat.themeColor(false, 0xFFEEEEEE, 0xFF111111));
    }
}