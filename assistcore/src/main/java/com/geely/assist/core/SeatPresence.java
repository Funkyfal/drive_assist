package com.geely.assist.core;

/**
 * Whether someone is in a front seat, from the signals the car gives.
 * Plain Java, tested on a desktop JVM.
 *
 * Belt value: 0 when nobody is belted; 1 or more means someone is there (the
 * catalog says 1 = buckled for the driver and 2 = buckled for the passenger,
 * where 1 may also mean "someone, not buckled"). Occupancy: 1 = occupied, only
 * the passenger seat has this sensor.
 */
public final class SeatPresence {
    private SeatPresence() { }

    /** True/false, or null when neither signal can be read. */
    public static Boolean of(Integer belt, Integer occupancy) {
        if (belt == null && occupancy == null) return null;
        boolean beltOn = belt != null && belt >= 1;
        boolean occupied = occupancy != null && occupancy == 1;
        return beltOn || occupied;
    }
}