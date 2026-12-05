// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;

/** A wide printed hairpin can follow a camera bend while retaining a linear aperture. */
final class CurvedHairpinInk {
    private static final int BINS = 8;

    private CurvedHairpinInk() {}

    static boolean eligible(byte[] original, byte[] gray, int width, int height,
            PlayingTechniqueDetector.Staff owner, List<MeasureRegion> measures,
            int left, int right, int top, int bottom, int ink) {
        if (original == null || original == gray || original.length != (long) width * height)
            return false;
        float gap = owner.gap();
        int span = right - left + 1;
        if (span < gap * 16 || span > gap * 70 || top < owner.bottom() + gap * .4f
                || top > owner.bottom() + gap * 5 || bottom - top > gap * 4.5f
                || ink > span * gap * .56f) return false;
        float center = (owner.top() + owner.bottom()) * .5f / height;
        MeasureRegion last = null;
        for (var region : measures)
            if (center >= region.top() && center <= region.bottom()
                    && (last == null || region.right() > last.right())) last = region;
        if (last == null) return false;
        float rightMargin = last.right() * width - right;
        return left >= last.left() * width && rightMargin >= -gap * .4f
                && rightMargin <= gap * 1.5f;
    }

    static int prove(byte[] gray, byte[] original, int width, int height,
            int left, int right, int top, int bottom, int[] upper, int[] lower, float gap) {
        var shape = measure(gray, width, left, upper, lower, gap);
        if (shape == null) return 0;
        int pad = Math.max(4, Math.round(gap * .5f));
        int x0 = Math.max(0, left - pad), y0 = Math.max(0, top - pad);
        int w = Math.min(width - 1, right + pad) - x0 + 1;
        int h = Math.min(height - 1, bottom + pad) - y0 + 1;
        byte[] crop = new byte[w * h];
        for (int y = 0; y < h; y++) System.arraycopy(original, (y0 + y) * width + x0, crop, y * w, w);
        var components = new PackedInkFlood(crop, w, h, 145, 2, 0);
        int result = 0, n;
        while ((n = components.next()) != 0) {
            if (Math.abs(x0 + components.left - left) > pad * .55f
                    || Math.abs(x0 + components.right - right) > pad * .55f
                    || Math.abs(y0 + components.top - top) > pad * .55f
                    || Math.abs(y0 + components.bottom - bottom) > pad * .55f
                    || n > w * gap * .56f) continue;
            int span = components.right - components.left + 1;
            int[] a = new int[span], b = new int[span];
            Arrays.fill(a, Integer.MAX_VALUE);
            Arrays.fill(b, Integer.MIN_VALUE);
            for (int i = 0; i < n; i++) {
                int cell = components.queue[i], y = cell / w;
                int x = cell - y * w - components.left;
                a[x] = Math.min(a[x], y);
                b[x] = Math.max(b[x], y);
            }
            var second = measure(crop, w, components.left, a, b, gap);
            if (second == null || shape.direction() != second.direction()
                    || Math.abs(shape.bend() - second.bend()) > gap * .18f
                    || Math.abs(shape.opening() - second.opening()) > gap * .18f) continue;
            if (result != 0) return 0;
            result = shape.direction();
        }
        return result;
    }

    /** A long lower hairpin may stop at an internal separator on an inclined staff. */
    record Bounded(int measure, int direction) {}

    static int adjacentBarEnd(byte[] original, byte[] prepared, int width, int height,
            PlayingTechniqueDetector.Staff staff, List<MeasureRegion> measures,
            int left, int right, int top, int bottom, int ink) {
        if (original == null || original == prepared || original.length != (long) width * height
                || staff.count() != 1) return -1;
        float gap = staff.gap(), center = (staff.top() + staff.bottom()) * .5f / height;
        int span = right - left + 1;
        if (gap < 9 || gap > 26 || span < gap * 20 || span > gap * 70
                || bottom - top > gap * 3.4f || ink > span * gap * .56f
                || top < staff.bottom() + gap * .4f || top > staff.bottom() + gap * 5)
            return -1;
        for (int i = 1; i < measures.size(); i++) {
            var a = measures.get(i - 1);
            var b = measures.get(i);
            if (center < a.top() || center > a.bottom() || center < b.top() || center > b.bottom()
                    || Math.abs(a.right() - b.left()) * width > gap * 2.1f) continue;
            if (left >= a.left() * width && left < a.right() * width
                    && right >= b.left() * width && Math.abs(b.right() * width - right) <= gap * 1.25f)
                return i;
        }
        return -1;
    }

