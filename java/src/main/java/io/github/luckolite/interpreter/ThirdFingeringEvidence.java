// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.PrintedFingeringDigits.Head;
import io.github.luckolite.interpreter.PrintedFingeringDigits.Mark;
import io.github.luckolite.interpreter.PrintedFingeringDigits.Placement;
import io.github.luckolite.interpreter.PrintedFingeringDigits.WordBox;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;

/** Checks printed fingerings around thirds and opposed chord voices. */
final class ThirdFingeringEvidence {
    private ThirdFingeringEvidence() {}

    private record ThirdDigits(int lower, int upper) {}

    /** Above a pair of beamed thirds, the printed slur can identify both upper fingerings. */
    static void assignSlurredThirdFingers(
            byte[] gray, byte[] normalized, int width, int height, ScorePageInterpretation score,
            List<Head> heads, List<WordBox> boxes, Mark[] candidates) {
        if (score.slurSource().spans().isEmpty()) return;
        var byOwner = new Head[candidates.length];
        for (var head : heads) byOwner[head.index()] = head;
        for (var slur : score.slurSource().resolve().resolved()) {
            if (slur.placement() != ScoreSlurSpan.Placement.ABOVE
                    || slur.lineType() != ScoreSlurSpan.LineType.SOLID || slur.evidence().size() != 1)
                continue;
            var start = byOwner[slur.startOwner()];
            var end = byOwner[slur.endOwner()];
            if (start == null || end == null || start.note().measureIndex() != end.note().measureIndex()
                    || candidates[start.index()] != null || candidates[end.index()] != null
                    || Math.abs(end.onset() - start.onset() - .25) > 1.0 / 96) continue;
            var firstLower = lowerThird(start, heads);
            var lastLower = lowerThird(end, heads);
            if (firstLower == null || lastLower == null) continue;

            var ink = slur.evidence().get(0);
            var first = slurredThirdFinger(boxes, start, ink.startX() * width, ink.startY() * height, 2);
            var last = slurredThirdFinger(boxes, end, ink.endX() * width, ink.endY() * height, 1);
            if (first == null || last == null
                    || !PrintedFingeringDigits.retainsDigitInk(gray, width, height, first, start.gap())
                    || !PrintedFingeringDigits.retainsDigitInk(gray, width, height, last, end.gap())
                    || !linkedThirdFingeringShafts(gray, width, height, start, firstLower, end, lastLower)
                    || (gray != normalized
                            && (!PrintedFingeringDigits.retainsDigitInk(normalized, width, height, first, start.gap())
                                    || !PrintedFingeringDigits.retainsDigitInk(normalized, width, height, last, end.gap())
                                    || !linkedThirdFingeringShafts(normalized, width, height,
                                            start, firstLower, end, lastLower)))) continue;
            candidates[start.index()] = new Mark(start.index(), 2, Placement.ABOVE);
            candidates[end.index()] = new Mark(end.index(), 1, Placement.ABOVE);
        }
    }

