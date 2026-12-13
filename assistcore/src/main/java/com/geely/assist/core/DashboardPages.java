package com.geely.assist.core;

import com.geely.assist.core.DashboardGrid.Spec;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure-Java state & serialization for a multi-page dashboard (1..10 screens)
 * with a designated home screen index and automatic migration from single-page storage.
 */
public final class DashboardPages {
    public static final int MAX_PAGES = 10;

    private DashboardPages() { }

    public static final class State {
        public final int homeIndex;
        public final List<List<Spec>> pages;

        public State(int homeIndex, List<List<Spec>> pages) {
            List<List<Spec>> copy = new ArrayList<>();
            if (pages != null) {
                for (List<Spec> p : pages) {
                    copy.add(p == null ? new ArrayList<>() : new ArrayList<>(p));
                    if (copy.size() >= MAX_PAGES) break;
                }
            }
            if (copy.isEmpty()) {
                copy.add(new ArrayList<>(DashboardGrid.defaultSpecs()));
            }
            this.pages = Collections.unmodifiableList(copy);
            this.homeIndex = Math.max(0, Math.min(this.pages.size() - 1, homeIndex));
        }

        public int count() {
            return pages.size();
        }

        public List<Spec> page(int idx) {
            int safe = Math.max(0, Math.min(pages.size() - 1, idx));
            return pages.get(safe);
        }
    }

    /** Encodes state as "home=<idx>\n<page0>\n<page1>...". */
    public static String encode(State state) {
        if (state == null) return "";
        StringBuilder sb = new StringBuilder();
        sb.append("home=").append(state.homeIndex);
        for (List<Spec> page : state.pages) {
            sb.append('\n').append(DashboardGrid.encode(page));
        }
        return sb.toString();
    }

    /**
     * Decodes multi-page state. If raw is null/empty, migrates legacySinglePage
     * (or falls back to defaultSpecs() when legacySinglePage is also null).
     */
    public static State decode(String raw, String legacySinglePage) {
        if (raw == null || raw.trim().isEmpty()) {
            List<List<Spec>> single = new ArrayList<>();
            single.add(new ArrayList<>(DashboardGrid.decode(legacySinglePage)));
            return new State(0, single);
        }
        String[] lines = raw.split("\n", -1);
        int home = 0;
        int startLine = 0;
        if (lines.length > 0 && lines[0].startsWith("home=")) {
            try {
                home = Integer.parseInt(lines[0].substring(5).trim());
            } catch (NumberFormatException ignored) { }
            startLine = 1;
        }
        List<List<Spec>> pages = new ArrayList<>();
        for (int i = startLine; i < lines.length && pages.size() < MAX_PAGES; i++) {
            pages.add(new ArrayList<>(DashboardGrid.decode(lines[i])));
        }
        if (pages.isEmpty()) {
            pages.add(new ArrayList<>(DashboardGrid.decode(legacySinglePage)));
        }
        return new State(home, pages);
    }

    /** Adds a new empty page if under MAX_PAGES; returns the new state. */
    public static State addPage(State current) {
        if (current.count() >= MAX_PAGES) return current;
        List<List<Spec>> next = new ArrayList<>(current.pages);
        next.add(new ArrayList<>());
        return new State(current.homeIndex, next);
    }

    /** Removes page at idx (keeps at least 1 page) and adjusts homeIndex cleanly. */
    public static State removePage(State current, int idx) {
        if (current.count() <= 1 || idx < 0 || idx >= current.count()) return current;
        List<List<Spec>> next = new ArrayList<>(current.pages);
        next.remove(idx);
        int nextHome = current.homeIndex;
        if (idx < nextHome) nextHome--;
        else if (nextHome >= next.size()) nextHome = next.size() - 1;
        return new State(nextHome, next);
    }

    /** Marks page at idx as the home screen. */
    public static State setHome(State current, int idx) {
        if (idx < 0 || idx >= current.count()) return current;
        return new State(idx, current.pages);
    }

    /** Replaces the widget specs for page idx. */
    public static State updatePage(State current, int idx, List<Spec> specs) {
        if (idx < 0 || idx >= current.count()) return current;
        List<List<Spec>> next = new ArrayList<>(current.pages);
        next.set(idx, specs == null ? new ArrayList<>() : new ArrayList<>(specs));
        return new State(current.homeIndex, next);
    }

    /** Moves page fromIdx to toIdx (swapping/reordering) and tracks homeIndex cleanly. */
    public static State movePage(State current, int fromIdx, int toIdx) {
        int n = current.count();
        if (fromIdx < 0 || fromIdx >= n || toIdx < 0 || toIdx >= n || fromIdx == toIdx) {
            return current;
        }
        List<List<Spec>> next = new ArrayList<>(current.pages);
        List<Spec> moved = next.remove(fromIdx);
        next.add(toIdx, moved);
        int home = current.homeIndex;
        if (home == fromIdx) {
            home = toIdx;
        } else if (fromIdx < home && toIdx >= home) {
            home--;
        } else if (fromIdx > home && toIdx <= home) {
            home++;
        }
        return new State(home, next);
    }

    /** Counts how many pages contain at least one widget with the given id. */
    public static int countPagesWithWidget(State state, String widgetId) {
        if (state == null || widgetId == null) return 0;
        int n = 0;
        for (List<Spec> page : state.pages) {
            if (listHasWidget(page, widgetId)) n++;
        }
        return n;
    }

    /** Returns true if page at idx contains a widget with the given id. */
    public static boolean pageHasWidget(State state, int idx, String widgetId) {
        if (state == null || widgetId == null || idx < 0 || idx >= state.count()) return false;
        return listHasWidget(state.page(idx), widgetId);
    }

    /**
     * Returns true if removing widgetId from page idx is allowed.
     * Only the very last remaining "settings" widget across all screens is protected.
     */
    public static boolean canRemoveWidget(State state, int idx, String widgetId) {
        if (!"settings".equals(widgetId)) return true;
        if (!pageHasWidget(state, idx, "settings")) return true;
        return countPagesWithWidget(state, "settings") > 1;
    }

    /**
     * Returns true if removing page idx is allowed: must keep at least 1 page,
     * and cannot delete the only page holding the last remaining "settings" widget.
     */
    public static boolean canRemovePage(State state, int idx) {
        if (state == null || state.count() <= 1 || idx < 0 || idx >= state.count()) return false;
        if (pageHasWidget(state, idx, "settings") && countPagesWithWidget(state, "settings") <= 1) {
            return false;
        }
        return true;
    }

    private static boolean listHasWidget(List<Spec> specs, String widgetId) {
        if (specs == null) return false;
        for (Spec sp : specs) {
            if (widgetId.equals(sp.id)) return true;
        }
        return false;
    }
}
