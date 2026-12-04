// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;

/** Reads a returning phrase whose ink is interrupted by one printed barline. */
final class CrossBarPhraseBows {
    private static final int INK = 150;
    private static final int LOOK_BACK = 8;
    static final long PIXEL_BUDGET = 12_000_000;
    private record Fragment(int start, List<PrintedSlurContours.RawBand> bands) {}
    private record Quadratic(float middle, float radius, double a, double b, double c) {
        double at(int x) {
            double t = (x - middle) / radius;
            return a + t * (b + t * c);
        }
    }

    private CrossBarPhraseBows() {}

    static List<PrintedSlurOwners.Binding> find(int page, PrintedSlurPageCapture.Frame<?> frame,
            List<ScoreNoteEvent> notes, List<MeasureRegion> measures,
            byte[] raw, byte[] gray, int width, int height, long[] budget) {
        var track = frame.track();
        var heads = frame.heads().stream().sorted(Comparator.comparingDouble(PrintedSlurOwners.Location::x)).toList();
        var found = new ArrayList<PrintedSlurOwners.Binding>();
        for (int i = 1; i < heads.size(); i++) {
            var end = heads.get(i);
            var endNote = notes.get(end.owner());
            int rightMeasure = endNote.measureIndex();
            if (end.staffCount() != 1 || end.grace() || endNote.kind() != ScoreNoteEvent.Kind.PITCHED
                    || rightMeasure <= 0 || rightMeasure >= measures.size()
                    || notes.get(heads.get(i - 1).owner()).measureIndex() != rightMeasure - 1
                    || i + 1 < heads.size() && heads.get(i + 1).x() - end.x() < track.at(end.x())[1] * .65f)
                continue;
            var before = measures.get(rightMeasure - 1);
            var after = measures.get(rightMeasure);
            int leftEdge = Math.round(before.right() * width), rightEdge = Math.round(after.left() * width);
            var staff = track.at((leftEdge + rightEdge) * .5f);
            float gap = staff[1];
            if (gap < 7 || gap > 36 || leftEdge < frame.left() || rightEdge > frame.right()
                    || rightEdge <= leftEdge || rightEdge - leftEdge > gap * 2.5f
                    || Math.abs(before.top() - after.top()) * height > gap * .38f) continue;
            int bar = barline(raw, width, height, leftEdge, rightEdge, staff);
            int secondBar = barline(gray, width, height, leftEdge, rightEdge, staff);
            if (bar < 0 || secondBar < 0 || Math.abs(bar - secondBar) > gap * .22f
                    || end.x() <= bar + gap) continue;
            for (int j = i - 1; j >= 0 && i - j <= LOOK_BACK; j--) {
                var start = heads.get(j);
                var startNote = notes.get(start.owner());
                if (startNote.measureIndex() != rightMeasure - 1) break;
                float separation = end.x() - start.x();
                if (start.owner() >= end.owner() || start.grace() || startNote.kind() != ScoreNoteEvent.Kind.PITCHED
                        || start.staffIndex() != end.staffIndex() || start.staffCount() != end.staffCount()
                        || start.x() >= bar - 3 * gap || separation <= gap * 5.5f || separation >= gap * 17)
                    continue;
                // These are long phrases whose rising edge enters the staff from outside.
                for (int side = -1; side <= 1; side += 2) {
                    if (side * (end.y() - start.y()) >= -1.35f * gap) continue;
                    budget[0] -= (long) (separation + gap) * (long) (Math.abs(end.y() - start.y()) + 4 * gap) * 2;
                    if (budget[0] < 0) return found;
                    var source = trace(raw, width, height, track, start, end, bar, gap, side);
                    if (source == null) continue;
                    var normalized = trace(gray, width, height, track, start, end, secondBar, gap, side);
                    if (normalized == null || !agrees(source, normalized, gap)) continue;
                    String id = "printed-page-" + page + "-barline-" + start.owner() + "-" + end.owner();
                    var bound = PrintedSlurOwners.bindBarlinePhrase(id, page, normalized, heads,
                            gray, width, height, track, start.owner(), end.owner());
                    if (bound.span().isPresent()) found.add(bound);
                }
            }
        }
        return found;
    }

    private static int barline(byte[] gray, int width, int height, int left, int right, float[] staff) {
        int top = Math.round(staff[0] - 4 * staff[1]), bottom = Math.round(staff[0]);
        if (top < 0 || bottom >= height || left < 0 || right >= width) return -1;
        int best = 0, center = -1;
        for (int x = left; x <= right; x++) {
            int hits = 0;
            for (int y = top; y <= bottom; y++) if (dark(gray, width, x, y)) hits++;
            if (hits > best) {
                best = hits;
                center = x;
            }
        }
        return best >= (bottom - top + 1) * .78f ? center : -1;
    }

