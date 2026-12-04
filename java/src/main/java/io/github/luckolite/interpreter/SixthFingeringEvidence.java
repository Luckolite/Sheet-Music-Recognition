// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.PrintedFingeringDigits.Head;
import io.github.luckolite.interpreter.PrintedFingeringDigits.Mark;
import io.github.luckolite.interpreter.PrintedFingeringDigits.Placement;
import io.github.luckolite.interpreter.PrintedFingeringDigits.WordBox;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashSet;
import java.util.List;

/** Checks printed fingerings on sixths and detached fingerings over dyads. */
final class SixthFingeringEvidence {
    private SixthFingeringEvidence() {}

    private record SixthFinger(int left, int top, int right, int bottom) {}

    static void assignHighStraightDyadFingerings(byte[] raw, byte[] normalized, int width, int height,
            List<PlayingTechniqueDetector.Word> words, ScorePageInterpretation score, List<Head> heads,
            Mark[] marks, boolean[] ambiguous) {
        var hints = words.stream().filter(word -> switch (word.text()) {
            case "2", "3", "2 2" -> true;
            default -> false;
        }).toList();
        if (hints.isEmpty() || raw == null || normalized == null || raw.length != (long) width * height
                || normalized.length != raw.length) return;
        var indexed = new Head[score.notes().size()];
        for (var head : heads) indexed[head.index()] = head;
        var upper = new ArrayList<Head>();
        for (var beam : score.beamSource().resolve().groups()) {
            var group = beam.source();
            if (group.tupletMark() != null || !group.bridges().equals(List.of(3, 3, 3))
                    || !group.hooks().isEmpty() || beam.columns().stream().anyMatch(
                            column -> !column.usable() || column.owners().size() != 2)) continue;
            for (var column : beam.columns()) {
                var first = indexed[column.owners().get(0)];
                var second = indexed[column.owners().get(1)];
                if (first == null || second == null) continue;
                var high = first.y() < second.y() ? first : second;
                var low = high == first ? second : first;
                if (high.note().measureIndex() != low.note().measureIndex() || high.onset() != low.onset()
                        || high.note().staffStep() - low.note().staffStep() != 5
                        || high.note().stemDirection() != 1 || low.note().stemDirection() != 1
                        || Math.abs(high.x() - low.x()) > .22 * high.gap() || high.harmonic() || low.harmonic()) continue;
                if (ClosedMonophonicSixteenths.regularQuartetHead(high.note())
                        && ClosedMonophonicSixteenths.regularQuartetHead(low.note())) upper.add(high);
            }
        }
        for (var hint : hints) {
            var box = PrintedFingeringDigits.toPixels(hint, width, height);
            int digit = hint.text().charAt(0) - '0';
            int expected = hint.text().length() == 1 ? 1 : 2;
            var offers = new ArrayList<Head>();
            for (var head : upper) {
                double gap = head.gap(), rise = (head.y() - box.y()) / gap;
                if (gap < 10 || gap > 24 || rise < 3.6 || rise > 5.6 || box.bottom() > head.top() + .6 * gap
                        || head.x() < box.left() || head.x() > box.right()
                        || box.right() - box.left() > (expected == 1 ? 1.8 : 4.5) * gap) continue;
                var glyph = detachedOcrFinger(raw, width, height, box, head, digit);
                if (glyph != null && glyph.equals(detachedOcrFinger(normalized, width, height, box, head, digit)))
                    offers.add(head);
            }
            if (offers.size() != expected) continue;
            if (expected == 2) {
                var a = offers.get(0);
                var b = offers.get(1);
                if (a.note().measureIndex() != b.note().measureIndex()
                        || Math.abs(a.x() - b.x()) < a.gap() * 1.45
                        || Math.abs(a.x() - b.x()) > a.gap() * 2.65) continue;
            }
            for (var head : offers) {
                int owner = head.index();
                if (marks[owner] == null && !ambiguous[owner]) marks[owner] = new Mark(owner, digit, Placement.ABOVE);
            }
        }
    }