    static void assignBelowThirdStacks(
            byte[] raw, byte[] normalized, int width, int height, ScorePageInterpretation score,
            List<Head> heads, Mark[] candidates, boolean[] ambiguous) {
        if (raw == null || normalized == null || raw.length != (long) width * height
                || normalized.length != raw.length || score.beamSource().groups().isEmpty()) return;
        var byAnchor = new HashMap<ScoreBeamSource.Anchor, Head>();
        var origins = score.beamSource().noteOrigins();
        if (origins.size() != candidates.length) return;
        var duplicateAnchors = new java.util.HashSet<ScoreBeamSource.Anchor>();
        for (var head : heads) origins.get(head.index()).ifPresent(anchor -> {
            if (byAnchor.putIfAbsent(anchor, head) != null) duplicateAnchors.add(anchor);
        });
        duplicateAnchors.forEach(byAnchor::remove);
        for (var group : score.beamSource().groups()) {
            if (group.columns().size() != 4 || !group.hooks().isEmpty()
                    || group.columns().stream().anyMatch(column -> column.members().size() != 2)
                    || group.bridges().stream().anyMatch(bridge -> bridge != 3)) continue;
            var first = group.columns().get(0).members();
            var next = group.columns().get(1).members();
            var a = byAnchor.get(first.get(0));
            var b = byAnchor.get(first.get(1));
            var c = byAnchor.get(next.get(0));
            var d = byAnchor.get(next.get(1));
            if (a == null || b == null || c == null || d == null) continue;
            var upper = a.y() < b.y() ? a : b;
            var lower = upper == a ? b : a;
            var nextUpper = c.y() < d.y() ? c : d;
            var nextLower = nextUpper == c ? d : c;
            int measure = upper.note().measureIndex();
            if (nextUpper.note().measureIndex() != measure || lowerThird(upper, heads) != lower
                    || lowerThird(nextUpper, heads) != nextLower
                    || Math.abs(nextUpper.onset() - upper.onset() - .25) > 1.0 / 96) continue;
            if (List.of(upper, lower, nextUpper, nextLower).stream()
                    .anyMatch(head -> candidates[head.index()] != null || ambiguous[head.index()])) continue;
            var region = score.measures().get(measure);
            float gap = (region.bottom() - region.top()) * height / 8.2f;
            float firstBottom = (float) lower.y() + lower.note().staffStep() * gap * .5f;
            float nextBottom = (float) nextLower.y() + nextLower.note().staffStep() * gap * .5f;
            if (gap < 10 || gap > 24 || Math.abs(firstBottom - nextBottom) > .35f * gap) continue;
            var x = (float) lower.x();
            var z = (float) nextLower.x();
            // Both columns must carry separate, descending pairs. The four glyphs
            // have to survive the same ownership test in each source plane.
            var firstMark = belowThirdDigits(raw, width, height, x, firstBottom, gap);
            var nextMark = belowThirdDigits(raw, width, height, z, nextBottom, gap);
            if (firstMark == null || nextMark == null || firstMark.lower() != nextMark.lower() + 1
                    || firstMark.upper() != nextMark.upper() + 1
                    || !firstMark.equals(belowThirdDigits(normalized, width, height, x, firstBottom, gap))
                    || !nextMark.equals(belowThirdDigits(normalized, width, height, z, nextBottom, gap))) continue;
            var staff = WrappedMeasureBoundaries.verifiedTripletStaff(normalized, width, height, region, true);
            if (staff == null || !staff.verifiedAt(x) || !staff.verifiedAt(z)
                    || Math.abs(staff.at(x)[0] - firstBottom) > .28f * gap
                    || Math.abs(staff.at(z)[0] - nextBottom) > .28f * gap) continue;
            candidates[lower.index()] = new Mark(lower.index(), firstMark.lower(), Placement.BELOW);
            candidates[upper.index()] = new Mark(upper.index(), firstMark.upper(), Placement.BELOW);
            candidates[nextLower.index()] = new Mark(nextLower.index(), nextMark.lower(), Placement.BELOW);
            candidates[nextUpper.index()] = new Mark(nextUpper.index(), nextMark.upper(), Placement.BELOW);
        }
    }

    private static ThirdDigits belowThirdDigits(
            byte[] ink, int width, int height, float x, float floor, float gap) {
        int left = Math.round(x - .82f * gap), right = Math.round(x + .82f * gap);
        int top = Math.round(floor), bottom = Math.round(floor + 3.24f * gap);
        if (left < 0 || right >= width || top < 0 || bottom >= height) return null;
        var glyphs = new ArrayList<RawNumeralComponents.Component>(2);
        for (var symbol : RawNumeralComponents.captureLongWindow(
                ink, width, height, left, top, right, bottom, 192).components()) {
            int tall = symbol.bottom - symbol.top + 1;
            if (tall < .75f * gap) continue;
            if (tall > 1.34f * gap || symbol.left <= left || symbol.right >= right
                    || symbol.top <= top || symbol.bottom >= bottom
                    || Math.abs((symbol.left + symbol.right) * .5f - x) > .36f * gap)
                return null;
            glyphs.add(symbol);
        }
        if (glyphs.size() != 2) return null;
        glyphs.sort(Comparator.comparingInt(glyph -> glyph.top));
        var near = glyphs.get(0);
        var far = glyphs.get(1);
        if (near.top - floor > .55f * gap || far.top - near.bottom < .18f * gap
                || far.top - near.bottom > .53f * gap) return null;
        int lower = stoppedFinger(ink, width, height, near);
        int upper = stoppedFinger(ink, width, height, far);
        return lower > 0 && upper == lower + 2 ? new ThirdDigits(lower, upper) : null;
    }