    private static boolean agrees(PrintedSlurContours.Bow a, PrintedSlurContours.Bow b, float gap) {
        return a.above() == b.above()
                && Math.abs(a.start().x() - b.start().x()) <= gap * .22f
                && Math.abs(a.end().x() - b.end().x()) <= gap * .22f
                && Math.abs(a.start().y() - b.start().y()) <= gap * .20f
                && Math.abs(a.end().y() - b.end().y()) <= gap * .20f
                && Math.abs(a.bendInGaps() - b.bendInGaps()) <= .16f;
    }

    private static PrintedSlurContours.Bow trace(byte[] image, int width, int height, StaffPitchTrack track,
            PrintedSlurOwners.Location start, PrintedSlurOwners.Location end, int bar, float gap, int side) {
        int left = Math.round(start.x() - .64f * gap), right = Math.round(end.x() - gap);
        int top = Math.round(Math.min(start.y(), end.y()) - (side < 0 ? 3 : .15f) * gap);
        int bottom = Math.round(Math.max(start.y(), end.y()) + (side > 0 ? 3 : .15f) * gap);
        if (left < 0 || right >= width || top < 0 || bottom >= height || left >= right || top >= bottom)
            return null;
        int windowWidth = right - left + 1, windowHeight = bottom - top + 1;
        int barRadius = Math.max(2, Math.round(gap * .20f));
        var masked = new byte[windowWidth * windowHeight];
        var rules = new boolean[masked.length];
        Arrays.fill(masked, (byte) 255);
        for (int x = left; x <= right; x++) {
            var localStaff = track.at(x);
            float chord = start.y() + (end.y() - start.y()) * (x - start.x()) / (end.x() - start.x());
            for (int y = top; y <= bottom; y++) {
                int index = (y - top) * windowWidth + x - left;
                if (!dark(image, width, x, y)) continue;
                float lane = (localStaff[0] - y) / localStaff[1];
                int rule = Math.round(lane);
                rules[index] = rule >= 0 && rule < 5 && Math.abs(lane - rule) <= .23f
                        && horizontalRule(image, width, height, left, right, x, y, gap);
                float offset = side * (y - chord);
                if (!rules[index] && Math.abs(x - bar) > barRadius && offset >= .20f * gap
                        && offset <= 2.8f * gap) masked[index] = 0;
            }
        }
        PrintedSlurContours.Bow found = null;
        var components = RawNumeralComponents.captureLongWindow(masked, windowWidth, windowHeight,
                0, 0, windowWidth - 1, windowHeight - 1);
        for (var component : components.components()) {
            int first = component.left + left, last = component.right + left;
            if (component.left == 0 || Math.abs(first - start.x()) > gap * .50f
                    || bar - last > Math.max(4, .52f * gap) || last >= bar
                    || last - first < 3.2f * gap || last - first + 1 < (end.x() - start.x()) * .53f) continue;
            var seed = fragment(component, left, top, windowWidth, gap);
            if (seed == null) continue;
            var prediction = fitSeed(seed);
            if (side * prediction.c() >= 0 || !smoothSeed(seed, prediction, gap)) continue;
            var bow = follow(image, width, track, rules, left, right, top, bottom, bar, barRadius, gap,
                    side, start, end, seed, prediction);
            if (bow != null) {
                if (found != null) return null;
                found = bow;
            }
        }
        return found;
    }

    private static boolean horizontalRule(byte[] gray, int width, int height, int left, int right,
            int x, int y, float gap) {
        int radius = Math.round(.8f * gap), hits = 0;
        for (int s = Math.max(left, x - radius); s <= Math.min(right, x + radius); s++) {
            if (dark(gray, width, s, y)
                    || y > 0 && dark(gray, width, s, y - 1)
                    || y + 1 < height && dark(gray, width, s, y + 1)) hits++;
        }
        return hits >= Math.round(radius * 1.82f);
    }

    private static Fragment fragment(RawNumeralComponents.Component c, int left, int top, int width, float gap) {
        int span = c.right - c.left + 1;
        int[] first = new int[span], last = new int[span], count = new int[span];
        Arrays.fill(first, Integer.MAX_VALUE);
        for (int i = 0; i < c.size(); i++) {
            int pixel = c.pixel(i), x = pixel % width - c.left, y = pixel / width + top;
            first[x] = Math.min(first[x], y);
            last[x] = Math.max(last[x], y);
            count[x]++;
        }
        var bands = new ArrayList<PrintedSlurContours.RawBand>(span);
        int splits = 0;
        for (int x = 0; x < span; x++) {
            if (count[x] == 0 || count[x] > gap * .62f
                    || last[x] - first[x] + 1 != count[x] && ++splits > 1) return null;
            bands.add(new PrintedSlurContours.RawBand(first[x], last[x]));
        }
        return new Fragment(left + c.left, bands);
    }