    private static SixthFinger detachedOcrFinger(byte[] ink, int width, int height, WordBox box,
            Head head, int digit) {
        double gap = head.gap();
        int left = Math.max((int) Math.floor(box.left()), (int) Math.round(head.x() - .95 * gap));
        int right = Math.min((int) Math.ceil(box.right()), (int) Math.round(head.x() + .95 * gap));
        int top = (int) Math.floor(box.top()), bottom = (int) Math.ceil(box.bottom());
        if (left < 0 || right >= width || top < 0 || bottom >= height || right <= left || bottom <= top
                || bottom - top > 2.75 * gap) return null;
        SixthFinger found = null;
        for (var glyph : RawNumeralComponents.capture(ink, width, height, left, top, right, bottom,
                165, () -> {}, () -> {}).components()) {
            int w = glyph.right - glyph.left + 1, h = glyph.bottom - glyph.top + 1;
            if (glyph.left <= left || glyph.right >= right || glyph.top <= top || glyph.bottom >= bottom
                    || w < .55 * gap || w > 1.15 * gap || h < .9 * gap || h > 1.35 * gap
                    || Math.abs((glyph.left + glyph.right) * .5 - head.x()) > .35 * gap) continue;
            var reading = JoinedDigitTemplates.inspect(ink, width, height, new BitSet(), glyph.left, glyph.top,
                    glyph.right, glyph.bottom, () -> {});
            if (reading == null || reading.scores()[digit] < .58f || reading.scores()[digit] != reading.best()
                    || reading.best() - reading.runner() < .035f) continue;
            if (found != null) return null;
            found = new SixthFinger(glyph.left, glyph.top, glyph.right, glyph.bottom);
        }
        return found;
    }

    static void assignDottedSixthFingerings(byte[] raw, byte[] normalized, int w, int h,
            ScorePageInterpretation score, List<Head> heads, Mark[] marks, boolean[] ambiguous) {
        if (raw == null || normalized == null || raw.length != (long) w * h
                || normalized.length != raw.length) return;
        var phraseStarts = new java.util.HashSet<ScoreSlurPages.Anchor>();
        for (var span : score.slurSource().spans())
            if (span.id().contains("-descending-portato-")) phraseStarts.add(span.start());
        var byIndex = new Head[score.notes().size()];
        for (var head : heads) byIndex[head.index()] = head;
        for (var beam : score.beamSource().resolve().groups()) {
            var group = beam.source();
            if (group.tupletMark() != null || !group.bridges().equals(List.of(3, 3, 3))
                    || !group.hooks().equals(List.of(
                            new ScoreBeamSource.Hook(1, 3, ScoreBeamSource.Direction.BACKWARD),
                            new ScoreBeamSource.Hook(3, 3, ScoreBeamSource.Direction.BACKWARD)))) continue;
            for (var slot : beam.columns()) {
                if (slot.ambiguous() || slot.owners().size() != 2) continue;
                var a = byIndex[slot.owners().get(0)];
                var b = byIndex[slot.owners().get(1)];
                if (a == null || b == null) continue;
                var high = a.y() < b.y() ? a : b;
                var low = high == a ? b : a;
                var barIndex = high.note().measureIndex();
                float gap = (float) high.gap() * 8 / 8.2f;
                if (barIndex != low.note().measureIndex() || high.onset() != low.onset()
                        || high.note().staffStep() - low.note().staffStep() != 5
                        || high.note().stemDirection() != -1 || low.note().stemDirection() != -1
                        || Math.abs(high.x() - low.x()) > .24f * gap || gap < 12 || gap > 24) continue;
                boolean phraseStart = score.slurSource().noteOrigins().get(low.index())
                        .filter(phraseStarts::contains).isPresent();
                if (!phraseStart) {
                    if (((high.note().articulations() | low.note().articulations()) & NoteArticulation.STACCATO) == 0)
                        offerSixthFinger(high, 3, Placement.ABOVE, raw, normalized, w, h,
                                high.y() - 2.56 * gap, high.y() - .70 * gap, gap, marks, ambiguous);
                    continue;
                }
                offerSixthFinger(high, 4, Placement.ABOVE, raw, normalized, w, h,
                        high.y() - 3.55 * gap, high.y() - 1.90 * gap, gap, marks, ambiguous);
                var bar = score.measures().get(barIndex);
                var staff = WrappedMeasureBoundaries.verifiedStaffPockets(raw, w, h, bar, true);
                var other = WrappedMeasureBoundaries.verifiedStaffPockets(normalized, w, h, bar, true);
                if (staff == null || other == null) continue;
                float rule = staff.at((float) low.x())[0];
                if (Math.abs(rule - other.at((float) low.x())[0]) > .12f * gap) continue;
                offerSixthFinger(low, 3, Placement.BELOW, raw, normalized, w, h,
                        rule + .27 * gap, rule + 1.89 * gap, gap, marks, ambiguous);
            }
        }
    }