    private static int stoppedFinger(
            byte[] ink, int width, int height, RawNumeralComponents.Component glyph) {
        var reading = JoinedDigitTemplates.inspect(ink, width, height, new BitSet(),
                glyph.left, glyph.top, glyph.right, glyph.bottom, () -> {});
        if (reading == null || reading.independentInk() < 100) return -1;
        if (reading.digit() >= 0) return reading.digit() <= 4 ? reading.digit() : -1;
        // A filled counter can raise the generic eight template on these small
        // digits. Closed alternatives still compete against the violin range.
        var scores = reading.scores();
        int best = 0;
        float runner = 0;
        for (int digit = 1; digit <= 4; digit++) {
            if (scores[digit] > scores[best]) {
                runner = scores[best];
                best = digit;
            } else runner = Math.max(runner, scores[digit]);
        }
        return (best == 2 || best == 3) && scores[8] == reading.best()
                && scores[best] >= .59f && scores[best] - runner >= .028f
                && reading.best() - scores[best] <= .03f ? best : -1;
    }

    private static Head lowerThird(Head upper, List<Head> heads) {
        if (!PrintedFingeringDigits.ordinaryAttack(upper) || upper.note().staffCount() != 1
                || upper.note().stemDirection() != -1 || upper.note().beamCount() != 2) return null;
        double reach = upper.gap() * .24;
        Head mate = null;
        for (int i = PrintedFingeringDigits.firstHeadAt(heads, upper.x() - reach);
                i < heads.size() && heads.get(i).x() <= upper.x() + reach; i++) {
            var lower = heads.get(i);
            if (lower == upper || lower.note().measureIndex() != upper.note().measureIndex()
                    || lower.note().staffIndex() != upper.note().staffIndex()
                    || Math.abs(lower.onset() - upper.onset()) > 1.0 / 96) continue;
            if (mate != null || !PrintedFingeringDigits.ordinaryAttack(lower) || lower.note().stemDirection() != -1
                    || lower.note().beamCount() != 2 || upper.note().staffStep() - lower.note().staffStep() != 2
                    || lower.y() - upper.y() < upper.gap() * .80
                    || lower.y() - upper.y() > upper.gap() * 1.24) return null;
            mate = lower;
        }
        return mate;
    }

    private static WordBox slurredThirdFinger(
            List<WordBox> boxes, Head head, double arcX, double arcY, int digit) {
        double gap = head.gap();
        if (Math.abs(head.x() - arcX) > .30 * gap
                || head.y() - arcY < .64 * gap || head.y() - arcY > 1.29 * gap) return null;
        WordBox found = null;
        for (var box : boxes) {
            if (Math.abs(box.x() - head.x()) > .36 * gap
                    || Math.abs(box.bottom() - arcY) > .22 * gap
                    || box.bottom() - box.top() < .92 * gap || box.bottom() - box.top() > 1.83 * gap
                    || box.right() - box.left() < .63 * gap || box.right() - box.left() > 1.70 * gap)
                continue;
            if (found != null || box.digit() != digit) return null;
            found = box;
        }
        return found;
    }

    private static boolean linkedThirdFingeringShafts(
            byte[] gray, int width, int height, Head a, Head b, Head c, Head d) {
        var budget = new PrintedBeamShafts.Budget(60_000);
        var first = thirdFingeringShaft(gray, width, height, a, b, budget);
        var last = thirdFingeringShaft(gray, width, height, c, d, budget);
        float gap = (float) a.gap();
        return first != null && last != null
                && WrappedEighthTriplets.matchesBeamRails(gray, width, height, first, last, gap, 2);
    }