    static Bounded proveAcrossBar(byte[] prepared, byte[] original, int width, int height,
            PlayingTechniqueDetector.Staff staff, List<MeasureRegion> measures, List<ScoreNoteEvent> notes,
            int endMeasure, int left, int right, int top, int bottom, int[] upper, int[] lower) {
        float gap = staff.gap();
        var ready = localField(prepared, width, height, staff, measures, notes, left, right);
        var raw = localField(original, width, height, staff, measures, notes, left, right);
        if (ready == null || raw == null || Math.abs(ready.left().bottom() - raw.left().bottom()) > gap * .18f
                || Math.abs(ready.right().bottom() - raw.right().bottom()) > gap * .18f
                || Math.abs(ready.drift()) < gap * .65f || Math.abs(ready.drift()) > gap * 2.8f
                || Math.abs(ready.drift() - raw.drift()) > gap * .20f
                || top - ready.left().bottom() < gap * .65f
                || bottom - ready.right().bottom() > gap * 4) return null;
        int direction = rectifiedDirection(prepared, width, left, upper, lower, ready, gap);
        if (direction == 0) return null;
        int pad = Math.max(3, Math.round(gap * .38f));
        int firstX = Math.max(0, left - pad), lastX = Math.min(width - 1, right + pad);
        int firstY = Math.max(0, top - pad), lastY = Math.min(height - 1, bottom + pad);
        var components = RawNumeralComponents.captureLongWindow(
                original, width, height, firstX, firstY, lastX, lastY, 115);
        boolean corroborated = false;
        for (var part : components.components()) {
            if (Math.abs(part.left - left) > gap * .24f || Math.abs(part.right - right) > gap * .24f
                    || Math.abs(part.top - top) > gap * .24f || Math.abs(part.bottom - bottom) > gap * .24f)
                continue;
            int span = part.right - part.left + 1;
            int[] rawUpper = new int[span], rawLower = new int[span];
            Arrays.fill(rawUpper, Integer.MAX_VALUE);
            Arrays.fill(rawLower, Integer.MIN_VALUE);
            for (int i = 0; i < part.size(); i++) {
                int at = part.pixel(i), x = at % width - part.left, y = at / width;
                rawUpper[x] = Math.min(rawUpper[x], y);
                rawLower[x] = Math.max(rawLower[x], y);
            }
            if (rectifiedDirection(original, width, part.left, rawUpper, rawLower, raw, gap) != direction)
                continue;
            if (corroborated) return null;
            corroborated = true;
        }
        if (!corroborated) return null;
        float expected = measures.get(endMeasure).right() * width;
        int readyBar = separator(prepared, width, height, ready, left, right, expected, gap);
        int rawBar = separator(original, width, height, raw, left, right, expected, gap);
        return readyBar >= 0 && rawBar >= 0 && Math.abs(readyBar - rawBar) <= 2
                ? new Bounded(endMeasure, direction) : null;
    }

    private record Field(PlayingTechniqueDetector.Staff left, PlayingTechniqueDetector.Staff right) {
        float drift() { return right.bottom() - left.bottom(); }
    }

    private static Field localField(byte[] ink, int width, int height, PlayingTechniqueDetector.Staff staff,
            List<MeasureRegion> measures, List<ScoreNoteEvent> notes, int left, int right) {
        var a = PrintedDirectionStaff.local(staff, measures, notes, ink, width, height, left);
        var b = PrintedDirectionStaff.local(staff, measures, notes, ink, width, height, right);
        return a == null || b == null || Math.abs(a.gap() - b.gap()) > staff.gap() * .10f
                ? null : new Field(a, b);
    }

