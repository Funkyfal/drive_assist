package com.geely.assist.core;

/**
 * Whether someone is in a seat, guessed from that seat's door alone (for the
 * passenger seat, which gives no sensor). Plain Java, tested on a desktop JVM.
 *
 * Opening the door while someone is in the seat means they are leaving; the
 * door closing after an opening with an empty seat means someone got in. This is
 * a guess: a bag put on the seat looks like a person, and after a restart one
 * cycle is lost.
 */
public final class DoorPresence {
    public static final int OPEN = 1, CLOSED = 2;

    private Integer last;
    private boolean present;
    private boolean leaving;

    /**
     * One reading of the door (1 open, 2 closed; null if unreadable).
     * @return whether someone is in the seat, or null before the first reading
     */
    public Boolean update(Integer door) {
        if (door == null) return last == null ? null : present;
        Integer prev = last;
        last = door;
        if (prev != null && !prev.equals(door)) {
            if (door == OPEN) {
                leaving = present;
                present = false;
            } else if (door == CLOSED && prev == OPEN) {
                present = !leaving;
            }
        }
        return present;
    }
}