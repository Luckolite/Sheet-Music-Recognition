// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.TripletRhythmDetector.Glyph;
import io.github.luckolite.interpreter.TripletRhythmDetector.Onset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import static io.github.luckolite.interpreter.TripletRhythmDetector.NUMERAL_INK_LIMIT;

/** Printed tuplet brackets, stem ends, and complete bracket curves. */
final class TupletBracketEvidence {
    private TupletBracketEvidence() {}

    /** An actual rest slot has no shaft; the two sounding notes must own its complete bracket. */
    static boolean bracketedRestBeamOwns(
            Glyph glyph,
            List<Onset> group,
            List<ScoreNoteEvent> notes,
            int virtualStart,
            MeasureRegion bar,
            List<MeasureRegion> measures,
            byte[] gray,
            int width,
            int height,
            float firstX,
            float lastX,
            float gap) {
        int restCount = 0;
        List<ScoreNoteEvent> sounding = new ArrayList<>();
        for (Onset onset : group) {
            if (onset.indices().size() != 1) return false;
            int index = onset.indices().get(0);
            if (index >= virtualStart) restCount++;
            else sounding.add(notes.get(index));
        }
        if (restCount != 1 || sounding.size() != 2) return false;
        ScoreNoteEvent a = sounding.get(0), b = sounding.get(1);
        if (a.beamCount() < 1
                || a.beamCount() != b.beamCount()
                || a.stemDirection() == 0
                || a.stemDirection() != b.stemDirection()
                || a.crossStaffBeam()
                || b.crossStaffBeam()
                || TupletNumeralOwnership.insideOtherSystem(glyph, bar, measures, width, height)) return false;
        float top = Float.POSITIVE_INFINITY, bottom = Float.NEGATIVE_INFINITY;
        for (Onset onset : group) {
            top = Math.min(top, onset.top() * height);
            bottom = Math.max(bottom, onset.bottom() * height);
        }
        // The existing bounded retry requires real deficit from local paper. Its
        // rule cleanup only removes ink; it cannot create a shaft or bracket.
        var ink =
                TupletNumeralInk.window(gray, width, height, firstX, lastX, top, bottom, gap, 165);
        if (ink == null) return false;
        int l = ink.left(), t = ink.top();
        if (!bracketArm(
                        ink.pixels(),
                        ink.width(),
                        ink.height(),
                        Math.round(firstX - gap * .3f) - l,
                        glyph.left() - 2 - l,
                        glyph.top() - t,
                        glyph.bottom() - t,
                        gap * .25f)
                || !bracketArm(
                        ink.pixels(),
                        ink.width(),
                        ink.height(),
                        glyph.right() + 2 - l,
                        Math.round(lastX + gap * .3f) - l,
                        glyph.top() - t,
                        glyph.bottom() - t,
                        gap * .25f)
                || !bracketHook(
                        ink.pixels(),
                        ink.width(),
                        ink.height(),
                        firstX - gap * .3f - l,
                        glyph.top() - t,
                        glyph.bottom() - t,
                        gap)
                || !bracketHook(
                        ink.pixels(),
                        ink.width(),
                        ink.height(),
                        lastX + gap * .3f - l,
                        glyph.top() - t,
                        glyph.bottom() - t,
                        gap)) return false;
        List<ScoreNoteEvent> heads = notes.subList(0, Math.min(virtualStart, notes.size()));
        float ax = (bar.left() + a.positionInMeasure() * (bar.right() - bar.left())) * width;
        float bx = (bar.left() + b.positionInMeasure() * (bar.right() - bar.left())) * width;
        float distance =
                PrintedTupletBeamOwner.bracketedDistance(
                        ink.pixels(),
                        ink.width(),
                        ink.height(),
                        ax - l,
                        a.pageY() * height - t,
                        bx - l,
                        b.pageY() * height - t,
                        gap,
                        a.stemDirection(),
                        glyph.left() - l,
                        glyph.top() - t,
                        glyph.right() - l,
                        glyph.bottom() - t);
        return Float.isFinite(distance)
                && !TupletNumeralOwnership.hasCompetingBeamOwner(glyph, a, heads, bar, gray, width, height, gap, distance)
                && !TripletRhythmDetector.otherSystemBeamOwns(
                        glyph, a, heads, bar, measures, gray, width, height, gap, distance);
    }