    private static void offerSixthFinger(Head head, int digit, Placement placement,
            byte[] raw, byte[] normalized, int w, int h, double top, double bottom, float gap,
            Mark[] marks, boolean[] ambiguous) {
        int owner = head.index();
        var candidate = new Mark(owner, digit, placement);
        if (ambiguous[owner] || marks[owner] != null && !candidate.equals(marks[owner])) return;
        var detected = sixthFinger(raw, w, h, digit, head.x(), top, bottom, gap);
        if (detected != null && detected.equals(sixthFinger(normalized, w, h, digit, head.x(), top, bottom, gap)))
            marks[owner] = candidate;
    }

    private static SixthFinger sixthFinger(byte[] gray, int w, int h, int digit,
            double headX, double top, double bottom, float gap) {
        int l = (int) Math.round(headX - .83 * gap), r = (int) Math.round(headX + .83 * gap);
        int t = (int) Math.round(top), b = (int) Math.round(bottom);
        if (l < 0 || r >= w || t < 0 || b >= h) return null;
        var region = RawNumeralComponents.capture(gray, w, h, l, t, r, b, 155, () -> {}, () -> {});
        SixthFinger result = null;
        for (var main : region.components()) {
            if (main.bottom - main.top + 1 < .97 * gap || main.bottom - main.top + 1 > 1.36 * gap
                    || main.size() < gap * gap * .40) continue;
            int minX = main.left;
            int maxX = main.right;
            // A worn lower-left terminal can separate from the rest of a printed 3.
            if (digit == 3) {
                for (var serif : region.components()) {
                    if (serif == main || serif.size() < .034 * gap * gap || serif.size() > .12 * gap * gap
                            || serif.right >= (main.left + main.right) * .5
                            || serif.right < main.left - .22 * gap
                            || serif.top < main.top + .52 * gap || serif.bottom >= main.bottom) continue;
                    minX = Math.min(minX, serif.left);
                }
            }
            if (minX <= l || maxX >= r || main.top <= t || main.bottom >= b
                    || maxX - minX + 1 < .66 * gap || maxX - minX + 1 > 1.16 * gap
                    || Math.abs((minX + maxX) * .5 - headX) > .23 * gap) continue;
            var box = new SixthFinger(minX, main.top, maxX, main.bottom);
            var read = JoinedDigitTemplates.inspect(gray, w, h, new BitSet(), minX, main.top,
                    maxX, main.bottom, () -> {});
            if (read == null || (digit == 4 ? read.digit() != 4
                    : !isOpenFingeringThree(gray, w, box, read))) continue;
            if (result != null) return null;
            result = box;
        }
        return result;
    }

    private static boolean isOpenFingeringThree(byte[] gray, int w, SixthFinger box,
            JoinedDigitTemplates.Reading reading) {
        var scores = reading.scores();
        if (scores[3] < .63f || scores[3] - Math.max(Math.max(scores[0], scores[1]),
                Math.max(scores[2], scores[4])) < .044f) return false;
        int width = box.right - box.left + 1;
        int height = box.bottom - box.top + 1;
        boolean upperNotch = false;
        boolean lowerNotch = false;
        // Both mouths must open from the left onto a continuous right-side stroke.
        for (int y = height / 4; y <= height * 2 / 3; y++) {
            int start = (y + box.top) * w + box.left;
            int first = 0;
            while (first < width && (gray[start + first] & 255) >= 155) first++;
            int body = 0;
            for (int x = first; x < width; x++) if ((gray[start + x] & 255) < 155) body++;
            if (first < .43f * width || body < .27f * width) continue;
            if (y <= height * .43f) upperNotch = true;
            if (y >= height * .52f) lowerNotch = true;
        }
        return upperNotch && lowerNotch;
    }

