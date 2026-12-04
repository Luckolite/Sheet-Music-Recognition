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

/** Checks stacked and staff-crossed fingerings on octaves. */
final class OctaveFingeringEvidence {
    private OctaveFingeringEvidence() {}

    private record Stack(Octave octave, int upper, int lower) {}

    private record Octave(Head upper, Head lower, Placement placement) {}

    static void assignAttachedOctaveStacks(byte[] raw, byte[] normalized, int width, int height,
            ScorePageInterpretation score, List<Head> heads, Mark[] marks, boolean[] ambiguous) {
        var source = score.beamSource();
        var byAnchor = new HashMap<ScoreBeamSource.Anchor, Head>();
        for (var head : heads)
            source.noteOrigins().get(head.index()).ifPresent(a -> byAnchor.put(a, head));
        for (var group : source.groups()) {
            if (!group.id().startsWith("beam-page:") || !group.bridges().equals(List.of(3, 3, 3))
                    || group.tupletMark() != null || !group.hooks().isEmpty()
                    || group.columns().stream().anyMatch(c -> c.members().size() != 2)) continue;
            var opening = group.columns().get(0).members();
            assignRuledOctaveFourTwo(raw, normalized, width, height,
                    byAnchor.get(opening.get(0)), byAnchor.get(opening.get(1)), marks, ambiguous);
            var column = group.columns().get(3).members();
            var a = byAnchor.get(column.get(0));
            var b = byAnchor.get(column.get(1));
            if (a == null || b == null || a.note().measureIndex() != b.note().measureIndex()
                    || a.note().staffIndex() != b.note().staffIndex()
                    || a.note().staffCount() != 1 || b.note().staffCount() != 1) continue;
            var upper = a.y() < b.y() ? a : b;
            var lower = a.y() < b.y() ? b : a;
            if (ambiguous[upper.index()] || ambiguous[lower.index()]
                    || !compatibleAttachedMark(marks[upper.index()], 3)
                    || !compatibleAttachedMark(marks[lower.index()], 1)) continue;
            float gap = (float) upper.gap() * 8f / 8.2f;
            if (!attachedOctaveStack(raw, width, height, upper, lower, gap)
                    || !attachedOctaveStack(normalized, width, height, upper, lower, gap)) continue;
            marks[upper.index()] = new Mark(upper.index(), 3, Placement.BELOW);
            marks[lower.index()] = new Mark(lower.index(), 1, Placement.BELOW);
        }
    }

    private static void assignRuledOctaveFourTwo(byte[] raw, byte[] normalized, int width, int height,
            Head a, Head b, Mark[] marks, boolean[] ambiguous) {
        if (a == null || b == null) return;
        var upper = a.y() < b.y() ? a : b;
        var lower = upper == a ? b : a;
        float gap = (float) (upper.gap() * 8 / 8.2);
        if (gap < 12 || gap > 24 || upper.note().measureIndex() != lower.note().measureIndex()
                || upper.note().staffCount() != 1 || lower.note().staffCount() != 1
                || upper.note().staffStep() - lower.note().staffStep() != 7
                || upper.note().stemDirection() != -1 || lower.note().stemDirection() != -1
                || upper.harmonic() || lower.harmonic()
                || Math.abs(upper.x() - lower.x()) > gap * .21
                || Math.abs(lower.y() - upper.y() - 3.5 * gap) > gap * .32
                || ambiguous[upper.index()] || ambiguous[lower.index()]
                || !compatibleAttachedMark(marks[upper.index()], 4)
                || !compatibleAttachedMark(marks[lower.index()], 2)) return;
        float x = (float) ((upper.x() + lower.x()) * .5);
        float floor = (float) upper.bottom() - 2.1f * gap;
        if (!readsRuledFourTwo(raw, width, height, x, floor, gap)
                || !readsRuledFourTwo(normalized, width, height, x, floor, gap)) return;
        marks[upper.index()] = new Mark(upper.index(), 4, Placement.BELOW);
        marks[lower.index()] = new Mark(lower.index(), 2, Placement.BELOW);
    }