    /** A complete printed bracket can own a numeral before its intervening rest is read. */
    static boolean printedBracketOwnsPair(
            Glyph glyph,
            ScoreNoteEvent a,
            ScoreNoteEvent b,
            List<ScoreNoteEvent> notes,
            MeasureRegion bar,
            List<MeasureRegion> measures,
            byte[] gray,
            int width,
            int height,
            float firstX,
            float lastX,
            float gap) {
        if (a.beamCount() < 1
                || a.beamCount() != b.beamCount()
                || a.stemDirection() == 0
                || a.stemDirection() != b.stemDirection()
                || a.crossStaffBeam()
                || b.crossStaffBeam()
                || TupletNumeralOwnership.insideOtherSystem(glyph, bar, measures, width, height)) return false;
        float top = Math.min(a.pageY(), b.pageY()) * height;
        float bottom = Math.max(a.pageY(), b.pageY()) * height;
        // The existing bounded retry requires real deficit from local paper. Its
        // rule cleanup only removes ink; it cannot create a shaft or bracket.
        var ink =
                TupletNumeralInk.window(gray, width, height, firstX, lastX, top, bottom, gap, 165);
        if (ink == null) return false;
        int l = ink.left(), t = ink.top();
        if (!bracketArm(
                        ink.pixels(),
                        ink.width(),
                        ink.height(),
                        Math.round(firstX - gap * .3f) - l,
                        glyph.left() - 2 - l,
                        glyph.top() - t,
                        glyph.bottom() - t,
                        gap * .25f)
                || !bracketArm(
                        ink.pixels(),
                        ink.width(),
                        ink.height(),
                        glyph.right() + 2 - l,
                        Math.round(lastX + gap * .3f) - l,
                        glyph.top() - t,
                        glyph.bottom() - t,
                        gap * .25f)
                || !connectedBracketHook(
                        ink.pixels(),
                        ink.width(),
                        ink.height(),
                        firstX - gap * .3f - l,
                        glyph.left() - 2 - l,
                        glyph.top() - t,
                        glyph.bottom() - t,
                        gap)
                || !connectedBracketHook(
                        ink.pixels(),
                        ink.width(),
                        ink.height(),
                        lastX + gap * .3f - l,
                        glyph.right() + 2 - l,
                        glyph.top() - t,
                        glyph.bottom() - t,
                        gap)) return false;
        List<ScoreNoteEvent> heads = notes;
        float ax = (bar.left() + a.positionInMeasure() * (bar.right() - bar.left())) * width;
        float bx = (bar.left() + b.positionInMeasure() * (bar.right() - bar.left())) * width;
        float distance =
                PrintedTupletBeamOwner.bracketedDistance(
                        ink.pixels(),
                        ink.width(),
                        ink.height(),
                        ax - l,
                        a.pageY() * height - t,
                        bx - l,
                        b.pageY() * height - t,
                        gap,
                        a.stemDirection(),
                        glyph.left() - l,
                        glyph.top() - t,
                        glyph.right() - l,
                        glyph.bottom() - t);
        if (!Float.isFinite(distance) && a.beamCount() == 1 && b.beamCount() == 1) {
            float first =
                    printedFlaggedShaftDistance(
                            ink.pixels(),
                            ink.width(),
                            ink.height(),
                            ax - l,
                            a.pageY() * height - t,
                            gap,
                            a.stemDirection(),
                            glyph.top() - t,
                            glyph.bottom() - t);
            float last =
                    printedFlaggedShaftDistance(
                            ink.pixels(),
                            ink.width(),
                            ink.height(),
                            bx - l,
                            b.pageY() * height - t,
                            gap,
                            b.stemDirection(),
                            glyph.top() - t,
                            glyph.bottom() - t);
            if (Float.isFinite(first) && Float.isFinite(last)) distance = Math.max(first, last);
        }
        return Float.isFinite(distance)
                && !TupletNumeralOwnership.hasCompetingBeamOwner(glyph, a, heads, bar, gray, width, height, gap, distance)
                && !TripletRhythmDetector.otherSystemBeamOwns(
                        glyph, a, heads, bar, measures, gray, width, height, gap, distance);
    }