    /** Symmetric, equally spaced seed columns make the linear term independent of the other two. */
    private static Quadratic fitSeed(Fragment seed) {
        int n = seed.bands().size();
        float radius = (n - 1) * .5f;
        double sumY = 0, sumTY = 0, sumTTY = 0, sumTT = 0, sumTTTT = 0;
        for (int i = 0; i < n; i++) {
            double t = (i - radius) / radius, tt = t * t, y = center(seed.bands().get(i));
            sumY += y;
            sumTY += t * y;
            sumTTY += tt * y;
            sumTT += tt;
            sumTTTT += tt * tt;
        }
        double c = (n * sumTTY - sumTT * sumY) / (n * sumTTTT - sumTT * sumTT);
        return new Quadratic(seed.start() + radius, radius, (sumY - c * sumTT) / n, sumTY / sumTT, c);
    }

    private static boolean smoothSeed(Fragment seed, Quadratic fit, float gap) {
        double sum = 0;
        for (int i = 0; i < seed.bands().size(); i++) {
            double difference = center(seed.bands().get(i)) - fit.at(seed.start() + i);
            sum += difference * difference;
        }
        return Math.sqrt(sum / seed.bands().size()) <= .11f * gap;
    }

    private static PrintedSlurContours.Bow follow(byte[] image, int width, StaffPitchTrack track,
            boolean[] rules, int left, int right, int top, int bottom, int bar, int radius, float gap, int side,
            PrintedSlurOwners.Location start, PrintedSlurOwners.Location end, Fragment seed, Quadratic prediction) {
        var columns = new ArrayList<PrintedSlurContours.ForeignRun>();
        for (int i = 0; i < seed.bands().size(); i++)
            columns.add(new PrintedSlurContours.ForeignRun(seed.start() + i, List.of(seed.bands().get(i))));
        double drift = 0;
        int after = 0;
        for (int x = bar + radius + 1; x <= right; x++) {
            double predicted = prediction.at(x);
            var band = nearbyBand(image, width, rules, left, right, top, bottom, x, predicted + drift, gap);
            if (band == null) continue;
            columns.add(new PrintedSlurContours.ForeignRun(x, List.of(band)));
            drift = .66 * drift + .34 * (center(band) - predicted);
            after++;
        }
        int endX = columns.get(columns.size() - 1).x();
        if (end.x() - endX < .60f * gap || end.x() - endX > 1.32f * gap || after < 1.22f * gap
                || columns.size() < (endX - seed.start() + 1) * .87f) return null;
        var bow = PrintedSlurContours.fitPixelCells(columns, track);
        if (bow == null || bow.above() != (side < 0) || bow.rmsInGaps() > .10f
                || side * (bow.start().y() - start.y()) < .32f * gap
                || side * (bow.end().y() - end.y()) < .30f * gap
                || !witnessedGaps(image, width, rules, left, right, top, bottom, bar, gap, bow)) return null;
        return bow;
    }

    private static PrintedSlurContours.RawBand nearbyBand(byte[] image, int width, boolean[] rules,
            int left, int right, int top, int bottom, int x, double expected, float gap) {
        PrintedSlurContours.RawBand best = null;
        double closest = Double.POSITIVE_INFINITY, next = Double.POSITIVE_INFINITY;
        for (int y = top; y <= bottom; ) {
            if (!nonRuleInk(image, width, rules, left, right, top, x, y)) {
                y++;
                continue;
            }
            int first = y++;
            while (y <= bottom && nonRuleInk(image, width, rules, left, right, top, x, y)) y++;
            if (y - first > .58f * gap) continue;
            var band = new PrintedSlurContours.RawBand(first, y - 1);
            double d = Math.abs(center(band) - expected);
            if (d > .33f * gap) continue;
            if (d < closest) {
                next = closest;
                closest = d;
                best = band;
            } else next = Math.min(next, d);
        }
        return next - closest < .16f * gap ? null : best;
    }

    private static boolean witnessedGaps(byte[] image, int width, boolean[] rules,
            int left, int right, int top, int bottom, int bar, float gap, PrintedSlurContours.Bow bow) {
        var points = bow.points();
        int tolerance = Math.max(2, Math.round(gap * .18f));
        for (int i = 1; i < points.size(); i++) {
            var a = points.get(i - 1);
            var b = points.get(i);
            for (int x = a.x() + 1; x < b.x(); x++) {
                int row = Math.round(a.y() + (b.y() - a.y()) * (x - a.x()) / (b.x() - a.x()));
                boolean visible = false, staff = false;
                for (int y = Math.max(top, row - tolerance); y <= Math.min(bottom, row + tolerance); y++) {
                    visible |= dark(image, width, x, y);
                    staff |= rules[(y - top) * (right - left + 1) + x - left];
                }
                if (!visible || Math.abs(x - bar) > .30f * gap && !staff && bow.end().x() - x > 2) return false;
            }
        }
        return true;
    }

    private static boolean nonRuleInk(byte[] image, int width, boolean[] rules,
            int left, int right, int top, int x, int y) {
        return dark(image, width, x, y) && !rules[(y - top) * (right - left + 1) + x - left];
    }

    private static boolean dark(byte[] image, int width, int x, int y) {
        return (image[y * width + x] & 255) < INK;
    }

    private static float center(PrintedSlurContours.RawBand band) {
        return (band.first() + band.last()) * .5f;
    }
}