    static boolean readsRuledFourTwo(byte[] ink, int width, int height, float x, float floor, float gap) {
        var rules = PrintedDirectionStaff.printedRules(ink, width, height, x, floor, gap);
        if (rules == null || Math.abs(rules[0] - floor) > gap * .23f
                || Math.abs(rules[1] - gap) > gap * .10f) return false;
        floor = rules[0];
        int left = Math.round(x - .85f * gap), right = Math.round(x + .85f * gap);
        int top = Math.round(floor - .65f * gap), bottom = Math.round(floor + 2.03f * gap);
        if (left < 0 || right >= width || top < 0 || bottom >= height) return false;
        var ruled = new BitSet();
        for (int y = Math.round(floor - .17f * gap); y <= Math.round(floor + .17f * gap); y++) {
            int dark = 0;
            for (int col = left; col <= right; col++)
                if ((ink[y * width + col] & 255) < 145) dark++;
            if (dark >= .69f * (right - left + 1)) ruled.set(y * width + left, y * width + right + 1);
        }
        if (ruled.isEmpty()) return false;
        for (int split = Math.round(floor + .42f * gap); split <= Math.round(floor + .72f * gap); split++)
            if (fitsRuledStackBand(ink, width, height, ruled, x, gap, left, top, right, split - 1, 4)
                    && fitsRuledStackBand(ink, width, height, ruled, x, gap, left, split, right, bottom, 2))
                return true;
        return false;
    }

    private static boolean fitsRuledStackBand(byte[] ink, int width, int height, BitSet ruled,
            float x, float gap, int left, int top, int right, int bottom, int digit) {
        int a = right, b = bottom, c = left, d = top;
        for (int y = top; y <= bottom; y++) {
            for (int col = left; col <= right; col++) {
                int pixel = y * width + col;
                if (ruled.get(pixel) || (ink[pixel] & 255) >= 145) continue;
                a = Math.min(a, col);
                b = Math.min(b, y);
                c = Math.max(c, col);
                d = Math.max(d, y);
            }
        }
        if (a <= left || c >= right || Math.abs((a + c) * .5f - x) > gap * .31f
                || c - a + 1 < gap * .60f || c - a + 1 > gap * 1.10f
                || d - b + 1 < gap * .87f || d - b + 1 > gap * 1.26f) return false;
        var reading = JoinedDigitTemplates.inspect(ink, width, height, ruled, a, b, c, d, () -> {});
        if (reading == null || reading.scores()[digit] < .64f) return false;
        for (int i = 0; i < reading.scores().length; i++)
            if (i != digit && reading.scores()[digit] - reading.scores()[i] < .07f) return false;
        return true;
    }

    static boolean compatibleAttachedMark(Mark existing, int digit) {
        return existing == null || existing.placement() == Placement.BELOW && existing.digit() == digit;
    }

    private static boolean attachedOctaveStack(
            byte[] ink, int width, int height, Head upper, Head lower, float gap) {
        return ClosedSixteenthDyads.retainsTerminalOctaveFingering(ink, width, height,
                upper.index(), upper.note(), (float) upper.x(), (float) upper.y(),
                lower.index(), lower.note(), (float) lower.x(), (float) lower.y(), gap);
    }

    static void assignStacks(
            byte[] gray, byte[] normalized, int width, int height, ScorePageInterpretation score,
            List<Head> heads, double widestGap, List<WordBox> boxes, Mark[] candidates) {
        var stacks = new ArrayList<Stack>();
        int[] claims = new int[candidates.length];
        for (var box : boxes) {
            if (box.digit() < 10) continue;
            var octave = stackOwner(box, heads, widestGap, score.measures(), height);
            if (octave == null || candidates[octave.upper().index()] != null
                    || candidates[octave.lower().index()] != null) continue;
            var region = score.measures().get(octave.upper().note().measureIndex());
            var rows = UnnumberedTripletInk.sourceRows(region, score.measures(), height);
            var glyphs = stackGlyphs(gray, width, height, box, octave);
            if (!insideSystem(glyphs, rows)) continue;
            if (normalized != gray) {
                var normalizedGlyphs = stackGlyphs(normalized, width, height, box, octave);
                if (!insideSystem(normalizedGlyphs, rows) || !sameStack(glyphs, normalizedGlyphs))
                    continue;
            }
            stacks.add(new Stack(octave, box.digit() / 10, box.digit() % 10));
            claims[octave.upper().index()]++;
            claims[octave.lower().index()]++;
        }
        for (var stack : stacks) {
            var octave = stack.octave();
            int upper = octave.upper().index(), lower = octave.lower().index();
            if (claims[upper] != 1 || claims[lower] != 1) continue;
            candidates[upper] = new Mark(upper, stack.upper(), octave.placement());
            candidates[lower] = new Mark(lower, stack.lower(), octave.placement());
        }
    }