    /** Offset hooks must still join the numeral's own printed arm. */
    static boolean connectedBracketHook(
            byte[] gray,
            int width,
            int height,
            float endpoint,
            int nearGlyph,
            int top,
            int bottom,
            float gap) {
        for (int x = Math.max(0, Math.round(endpoint - gap * .7f));
                x <= Math.min(width - 1, Math.round(endpoint + gap * .7f));
                x++) {
            int run = 0;
            for (int y = Math.max(0, Math.round(top - gap * .5f));
                    y <= Math.min(height - 1, Math.round(bottom + gap * .5f));
                    y++) {
                run = TripletRhythmDetector.dark(gray, width, x, y) ? run + 1 : 0;
                if (run >= Math.max(3, Math.round(gap * .65f))
                        && bracketArm(
                                gray,
                                width,
                                height,
                                Math.min(x, nearGlyph),
                                Math.max(x, nearGlyph),
                                top,
                                bottom,
                                gap * .25f)) return true;
            }
        }
        return false;
    }

    /** Separate flagged shafts may share a printed bracket without a connecting beam. */
    private static float printedFlaggedShaftDistance(
            byte[] gray,
            int width,
            int height,
            float headX,
            float headY,
            float gap,
            int direction,
            int numeralTop,
            int numeralBottom) {
        float nearest = Float.POSITIVE_INFINITY;
        int center = Math.round(headX + direction * gap * .3f),
                radius = Math.max(1, Math.round(gap * .5f));
        for (int x = Math.max(0, center - radius); x <= Math.min(width - 1, center + radius); x++) {
            int total = 0, hits = 0, blank = 0, lastInk = -1;
            for (int d = Math.round(gap * .6f); d <= gap * 6; d++) {
                int y = Math.round(headY) - direction * d;
                if (y < 0 || y >= height) break;
                total++;
                if ((gray[y * width + x] & 255) < 165) {
                    hits++;
                    blank = 0;
                    lastInk = y;
                } else if (++blank > Math.max(1, Math.round(gap * .16f))) break;
            }
            if (lastInk < 0 || hits < gap * 2.2f || hits < (total - blank) * .92f) continue;
            float distance = direction > 0 ? lastInk - numeralBottom : numeralTop - lastInk;
            if (distance >= gap * .2f && distance <= gap * 2.6f)
                nearest = Math.min(nearest, distance);
        }
        return nearest;
    }

    static boolean bracketHook(
            byte[] gray, int width, int height, float x, int top, int bottom, float gap) {
        for (int xx = Math.max(0, Math.round(x - gap * .4f));
                xx <= Math.min(width - 1, Math.round(x + gap * .4f));
                xx++) {
            int run = 0;
            for (int y = Math.max(0, Math.round(top - gap * .5f));
                    y <= Math.min(height - 1, Math.round(bottom + gap * .5f));
                    y++) {
                run = TripletRhythmDetector.dark(gray, width, xx, y) ? run + 1 : 0;
                if (run >= Math.max(3, Math.round(gap * .65f))) return true;
            }
        }
        return false;
    }

    static boolean bracketArm(
            byte[] gray,
            int width,
            int height,
            int left,
            int right,
            int top,
            int bottom,
            float gap) {
        left = Math.max(0, left);
        right = Math.min(width - 1, right);
        if (right - left < gap) return false;
        int occupied = 0;
        for (int x = left; x <= right; x++) {
            // Sloped brackets can rise above the numeral at their outer ends.
            // Allow half a staff space while still requiring both long arms.
            for (int y = Math.max(0, top - Math.round(gap * .5f));
                    y <= Math.min(height - 1, bottom + Math.round(gap * .5f));
                    y++)
                if (TripletRhythmDetector.dark(gray, width, x, y)) {
                    occupied++;
                    break;
                }
        }
        return occupied >= (right - left + 1) * .76f;
    }