    static void assignSlurredSixthFingeringStacks(byte[] gray, byte[] normalized, int width,
            int height, ScorePageInterpretation score, List<Head> heads, Mark[] marks, boolean[] ambiguous) {
        if (gray == null || normalized == null || gray.length != (long) width * height
                || normalized.length != gray.length) return;
        var phrased = new java.util.HashSet<ScoreSlurPages.Anchor>();
        for (var span : score.slurSource().spans())
            if (span.id().startsWith("printed-sixth-phrase:")) phrased.add(span.start());
        var measures = new HashSet<Integer>();
        var byIndex = new Head[score.notes().size()];
        for (var head : heads) {
            byIndex[head.index()] = head;
            if (score.slurSource().noteOrigins().get(head.index()).filter(phrased::contains).isPresent())
                measures.add(head.note().measureIndex());
        }
        if (measures.isEmpty()) return;
        for (var group : score.beamSource().resolve().groups()) {
            if (!group.source().bridges().equals(List.of(3, 3, 3)) || !group.source().hooks().isEmpty()
                    || group.source().tupletMark() != null) continue;
            for (var column : group.columns()) {
                if (column.ambiguous() || column.owners().size() != 2) continue;
                var a = byIndex[column.owners().get(0)];
                var b = byIndex[column.owners().get(1)];
                if (a == null || b == null) continue;
                var upper = a.y() < b.y() ? a : b;
                var lower = upper == a ? b : a;
                var note = upper.note();
                if (!measures.contains(note.measureIndex()) || note.measureIndex() != lower.note().measureIndex()
                        || note.staffStep() - lower.note().staffStep() != 5
                        || note.stemDirection() != -1 || lower.note().stemDirection() != -1
                        || ambiguous[upper.index()] || ambiguous[lower.index()]) continue;
                var high = new Mark(upper.index(), 4, Placement.ABOVE);
                var low = new Mark(lower.index(), 3, Placement.ABOVE);
                if (marks[upper.index()] != null && !high.equals(marks[upper.index()])
                        || marks[lower.index()] != null && !low.equals(marks[lower.index()])) continue;
                if (sixthStackInk(gray, width, height, upper) && sixthStackInk(normalized, width, height, upper)) {
                    marks[upper.index()] = high;
                    marks[lower.index()] = low;
                }
            }
        }
    }

    private static boolean sixthStackInk(byte[] plane, int width, int height, Head over) {
        double gap = over.gap() * 8 / 8.2;
        if (gap < 12 || gap > 24) return false;
        int left = (int) Math.round(over.x() - gap * .84), right = (int) Math.round(over.x() + gap * .84);
        int top = (int) Math.round(over.y() - gap * 4.37), bottom = (int) Math.round(over.y() - gap * .46);
        if (left < 0 || right >= width || top < 0 || bottom >= height) return false;
        var components = RawNumeralComponents.capture(plane, width, height, left, top, right, bottom,
                165, () -> {}, () -> {}).components().stream().filter(c -> c.left > left && c.right < right
                        && c.top > top && c.bottom < bottom && c.bottom - c.top + 1 >= gap * .58
                        && c.bottom - c.top + 1 <= gap * 1.37).toList();
        int readings = 0;
        for (var low : components) {
            var reading = JoinedDigitTemplates.inspect(plane, width, height, new BitSet(),
                    low.left, low.top, low.right, low.bottom, () -> {});
            if (!clearlyFingeringThree(reading) || over.y() - low.bottom < .54 * gap
                    || over.y() - low.bottom > 1.25 * gap) continue;
            for (int i = 0; i < components.size(); i++) {
                var high = components.get(i);
                if (sixthStackFour(plane, width, height, gap, low, high.left, high.top, high.right, high.bottom))
                    readings++;
                for (int j = i + 1; j < components.size(); j++) {
                    var other = components.get(j);
                    if (Math.min(high.bottom, other.bottom) - Math.max(high.top, other.top) < .30 * gap
                            || Math.abs(high.left - other.left) > .61 * gap) continue;
                    if (sixthStackFour(plane, width, height, gap, low,
                            Math.min(high.left, other.left), Math.min(high.top, other.top),
                            Math.max(high.right, other.right), Math.max(high.bottom, other.bottom))) readings++;
                }
            }
        }
        return readings == 1;
    }

    private static boolean clearlyFingeringThree(JoinedDigitTemplates.Reading reading) {
        if (reading == null) return false;
        var scores = reading.scores();
        return scores[3] >= .68f && scores[3] - Math.max(Math.max(scores[0], scores[1]),
                Math.max(scores[2], scores[4])) >= .09f;
    }

    private static boolean sixthStackFour(byte[] plane, int width, int height, double gap,
            RawNumeralComponents.Component low, int left, int top, int right, int bottom) {
        if (low.top - bottom < gap * .10 || low.top - bottom > gap * .81 || bottom - top + 1 < gap * .80
                || bottom - top + 1 > gap * 1.37 || right - left + 1 < gap * .61
                || right - left + 1 > gap * 1.18
                || Math.abs(left + right - low.left - low.right) > gap * .55) return false;
        var reading = JoinedDigitTemplates.inspect(plane, width, height, new BitSet(),
                left, top, right, bottom, () -> {});
        return reading != null && reading.digit() == 4;
    }
}