    private static PrintedBeamShafts.Shaft thirdFingeringShaft(
            byte[] gray, int width, int height, Head upper, Head lower, PrintedBeamShafts.Budget budget) {
        float gap = (float) upper.gap();
        var a = PrintedBeamShafts.at(gray, width, height, (float) upper.x(), (float) upper.y(), gap, budget);
        var b = PrintedBeamShafts.at(gray, width, height, (float) lower.x(), (float) lower.y(), gap, budget);
        if (a.size() != 1 || b.size() != 1) return null;
        var top = a.get(0);
        var bottom = b.get(0);
        return top.direction() == 1 && bottom.direction() == 1
                && Math.abs(top.left() - bottom.left()) <= 2 && Math.abs(top.endY() - bottom.endY()) <= 2
                ? top : null;
    }

    static void assignOppositeSides(
            byte[] gray, byte[] normalized, int width, int height, ScorePageInterpretation score,
            List<Head> heads, List<WordBox> boxes, Mark[] candidates) {
        if (score.slurSource().spans().isEmpty() || score.beamSource().groups().isEmpty()) return;
        var incoming = new HashMap<Integer, List<ScoreSlurSpan>>();
        for (var slur : score.slurSource().resolve().resolved())
            if (slur.placement() == ScoreSlurSpan.Placement.ABOVE
                    && slur.lineType() == ScoreSlurSpan.LineType.SOLID && slur.evidence().size() == 1)
                incoming.computeIfAbsent(slur.endOwner(), ignored -> new ArrayList<>()).add(slur);
        if (incoming.isEmpty()) return;

        var byOwner = new Head[candidates.length];
        for (var head : heads) byOwner[head.index()] = head;
        var staffTracks = new HashMap<Integer, StaffPitchTrack>();
        for (var beam : score.beamSource().resolve().groups()) {
            if (!beam.source().bridges().equals(List.of(3, 3, 3)) || !beam.source().hooks().isEmpty())
                continue;
            for (int i = 1; i < beam.columns().size() - 1; i++) {
                if (beam.bridgeMask(i - 1) != 3 || beam.bridgeMask(i) != 3) continue;
                var column = beam.columns().get(i);
                if (column.source().members().size() != 2 || column.owners().size() != 2) continue;
                var upper = byOwner[column.owners().get(0)];
                var lower = byOwner[column.owners().get(1)];
                if (upper == null || lower == null) continue;
                if (upper.y() > lower.y()) {
                    var swap = upper;
                    upper = lower;
                    lower = swap;
                }
                var a = upper.note();
                var b = lower.note();
                int measure = a.measureIndex();
                if (candidates[upper.index()] != null || candidates[lower.index()] != null
                        || !PrintedFingeringDigits.ordinaryAttack(upper) || !PrintedFingeringDigits.ordinaryAttack(lower)
                        || a.measureIndex() != b.measureIndex() || a.staffCount() != 1 || b.staffCount() != 1
                        || a.staffStep() - b.staffStep() != 5
                        || a.stemDirection() != -1 || b.stemDirection() != -1
                        || a.octaveShift() != 1 || b.octaveShift() != 1
                        || a.beamCount() != 2 || b.beamCount() != 2
                        || a.tupletDivisor() != 1 || b.tupletDivisor() != 1
                        || (a.articulations() & NoteArticulation.STACCATO) == 0
                        || (b.articulations() & NoteArticulation.STACCATO) == 0
                        || Math.abs(upper.x() - lower.x()) > upper.gap() * .24
                        || Math.abs(upper.onset() - lower.onset()) > 1.0 / 96) continue;
                var arcs = incoming.getOrDefault(upper.index(), List.of());
                if (arcs.size() != 1) continue;
                var slur = arcs.get(0);
                var preceding = beam.columns().get(i - 1).owners();
                if (preceding.size() != 2 || !preceding.contains(slur.startOwner())) continue;
                var first = byOwner[slur.startOwner()];
                int other = preceding.get(0) == slur.startOwner() ? preceding.get(preceding.size() - 1) : preceding.get(0);
                if (first == null || byOwner[other] == null || first.y() >= byOwner[other].y()) continue;
                var arc = slur.evidence().get(0);
                if (arc.pageIndex() != column.source().members().get(0).pageIndex()) continue;

                var staff = staffTracks.computeIfAbsent(measure, key ->
                        WrappedMeasureBoundaries.verifiedTripletStaff(
                                gray, width, height, score.measures().get(key), true));
                if (staff == null || !staff.verifiedAt((float) lower.x())) continue;
                float[] track = staff.at((float) lower.x());
                float gap = track[1];
                if (gap < 8 || gap > 32 || Math.abs(upper.x() - arc.endX() * width) > gap * .24)
                    continue;
                var glyph = lowerThree(boxes, lower, track[0], gap);
                if (glyph == null || !PrintedFingeringDigits.retainsDigitInk(gray, width, height, glyph, gap)
                        || !upperFour(gray, width, height, upper, arc.endY() * height, gap)) continue;
                if (gray != normalized
                        && (!PrintedFingeringDigits.retainsDigitInk(normalized, width, height, glyph, gap)
                                || !upperFour(normalized, width, height, upper, arc.endY() * height, gap)))
                    continue;
                candidates[upper.index()] = new Mark(upper.index(), 4, Placement.ABOVE);
                candidates[lower.index()] = new Mark(lower.index(), 3, Placement.BELOW);
            }
        }
    }