    /**
     * Separate a numeral above a proved thin crossing rule; brackets and original ownership remain
     * mandatory.
     */
    static Glyph bracketedCurveThree(
            byte[] gray,
            int width,
            int height,
            int left,
            int right,
            int top,
            float firstX,
            float lastX,
            float firstY,
            float gap,
            java.util.function.Predicate<Glyph> ownership) {
        // Both passes probe the same columns at the same rounded rows.
        int[] probes = new int[512];
        int margin = Math.max(right - (left + right) / 2, (left + right) / 2 - left) / 2 + 2;
        int denseTop = Math.max(2, Math.round(top + gap * .7f) - margin);
        int denseBottom = Math.min(height - 3,
                (int) Math.floor(Math.min(firstY - 1, top + gap * 2.3f)) + margin);
        long cells = (long) (right - left + 1) * (denseBottom - denseTop + 1);
        byte[] dense = cells > 0 && cells <= 65_536 ? new byte[(int) cells] : null;
        int firstCenter = Math.round(top + gap * .7f);
        float lastCenter = Math.min(firstY - 1, top + gap * 2.3f);
        // Bound the optional replay index. Oversize inputs keep the ordinary scan.
        java.util.BitSet admitted = lastCenter - firstCenter < 3_000
                ? new java.util.BitSet(0) : null;
        Glyph plain =
                bracketedCurveThreePass(
                        gray, width, height, left, right, top, firstX, lastX, firstY, gap,
                        ownership, false, probes, dense, denseTop, admitted);
        return plain != null || (admitted != null && admitted.isEmpty())
                ? plain
                : bracketedCurveThreePass(
                        gray, width, height, left, right, top, firstX, lastX, firstY, gap,
                        ownership, true, probes, dense, denseTop, admitted);
    }

    private static int curveProbe(byte[] gray, int width, int height, int x, int y,
            int radius, float maximumInk) {
        int flags = 0;
        if (TripletRhythmDetector.dark(gray, width, x, y - 1) || TripletRhythmDetector.dark(gray, width, x, y)
                || TripletRhythmDetector.dark(gray, width, x, y + 1)) flags = 1;
        int ink = 0;
        int last = Math.min(height - 1, y + radius);
        for (int yy = Math.max(0, y - radius); yy <= last; yy++)
            if (TripletRhythmDetector.dark(gray, width, x, yy) && ++ink > maximumInk) break;
        return ink <= maximumInk ? flags | 2 : flags;
    }