    private static int rectifiedDirection(byte[] ink, int width, int left, int[] upper, int[] lower,
            Field field, float gap) {
        if (upper.length < 2 || !ScoreDynamicsDetector.openHairpinInterior(ink, width, left, upper, lower, gap))
            return 0;
        var a = upper.clone();
        var b = lower.clone();
        for (int x = 0; x < a.length; x++) {
            if (a[x] == Integer.MAX_VALUE) continue;
            int drift = Math.round(field.drift() * x / (a.length - 1));
            a[x] -= drift;
            b[x] -= drift;
        }
        return ScoreDynamicsDetector.hairpinDirection(a, b, gap);
    }

    private static int separator(byte[] ink, int width, int height, Field field,
            int left, int right, float expected, float gap) {
        int from = Math.max(right + 2, Math.round(expected - gap * .72f));
        int to = Math.min(width - 1, Math.min(Math.round(expected + gap * .72f),
                right + Math.round(gap * 1.45f)));
        for (int x = from; x <= to; x++) {
            float floor = field.right().bottom() + field.drift() * (x - right) / (right - left);
            int top = Math.round(floor - 4 * field.right().gap()), bottom = Math.round(floor);
            if (top < 0 || bottom >= height) continue;
            int hits = 0;
            for (int y = top; y <= bottom; y++)
                if ((ink[y * width + x] & 255) <= 125) hits++;
            if (hits >= (bottom - top + 1) * .94f) return x;
        }
        return -1;
    }


    /** A measured row may drift beyond the nominal terminal region while its divider is still visible. */
    static boolean provedTerminalSeparator(byte[] prepared, byte[] original, int width, int height,
            PlayingTechniqueDetector.Staff staff, List<MeasureRegion> measures, List<ScoreNoteEvent> notes,
            int measure, int end) {
        if (staff.count() != 1 || original == null || original == prepared
                || original.length != (long) width * height) return false;
        float gap = staff.gap(), expected = measures.get(measure).right() * width;
        var frames = terminalFrames(prepared, original, width, height, staff, measures, notes, end);
        if (frames == null) return false;
        int start = Math.max(end + Math.round(gap * .5f), Math.round(expected - gap * .55f));
        int stop = Math.min(width - 2, Math.min(end + Math.round(gap * 1.4f),
                Math.round(expected + gap * .8f)));
        for (int x = Math.max(start, 1); x <= stop; x++) {
            float bottom = frames.bottom() + frames.slope() * (x - frames.x());
            if (joinedDivider(prepared, width, height, x, bottom, frames.gap())
                    && joinedDivider(original, width, height, x, bottom, frames.gap())) return true;
        }
        return false;
    }

    private record TerminalFrame(float x, float bottom, float gap, float slope) {}

    private static TerminalFrame terminalFrames(byte[] ready, byte[] raw, int width, int height,
            PlayingTechniqueDetector.Staff staff, List<MeasureRegion> measures, List<ScoreNoteEvent> notes,
            int end) {
        float gap = staff.gap();
        float firstX = 0, firstBottom = 0, lastX = 0, lastBottom = 0, totalGap = 0;
        int count = 0;
        for (float distance : new float[] {4, 3.65f, 3.3f, 3, 2.65f, 2.3f, 1.95f, 1.65f}) {
            float x = end - distance * gap;
            var a = PrintedDirectionStaff.local(staff, measures, notes, ready, width, height, x);
            if (a == null) continue;
            var b = PrintedDirectionStaff.local(staff, measures, notes, raw, width, height, x);
            if (b == null || Math.abs(a.bottom() - b.bottom()) > gap * .18f
                    || Math.abs(a.gap() - b.gap()) > gap * .08f) continue;
            float bottom = (a.bottom() + b.bottom()) * .5f;
            if (count++ == 0) {
                firstX = x;
                firstBottom = bottom;
            }
            lastX = x;
            lastBottom = bottom;
            totalGap += (a.gap() + b.gap()) * .5f;
        }
        if (count < 4 || lastX - firstX < gap * 1.45f || end - lastX > gap * 2.1f) return null;
        float slope = (lastBottom - firstBottom) / (lastX - firstX);
        return Math.abs(slope) <= .15f ? new TerminalFrame(lastX, lastBottom, totalGap / count, slope) : null;
    }

