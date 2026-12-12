package com.geely.assist.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Pure-Java placement, resizing, moving, and serialization for a 10x5 adaptive
 * widget dashboard grid. Tested on the desktop JVM.
 */
public final class DashboardGrid {
    public static final int COLS = 10;
    public static final int ROWS = 5;

    private DashboardGrid() { }

    /** Configured widget entry; col/row < 0 requests auto-placement. */
    public static final class Spec {
        public final String id;
        public final int col;
        public final int row;
        public final int spanX;
        public final int spanY;

        public Spec(String id, int spanX, int spanY) {
            this(id, -1, -1, spanX, spanY);
        }

        public Spec(String id, int col, int row, int spanX, int spanY) {
            this.id = id;
            this.spanX = Math.max(1, Math.min(COLS, spanX));
            this.spanY = Math.max(1, Math.min(ROWS, spanY));
            this.col = col < 0 ? -1 : Math.min(COLS - this.spanX, col);
            this.row = row < 0 ? -1 : Math.min(ROWS - this.spanY, row);
        }
    }

    /** Concrete grid cell placement for one widget. */
    public static final class Placed {
        public final String id;
        public final int col;
        public final int row;
        public final int spanX;
        public final int spanY;

        public Placed(String id, int col, int row, int spanX, int spanY) {
            this.id = id;
            this.col = col;
            this.row = row;
            this.spanX = spanX;
            this.spanY = spanY;
        }
    }

    public static List<Spec> defaultSpecs() {
        return Arrays.asList(
                new Spec("car_status", 0, 0, 4, 2),
                new Spec("seat_heat", 4, 0, 4, 2),
                new Spec("hvac_power", 8, 0, 2, 1),
                new Spec("hvac_ac", 8, 1, 2, 1),
                new Spec("hvac_defrost", 8, 2, 2, 1),
                new Spec("door_lock", 8, 3, 2, 1)
        );
    }