    private static Glyph bracketedCurveThreePass(
            byte[] gray,
            int width,
            int height,
            int left,
            int right,
            int top,
            float firstX,
            float lastX,
            float firstY,
            float gap,
            java.util.function.Predicate<Glyph> ownership,
            boolean occluded,
            int[] probes, byte[] dense, int denseTop, java.util.BitSet admitted) {
        int center = (left + right) / 2, span = right - left + 1;
        int radius = Math.round(gap * .4f);
        float maximumInk = Math.max(3, gap * .35f);
        float requiredHits = span * .94f, requiredThin = span * .90f;
        BracketPrefix prefix = null;
        int ordinal = 0;
        for (int cy = Math.round(top + gap * .7f);
                cy <= Math.min(firstY - 1, top + gap * 2.3f);
                cy++) {
            slopeCandidate:
            for (int angle = -10; angle <= 10; angle++, ordinal++) {
                float slope = angle * .05f;
                if (occluded && admitted != null) {
                    if (!admitted.get(ordinal)) continue;
                } else {
                    int hits = 0, thin = 0;
                    for (int x = left; x <= right; x++) {
                        int y = Math.round(cy + slope * (x - center));
                        if (y >= 2 && y < height - 2) {
                            int cell = (y - denseTop) * span + x - left;
                            int probe;
                            if (dense != null && cell >= 0 && cell < dense.length) {
                                probe = dense[cell];
                                if (probe == 0) {
                                    probe = 4 | curveProbe(gray, width, height, x, y, radius, maximumInk);
                                    dense[cell] = (byte) probe;
                                }
                            } else {
                                int pixel = y * width + x;
                                int key = (pixel + 1) << 2;
                                int slot = (pixel ^ (pixel >>> 9)) & (probes.length - 1);
                                probe = probes[slot];
                                if ((probe & ~3) != key) {
                                    probe = key | curveProbe(gray, width, height, x, y, radius, maximumInk);
                                    probes[slot] = probe;
                                }
                            }
                            hits += probe & 1;
                            thin += (probe >>> 1) & 1;
                        }
                        // A later column can contribute at most one vote to either threshold.
                        int remaining = right - x;
                        if (hits + remaining < requiredHits || thin + remaining < requiredThin)
                            continue slopeCandidate;
                    }
                    if (admitted != null) admitted.set(ordinal);
                }
                int cut =
                        (int)
                                        Math.floor(
                                                cy
                                                        - Math.abs(slope)
                                                                * (occluded
                                                                        ? (span - 1) * .5f
                                                                        : gap * .7f))
                                - 2;
                int rows = cut - top + 1;
                if (rows < gap * .7f || rows > gap * 2.3f) continue;
                if (prefix == null)
                    prefix = new BracketPrefix(gray, width, left, right, top, span, gap, firstY);
                for (var box : prefix.at(rows)) {
                    int l = box.left(), t = box.top(), r = box.right(), b = box.bottom();
                    int gw = r - l + 1, gh = b - t + 1;
                    // A slur can obscure the lower terminal of an italic numeral. The
                    // isolated upper component bounds the crop; all pixels remain original,
                    // and both bracket arms, the complete three shape and ownership still apply.
                    if (occluded) {
                        l = Math.max(left + 1, l - Math.round(gap * .15f));
                        b = Math.round(cy + slope * ((l + r) * .5f - center)) + 1;
                        gw = r - l + 1;
                        gh = b - t + 1;
                        if (gh > gap * 2.3f || b >= firstY - gap || gw > gh * .95f) continue;
                    }
                    // A two's detached baseline serif is not the continuous lower bowl of three.
                    if (occluded) {
                        int previousRight = -1;
                        boolean detachedFoot = false;
                        for (int yy = (int) Math.ceil(gh * .55f);
                                yy <= (int) Math.floor(gh * .82f);
                                yy++) {
                            int edge = -1;
                            for (int xx = 0; xx < gw; xx++)
                                if (TripletRhythmDetector.dark(gray, width, l + xx, t + yy)) edge = xx;
                            if (edge >= 0
                                    && previousRight >= 0
                                    && edge - previousRight > Math.max(2, gw * .25f))
                                detachedFoot = true;
                            previousRight = edge;
                        }
                        if (detachedFoot) continue;
                    }
                    if (!TupletNumeralShapes.looksLikeThree(gray, width, l, t, gw, gh)) continue;
                    if (!bracketArm(
                                    gray,
                                    width,
                                    height,
                                    Math.round(firstX - gap * .3f),
                                    l - 2,
                                    t,
                                    t,
                                    gap)
                            || !bracketArm(
                                    gray,
                                    width,
                                    height,
                                    r + 2,
                                    Math.round(lastX + gap * .3f),
                                    t,
                                    t,
                                    gap)) continue;
                    if (TupletNumeralNeighbors.joinedText(gray, width, height, l, t, r, b))
                        continue;
                    Glyph glyph = new Glyph(l, t, r, b);
                    if (ownership.test(glyph)) return glyph;
                }
            }
        }
        return null;
    }

    /** Builds eight-connected runs once and retains ordered glyph bounds at each cut. */
    private static final class BracketPrefix {
        private static final int NO_TOP = Integer.MAX_VALUE;
        private final byte[] gray;
        private final int width, left, right, top, span;
        private final float gap, firstY;
        private final List<List<Glyph>> snapshots = new ArrayList<>();
        private int[] previous, current;
        private int previousCount, runCount;
        private boolean exhausted;
        private int[] parent = new int[32], area = new int[32], runStart = new int[32],
                runEnd = new int[32], minX = new int[32], maxX = new int[32],
                firstTop = new int[32], seenRow = new int[32];