    static void assignUpstemOctaveTripletStacks(
            byte[] raw, byte[] normalized, int width, int height, ScorePageInterpretation score,
            List<Head> heads, double widestGap, List<WordBox> boxes, Mark[] marks, boolean[] ambiguous) {
        var verified = new ArrayList<Stack>();
        for (var box : boxes) {
            if (box.digit() != 41 && box.digit() != 4) continue;
            var octave = stackOwner(box, heads, widestGap, score.measures(), height);
            if (octave == null || octave.placement() != Placement.ABOVE) continue;
            var upper = octave.upper();
            var lower = octave.lower();
            if (ambiguous[upper.index()] || ambiguous[lower.index()]
                    || !matchesAboveFingering(marks[upper.index()], 4)
                    || !matchesAboveFingering(marks[lower.index()], 1)
                    || !upstemTriplet(upper) || !upstemTriplet(lower)) continue;
            var rows = UnnumberedTripletInk.sourceRows(
                    score.measures().get(upper.note().measureIndex()), score.measures(), height);
            double topFringe = box.digit() == 4 ? upper.gap() * .5 : 0;
            if (box.top() <= rows.first() - topFringe || box.bottom() >= upper.y()) continue;
            if (!upstemOctaveTripletInk(raw, width, height, box, upper)
                    || !upstemOctaveTripletInk(normalized, width, height, box, upper)) continue;
            verified.add(new Stack(octave, box.digit(), 1));
        }
        for (var stack : verified) {
            var upper = stack.octave().upper();
            if (stack.upper() == 4 && verified.stream().noneMatch(other -> {
                var prior = other.octave().upper();
                return other.upper() == 41 && prior.note().measureIndex() == upper.note().measureIndex()
                        && prior.note().staffIndex() == upper.note().staffIndex()
                        && Math.abs(upper.onset() - prior.onset() - 1.0 / 3.0) <= 1.0 / 96.0;
            })) continue;
            int low = stack.octave().lower().index();
            marks[upper.index()] = new Mark(upper.index(), 4, Placement.ABOVE);
            marks[low] = new Mark(low, 1, Placement.ABOVE);
        }
    }

    private static boolean matchesAboveFingering(Mark existing, int digit) {
        return existing == null || existing.digit() == digit && existing.placement() == Placement.ABOVE;
    }

    private static boolean upstemTriplet(Head head) {
        var note = head.note();
        return note.stemDirection() == 1 && note.beamCount() == 1 && !note.crossStaffBeam()
                && note.tupletDivisor() == 3 && note.tupletNormalNotes() == 2;
    }

    private static boolean upstemOctaveTripletInk(
            byte[] ink, int width, int height, WordBox box, Head head) {
        // The upper digit can fracture while the slur and beam cross the space between digits.
        double gap = head.gap();
        int left = (int) Math.floor(box.left()), right = (int) Math.ceil(box.right());
        int top = (int) Math.floor(box.top());
        int bottom = (int) Math.ceil(Math.min(box.bottom(), top + 1.75 * gap));
        if (gap < 8 || gap > 32 || right - left < gap || right - left > 2.2 * gap
                || left < 0 || right >= width || top < 0 || bottom >= height) return false;
        var upperInk = RawNumeralComponents.capture(ink, width, height, left, top, right, bottom,
                165, () -> {}, () -> {}).components().stream()
                .filter(c -> c.size() >= 12 && c.left > left && c.right < right
                        && c.top > top && c.bottom < bottom).toList();
        if (upperInk.isEmpty() || upperInk.size() > 2) return false;
        int l = upperInk.stream().mapToInt(c -> c.left).min().orElseThrow();
        int r = upperInk.stream().mapToInt(c -> c.right).max().orElseThrow();
        int t = upperInk.stream().mapToInt(c -> c.top).min().orElseThrow();
        int b = upperInk.stream().mapToInt(c -> c.bottom).max().orElseThrow();
        if (b - t + 1 < .83 * gap || b - t + 1 > 1.35 * gap
                || Math.abs((l + r) * .5 - head.x()) > .48 * gap) return false;
        var four = JoinedDigitTemplates.inspect(ink, width, height, new BitSet(), l, t, r, b, () -> {});
        if (four == null || four.digit() != 4 || four.scores()[4] < .63) return false;

        int lowLeft = (int) Math.floor((l + r) * .5 - .63 * gap);
        int lowRight = (int) Math.ceil((l + r) * .5 + .63 * gap);
        int lowTop = (int) Math.floor(b + .45 * gap), lowBottom = (int) Math.ceil(b + 2.05 * gap);
        double clearance = (head.y() - lowBottom) / gap;
        if (lowLeft < 0 || lowRight >= width || lowBottom >= height || clearance < 2.7 || clearance > 5)
            return false;
        var lowerInk = stackComponents(ink, width, height, lowLeft, lowTop, lowRight, lowBottom, gap, 165);
        return lowerInk.stream().filter(c -> stackDigit(
                ink, width, height, lowLeft, lowTop, lowRight, lowBottom, c, gap, head.x(), 1)).count() == 1;
    }