    private static boolean joinedDivider(byte[] ink, int width, int height, int x, float floor, float gap) {
        int top = Math.round(floor - 4 * gap), bottom = Math.round(floor);
        int reach = Math.round(gap * .67f);
        if (top < 2 || bottom >= height - 2 || x < reach || x + 1 >= width) return false;
        int vertical = 0;
        for (int y = top; y <= bottom; y++) {
            int at = y * width + x;
            if ((ink[at - 1] & 255) <= 125 || (ink[at] & 255) <= 125 || (ink[at + 1] & 255) <= 125)
                vertical++;
        }
        if (vertical < (bottom - top + 1) * .96f) return false;
        for (int line = 0; line < 5; line++) {
            int y = Math.round(floor - line * gap), supported = 0;
            for (int p = x - reach; p <= x - 2; p++) {
                for (int dy = -2; dy <= 2; dy++) {
                    if ((ink[(y + dy) * width + p] & 255) <= 145) {
                        supported++;
                        break;
                    }
                }
            }
            if (supported < (reach - 1) * .74f) return false;
        }
        return true;
    }


    /** A closed diminuendo that stops before a proved divider owns that written boundary. */
    static boolean closesBeforeDivider(byte[] prepared, byte[] original, int width, int height,
            PlayingTechniqueDetector.Staff staff, List<MeasureRegion> measures, List<ScoreNoteEvent> notes,
            int measure, int left, int right, int top, int bottom, int[] upper, int[] lower) {
        if (original == null || original == prepared || original.length != (long) width * height
                || original.length != prepared.length || staff.count() != 1 || measure + 1 >= measures.size())
            return false;
        float gap = staff.gap(), span = right - left + 1;
        var bar = measures.get(measure);
        var next = measures.get(measure + 1);
        float edge = bar.right() * width, center = (staff.top() + staff.bottom()) * .5f / height;
        if (gap < 10 || gap > 25 || span < gap * 7 || span > gap * 18 || bottom - top > gap * 2.2f
                || left < bar.left() * width || right > edge || edge - right > gap * 1.10f
                || Math.abs(next.left() * width - edge) > gap * 1.55f
                || center < next.top() || center > next.bottom()) return false;
        float last = lastPitchedAttack(staff, notes, measure, bar, width);
        if (right - last < gap * .7f || right - last > gap * 4.1f) return false;
        var grayStaff = localField(prepared, width, height, staff, measures, notes, left, right);
        var rawStaff = localField(original, width, height, staff, measures, notes, left, right);
        if (grayStaff == null || rawStaff == null || top < grayStaff.left().bottom() + gap * .6f
                || bottom > grayStaff.right().bottom() + gap * 4
                || Math.abs(grayStaff.right().bottom() - rawStaff.right().bottom()) > gap * .18f) return false;
        int grayBar = separator(prepared, width, height, grayStaff, left, right, edge, gap);
        int rawBar = separator(original, width, height, rawStaff, left, right, edge, gap);
        return grayBar >= 0 && rawBar >= 0 && Math.abs(grayBar - rawBar) <= 2
                && ScoreDynamicsDetector.openHairpinInterior(prepared, width, left, upper, lower, gap)
                && CompleteOpposedHairpinPair.Collector.sourceArms(
                        original, width, height, left, right, top, bottom, upper, lower);
    }