    /** Encodes specs as "id@col,row:spanXxspanY" (omits @col,row when auto). */
    public static String encode(List<Spec> specs) {
        if (specs == null || specs.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (Spec s : specs) {
            if (s == null || s.id == null || s.id.isEmpty()) continue;
            if (sb.length() > 0) sb.append(';');
            sb.append(s.id);
            if (s.col >= 0 && s.row >= 0) {
                sb.append('@').append(s.col).append(',').append(s.row);
            }
            sb.append(':').append(s.spanX).append('x').append(s.spanY);
        }
        return sb.toString();
    }

    /** Parses encoded specs; returns defaults if null, empty list if empty string. */
    public static List<Spec> decode(String raw) {
        if (raw == null) return defaultSpecs();
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return new ArrayList<>();
        List<Spec> out = new ArrayList<>();
        for (String part : trimmed.split(";")) {
            String p = part.trim();
            if (p.isEmpty()) continue;
            String[] kv = p.split(":", 2);
            String head = kv[0].trim();
            String id = head;
            int col = -1, row = -1;
            int at = head.indexOf('@');
            if (at > 0) {
                id = head.substring(0, at).trim();
                String[] xy = head.substring(at + 1).split(",", 2);
                if (xy.length == 2) {
                    try {
                        col = Integer.parseInt(xy[0].trim());
                        row = Integer.parseInt(xy[1].trim());
                    } catch (NumberFormatException ignored) { }
                }
            }
            if (id.isEmpty()) continue;
            int sx = 2, sy = 1;
            if (kv.length == 2) {
                String[] dims = kv[1].trim().split("x", 2);
                if (dims.length == 2) {
                    try {
                        sx = Integer.parseInt(dims[0].trim());
                        sy = Integer.parseInt(dims[1].trim());
                    } catch (NumberFormatException ignored) { }
                }
            }
            out.add(new Spec(id, col, row, sx, sy));
        }
        return out;
    }

    /**
     * Places specs onto the 10x5 grid: explicit non-overlapping positions are honoured
     * first, then remaining (or colliding) widgets fall back to the first free slot.
     */
    public static List<Placed> place(List<Spec> specs) {
        if (specs == null || specs.isEmpty()) return Collections.emptyList();
        boolean[][] used = new boolean[ROWS][COLS];
        List<Placed> out = new ArrayList<>();
        List<Spec> deferred = new ArrayList<>();

        for (Spec s : specs) {
            if (s == null || s.id == null || s.id.isEmpty()) continue;
            if (s.col >= 0 && s.row >= 0
                    && s.col + s.spanX <= COLS && s.row + s.spanY <= ROWS
                    && fits(used, s.col, s.row, s.spanX, s.spanY)) {
                Placed p = new Placed(s.id, s.col, s.row, s.spanX, s.spanY);
                mark(used, p);
                out.add(p);
            } else {
                deferred.add(s);
            }
        }
        for (Spec s : deferred) {
            Placed p = findSlot(used, s.id, s.spanX, s.spanY);
            if (p != null) {
                mark(used, p);
                out.add(p);
            }
        }
        return out;
    }

    /** Adds a widget or updates its size while keeping its current grid position if possible. */
    public static List<Spec> upsert(List<Spec> current, String id, int spanX, int spanY) {
        List<Spec> next = new ArrayList<>();
        boolean updated = false;
        if (current != null) {
            for (Spec s : current) {
                if (s.id.equals(id)) {
                    next.add(new Spec(id, s.col, s.row, spanX, spanY));
                    updated = true;
                } else {
                    next.add(s);
                }
            }
        }
        if (!updated) next.add(new Spec(id, -1, -1, spanX, spanY));
        return materialize(next);
    }

    /** Removes a widget by id. */
    public static List<Spec> remove(List<Spec> current, String id) {
        List<Spec> next = new ArrayList<>();
        if (current != null) {
            for (Spec s : current) {
                if (!s.id.equals(id)) next.add(s);
            }
        }
        return next;
    }

    /**
     * Moves one widget by (dCol, dRow) steps, skipping over occupied cells in that
     * direction until it finds a valid non-overlapping slot within the 10x5 grid.
     */
    public static List<Spec> move(List<Spec> current, String id, int dCol, int dRow) {
        if (current == null || (dCol == 0 && dRow == 0)) return current;
        List<Placed> placed = place(current);
        Placed target = null;
        boolean[][] used = new boolean[ROWS][COLS];
        for (Placed p : placed) {
            if (p.id.equals(id)) {
                target = p;
            } else {
                mark(used, p);
            }
        }
        if (target == null) return current;

        int c = target.col + dCol;
        int r = target.row + dRow;
        while (c >= 0 && r >= 0 && c + target.spanX <= COLS && r + target.spanY <= ROWS) {
            if (fits(used, c, r, target.spanX, target.spanY)) {
                List<Spec> next = new ArrayList<>();
                for (Placed p : placed) {
                    if (p.id.equals(id)) next.add(new Spec(id, c, r, p.spanX, p.spanY));
                    else next.add(new Spec(p.id, p.col, p.row, p.spanX, p.spanY));
                }
                return next;
            }
            c += dCol;
            r += dRow;
        }
        return current;
    }

    /** True when moving widget `id` to (targetCol, targetRow) fits within bounds without overlap. */
    public static boolean canPlaceAt(List<Spec> current, String id, int targetCol, int targetRow) {
        if (current == null || id == null) return false;
        List<Placed> placed = place(current);
        Placed target = null;
        boolean[][] used = new boolean[ROWS][COLS];
        for (Placed p : placed) {
            if (p.id.equals(id)) target = p;
            else mark(used, p);
        }
        if (target == null) return false;
        if (targetCol < 0 || targetRow < 0
                || targetCol + target.spanX > COLS || targetRow + target.spanY > ROWS) {
            return false;
        }
        return fits(used, targetCol, targetRow, target.spanX, target.spanY);
    }

    /** Moves widget `id` directly to (targetCol, targetRow) if it fits without overlap. */
    public static List<Spec> placeAt(List<Spec> current, String id, int targetCol, int targetRow) {
        if (!canPlaceAt(current, id, targetCol, targetRow)) return current;
        List<Placed> placed = place(current);
        List<Spec> next = new ArrayList<>(placed.size());
        for (Placed p : placed) {
            if (p.id.equals(id)) next.add(new Spec(id, targetCol, targetRow, p.spanX, p.spanY));
            else next.add(new Spec(p.id, p.col, p.row, p.spanX, p.spanY));
        }
        return next;
    }

    /** True when resizing widget `id` in place to (newSpanX, newSpanY) fits within 10x5 without overlap. */
    public static boolean canResizeAt(List<Spec> current, String id, int newSpanX, int newSpanY) {
        if (current == null || id == null || newSpanX < 1 || newSpanY < 1) return false;
        List<Placed> placed = place(current);
        Placed target = null;
        boolean[][] used = new boolean[ROWS][COLS];
        for (Placed p : placed) {
            if (p.id.equals(id)) target = p;
            else mark(used, p);
        }
        if (target == null) return false;
        if (target.col + newSpanX > COLS || target.row + newSpanY > ROWS) return false;
        return fits(used, target.col, target.row, newSpanX, newSpanY);
    }

    /** Resizes widget `id` in place to (newSpanX, newSpanY) if it fits without overlap. */
    public static List<Spec> resizeAt(List<Spec> current, String id, int newSpanX, int newSpanY) {
        if (!canResizeAt(current, id, newSpanX, newSpanY)) return current;
        List<Placed> placed = place(current);
        List<Spec> next = new ArrayList<>(placed.size());
        for (Placed p : placed) {
            if (p.id.equals(id)) next.add(new Spec(id, p.col, p.row, newSpanX, newSpanY));
            else next.add(new Spec(p.id, p.col, p.row, p.spanX, p.spanY));
        }
        return next;
    }

    private static List<Spec> materialize(List<Spec> raw) {
        List<Placed> placed = place(raw);
        List<Spec> out = new ArrayList<>(placed.size());
        for (Placed p : placed) {
            out.add(new Spec(p.id, p.col, p.row, p.spanX, p.spanY));
        }
        return out;
    }

    private static Placed findSlot(boolean[][] used, String id, int sx, int sy) {
        for (int r = 0; r <= ROWS - sy; r++) {
            for (int c = 0; c <= COLS - sx; c++) {
                if (fits(used, c, r, sx, sy)) return new Placed(id, c, r, sx, sy);
            }
        }
        return null;
    }

    private static boolean fits(boolean[][] used, int col, int row, int sx, int sy) {
        for (int r = row; r < row + sy; r++) {
            for (int c = col; c < col + sx; c++) {
                if (used[r][c]) return false;
            }
        }
        return true;
    }

    private static void mark(boolean[][] used, Placed p) {
        for (int r = p.row; r < p.row + p.spanY; r++) {
            for (int c = p.col; c < p.col + p.spanX; c++) {
                used[r][c] = true;
            }
        }
    }
}