    private static WordBox lowerThree(List<WordBox> boxes, Head lower, float staffBottom, float gap) {
        WordBox found = null;
        for (var box : boxes) {
            if (box.digit() != 3 || Math.abs(box.x() - lower.x()) > gap * .40
                    || box.top() <= staffBottom || box.y() < staffBottom + gap * .60
                    || box.y() > staffBottom + gap * 1.55
                    || box.bottom() - box.top() < gap * .85 || box.bottom() - box.top() > gap * 2.25
                    || box.right() - box.left() < gap * .65 || box.right() - box.left() > gap * 2.05)
                continue;
            if (found != null) return null;
            found = box;
        }
        return found;
    }

    private static boolean upperFour(byte[] gray, int width, int height, Head upper, float arcY, float gap) {
        double rise = (upper.y() - arcY) / gap;
        if (rise < .80 || rise > 1.60) return false;
        int leftFlank = (int) Math.round(upper.x() - gap * 2.8),
                rightFlank = (int) Math.round(upper.x() + gap * 2.8);
        int from = (int) Math.floor(arcY - gap * 1.65), to = (int) Math.floor(arcY - gap * .83);
        if (leftFlank < 0 || rightFlank >= width || from < 0 || to >= height) return false;
        int leftStop = (int) Math.round(upper.x() - gap), rightStart = (int) Math.round(upper.x() + gap);
        int dashBottom = -1;
        for (int y = from; y <= to; y++)
            if (dashPair(gray, y * width, leftFlank, leftStop, gap)
                    && dashPair(gray, y * width, rightStart, rightFlank, gap)) dashBottom = y;
        if (dashBottom < 0) return false;
        // Sample the unaltered numeral between the independently visible dashed line and slur.
        int left = (int) Math.round(upper.x() - gap * .72);
        int right = (int) Math.round(upper.x() + gap * .48);
        int top = dashBottom + Math.max(1, Math.round(gap * .115f));
        int bottom = (int) Math.floor(arcY - gap * .20f);
        if (bottom - top + 1 < gap * .80 || bottom - top + 1 > gap * 1.30) return false;
        var reading = JoinedDigitTemplates.inspect(
                gray, width, height, new BitSet(), left, top, right, bottom, () -> {});
        return reading != null && reading.digit() == 4;
    }

    private static boolean dashPair(byte[] gray, int offset, int left, int right, float gap) {
        int previous = Integer.MIN_VALUE;
        for (int x = left; x <= right; ) {
            if ((gray[offset + x] & 255) >= 155) {
                x++;
                continue;
            }
            int start = x++;
            while (x <= right && (gray[offset + x] & 255) < 155) x++;
            int length = x - start;
            if (start == left || x > right || length < gap * .13 || length > gap * .42) continue;
            if (previous != Integer.MIN_VALUE && start - previous >= gap * .35 && start - previous <= gap * .73)
                return true;
            previous = start;
        }
        return false;
    }
}
