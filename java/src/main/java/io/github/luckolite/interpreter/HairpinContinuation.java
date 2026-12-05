// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;

/** Geometry-only evidence for disconnected hairpin arms at the next system. */
final class HairpinContinuation {
    record Stroke(
            PlayingTechniqueDetector.Staff staff,
            int left,
            int right,
            double startY,
            double endY) {}

    record Wedge(
            PlayingTechniqueDetector.Staff staff,
            int left,
            int right,
            double startOpening,
            double endOpening,
            int direction,
            boolean pairedOutgoing) {}

    record Link(Wedge from, PlayingTechniqueDetector.Staff staff, int left, int right, int boundedMeasure) {}

    static PlayingTechniqueDetector.Staff distantOwner(
            List<PlayingTechniqueDetector.Staff> staffs, int top, int bottom) {
        PlayingTechniqueDetector.Staff best = null;
        double distance = Double.POSITIVE_INFINITY, runner = Double.POSITIVE_INFINITY;
        for (var staff : staffs) {
            double d;
            if (top >= staff.bottom() + staff.gap() * .25) d = (top - staff.bottom()) / staff.gap();
            else if (bottom <= staff.top() - staff.gap() * .25)
                d = (staff.top() - bottom) / staff.gap() + .75;
            else continue;
            if (d < distance) {
                runner = distance;
                distance = d;
                best = staff;
            } else runner = Math.min(runner, d);
        }
        return distance <= 6 && runner - distance >= 1 ? best : null;
    }

    static Stroke stroke(
            PlayingTechniqueDetector.Staff staff, int left, int right, int[] upper, int[] lower) {
        int width = upper.length, count = 0;
        double sx = 0, sy = 0, sxx = 0, sxy = 0;
        if (width < staff.gap() * 6) return null;
        for (int x = 0; x < width; x++) {
            if (upper[x] == Integer.MAX_VALUE) continue;
            if (lower[x] - upper[x] > Math.max(2, staff.gap() * .2)) return null;
            double y = (upper[x] + lower[x]) * .5;
            count++;
            sx += x;
            sy += y;
            sxx += (double) x * x;
            sxy += x * y;
        }
        if (count < width * .95) return null;
        double denominator = count * sxx - sx * sx;
        if (denominator <= 0) return null;
        double slope = (count * sxy - sx * sy) / denominator, intercept = (sy - slope * sx) / count;
        if (Math.abs(slope) > .06) return null;
        for (int x = 0; x < width; x++)
            if (upper[x] != Integer.MAX_VALUE
                    && Math.abs((upper[x] + lower[x]) * .5 - (intercept + slope * x))
                            > Math.max(1.5, staff.gap() * .12)) return null;
        return new Stroke(staff, left, right, intercept, intercept + slope * (width - 1));
    }