        BracketPrefix(byte[] gray, int width, int left, int right, int top, int span, float gap, float firstY) {
            this.gray = gray;
            this.width = width;
            this.left = left;
            this.right = right;
            this.top = top;
            this.span = span;
            this.gap = gap;
            this.firstY = firstY;
            previous = new int[(span + 1) / 2];
            current = new int[previous.length];
        }

        List<Glyph> at(int rows) {
            while (!exhausted && snapshots.size() < rows) advance(snapshots.size());
            return snapshots.size() < rows ? List.of() : snapshots.get(rows - 1);
        }

        private void advance(int y) {
            int scan = (top + y) * width + left;
            int x = 0, skip = 0, count = 0;
            while (x < span) {
                if ((gray[scan + x] & 255) > NUMERAL_INK_LIMIT) {
                    x++;
                    continue;
                }
                int start = x++;
                while (x < span && (gray[scan + x] & 255) <= NUMERAL_INK_LIMIT) x++;
                int stop = x - 1;
                int run = add(start, stop, y);
                current[count++] = run;
                while (skip < previousCount && runEnd[previous[skip]] < start - 1) skip++;
                for (int at = skip; at < previousCount && runStart[previous[at]] <= stop + 1; at++)
                    join(run, previous[at]);
            }
            snapshots.add(snapshot(y, count));
            int[] swap = previous;
            previous = current;
            current = swap;
            previousCount = count;
        }

        private int add(int start, int stop, int y) {
            int id = runCount++;
            if (id == parent.length) {
                int capacity = id * 2;
                parent = java.util.Arrays.copyOf(parent, capacity);
                area = java.util.Arrays.copyOf(area, capacity);
                runStart = java.util.Arrays.copyOf(runStart, capacity);
                runEnd = java.util.Arrays.copyOf(runEnd, capacity);
                minX = java.util.Arrays.copyOf(minX, capacity);
                maxX = java.util.Arrays.copyOf(maxX, capacity);
                firstTop = java.util.Arrays.copyOf(firstTop, capacity);
                seenRow = java.util.Arrays.copyOf(seenRow, capacity);
            }
            parent[id] = id;
            area[id] = stop - start + 1;
            runStart[id] = minX[id] = start;
            runEnd[id] = maxX[id] = stop;
            firstTop[id] = y == 0 ? start : NO_TOP;
            return id;
        }

        private int root(int id) {
            while (parent[id] != id) {
                parent[id] = parent[parent[id]];
                id = parent[id];
            }
            return id;
        }

        private void join(int a, int b) {
            a = root(a);
            b = root(b);
            if (a == b) return;
            if (area[a] < area[b]) {
                int swap = a;
                a = b;
                b = swap;
            }
            parent[b] = a;
            area[a] += area[b];
            minX[a] = Math.min(minX[a], minX[b]);
            maxX[a] = Math.max(maxX[a], maxX[b]);
            firstTop[a] = Math.min(firstTop[a], firstTop[b]);
        }

        private List<Glyph> snapshot(int y, int count) {
            int rows = y + 1, cut = top + y;
            boolean fitsHeight = !(rows < gap * .7f || rows > gap * 2.3f || cut >= firstY - gap);
            boolean reachesCut = false;
            ArrayList<Integer> found = null;
            for (int i = 0; i < count; i++) {
                int id = root(current[i]);
                if (firstTop[id] == NO_TOP || seenRow[id] == rows) continue;
                seenRow[id] = rows;
                if (minX[id] == 0 || left + maxX[id] >= right) continue;
                reachesCut = true;
                if (!fitsHeight) continue;
                int w = maxX[id] - minX[id] + 1;
                if (w < rows * .3f || w > rows * .95f
                        || area[id] < w * rows * .15f || area[id] > w * rows * .7f) continue;
                if (found == null) found = new ArrayList<>();
                found.add(id);
            }
            // Adding rows cannot reconnect a top seed past the current bottom edge
            // or detach it from either side of the crop.
            exhausted = !reachesCut;
            if (found == null) return List.of();
            found.sort(Comparator.comparingInt(id -> firstTop[id]));
            List<Glyph> boxes = new ArrayList<>(found.size());
            for (int id : found)
                boxes.add(new Glyph(left + minX[id], top, left + maxX[id], cut));
            return boxes;
        }
    }
}