    /** A compact increasing wedge ends at an independently proved divider before the next bar. */
    static boolean openCrescendoEndsAtDivider(byte[] prepared, byte[] original, int width, int height,
            PlayingTechniqueDetector.Staff staff, List<MeasureRegion> measures, List<ScoreNoteEvent> notes,
            int measure, int left, int right, int top, int bottom, int[] upper, int[] lower) {
        if (staff.count() != 1 || measure + 1 >= measures.size()) return false;
        var bar = measures.get(measure);
        var next = measures.get(measure + 1);
        float gap = staff.gap(), span = right - left + 1;
        float edge = bar.right() * width, row = (staff.top() + staff.bottom()) * .5f / height;
        if (gap < 10 || gap > 25 || span < gap * 8f || span > gap * 15f
                || bottom - top > gap * 2.1f || left < bar.left() * width || right >= edge
                || edge - right > gap * 1.10f || Math.abs(next.left() * width - edge) > gap * 1.55f
                || row < next.top() || row > next.bottom()) return false;
        int open = upper.length - 1 - Math.round(gap * .2f);
        if (open < 0 || upper[open] == Integer.MAX_VALUE || lower[open] == Integer.MIN_VALUE) return false;
        int aperture = lower[open] - upper[open];
        if (aperture < gap * .8f || aperture > gap * 1.7f) return false;
        float last = lastPitchedAttack(staff, notes, measure, bar, width);
        if (right - last < gap * .8f || right - last > gap * 3f) return false;
        return ScoreDynamicsDetector.openHairpinInterior(prepared, width, left, upper, lower, gap)
                && provedTerminalSeparator(prepared, original, width, height, staff, measures, notes, measure, right)
                && CompleteOpposedHairpinPair.Collector.sourceArms(
                        original, width, height, left, right, top, bottom, upper, lower);
    }

    private static float lastPitchedAttack(PlayingTechniqueDetector.Staff staff, List<ScoreNoteEvent> notes,
            int measure, MeasureRegion bar, int width) {
        float last = Float.NEGATIVE_INFINITY;
        for (var note : notes)
            if (note.measureIndex() == measure && note.staffIndex() == staff.index()
                    && note.staffCount() == 1 && note.kind() == ScoreNoteEvent.Kind.PITCHED)
                last = Math.max(last, (bar.left() + note.positionInMeasure() * (bar.right() - bar.left())) * width);
        return last;
    }

    private record Shape(int direction, float bend, float opening) {}

    private static Shape measure(byte[] gray, int width, int left, int[] upper, int[] lower, float gap) {
        float[] mid = new float[BINS], span = new float[BINS];
        int w = upper.length;
        for (int bin = 0; bin < BINS; bin++) {
            int start = bin * w / BINS, end = (bin + 1) * w / BINS;
            int count = 0;
            for (int x = start; x < end; x++) {
                if (upper[x] == Integer.MAX_VALUE) continue;
                mid[bin] += (upper[x] + lower[x]) * .5f;
                span[bin] += lower[x] - upper[x];
                count++;
            }
            if (count < (end - start) * .92f) return null;
            mid[bin] /= count;
            span[bin] /= count;
        }
        float bend = mid[BINS - 1] - mid[0];
        float opening = span[BINS - 1] - span[0];
        float narrow = Math.min(span[0], span[BINS - 1]), wide = Math.max(span[0], span[BINS - 1]);
        if (Math.abs(bend) < gap * .85f || narrow > gap * .42f
                || wide > gap * 2 || Math.abs(opening) < gap * .65f
                || !ScoreDynamicsDetector.openHairpinInterior(gray, width, left, upper, lower, gap))
            return null;
        // Use a shared quadratic centerline. Independently curved or parallel rails do not
        // maintain the same linear opening after subtracting the photographed bend.
        float half = 4f / (BINS - 1);
        float curvature = (mid[4] - mid[0] - bend * half) / (half * (1 - half));
        if (Math.abs(curvature) * .25f < gap * .16f
                || Math.abs(curvature) * .25f > gap * .9f) return null;
        for (int b = 1; b < BINS - 1; b++) {
            float t = b / (float) (BINS - 1);
            if (Math.abs(mid[b] - (mid[0] + bend * t + curvature * t * (1 - t))) > gap * .12f
                    || Math.abs(span[b] - (span[0] + opening * t)) > gap * .15f) return null;
        }
        return new Shape(opening > 0 ? 1 : -1, bend, opening);
    }
}