    static int stackCode(String text) {
        if (text.length() != 2) return -1;
        int upper = text.charAt(0) - '0', lower = text.charAt(1) - '0';
        return upper <= 4 && lower >= 0 && upper > lower ? upper * 10 + lower : -1;
    }

    private static Octave stackOwner(
            WordBox box, List<Head> heads, double widestGap, List<MeasureRegion> measures, int height) {
        double radius = widestGap * .44;
        Head upper = null, lower = null;
        for (int i = PrintedFingeringDigits.firstHeadAt(heads, box.x() - radius);
                i < heads.size() && heads.get(i).x() <= box.x() + radius; i++) {
            var head = heads.get(i);
            double gap = head.gap();
            if (Math.abs(head.x() - box.x()) > gap * .44
                    || Math.abs(head.y() - box.y()) > gap * 9.6) continue;
            var rows = UnnumberedTripletInk.sourceRows(
                    measures.get(head.note().measureIndex()), measures, height);
            if (box.y() <= rows.first() || box.y() >= rows.last()) continue;
            if (lower != null) return null;
            if (upper == null) upper = head;
            else if (head.y() < upper.y()) {
                lower = upper;
                upper = head;
            } else lower = head;
        }
        if (upper == null || lower == null || !PrintedFingeringDigits.ordinaryAttack(upper) || !PrintedFingeringDigits.ordinaryAttack(lower))
            return null;
        var a = upper.note();
        var b = lower.note();
        double gap = upper.gap(), pitchSeparation = (lower.y() - upper.y()) / gap;
        if (a.measureIndex() != b.measureIndex() || a.staffIndex() != b.staffIndex()
                || a.staffCount() != b.staffCount() || a.staffStep() - b.staffStep() != 7
                || pitchSeparation < 2.85 || pitchSeparation > 3.8
                || Math.abs(upper.x() - lower.x()) > .24 * gap
                || Math.abs(upper.onset() - lower.onset()) > 1.0 / 96
                || a.stemDirection() == 0 || a.stemDirection() != b.stemDirection())
            return null;
        if (box.bottom() < upper.y()) return new Octave(upper, lower, Placement.ABOVE);
        if (box.top() > lower.y()) return new Octave(upper, lower, Placement.BELOW);
        return null;
    }

    private static List<RawNumeralComponents.Component> stackGlyphs(
            byte[] gray, int width, int height, WordBox box, Octave octave) {
        var head = octave.placement() == Placement.ABOVE ? octave.upper() : octave.lower();
        double gap = head.gap(), w = (box.right() - box.left()) / gap, h = (box.bottom() - box.top()) / gap;
        int l = (int) Math.round(box.left()), t = (int) Math.round(box.top());
        int r = (int) Math.round(box.right()) - 1, b = (int) Math.round(box.bottom()) - 1;
        if (w < 1 || w > 2.45 || h < 2.15 || h > 4 || l < 0 || t < 0
                || r >= width || b >= height || (r - l + 1L) * (b - t + 1) > 16_384) return null;
        var glyphs = stackComponents(gray, width, height, l, t, r, b, gap, 165);
        var verified = verifyStack(gray, width, height, box, octave, glyphs, l, t, r, b);
        if (verified != null || box.digit() != 31 || glyphs.isEmpty() || glyphs.size() > 2)
            return verified;

        // A gray fringe can close a lobe or fuse two otherwise independent digits.
        var dark = verifyStack(gray, width, height, box, octave,
                stackComponents(gray, width, height, l, t, r, b, gap, 125), l, t, r, b);
        if (dark == null) return null;
        var core = verifyStack(gray, width, height, box, octave,
                stackComponents(gray, width, height, l, t, r, b, gap, 135), l, t, r, b);
        if (!sameStack(dark, core)) return null;
        if (dark.stream().mapToInt(RawNumeralComponents.Component::size).sum()
                < glyphs.stream().mapToInt(RawNumeralComponents.Component::size).sum() * .75)
            return null;
        if (glyphs.size() == 2) return sameStack(glyphs, core) ? core : null;
        var joined = glyphs.get(0);
        var upper = core.get(0);
        var lower = core.get(core.size() - 1);
        if (joined.left <= l || joined.right >= r || joined.top <= t || joined.bottom >= b
                || upper.top - joined.top > 2 || joined.bottom - lower.bottom > 2
                || Math.min(upper.left, lower.left) - joined.left > 2
                || joined.right - Math.max(upper.right, lower.right) > 2) return null;
        for (int y = upper.bottom + 1; y < lower.top; y++) {
            int ink = 0;
            for (int x = joined.left; x <= joined.right; x++)
                if ((gray[y * width + x] & 255) <= 165) ink++;
            if (ink > 1) return null;
        }
        return core;
    }