    static List<Link> links(
            List<Wedge> wedges,
            List<Stroke> strokes,
            List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            byte[] prepared, byte[] original,
            int width,
            int height) {
        var links = new ArrayList<Link>();
        for (var wedge : wedges) {
            if (wedge.direction() != 1)
                continue; // A widening source apex proves this continuation direction.
            var owner = wedge.staff();
            double end = rightEdge(owner, measures, height) * width;
            if (!Double.isFinite(end) || Math.abs(end - wedge.right()) > owner.gap() * 2) continue;
            PlayingTechniqueDetector.Staff next = null;
            for (var staff : staffs)
                if (staff.top() > owner.top() + owner.gap() * 4
                        && staff.index() == owner.index()
                        && staff.count() == owner.count()
                        && (next == null || staff.top() < next.top())) next = staff;
            if (next == null) continue;
            double beginning = leftEdge(next, measures, height) * width;
            int firstBar = wedge.pairedOutgoing()
                    ? firstBarAfterBreak(owner, next, measures, width, height, wedge.right()) : -1;
            float attack = firstBar < 0 ? Float.POSITIVE_INFINITY
                    : firstAttack(notes, measures.get(firstBar), firstBar, next, width);
            var possible = new ArrayList<Link>();
            for (int i = 0; i < strokes.size(); i++)
                for (int j = i + 1; j < strokes.size(); j++) {
                    var a = strokes.get(i);
                    var b = strokes.get(j);
                    if (!a.staff().equals(next) || !b.staff().equals(next)) continue;
                    if (a.startY() > b.startY()) {
                        var t = a;
                        a = b;
                        b = t;
                    }
                    double gap = next.gap();
                    if (Math.abs(a.left() - b.left()) > gap
                            || Math.abs(a.right() - b.right()) > gap) continue;
                    int left = Math.min(a.left(), b.left()), right = Math.max(a.right(), b.right());
                    double start = b.startY() - a.startY(), finish = b.endY() - a.endY();
                    if (start < gap * .4 || finish > gap * 3 || finish < start - gap * .1) continue;
                    // Both nearly parallel and gradually opening continuation arms are possible.
                    if (a.endY() - a.startY() > gap * .15 || b.endY() - b.startY() < -gap * .15)
                        continue;
                    double expected = wedge.endOpening() / owner.gap() * gap;
                    if (Math.abs(left - beginning) <= gap * 2) {
                        if (Math.abs(start - expected) <= gap * .7)
                            possible.add(new Link(wedge, next, left, right, -1));
                        continue;
                    }
                    // After a clef and key signature, the first played head owns the
                    // incoming pair. Its engraving may open more slowly than the old row.
                    if (firstBar >= 0 && attack - left >= gap * .35 && attack - left <= gap * 2.7
                            && start <= gap * .85 && finish - start >= gap * .52
                            && Math.abs(finish - expected) <= gap * .3
                            && pairedStrokes(original, width, height, a, b, left, right, gap)
                            && CurvedHairpinInk.provedTerminalSeparator(prepared, original, width, height,
                                    next, measures, notes, firstBar, right))
                        possible.add(new Link(wedge, next, left, right, firstBar));
                }
            // Ambiguous paired rules must not choose an arbitrary continuation.
            if (possible.size() == 1) links.add(possible.get(0));
        }
        return List.copyOf(links);
    }

    static boolean pairedOutgoing(byte[] original, byte[] prepared, int width, int height,
            PlayingTechniqueDetector.Staff owner, List<MeasureRegion> measures,
            int left, int right, int[] upper, int[] lower) {
        if (original == null || original == prepared || original.length != prepared.length
                || upper.length != right - left + 1 || lower.length != upper.length
                || owner.count() != 1 || Math.abs(rightEdge(owner, measures, height) * width - right)
                        > owner.gap() * 1.25) return false;
        int evidence = 0;
        for (int i = 0; i < 15; i++) {
            int x = (right - left) * (6 + i) / 21;
            if (upper[x] != Integer.MAX_VALUE && lower[x] - upper[x] >= owner.gap() * .35
                    && separatedArms(original, width, height, left + x, upper[x], lower[x], owner.gap()))
                evidence++;
        }
        return evidence >= 13;
    }

    private static int firstBarAfterBreak(PlayingTechniqueDetector.Staff from,
            PlayingTechniqueDetector.Staff to, List<MeasureRegion> measures,
            int width, int height, int right) {
        float a = (from.top() + from.bottom()) * .5f / height;
        float b = (to.top() + to.bottom()) * .5f / height;
        for (int i = 1; i < measures.size(); i++) {
            var end = measures.get(i - 1);
            var beginning = measures.get(i);
            if (a >= end.top() && a <= end.bottom()
                    && b >= beginning.top() && b <= beginning.bottom()
                    && Math.abs(end.right() * width - right) <= from.gap() * 1.25
                    && Math.abs(beginning.left() - leftEdge(to, measures, height)) < .001
                    && beginning.cadenceQuarterBeats() == 0) return i;
        }
        return -1;
    }

