// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;

/** Optical continuation only. A closed run still needs a proved musical endpoint. */
final class PrintedDashSpan {
    record SystemBand(float left, float right, float top, float bottom, float lastColumn) {
        SystemBand(float left, float right, float top, float bottom) {
            this(left, right, top, bottom, right);
        }
    }

    record WordBox(float left, float right, float top, float bottom) {}

    enum End {
        CLOSED,
        PAGE_EDGE,
        MISSING_CONTINUATION
    }

    record Span(int firstSystem, int lastSystem, List<PrintedDashChains.Run> runs, End end) {
        Span {
            runs = List.copyOf(runs);
        }
    }

    static Optional<Span> follow(
            List<PrintedDashChains.Run> runs,
            List<SystemBand> systems,
            WordBox word,
            float gapX,
            float gapY) {
        return follow(runs, systems, word, gapX, gapY, run -> owner(run, systems, gapY), -1, 1);
    }

    /** A word's independently anchored row can prove its side of complete printed staffs. */
    static Optional<Span> follow(
            List<PrintedDashChains.Run> runs,
            List<SystemBand> systems,
            WordBox word,
            float gapX,
            float gapY,
            List<SystemBand> printed,
            int firstRow) {
        if (word == null
                || printed.size() != systems.size()
                || firstRow < 0
                || firstRow >= printed.size()) return follow(runs, systems, word, gapX, gapY);
        var staff = printed.get(firstRow);
        int side = word.top() > staff.bottom() ? 1 : word.bottom() < staff.top() ? -1 : 0;
        if (side == 0) return follow(runs, systems, word, gapX, gapY);
        return follow(
                runs,
                systems,
                word,
                gapX,
                gapY,
                run -> ownerOnSide(run, systems, printed, gapY, side),
                firstRow, 1);
    }

    static Optional<Span> followAboveGrandStaff(
            List<PrintedDashChains.Run> runs, List<SystemBand> systems, WordBox word,
            float gapX, float gapY, List<Float> upperStaffTops, int firstRow) {
        if (firstRow < 0 || firstRow >= upperStaffTops.size()
                || word.bottom() >= upperStaffTops.get(firstRow)) return Optional.empty();
        return follow(runs, systems, word, gapX, gapY, run -> {
            int owner = -1;
            for (int row = 0; row < upperStaffTops.size(); row++) {
                float top = upperStaffTops.get(row);
                if (run.y() >= top || run.y() < top - gapY * 4.25f) continue;
                if (owner >= 0) return -1;
                owner = row;
            }
            return owner;
        }, firstRow, 1.4f).filter(span -> span.end() == End.CLOSED);
    }

    private static Optional<Span> follow(
            List<PrintedDashChains.Run> runs,
            List<SystemBand> systems,
            WordBox word,
            float gapX,
            float gapY,
            java.util.function.ToIntFunction<PrintedDashChains.Run> resolveOwner,
            int expectedFirst, float trailingGaps) {
        if (word == null
                || !Float.isFinite(gapX)
                || !Float.isFinite(gapY)
                || gapX <= 0
                || gapY <= 0) return Optional.empty();
        float firstTop = word.top() - gapY * .4f;
        float firstBottom = word.bottom() + gapY * .4f;
        float horizontalTolerance = gapX * 2;
        PrintedDashChains.Run first = null;
        int firstSystem = -1;
        for (var run : runs) {
            if (run.y() < firstTop || run.y() > firstBottom
                    || Math.abs(run.left() - word.right()) > horizontalTolerance) continue;
            int owner = resolveOwner.applyAsInt(run);
            if (expectedFirst >= 0 && owner != expectedFirst) continue;
            if (owner < 0) continue;
            if (first != null) return Optional.empty();
            first = run;
            firstSystem = owner;
        }
        if (first == null) return Optional.empty();
        var path = new ArrayList<PrintedDashChains.Run>();
        path.add(first);
        int row = firstSystem;
        int[] owners = null;
        for (; ; ) {
            var last = path.get(path.size() - 1);
            var system = systems.get(row);
            // Engravers can leave blank trailing space after the final sounding column.
            // Reaching that proved column is enough to look for a continuation, not to end a span.
            float edge =
                    system.lastColumn() >= system.left() && system.lastColumn() <= system.right()
                            ? system.lastColumn()
                            : system.right();
            if (last.right() < edge - gapX * trailingGaps)
                return Optional.of(new Span(firstSystem, row, path, End.CLOSED));
            if (row + 1 == systems.size())
                return Optional.of(new Span(firstSystem, row, path, End.PAGE_EDGE));
            var nextSystem = systems.get(row + 1);
            if (nextSystem.top() <= system.top()) return Optional.empty();
            if (owners == null && row + 2 < systems.size()) owners = new int[runs.size()];
            PrintedDashChains.Run next = null;
            int runIndex = 0;
            for (var run : runs) {
                int index = runIndex++;
                if (Math.abs(run.left() - nextSystem.left()) > horizontalTolerance) continue;
                // Zero represents unexamined ink. A resolver result of -1 represents no owner.
                int cached = owners == null ? 0 : owners[index];
                int owner;
                if (cached == 0) {
                    owner = resolveOwner.applyAsInt(run);
                    if (owners != null) owners[index] = owner + 2;
                } else {
                    owner = cached - 2;
                }
                if (owner != row + 1) continue;
                if (next != null) return Optional.empty();
                next = run;
            }
            if (next == null)
                return Optional.of(new Span(firstSystem, row, path, End.MISSING_CONTINUATION));
            path.add(next);
            row++;
        }
    }

    private static int owner(PrintedDashChains.Run run, List<SystemBand> systems, float gapY) {
        int found = -1;
        for (int i = 0; i < systems.size(); i++) {
            var system = systems.get(i);
            boolean below =
                    run.y() >= system.bottom() - gapY * .5f
                            && run.y() <= system.bottom() + gapY * 4;
            boolean above =
                    run.y() >= system.top() - gapY * 4 && run.y() <= system.top() + gapY * .5f;
            if (!below && !above) continue;
            if (found >= 0) return -1;
            found = i;
        }
        return found;
    }

    private static int ownerOnSide(
            PrintedDashChains.Run run,
            List<SystemBand> systems,
            List<SystemBand> printed,
            float gapY,
            int side) {
        int found = -1;
        for (int i = 0; i < systems.size(); i++) {
            var system = systems.get(i);
            var staff = printed.get(i);
            boolean sameSide =
                    side > 0
                            ? run.y() > staff.bottom()
                                    && run.y() >= system.bottom() - gapY * .5f
                                    && run.y() <= system.bottom() + gapY * 4
                            : run.y() < staff.top()
                                    && run.y() >= system.top() - gapY * 4
                                    && run.y() <= system.top() + gapY * .5f;
            if (!sameSide) continue;
            if (found >= 0) return -1;
            found = i;
        }
        return found;
    }
}