    static List<RawNumeralComponents.Component> stackComponents(
            byte[] gray, int width, int height, int l, int t, int r, int b,
            double gap, int threshold) {
        return RawNumeralComponents.capture(
                        gray, width, height, l, t, r, b, threshold, () -> {}, () -> {})
                .components().stream()
                .filter(c -> c.size() >= 12 && c.bottom - c.top + 1 >= gap * .70)
                .sorted(Comparator.comparingInt(c -> c.top)).toList();
    }

    private static List<RawNumeralComponents.Component> verifyStack(
            byte[] gray, int width, int height, WordBox box, Octave octave,
            List<RawNumeralComponents.Component> glyphs, int l, int t, int r, int b) {
        var head = octave.placement() == Placement.ABOVE ? octave.upper() : octave.lower();
        double gap = head.gap();
        if (glyphs.size() != 2) return null;
        var upper = glyphs.get(0);
        var lower = glyphs.get(1);
        double separation = (lower.top - upper.bottom) / gap;
        if (separation < .10 || separation > .65
                || Math.abs(upper.left + upper.right - lower.left - lower.right) > .56 * gap)
            return null;
        boolean above = octave.placement() == Placement.ABOVE;
        double clearance = (above ? head.y() - lower.bottom : upper.top - head.y()) / gap;
        boolean towardStem = head.note().stemDirection() == (above ? 1 : -1);
        if (clearance < (towardStem ? 2.7 : 1.05) || clearance > 6.3
                || towardStem && head.note().tupletDivisor() != 1) return null;
        return stackDigit(gray, width, height, l, t, r, b, upper, gap, head.x(), box.digit() / 10)
                        && stackDigit(gray, width, height, l, t, r, b, lower, gap, head.x(), box.digit() % 10)
                ? glyphs : null;
    }

    static boolean stackDigit(
            byte[] gray, int width, int height, int l, int t, int r, int b,
            RawNumeralComponents.Component glyph, double gap, double x, int digit) {
        double h = (glyph.bottom - glyph.top + 1) / gap;
        if (glyph.left <= l || glyph.right >= r || glyph.top <= t || glyph.bottom >= b
                || h < .83 || h > 1.35 || Math.abs((glyph.left + glyph.right) * .5 - x) > .48 * gap)
            return false;
        if (digit == 1) return TripletRhythmDetector.fingerOne(gray, width, glyph);
        if (digit == 3) return TripletRhythmDetector.isIsolatedThree(glyph, width);
        var reading = JoinedDigitTemplates.inspect(
                gray, width, height, new BitSet(), glyph.left, glyph.top, glyph.right, glyph.bottom, () -> {});
        return reading != null && reading.digit() == digit;
    }

    private static boolean insideSystem(
            List<RawNumeralComponents.Component> glyphs, UnnumberedTripletInk.Rows rows) {
        return glyphs != null && glyphs.get(0).top > rows.first()
                && glyphs.get(glyphs.size() - 1).bottom < rows.last();
    }

    static boolean sameStack(
            List<RawNumeralComponents.Component> original, List<RawNumeralComponents.Component> normalized) {
        if (normalized == null) return false;
        for (int i = 0; i < original.size(); i++) {
            var a = original.get(i);
            var b = normalized.get(i);
            if (Math.abs(a.left - b.left) > 2 || Math.abs(a.top - b.top) > 2
                    || Math.abs(a.right - b.right) > 2 || Math.abs(a.bottom - b.bottom) > 2)
                return false;
        }
        return true;
    }
}