    private static float firstAttack(List<ScoreNoteEvent> notes, MeasureRegion bar, int measure,
            PlayingTechniqueDetector.Staff staff, int width) {
        float first = Float.POSITIVE_INFINITY;
        for (var note : notes) {
            if (note.measureIndex() != measure || note.staffIndex() != staff.index()
                    || note.staffCount() != staff.count() || note.kind() != ScoreNoteEvent.Kind.PITCHED)
                continue;
            float x = (bar.left() + (bar.right() - bar.left()) * note.positionInMeasure()) * width;
            first = Math.min(first, x);
        }
        return first;
    }

    private static boolean pairedStrokes(byte[] original, int width, int height,
            Stroke upper, Stroke lower, int left, int right, double gap) {
        int evidence = 0;
        for (int i = 1; i <= 15; i++) {
            int x = left + (right - left) * i / 16;
            double a = upper.startY() + (upper.endY() - upper.startY())
                    * (x - upper.left()) / (upper.right() - upper.left());
            double b = lower.startY() + (lower.endY() - lower.startY())
                    * (x - lower.left()) / (lower.right() - lower.left());
            if (separatedArms(original, width, height, x, a, b, gap)) evidence++;
        }
        return evidence >= 13;
    }

    private static boolean separatedArms(byte[] ink, int width, int height, int x,
            double upper, double lower, double gap) {
        int outer = Math.max(4, (int) Math.round(gap * .25));
        int a = (int) Math.round(upper), b = (int) Math.round(lower);
        if (a - outer < 0 || b + outer >= height || b - a < 5) return false;
        int u = 255, l = 255;
        for (int y = -2; y <= 2; y++) {
            u = Math.min(u, ink[(a + y) * width + x] & 255);
            l = Math.min(l, ink[(b + y) * width + x] & 255);
        }
        int middle = ink[((a + b) / 2) * width + x] & 255;
        return u <= 145 && l <= 145 && middle >= Math.max(u, l) + 28
                && (ink[(a - outer) * width + x] & 255) >= u + 28
                && (ink[(b + outer) * width + x] & 255) >= l + 28;
    }

    static boolean matchingOpenEnds(
            OpenHairpinPairs.Shape outgoing, OpenHairpinPairs.Shape incoming) {
        var first = outgoing.staff();
        var second = incoming.staff();
        double end = outgoing.last() / first.gap();
        double start = incoming.first() / second.gap();
        return outgoing.direction() == incoming.direction()
                && first.index() == second.index()
                && first.count() == second.count()
                && end >= .4 && start >= .4 && Math.abs(end - start) <= .4;
    }

    static boolean followsOnNextSystem(
            OpenHairpinPairs.Shape outgoing, OpenHairpinPairs.Shape incoming,
            List<PlayingTechniqueDetector.Staff> staffs, List<MeasureRegion> measures,
            int width, int height) {
        var first = outgoing.staff();
        var second = incoming.staff();
        if (!matchingOpenEnds(outgoing, incoming)
                || second.top() <= first.top() + first.gap() * 4
                || Math.abs(rightEdge(first, measures, height) * width - outgoing.right())
                        > first.gap() * 2
                || Math.abs(leftEdge(second, measures, height) * width - incoming.left())
                        > second.gap() * 2) return false;
        for (var staff : staffs)
            if (staff.index() == first.index() && staff.count() == first.count()
                    && staff.top() > first.top() && staff.top() < second.top()) return false;
        return true;
    }
    static double leftEdge(
            PlayingTechniqueDetector.Staff staff, List<MeasureRegion> measures, int height) {
        double result = Double.POSITIVE_INFINITY, y = (staff.top() + staff.bottom()) * .5 / height;
        for (var m : measures)
            if (y >= m.top() && y <= m.bottom()) result = Math.min(result, m.left());
        return result;
    }

    static double rightEdge(
            PlayingTechniqueDetector.Staff staff, List<MeasureRegion> measures, int height) {
        double result = Double.NEGATIVE_INFINITY, y = (staff.top() + staff.bottom()) * .5 / height;
        for (var m : measures)
            if (y >= m.top() && y <= m.bottom()) result = Math.max(result, m.right());
        return result;
    }
}
