// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.PrintedFingeringWordEvidence.WordDigit;
import io.github.luckolite.interpreter.PrintedFingeringWordEvidence.ObservedFingering;
import io.github.luckolite.interpreter.PrintedFingeringWordEvidence.RuledFingerInk;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/** Source ownership of printed fingering digits on pitched attacks. */
final class PrintedFingeringDigits {
    enum Placement {
        ABOVE,
        BELOW
    }

    record Mark(int noteIndex, int digit, Placement placement) {}

    record Head(
            int index, ScoreNoteEvent note, double x, double y, double onset, double top,
            double bottom, double gap, boolean harmonic) {}

    record WordBox(
            int digit, double left, double top, double right, double bottom, double x, double y) {}

    private PrintedFingeringDigits() {}

    static List<Mark> capture(
            byte[] gray, int width, int height, List<PlayingTechniqueDetector.Word> words,
            ScorePageInterpretation score, List<Map<String, Object>> events) {
        return capture(gray, gray, width, height, words, score, events);
    }

    static List<Mark> capture(
            byte[] gray, byte[] normalized, int width, int height,
            List<PlayingTechniqueDetector.Word> words, ScorePageInterpretation score,
            List<Map<String, Object>> events) {
        if (score.notes().size() != events.size()
                || words.isEmpty() && score.beamSource().groups().isEmpty()) return List.of();
        var heads = new ArrayList<Head>();
        double widestGap = 0;
        for (int index = 0; index < score.notes().size(); index++) {
            var note = score.notes().get(index);
            var region = score.measures().get(note.measureIndex());
            var event = events.get(index);
            double top = (double) region.top() * height, bottom = (double) region.bottom() * height;
            double gap = (bottom - top) / 8;
            if (gap <= 0) continue;
            heads.add(new Head(index, note, ((Number) event.get("x")).doubleValue(),
                    ((Number) event.get("y")).doubleValue(),
                    ((Number) event.get("startBeat")).doubleValue(), top, bottom, gap,
                    note.openStringTouch() != null || note.harmonicSemitones() != 0
                            || event.containsKey("harmonicTouchMidi")));
            widestGap = Math.max(widestGap, gap);
        }
        heads.sort(Comparator.comparingDouble(Head::x));
        var boxes = new ArrayList<WordBox>(words.size());
        for (var word : words) boxes.add(toPixels(word, width, height));
        boxes.sort(Comparator.comparingDouble(WordBox::x));
        Mark[] candidates = new Mark[score.notes().size()];
        boolean[] ambiguous = new boolean[candidates.length];
        for (var box : boxes) {
            if (box.digit() < 0 || box.digit() > 4) continue;
            var head = uniqueOffer(box, heads, widestGap);
            if (head == null || !isolated(box, head, heads, boxes)
                    || !retainsDigitInk(gray, width, height, box, head.gap())) continue;
            int index = head.index();
            if (candidates[index] != null) ambiguous[index] = true;
            candidates[index] = new Mark(index, box.digit(),
                    box.y() < head.y() ? Placement.ABOVE : Placement.BELOW);
        }
        if (!words.isEmpty()) {
            assignRuleCrossingTwos(gray, normalized, width, height, score, heads, widestGap, boxes, candidates);
            OctaveFingeringEvidence.assignStacks(gray, normalized, width, height, score, heads, widestGap, boxes, candidates);
            OctaveFingeringEvidence.assignUpstemOctaveTripletStacks(gray, normalized, width, height, score, heads, widestGap, boxes, candidates, ambiguous);
            ThirdFingeringEvidence.assignSlurredThirdFingers(gray, normalized, width, height, score, heads, boxes, candidates);
            ThirdFingeringEvidence.assignOppositeSides(gray, normalized, width, height, score, heads, boxes, candidates);
            TripletFingeringEvidence.assignTripletFingeringOnes(gray, normalized, width, height, score, boxes, candidates, ambiguous);
            assignStaffCrossedTripletThrees(gray, normalized, width, height, words, score, heads, candidates);
            assignHighTripletFingerings(gray, normalized, width, height, score, heads, boxes, candidates, ambiguous);
        }
        ThirdFingeringEvidence.assignBelowThirdStacks(gray, normalized, width, height, score, heads, candidates, ambiguous);
        OctaveFingeringEvidence.assignAttachedOctaveStacks(gray, normalized, width, height, score, heads, candidates, ambiguous);
        for (var stack : ClosedSixteenthDyads.captureUnderBeamOctaveFingerings(
                score, gray, normalized, width, height)) {
            if (ambiguous[stack.upper()] || ambiguous[stack.lower()]
                    || !OctaveFingeringEvidence.compatibleAttachedMark(candidates[stack.upper()], 3)
                    || !OctaveFingeringEvidence.compatibleAttachedMark(candidates[stack.lower()], 1)) continue;
            candidates[stack.upper()] = new Mark(stack.upper(), 3, Placement.BELOW);
            candidates[stack.lower()] = new Mark(stack.lower(), 1, Placement.BELOW);
        }
        for (var mark : ClosedSixteenthDyads.captureCrossCutOpeningFingerings(score, gray, normalized, width, height)) {
            if (!ambiguous[mark.noteIndex()] && (candidates[mark.noteIndex()] == null
                    || candidates[mark.noteIndex()].equals(mark))) candidates[mark.noteIndex()] = mark;
        }
        for (var mark : ClosedSixteenthDyads.captureOpposedSixthFingerings(score, gray, normalized, width, height)) {
            if (!ambiguous[mark.noteIndex()] && (candidates[mark.noteIndex()] == null
                    || candidates[mark.noteIndex()].equals(mark))) candidates[mark.noteIndex()] = mark;
        }
        SixthFingeringEvidence.assignSlurredSixthFingeringStacks(gray, normalized, width, height, score, heads, candidates, ambiguous);
        SixthFingeringEvidence.assignDottedSixthFingerings(gray, normalized, width, height, score, heads, candidates, ambiguous);
        TripletFingeringEvidence.assignStaffOverlaidTripletOnes(gray, normalized, width, height, score, heads, candidates, ambiguous);
        SixthFingeringEvidence.assignHighStraightDyadFingerings(gray, normalized, width, height, words, score, heads,
                candidates, ambiguous);
        for (var mark : FingeringAnnotationFilter.captureChordFingeringThrees(
                words, score, gray, normalized,
                width, height)) {
            if (candidates[mark.noteIndex()] == null && !ambiguous[mark.noteIndex()])
                candidates[mark.noteIndex()] = mark;
        }
        var marks = new ArrayList<Mark>();
        for (int i = 0; i < candidates.length; i++)
            if (candidates[i] != null && !ambiguous[i]) marks.add(candidates[i]);
        PrintedFingeringWordEvidence.includeWordSequences(marks, words, heads, gray, normalized, width, height);
        PrintedFingeringWordEvidence.includeStaffRuleFingerings(marks, heads, gray, normalized, width, height);
        var references = PrintedFingeringWordEvidence.observedFingeringSamples(words, heads, marks, gray, normalized, width, height);
        if (!references.isEmpty()) PrintedFingeringWordEvidence.includeStaffRuleFingerings(marks, heads, gray, normalized, width, height, references);
        PrintedFingeringWordEvidence.includeDetachedQuartetFingering(marks, heads, score, gray, normalized, width, height);
        PrintedFingeringWordEvidence.includeOpposedQuartetFingerings(marks, heads, gray, normalized, width, height);
        PrintedFingeringWordEvidence.includeHighLedgerQuartetFingerings(marks, heads, score, gray, normalized, width, height);
        TripletFingeringEvidence.includeTripletTerminalFingerings(marks, heads, words, score, gray, normalized, width, height);
        includeMixedBeamFingerings(marks, heads, score, gray, normalized, width, height);
        includeHighLedgerTripletRunFingerings(marks, heads, score, gray, normalized, width, height);
        includeDetachedUpperOnes(marks, heads, gray, normalized, width, height);
        includeDetachedOpenStringZeros(marks, heads, gray, normalized, width, height);
        includeDetachedBeamDigits(marks, heads, gray, normalized, width, height);
        includeDottedThirdFingerings(marks, heads, score, gray, normalized, width, height);
        marks.sort(Comparator.comparingInt(Mark::noteIndex).thenComparing(Mark::placement));
        return List.copyOf(marks);
    }

    /** Match terminal numerals against already owned examples on the same page. */
    static void includeDottedTripletTerminalDigits(List<Mark> marks, ScorePageInterpretation score,
            List<Map<String,Object>> events, byte[] raw, byte[] normalized, int width, int height) {
        if (marks.isEmpty() || score.notes().size() != events.size()) return;
        var heads = new ArrayList<Head>();
        for (int i = 0; i < score.notes().size(); i++) {
            var note = score.notes().get(i);
            var region = score.measures().get(note.measureIndex());
            var event = events.get(i);
            double top = (double) region.top() * height, bottom = (double) region.bottom() * height;
            heads.add(new Head(i, note, ((Number) event.get("x")).doubleValue(),
                    ((Number) event.get("y")).doubleValue(), ((Number) event.get("startBeat")).doubleValue(),
                    top, bottom, (bottom - top) / 8,
                    note.openStringTouch() != null || note.harmonicSemitones() != 0
                            || event.containsKey("harmonicTouchMidi")));
        }
        heads.sort(Comparator.comparingDouble(Head::x));
        includeDottedTripletTerminalDigits(marks, heads, score, raw, normalized, width, height);
    }

    private static void includeDottedTripletTerminalDigits(List<Mark> marks, List<Head> heads,
            ScorePageInterpretation score, byte[] raw, byte[] normalized, int width, int height) {
        if (marks.isEmpty() || raw == null || normalized == null
                || raw.length != (long) width * height || raw.length != normalized.length) return;
        var rows = new HashMap<Integer, List<Head>>();
        var indexed = new Head[score.notes().size()];
        for (var head : heads) {
            rows.computeIfAbsent(head.note().measureIndex(), ignored -> new ArrayList<>()).add(head);
            indexed[head.index()] = head;
        }
        var occupied = new HashSet<Integer>();
        for (var mark : marks) if (mark.placement() == Placement.BELOW) occupied.add(mark.noteIndex());
        List<TerminalDigitReference> references = null;
        for (var entry : rows.entrySet()) {
            int index = entry.getKey();
            var row = entry.getValue();
            if (row.size() != 12 || score.rests().stream().anyMatch(rest -> rest.measureIndex() == index))
                continue;
            boolean dotted = true;
            for (int i = 0; i < 12; i++) {
                var n = row.get(i).note();
                dotted &= n.kind() == ScoreNoteEvent.Kind.PITCHED && !row.get(i).harmonic()
                        && n.staffCount() == 1 && n.visualSize() == ScoreNoteEvent.VisualSize.FULL
                        && n.stemDirection() == -1 && n.tupletDivisor() == 3 && n.tupletNormalNotes() == 2
                        && n.augmentationDots() == (i % 3 == 0 ? 1 : 0)
                        && n.beamCount() == (i % 3 == 1 ? 2 : 1);
            }
            if (!dotted) continue;
            var bar = score.measures().get(index);
            var a = WrappedMeasureBoundaries.verifiedTripletStaff(raw, width, height, bar, true);
            var b = WrappedMeasureBoundaries.verifiedTripletStaff(normalized, width, height, bar, true);
            if (a == null || b == null) continue;
            if (references == null) references = terminalDigitReferences(marks, indexed, raw, normalized, width, height);
            for (int i = 2; i < 12; i += 3) {
                var head = row.get(i);
                if (occupied.contains(head.index())) continue;
                var original = terminalDigitShape(raw, width, height, head, a);
                var corrected = terminalDigitShape(normalized, width, height, head, b);
                int digit = matchTerminalDigit(original, references, index, false);
                if (digit > 0 && digit == matchTerminalDigit(corrected, references, index, true)) {
                    marks.add(new Mark(head.index(), digit, Placement.BELOW));
                    occupied.add(head.index());
                }
            }
        }
    }

    static int readClosedDottedPairDigit(ScorePageInterpretation score, int terminal,
            float aliasX, float aliasY, List<Mark> marks, byte[] raw, byte[] normalized,
            StaffPitchTrack originalTrack, StaffPitchTrack preparedTrack, int width, int height) {
        var owner = printedHead(score, terminal, width, height);
        var a = terminalDigitShape(raw, width, height, owner, originalTrack);
        var b = terminalDigitShape(normalized, width, height, owner, preparedTrack);
        if (a == null || b == null || (aliasX >= 0
                && (!a.crop().contains(aliasX, aliasY) || !b.crop().contains(aliasX, aliasY)))) return -1;
        var indexed = new Head[score.notes().size()];
        for (int i = 0; i < indexed.length; i++) indexed[i] = printedHead(score, i, width, height);
        var references = terminalDigitReferences(marks, indexed, raw, normalized, width, height);
        int measure = owner.note().measureIndex();
        int digit = matchTerminalDigit(a, references, measure, false);
        return digit > 0 && digit == matchTerminalDigit(b, references, measure, true) ? digit : -1;
    }

    private static Head printedHead(ScorePageInterpretation score, int index, int width, int height) {
        var note = score.notes().get(index);
        var bar = score.measures().get(note.measureIndex());
        float x = (bar.left() + (bar.right() - bar.left()) * note.positionInMeasure()) * width;
        double top = (double) bar.top() * height, bottom = (double) bar.bottom() * height;
        return new Head(index, note, x, note.pageY() * height, 0, top, bottom, (bottom - top) / 8,
                note.openStringTouch() != null || note.harmonicSemitones() != 0);
    }

    private record TerminalDigitReference(int digit, int measure, float[] raw, float[] normalized) {}
    private record TerminalDigitShape(float[] pixels, BitSet maskedRows, int literal, boolean narrow, TerminalDigitCrop crop) {}
    private record TerminalDigitCrop(int left, int top, int right, int bottom) {
        boolean contains(float x, float y) {
            return x >= left && x <= right && y >= top && y <= bottom;
        }

        float[] samples(byte[] ink, int width) {
            return MatchedDetachedThreeShape.vector(ink, width, left, top, right, bottom);
        }

        boolean provesThree(byte[] ink, int width, int height) {
            var mask = new BitSet();
            var fit = JoinedDigitTemplates.inspect(ink, width, height, mask, left, top, right, bottom, () -> {});
            return fit != null && (fit.digit() == 3
                    || FingeringThreeInk.proves(ink, width, mask, left, top, right, bottom, fit));
        }
    }

    private static boolean readsDetachedTwo(TerminalDigitCrop box, byte[] raster, int width, int height) {
        var read = JoinedDigitTemplates.inspect(raster, width, height, new BitSet(),
                box.left(), box.top(), box.right(), box.bottom(), () -> {});
        return read != null && read.digit() == 2 && read.best() >= .73f && read.best() - read.runner() >= .10f;
    }

    private static List<TerminalDigitReference> terminalDigitReferences(
            List<Mark> marks, Head[] indexed, byte[] raw, byte[] normalized, int width, int height) {
        var result = new ArrayList<TerminalDigitReference>();
        var occupied = new HashSet<Integer>();
        for (var mark : marks) {
            if (mark.placement() != Placement.BELOW || mark.digit() < 1 || mark.digit() > 4) continue;
            occupied.add(mark.noteIndex());
            var head = indexed[mark.noteIndex()];
            if (head == null) continue;
            var a = terminalDigitReference(raw, width, height, head);
            var b = terminalDigitReference(normalized, width, height, head);
            if (a != null && b != null)
                result.add(new TerminalDigitReference(mark.digit(), head.note().measureIndex(),
                        a.samples(raw, width), b.samples(normalized, width)));
        }
        // A clear detached two or optically open three can supply an independent reference.
        for (var head : indexed) {
            if (head == null || occupied.contains(head.index()) || head.harmonic()
                    || head.note().stemDirection() != -1 || head.note().beamCount() == 0
                    || head.y() > head.bottom() - 6.3 * head.gap()) continue;
            var a = terminalDigitReference(raw, width, height, head);
            var b = terminalDigitReference(normalized, width, height, head);
            if (a == null || !a.equals(b)) continue;
            int digit = a.provesThree(raw, width, height) && b.provesThree(normalized, width, height) ? 3 : 0;
            if (digit == 0 && head.note().beamCount() >= 2 && readsDetachedTwo(a, raw, width, height)
                    && readsDetachedTwo(b, normalized, width, height)) digit = 2;
            if (digit > 0) result.add(new TerminalDigitReference(digit, head.note().measureIndex(),
                    a.samples(raw, width), b.samples(normalized, width)));
        }
        return result;
    }

    private static TerminalDigitCrop terminalDigitReference(byte[] ink, int width, int height, Head head) {
        float gap = (float) ((head.bottom() - head.top()) / 8.2);
        if (gap < 10 || gap > 27) return null;
        float floor = (float) head.bottom() - 2.1f * gap;
        int left = (int) Math.round(head.x() - .84 * gap), right = (int) Math.round(head.x() + .84 * gap);
        int top = Math.round(floor + .20f * gap), bottom = Math.round(floor + 2.14f * gap);
        if (left < 0 || right >= width || top < 0 || bottom >= height) return null;
        var image = RawNumeralComponents.captureLongWindow(ink, width, height, left, top, right, bottom, 165);
        var candidates = image.components().stream().filter(c -> c.left > left && c.right < right
                && c.top > top && c.bottom < bottom
                && terminalDigitExtent(c.right - c.left + 1, c.bottom - c.top + 1, gap)).toList();
        if (candidates.size() != 1) return null;
        var glyph = candidates.get(0);
        return new TerminalDigitCrop(glyph.left, glyph.top, glyph.right, glyph.bottom);
    }

    private static TerminalDigitShape terminalDigitShape(
            byte[] ink, int width, int height, Head head, StaffPitchTrack track) {
        var staff = track.at((float) head.x());
        float floor = staff[0], gap = staff[1];
        if (gap < 10 || gap > 27 || head.y() > floor - 4 * gap) return null;
        var stem = PairedTremoloInk.stem(ink, width, height, head.x(), head.y(), gap, -1);
        if (stem == null) return null;
        int left = (int) Math.round(head.x() - .72 * gap), right = (int) Math.round(head.x() + .72 * gap);
        int top = Math.round(stem.endY() + .34f * gap);
        int bottom = Math.round(floor + 1.85f * gap), flank = Math.round(.55f * gap);
        if (left - flank < 0 || right + flank >= width || top < 0 || top >= bottom || bottom >= height)
            return null;
        var ruled = new BitSet();
        int[] columnInk = new int[right - left + 1];
        for (int y = top; y <= bottom; y++) {
            float line = (floor - y) / gap;
            if (line >= -.23f && line <= 4.23f && Math.abs(line - Math.round(line)) <= .23f) {
                int leftInk = 0, rightInk = 0;
                for (int k = 1; k <= flank; k++) {
                    if ((ink[y * width + left - k] & 255) < 205) leftInk++;
                    if ((ink[y * width + right + k] & 255) < 205) rightInk++;
                }
                if (Math.min(leftInk, rightInk) >= flank * .66f) {
                    ruled.set(y);
                    continue;
                }
            }
            for (int x = left; x <= right; x++) {
                if ((ink[y * width + x] & 255) >= 155) continue;
                columnInk[x - left]++;
            }
        }
        int l = left, r = right;
        while (l < right && columnInk[l - left] < 2) l++;
        while (r > left && columnInk[r - left] < 2) r--;
        if (l >= r) return null;
        int t = bottom, b = top;
        for (int y = top; y <= bottom; y++) {
            if (ruled.get(y)) continue;
            for (int x = l; x <= r; x++) {
                if ((ink[y * width + x] & 255) >= 155) continue;
                t = Math.min(t, y);
                b = Math.max(b, y);
                break;
            }
        }
        if (l <= left || r >= right || t <= top || b >= bottom || head.x() < l || head.x() > r
                || !terminalDigitExtent(r - l + 1, b - t + 1, gap)) return null;
        var mask = new BitSet(24);
        for (int y = 0; y < 24; y++)
            if (ruled.get(t + (int) ((y + .5f) * (b - t + 1) / 24))) mask.set(y);
        if (mask.cardinality() > 6) return null;
        var pixels = new BitSet();
        for (int y = ruled.nextSetBit(t); y >= 0 && y <= b; y = ruled.nextSetBit(y + 1))
            pixels.set(y * width + l, y * width + r + 1);
        var fit = JoinedDigitTemplates.inspect(ink, width, height, pixels, l, t, r, b, () -> {});
        int literal = fit != null && fit.digit() >= 1 && fit.digit() <= 4
                && fit.best() >= .68f && fit.best() - fit.runner() >= .10f ? fit.digit() : -1;
        return new TerminalDigitShape(MatchedDetachedThreeShape.vector(ink, width, l, t, r, b),
                mask, literal, r - l + 1 <= (b - t + 1) * .58f, new TerminalDigitCrop(l, t, r, b));
    }

    private static boolean terminalDigitExtent(int width, int height, float gap) {
        return width >= .52f * gap && width <= 1.15f * gap && height >= .89f * gap && height <= 1.65f * gap;
    }

    private static int matchTerminalDigit(TerminalDigitShape shape, List<TerminalDigitReference> references,
            int measure, boolean normalized) {
        if (shape == null) return -1;
        if (shape.literal() > 0) return shape.literal();
        var scores = new double[5];
        for (var reference : references) {
            if (reference.measure() == measure) continue;
            var sample = normalized ? reference.normalized() : reference.raw();
            double dot = 0, u = 0, v = 0;
            for (int i = 0; i < shape.pixels().length; i++) {
                if (shape.maskedRows().get(i / 16)) continue;
                double a = shape.pixels()[i], b = sample[i];
                dot += a * b;
                u += a * a;
                v += b * b;
            }
            scores[reference.digit()] = Math.max(scores[reference.digit()], dot / Math.sqrt(u * v));
        }
        int best = 0;
        double rival = 0;
        for (int i = 1; i <= 4; i++) {
            if (scores[i] > scores[best]) {
                rival = scores[best];
                best = i;
            } else rival = Math.max(rival, scores[i]);
        }
        if (best == 1 && shape.narrow() && !shape.maskedRows().isEmpty()
                && scores[1] >= .69 && scores[1] - rival >= .16) return 1;
        return scores[best] >= (shape.maskedRows().isEmpty() ? .84 : .75)
                && scores[best] - rival > .07 ? best : -1;
    }

    /** Close detached upper ones after a page establishes this engraving convention. */
    private static void includeDetachedUpperOnes(List<Mark> marks, List<Head> heads,
            byte[] raw, byte[] normalized, int width, int height) {
        if (raw == null || normalized == null || raw.length != (long) width * height
                || normalized.length != raw.length) return;
        var occupied = new HashMap<Integer, Integer>();
        for (var mark : marks)
            if (mark.placement() == Placement.ABOVE)
                occupied.put(mark.noteIndex(), mark.digit());
        var verifiedBars = new HashSet<Integer>();
        var additions = new ArrayList<Mark>();
        for (var head : heads) {
            var note = head.note();
            var known = occupied.get(head.index());
            if (known != null && known != 1 || head.harmonic() || note.stemDirection() != -1) continue;
            boolean regular = note.beamCount() >= 1 && note.beamCount() <= 2 && note.augmentationDots() == 0
                    && ClosedMonophonicSixteenths.regularBeamHead(note, note.beamCount());
            if (!regular && !isHighLedgerHalfNote(note)) continue;
            float gap = (float) (head.gap() * 8 / 8.2);
            if (gap < 10 || gap > 24) continue;
            var a = detachedUpperOne(raw, width, height, head, gap);
            if (a == null) continue;
            var b = raw == normalized ? a : detachedUpperOne(normalized, width, height, head, gap);
            if (b == null || !a.agrees(b) || !singleUpperOneOwner(heads, head, a, gap)) continue;
            if (known == null) additions.add(new Mark(head.index(), 1, Placement.ABOVE));
            else verifiedBars.add(note.measureIndex());
        }
        if (verifiedBars.size() >= 2) marks.addAll(additions);
    }

    private static boolean isHighLedgerHalfNote(ScoreNoteEvent note) {
        return note.kind() == ScoreNoteEvent.Kind.PITCHED && note.staffCount() == 1
                && note.staffIndex() == 0 && note.beamCount() == 0 && note.unbeamedDurationBeats() == 2
                && note.staffStep() >= 12 && note.augmentationDots() <= 1 && note.boundaryTies() == 0
                && note.visualSize() == ScoreNoteEvent.VisualSize.FULL && note.harmonicSemitones() == 0
                && note.openStringTouch() == null && !note.crossStaffBeam()
                && (note.articulations() & NoteOrnament.GRACE) == 0;
    }

    private static boolean singleUpperOneOwner(List<Head> heads, Head head, WordDigit digit, float gap) {
        for (int i = firstHeadAt(heads, digit.x() - .44f * gap);
                i < heads.size() && heads.get(i).x() <= digit.x() + .44f * gap; i++) {
            var rival = heads.get(i);
            double distance = (rival.y() - digit.bottom()) / gap;
            if (rival.index() != head.index() && distance >= .63 && distance <= 1.85) return false;
        }
        return true;
    }

    private static WordDigit detachedUpperOne(byte[] ink, int width, int height, Head head, float gap) {
        float x = (float) head.x(), y = (float) head.y();
        int left = Math.round(x - .77f * gap), right = Math.round(x + .77f * gap);
        int top = Math.round(y - 2.75f * gap), bottom = Math.round(y - .62f * gap);
        if (left < 0 || right >= width || top < 0 || bottom >= height) return null;
        WordDigit result = null;
        var inkParts = RawNumeralComponents.capture(ink, width, height, left, top, right, bottom,
                165, () -> {}, () -> {});
        for (var glyph : inkParts.components()) {
            int w = glyph.right - glyph.left + 1, h = glyph.bottom - glyph.top + 1;
            float centered = (glyph.left + glyph.right) * .5f;
            float separation = (y - glyph.bottom) / gap;
            if (glyph.left <= left || glyph.right >= right || glyph.top <= top || glyph.bottom >= bottom
                    || h < .85f * gap || h > 1.42f * gap || w < .38f * gap || w > .78f * gap
                    || Math.abs(centered - x) > .31f * gap || separation < .78f || separation > 1.63f
                    || !UnnumberedTripletInk.isUnambiguousOne(ink, width, glyph)) continue;
            if (result != null) return null;
            result = new WordDigit(glyph.left, glyph.top, glyph.right, glyph.bottom);
        }
        if (result == null) return null;
        var budget = new PrintedBeamShafts.Budget(60_000);
        var shafts = PrintedBeamShafts.at(ink, width, height, x, y, gap, budget);
        return !budget.refused() && shafts.size() == 1 && shafts.get(0).direction() == 1 ? result : null;
    }

    private record DetachedFinger(Head head, Placement placement, FingerMask raw, FingerMask normalized) {}
    private record DetachedFingerReference(DetachedFinger glyph, int digit) {}

    /** Match isolated digits on beamed notes against established fingerings on two other measures. */
    private static void includeDetachedBeamDigits(List<Mark> marks, List<Head> heads,
            byte[] raw, byte[] normalized, int width, int height) {
        if (raw == null || normalized == null || raw.length != (long) width * height
                || normalized.length != raw.length) return;
        var occupied = new HashMap<Integer, Mark>();
        var lower = new HashMap<Integer, Mark>();
        for (var mark : marks)
            (mark.placement() == Placement.ABOVE ? occupied : lower).put(mark.noteIndex(), mark);
        var references = new ArrayList<DetachedFingerReference>();
        var offers = new ArrayList<DetachedFinger>();
        for (var head : heads) {
            var note = head.note();
            if (head.harmonic() || note.beamCount() < 1 || note.beamCount() > 2 || note.augmentationDots() != 0
                    || !ClosedMonophonicSixteenths.regularBeamHead(note, note.beamCount())) continue;
            float gap = (float) (head.gap() * 8 / 8.2);
            if (gap < 10 || gap > 24) continue;
            if (note.stemDirection() == -1) {
                var a = detachedDigitBox(raw, width, height, head, gap);
                if (a != null) {
                    var b = raw == normalized ? a : detachedDigitBox(normalized, width, height, head, gap);
                    if (b != null && singleUpperOneOwner(heads, head, a, gap))
                        collectDetachedFinger(head, Placement.ABOVE, a, b, raw, normalized, width,
                                occupied.get(head.index()), references, offers);
                }
            }
            if (note.staffStep() < -2 || note.staffStep() > 9) continue;
            var side = note.stemDirection() == 1 ? Placement.ABOVE : Placement.BELOW;
            var a = beyondBeamDigitBox(raw, width, height, head, gap);
            if (a == null || !singleBeamDigitOwner(heads, head, a, gap)) continue;
            var b = raw == normalized ? a : beyondBeamDigitBox(normalized, width, height, head, gap);
            if (b != null)
                collectDetachedFinger(head, side, a, b, raw, normalized, width,
                        (side == Placement.ABOVE ? occupied : lower).get(head.index()), references, offers);
        }
        for (var offer : offers) {
            int digit = matchDetachedFinger(offer, references);
            if (digit != 0 && (digit != 1 || offer.placement() == Placement.BELOW
                    || offer.head().note().stemDirection() == 1))
                marks.add(new Mark(offer.head().index(), digit, offer.placement()));
        }
        includeStaffCrossedDigits(marks, heads, raw, normalized, width, height, references);
    }

    private static void collectDetachedFinger(Head head, Placement side, WordDigit a, WordDigit b,
            byte[] raw, byte[] normalized, int width, Mark known,
            List<DetachedFingerReference> references, List<DetachedFinger> offers) {
        if (!a.agrees(b)) return;
        var first = sampleFingerMask(raw, width, a.left(), a.top(), a.right(), a.bottom());
        var second = raw == normalized ? first
                : sampleFingerMask(normalized, width, b.left(), b.top(), b.right(), b.bottom());
        if (first == null || second == null) return;
        var glyph = new DetachedFinger(head, side, first, second);
        if (known == null) offers.add(glyph);
        else references.add(new DetachedFingerReference(glyph, known.digit()));
    }

    private static int matchDetachedFinger(DetachedFinger offer, List<DetachedFingerReference> references) {
        var scores = new float[5];
        var corroborating = new boolean[5];
        var referenceBars = new int[] {-1, -1, -1, -1, -1};
        int measure = offer.head().note().measureIndex();
        for (var reference : references) {
            var glyph = reference.glyph();
            int bar = glyph.head().note().measureIndex();
            int digit = reference.digit();
            if (bar == measure || digit < 1 || digit > 4) continue;
            float score = Math.min(fingerSimilarity(offer.raw(), glyph.raw()),
                    fingerSimilarity(offer.normalized(), glyph.normalized()));
            scores[digit] = Math.max(scores[digit], score);
            if (score < .79f) continue;
            if (referenceBars[digit] >= 0 && referenceBars[digit] != bar) corroborating[digit] = true;
            referenceBars[digit] = bar;
        }
        int best = 1;
        float rival = 0;
        for (int digit = 2; digit <= 4; digit++) {
            if (scores[digit] > scores[best]) {
                rival = scores[best];
                best = digit;
            } else rival = Math.max(rival, scores[digit]);
        }
        return corroborating[best] && scores[best] - rival >= .10f ? best : 0;
    }

    private static boolean singleBeamDigitOwner(List<Head> heads, Head head, WordDigit glyph, float gap) {
        for (int i = firstHeadAt(heads, glyph.x() - .48f * gap);
                i < heads.size() && heads.get(i).x() <= glyph.x() + .48f * gap; i++) {
            var rival = heads.get(i);
            if (rival.index() != head.index() && Math.abs(rival.y() - head.y()) < 2 * gap) return false;
        }
        return true;
    }

    private record DottedPairDigit(int owner, int digit, boolean clear, WordDigit box,
            FingerMask raw, FingerMask normalized) {}

    static void includeClosedDottedPairBeamDigits(List<Mark> marks, java.util.Set<Integer> occupied,
            ScorePageInterpretation score, List<Integer> owners,
            byte[] raw, byte[] normalized, int width, int height) {
        var candidates = new ArrayList<DottedPairDigit>();
        for (int owner : owners) {
            var head = printedHead(score, owner, width, height);
            if (head.note().stemDirection() != -1) continue;
            float gap = (float) (head.gap() * 8 / 8.2);
            var a = beyondBeamDigitBox(raw, width, height, head, gap);
            if (a == null) continue;
            var b = beyondBeamDigitBox(normalized, width, height, head, gap);
            if (b == null || !a.agrees(b)) continue;
            var first = JoinedDigitTemplates.inspect(raw, width, height, new BitSet(),
                    a.left(), a.top(), a.right(), a.bottom(), () -> {});
            var second = JoinedDigitTemplates.inspect(normalized, width, height, new BitSet(),
                    b.left(), b.top(), b.right(), b.bottom(), () -> {});
            if (first == null || second == null || first.digit() != second.digit()
                    || first.digit() < 1 || first.digit() > 4
                    || Math.min(first.best(), second.best()) < .62f
                    || Math.min(first.best() - first.runner(), second.best() - second.runner()) < .05f) continue;
            boolean clear = Math.min(first.best(), second.best()) >= .70f
                    && Math.min(first.best() - first.runner(), second.best() - second.runner()) >= .10f;
            var sample = sampleFingerMask(raw, width, a.left(), a.top(), a.right(), a.bottom());
            var other = sampleFingerMask(normalized, width, b.left(), b.top(), b.right(), b.bottom());
            if (sample != null && other != null)
                candidates.add(new DottedPairDigit(owner, first.digit(), clear, a, sample, other));
        }
        var clear = candidates.stream().filter(DottedPairDigit::clear).toList();
        if (clear.size() < 2) return;
        for (var candidate : candidates) {
            if (occupied.contains(candidate.owner())) continue;
            if (!candidate.clear() && clear.stream().noneMatch(reference ->
                    reference.digit() == candidate.digit()
                            && Math.abs(reference.box().bottom() - candidate.box().bottom())
                                    <= candidate.box().bottom() - candidate.box().top()
                            && fingerSimilarity(reference.raw(), candidate.raw()) >= .86f
                            && fingerSimilarity(reference.normalized(), candidate.normalized()) >= .86f)) continue;
            marks.add(new Mark(candidate.owner(), candidate.digit(), Placement.BELOW));
            occupied.add(candidate.owner());
        }
    }

    private record StaffDigit(WordDigit box, FingerMask mask, int literal) {}
    private record StaffDigitPair(StaffDigit original, StaffDigit prepared) {}
    private record StaffDigitReference(int digit, int measure, StaffDigitPair glyph) {}

    /** Recover a row of individually owned glyphs using already read reference digits on this page. */
    /** Read sparse lower fingering rows from complete, source-owned dotted beam groups. */
    static void includeBeamedFloorFingerings(List<Mark> marks, ScorePageInterpretation score,
            ScoreMeterMap meter, byte[] raw, byte[] normalized, int width, int height) {
        var beams = score.beamSource();
        var notes = score.notes();
        if (raw == null || normalized == null || raw.length != (long) width * height
                || normalized.length != raw.length || beams.noteOrigins().size() != notes.size()) return;
        var claimed = new HashSet<ScoreBeamSource.Anchor>();
        var quartetEnds = new HashSet<ScoreBeamSource.Anchor>();
        for (var group : beams.groups()) {
            for (var column : group.columns())
                if (column.members().size() == 1) claimed.add(column.members().get(0));
            if (group.columns().size() == 4 && group.bridges().equals(List.of(3, 3, 3))
                    && group.hooks().size() == 2 && group.columns().get(3).members().size() == 1)
                quartetEnds.add(group.columns().get(3).members().get(0));
        }
        var rows = new ArrayList<List<Integer>>(score.measures().size());
        for (var ignored : score.measures()) rows.add(new ArrayList<>());
        for (int i = 0; i < notes.size(); i++) rows.get(notes.get(i).measureIndex()).add(i);
        var occupied = new HashSet<Integer>();
        var references = new ArrayList<StaffDigitReference>();
        var crossingReferences = new ArrayList<DetachedFingerReference>();
        for (var mark : marks) {
            if (mark.placement() != Placement.BELOW) continue;
            int owner = mark.noteIndex();
            occupied.add(owner);
            if (mark.digit() < 1 || mark.digit() > 4) continue;
            var glyph = staffDigitPair(score, owner, raw, normalized, width, height);
            if (glyph == null) continue;
            var head = printedHead(score, owner, width, height);
            references.add(new StaffDigitReference(mark.digit(), head.note().measureIndex(), glyph));
            crossingReferences.add(new DetachedFingerReference(
                    new DetachedFinger(head, Placement.BELOW, glyph.original().mask(), glyph.prepared().mask()),
                    mark.digit()));
        }
        for (int m = 0; m < rows.size(); m++) {
            final int measure = m;
            var row = rows.get(m);
            if (meter.beatsInMeasure(m) != 4 || row.size() < 8 || row.size() > 16
                    || score.rests().stream().anyMatch(r -> r.measureIndex() == measure)
                    || score.measures().get(m).cadenceQuarterBeats() != 0
                    || row.stream().anyMatch(i -> {
                        var n = notes.get(i);
                        return n.stemDirection() != -1 || n.staffCount() != 1 || n.staffIndex() != 0
                                || n.tiedFromPrevious() || n.boundaryTies() != 0
                                || n.leadingRestBeats() != 0 || n.followingRestBeats() != 0
                                || (n.beamCount() == 0
                                        ? i != row.get(row.size() - 1) || !ClosedMonophonicSixteenths.cadenceHalf(n)
                                        : !ClosedMonophonicSixteenths.regularBeamHead(n, n.beamCount())
                                                || beams.noteOrigins().get(i).filter(claimed::contains).isEmpty());
                    })
                    || row.stream().map(notes::get).filter(n -> n.beamCount() >= 2 && n.augmentationDots() == 1)
                            .count() < 4
                    || Math.abs(row.stream().mapToDouble(i -> ScoreNoteTiming.writtenDurationBeats(notes.get(i))).sum()
                            - 4) > .001) continue;
            var localReferences = references.stream().filter(r -> r.measure() != measure).toList();
            var additions = new ArrayList<Mark>();
            var distinct = new HashSet<Integer>();
            var quartetAdditions = new ArrayList<Mark>();
            for (int owner : row) {
                if (occupied.contains(owner) || notes.get(owner).beamCount() == 0) continue;
                boolean quartetEnd = beams.noteOrigins().get(owner).filter(quartetEnds::contains).isPresent();
                var head = printedHead(score, owner, width, height);
                var glyph = staffDigitPair(score, owner, raw, normalized, width, height);
                int digit = glyph == null ? -1 : matchStaffDigit(glyph, localReferences);
                if (digit <= 0) {
                    var a = downstemFloorCrossing(raw, width, height, head, false);
                    var b = a == null || raw == normalized ? a : downstemFloorCrossing(normalized, width, height, head, false);
                    if (b != null && a.box().agrees(b.box()) && Math.abs(a.firstRuleRow()-b.firstRuleRow()) <= 1
                            && Math.abs(a.lastRuleRow()-b.lastRuleRow()) <= 1)
                        digit = matchStaffCrossedDigit(raw, normalized, width, head, a, b, crossingReferences);
                }
                if (digit > 0) {
                    var mark = new Mark(owner, digit, Placement.BELOW);
                    additions.add(mark);
                    distinct.add(digit);
                    if (quartetEnd) quartetAdditions.add(mark);
                } else if (quartetEnd) {
                    var a = downstemFloorCrossing(raw, width, height, head, true);
                    var b = a == null || raw == normalized ? a : downstemFloorCrossing(normalized, width, height, head, true);
                    if (b != null && a.box().agrees(b.box()) && Math.abs(a.firstRuleRow() - b.firstRuleRow()) <= 1
                            && Math.abs(a.lastRuleRow() - b.lastRuleRow()) <= 1) {
                        digit = matchStaffCrossedDigit(raw, normalized, width, head, a, b, crossingReferences, .095f);
                        if (digit > 0) quartetAdditions.add(new Mark(owner, digit, Placement.BELOW));
                    }
                }
            }
            // A tighter crop beside the terminal shaft may clip the digit. Require a repeated
            // reading on two separate groups and a third mark that was retained independently.
            if (quartetAdditions.size() >= 2) {
                int repeatedDigit = quartetAdditions.get(0).digit();
                boolean repeated = quartetAdditions.stream().allMatch(mark -> mark.digit() == repeatedDigit)
                        && marks.stream().anyMatch(mark -> mark.placement() == Placement.BELOW
                                && notes.get(mark.noteIndex()).measureIndex() == measure
                                && mark.digit() == repeatedDigit
                                && beams.noteOrigins().get(mark.noteIndex()).filter(quartetEnds::contains).isPresent());
                if (repeated) {
                    for (var mark : quartetAdditions) if (!additions.contains(mark)) additions.add(mark);
                    marks.addAll(additions);
                    continue;
                }
            }
            if (distinct.size() >= 2) marks.addAll(additions);
        }
    }

    private static Crossing downstemFloorCrossing(byte[] ink, int width, int height, Head head, boolean afterBeam) {
        float x = (float) head.x(), y = (float) head.y();
        float gap = (float) (head.bottom() - head.top()) / 8.2f;
        var rules = ClosedDottedSixteenths.localDottedPairStaff(
                ink, width, height, x, y + head.note().staffStep() * gap * .5f, gap);
        if (rules == null) return null;
        float floor = rules[0];
        var budget = new PrintedBeamShafts.Budget(50_000);
        var shafts = PrintedBeamShafts.at(ink, width, height, x, y, gap, budget);
        if (budget.refused() || shafts.size() != 1 || shafts.get(0).direction() != 1) return null;
        var shaft = shafts.get(0);
        if (!afterBeam && floor - shaft.endY() < .77f * gap) return null;
        boolean alongsideShaft = afterBeam && floor - shaft.endY() < .65f * gap;
        int left = alongsideShaft ? shaft.right() + 2 : Math.round(x - (afterBeam ? .80f : .66f) * gap);
        int right = Math.round(x + (afterBeam ? .88f : .66f) * gap);
        int flank = Math.round(.50f * gap);
        int top = Math.round(floor - (afterBeam ? .65f : .54f) * gap);
        if (!alongsideShaft) top = Math.max(top, shaft.endY() + Math.round(.24f * gap));
        int bottom = Math.round(floor + 1.46f * gap);
        if (left - flank < 2 || right + flank >= width - 2 || top < 2 || bottom >= height - 2) return null;
        int first = -1, last = -1;
        for (int row = Math.round(floor - .22f * gap); row <= Math.round(floor + .22f * gap); row++) {
            if (!isFingeringRuleRow(ink, width, row, left, right, flank)) continue;
            if (last >= 0 && row != last + 1) return null;
            if (first < 0) first = row;
            last = row;
        }
        if (first < 0 || last - first + 1 < 2 || last - first + 1 > .26f * gap) return null;
        if (hasRuleShoulder(ink, width, first - 1, left, right)) first--;
        if (hasRuleShoulder(ink, width, last + 1, left, right)) last++;
        int l = right, r = left, t = bottom, b = top, above = 0, below = 0;
        for (int row = top; row <= bottom; row++) {
            if (row >= first && row <= last) continue;
            for (int col = left; col <= right; col++) {
                if ((ink[row * width + col] & 255) > 165) continue;
                l = Math.min(l, col); r = Math.max(r, col);
                t = Math.min(t, row); b = Math.max(b, row);
                if (row < first) above++; else below++;
            }
        }
        if ((!alongsideShaft && l <= left) || r >= right || t <= top || b >= bottom || above < .065f * gap * gap
                || below < .25f * gap * gap || r - l + 1 < .52f * gap || b - t + 1 < 1.0f * gap
                || Math.abs((l+r)*.5f - x) > (afterBeam ? .58f : .34f) * gap) return null;
        return new Crossing(new WordDigit(l, t, r, b), first, last);
    }


    static void includeProvedStaffDigitRow(List<Mark> marks, ScorePageInterpretation score,
            List<Integer> owners, Map<Integer, Integer> known, byte[] raw, byte[] normalized, int width, int height) {
        var glyphs = new ArrayList<StaffDigitPair>();
        for (int owner : owners) {
            var glyph = staffDigitPair(score, owner, raw, normalized, width, height);
            if (glyph == null) return;
            glyphs.add(glyph);
        }
        int measure = score.notes().get(owners.get(0)).measureIndex();
        var references = new ArrayList<StaffDigitReference>();
        for (var entry : known.entrySet()) {
            int bar = score.notes().get(entry.getKey()).measureIndex(), digit = entry.getValue();
            if (bar == measure || digit < 1 || digit > 4) continue;
            var glyph = staffDigitPair(score, entry.getKey(), raw, normalized, width, height);
            if (glyph != null) references.add(new StaffDigitReference(digit, bar, glyph));
        }
        var additions = new ArrayList<Mark>();
        for (int i = 0; i < glyphs.size(); i++) {
            int owner = owners.get(i);
            int digit = matchStaffDigit(glyphs.get(i), references);
            if (digit < 1 || known.containsKey(owner) && known.get(owner) != digit) return;
            if (!known.containsKey(owner)) additions.add(new Mark(owner, digit, Placement.BELOW));
        }
        marks.addAll(additions);
    }

    private static int matchStaffDigit(StaffDigitPair glyph, List<StaffDigitReference> references) {
        var scores = new float[5];
        var firstBar = new int[] {-1, -1, -1, -1, -1};
        var corroborated = new boolean[5];
        for (var ref : references) {
            int digit = ref.digit();
            float agreement = Math.min(fingerSimilarity(glyph.original().mask(), ref.glyph().original().mask()),
                    fingerSimilarity(glyph.prepared().mask(), ref.glyph().prepared().mask()));
            scores[digit] = Math.max(scores[digit], agreement);
            if (agreement >= .76f) {
                if (firstBar[digit] >= 0 && firstBar[digit] != ref.measure()) corroborated[digit] = true;
                else firstBar[digit] = ref.measure();
            }
        }
        int best = 1;
        for (int i = 2; i <= 4; i++) if (scores[i] > scores[best]) best = i;
        float rival = 0;
        for (int i = 1; i <= 4; i++) if (i != best) rival = Math.max(rival, scores[i]);
        if (corroborated[best] && scores[best] >= .79f && scores[best] - rival >= .095f) return best;
        return glyph.original().literal() == best && glyph.prepared().literal() == best
                && scores[best] >= .84f && scores[best] - rival >= .14f ? best : -1;
    }

    private static StaffDigitPair staffDigitPair(ScorePageInterpretation score, int owner,
            byte[] raw, byte[] normalized, int width, int height) {
        var head = printedHead(score, owner, width, height);
        if (head.harmonic() || head.note().kind() != ScoreNoteEvent.Kind.PITCHED
                || head.note().staffCount() != 1) return null;
        var a = staffDigit(raw, width, height, head);
        if (a == null) return null;
        var b = raw == normalized ? a : staffDigit(normalized, width, height, head);
        return b == null || !a.box().agrees(b.box()) ? null : new StaffDigitPair(a, b);
    }

    /** Remove only long dark rows witnessed on both sides of a digit at the expected staff floor. */
    private static StaffDigit staffDigit(byte[] image, int width, int height, Head head) {
        float gap = (float) (head.bottom() - head.top()) / 8.2f;
        if (gap < 12 || gap > 24) return null;
        float floor = (float) head.bottom() - 2.1f * gap;
        int left = (int) Math.round(head.x() - .90f * gap), right = (int) Math.round(head.x() + .90f * gap);
        int top = Math.round(floor - .40f * gap), bottom = Math.round(floor + 2.57f * gap);
        int pad = Math.round(.5f * gap), stride = right - left + 1, rows = bottom - top + 1;
        if (left - pad < 0 || right + pad >= width || top < 0 || bottom >= height) return null;
        var patch = new byte[stride * rows];
        for (int y = top; y <= bottom; y++) {
            int dest = (y - top) * stride;
            int support = 0;
            if (y <= Math.round(floor + .46f * gap))
                for (int x = left - pad; x <= right + pad; x++)
                    if ((image[y * width + x] & 255) <= 165) support++;
            if (support >= .92f * (stride + 2 * pad))
                java.util.Arrays.fill(patch, dest, dest + stride, (byte) 255);
            else System.arraycopy(image, y * width + left, patch, dest, stride);
        }
        var graph = RawNumeralComponents.capture(patch, stride, rows, 0, 0, stride - 1, rows - 1,
                166, () -> {}, () -> {});
        StaffDigit found = null;
        for (var glyph : graph.components()) {
            int w = glyph.right - glyph.left + 1, h = glyph.bottom - glyph.top + 1;
            if (glyph.left <= 0 || glyph.right >= stride - 1 || glyph.top <= 0 || glyph.bottom >= rows - 1
                    || w < .48f * gap || w > 1.20f * gap || h < .83f * gap || h > 1.72f * gap
                    || Math.abs(left + (glyph.left + glyph.right) * .5f - head.x()) > .46f * gap) continue;
            if (found != null) return null;
            var mask = sampleFingerMask(patch, stride, glyph.left, glyph.top, glyph.right, glyph.bottom);
            if (mask == null) continue;
            var fit = JoinedDigitTemplates.inspect(patch, stride, rows, new BitSet(),
                    glyph.left, glyph.top, glyph.right, glyph.bottom, () -> {});
            int literal = fit != null && fit.best() >= .70f && fit.best() - fit.runner() >= .10f ? fit.digit() : -1;
            found = new StaffDigit(new WordDigit(left + glyph.left, top + glyph.top,
                    left + glyph.right, top + glyph.bottom), mask, literal);
        }
        return found;
    }

    /** The two planes can certify an open detached 3 below a staff-crowded beam. */
    static void includeClosedPairStaffThrees(List<Mark> marks, java.util.Set<Integer> occupied,
            ScorePageInterpretation score, List<Integer> owners, byte[] raw, byte[] normalized,
            int width, int height, float[] originalRules, float[] preparedRules) {
        for (int owner : owners) {
            if (occupied.contains(owner)) continue;
            var head = printedHead(score, owner, width, height);
            var a = staffThree(raw, width, height, head, originalRules);
            if (a == null) continue;
            var b = staffThree(normalized, width, height, head, preparedRules);
            if (b == null || !a.agrees(b)) continue;
            marks.add(new Mark(owner, 3, Placement.BELOW));
            occupied.add(owner);
        }
    }

    private static WordDigit staffThree(byte[] ink, int width, int height, Head head, float[] rules) {
        float floor = rules[0], gap = rules[1];
        if (gap < 12 || gap > 24 || head.y() > floor - 3.8f * gap) return null;
        int left = (int) Math.round(head.x() - .9f * gap), right = (int) Math.round(head.x() + .9f * gap);
        int top = Math.round(floor + .06f * gap), bottom = Math.round(floor + 2.57f * gap);
        if (left < 0 || right >= width || top < 0 || bottom >= height) return null;
        var boxes = PrintedFingeringWordEvidence.wordDigits(ink, width, height, left, top, right, bottom);
        if (boxes.size() != 1) return null;
        var box = boxes.get(0);
        if (Math.abs(box.x() - head.x()) > .38f * gap
                || !terminalDigitExtent(box.right() - box.left() + 1, box.bottom() - box.top() + 1, gap)) return null;
        var mask = new BitSet();
        var fit = JoinedDigitTemplates.inspect(ink, width, height, mask,
                box.left(), box.top(), box.right(), box.bottom(), () -> {});
        return fit != null && FingeringThreeInk.proves(
                ink, width, mask, box.left(), box.top(), box.right(), box.bottom(), fit) ? box : null;
    }

    private static WordDigit beyondBeamDigitBox(byte[] ink, int width, int height, Head head, float gap) {
        float x = (float) head.x(), y = (float) head.y();
        var budget = new PrintedBeamShafts.Budget(60_000);
        var shafts = PrintedBeamShafts.at(ink, width, height, x, y, gap, budget);
        int side = -head.note().stemDirection();
        if (budget.refused() || shafts.size() != 1 || shafts.get(0).direction() != side) return null;
        var shaft = shafts.get(0);
        int tip = shaft.endY();
        if (!PrintedFingeringWordEvidence.hasHorizontalBeamAtTip(ink, width, height, (shaft.left() + shaft.right()) / 2, tip, gap)) return null;
        int left = Math.round(x - .90f * gap), right = Math.round(x + .90f * gap);
        int top = Math.round(tip + (side < 0 ? -2.85f : -.22f) * gap);
        int bottom = Math.round(tip + (side < 0 ? .22f : 2.85f) * gap);
        if (left < 0 || right >= width || top < 0 || bottom >= height) return null;
        WordDigit result = null;
        var inkParts = RawNumeralComponents.capture(ink, width, height, left, top, right, bottom,
                165, () -> {}, () -> {});
        for (var glyph : inkParts.components()) {
            int w = glyph.right - glyph.left + 1, h = glyph.bottom - glyph.top + 1;
            float center = (glyph.left + glyph.right) * .5f;
            float separation = side < 0 ? tip - glyph.bottom : glyph.top - tip;
            if (glyph.left <= left || glyph.right >= right || glyph.top <= top || glyph.bottom >= bottom
                    || h < .77f * gap || h > 1.55f * gap || w < .38f * gap || w > 1.15f * gap
                    || Math.abs(center - x) > .36f * gap || separation < .06f * gap || separation > 1.55f * gap) continue;
            if (result != null) return null;
            result = new WordDigit(glyph.left, glyph.top, glyph.right, glyph.bottom);
        }
        return result;
    }

    /** Detached digits above the higher head of a complete barred dotted-third run. */
    private static void includeDottedThirdFingerings(List<Mark> marks, List<Head> heads,
            ScorePageInterpretation score, byte[] raw, byte[] normalized, int width, int height) {
        if (raw == null || normalized == null || raw.length != (long) width * height
                || normalized.length != raw.length) return;
        var rows = new ArrayList<List<Head>>(score.measures().size());
        for (var ignored : score.measures()) rows.add(new ArrayList<>());
        for (var head : heads) rows.get(head.note().measureIndex()).add(head);
        var occupied = new HashSet<Integer>();
        for (var mark : marks)
            if (mark.placement() == Placement.ABOVE) occupied.add(mark.noteIndex());
        for (int measure = 0; measure < rows.size(); measure++) {
            var row = rows.get(measure);
            if (row.size() != 32) continue;
            var bar = score.measures().get(measure);
            float gap = (bar.bottom() - bar.top()) * height / 8.2f;
            if (gap < 12 || gap > 23 || bar.cadenceQuarterBeats() != 0 || !completeDottedThirdRow(row, gap)
                    || !ClosedDottedSixteenths.hasClosingRule(raw, width, height, bar)
                    || !ClosedDottedSixteenths.hasClosingRule(normalized, width, height, bar)) continue;
            for (int i = 0; i < row.size(); i += 2) {
                var a = row.get(i);
                var b = row.get(i + 1);
                var upper = a.y() < b.y() ? a : b;
                var lower = upper == a ? b : a;
                if (occupied.contains(upper.index())) continue;
                var glyph = detachedDigitGlyph(raw, width, height, upper, gap);
                if (glyph == null || !singleUpperOneOwner(heads, upper, glyph, gap)) continue;
                var prepared = detachedDigitGlyph(normalized, width, height, upper, gap);
                if (prepared == null || !glyph.agrees(prepared)) continue;
                int digit = clearDottedThirdDigit(raw, width, height, glyph);
                if (digit < 0 || digit != clearDottedThirdDigit(normalized, width, height, prepared)) continue;
                if (!sharedThirdDownstem(raw, width, height, upper, lower, gap)
                        || !sharedThirdDownstem(normalized, width, height, upper, lower, gap)) continue;
                marks.add(new Mark(upper.index(), digit, Placement.ABOVE));
            }
        }
    }

    private static boolean completeDottedThirdRow(List<Head> row, float gap) {
        for (int i = 0; i < row.size(); i += 2) {
            var a = row.get(i);
            var b = row.get(i + 1);
            var upper = a.y() < b.y() ? a : b;
            var lower = upper == a ? b : a;
            if (Math.abs(a.x() - b.x()) > .18f * gap
                    || lower.y() - upper.y() < .85f * gap || lower.y() - upper.y() > 1.22f * gap
                    || upper.note().staffStep() - lower.note().staffStep() != 2) return false;
            if (i > 0) {
                double advance = a.x() - row.get(i - 2).x();
                if (advance < 1.65f * gap || advance > 3.40f * gap) return false;
            }
            boolean dotted = i % 4 == 0;
            for (var head : List.of(upper, lower)) {
                var note = head.note();
                if (head.harmonic() || note.stemDirection() != -1 || note.tupletDivisor() != 1
                        || note.augmentationDots() != (dotted ? 1 : 0)
                        || note.beamCount() != 2 && (dotted || note.beamCount() != 3)
                        || !ClosedMonophonicSixteenths.regularBeamHead(note, note.beamCount())) return false;
            }
        }
        return true;
    }

    private static int clearDottedThirdDigit(byte[] plane, int width, int height, WordDigit glyph) {
        var fit = JoinedDigitTemplates.inspect(plane, width, height, new BitSet(),
                glyph.left(), glyph.top(), glyph.right(), glyph.bottom(), () -> {}, true);
        return fit != null && fit.digit() >= 0 && fit.digit() <= 4 && fit.best() >= .63f
                && fit.best() - fit.runner() >= .09f ? fit.digit() : -1;
    }

    private static boolean sharedThirdDownstem(
            byte[] plane, int width, int height, Head upper, Head lower, float gap) {
        var a = PairedTremoloInk.stem(plane, width, height, (float) upper.x(), (float) upper.y(), gap, -1);
        var b = PairedTremoloInk.stem(plane, width, height, (float) lower.x(), (float) lower.y(), gap, -1);
        return a != null && b != null && Math.abs(a.x() - b.x()) <= 2 && Math.abs(a.endY() - b.endY()) <= 2;
    }

    private static WordDigit detachedDigitBox(byte[] ink, int width, int height, Head head, float gap) {
        var result = detachedDigitGlyph(ink, width, height, head, gap);
        if (result == null) return null;
        var budget = new PrintedBeamShafts.Budget(60_000);
        var shafts = PrintedBeamShafts.at(ink, width, height, (float) head.x(), (float) head.y(), gap, budget);
        return !budget.refused() && shafts.size() == 1 && shafts.get(0).direction() == 1 ? result : null;
    }

    private static WordDigit detachedDigitGlyph(byte[] ink, int width, int height, Head head, float gap) {
        float x = (float) head.x(), y = (float) head.y();
        int left = Math.round(x - gap), right = Math.round(x + gap);
        int top = Math.round(y - 2.95f * gap), bottom = Math.round(y - .56f * gap);
        if (left < 0 || right >= width || top < 0 || bottom >= height) return null;
        WordDigit result = null;
        var inkParts = RawNumeralComponents.capture(ink, width, height, left, top, right, bottom,
                165, () -> {}, () -> {});
        for (var glyph : inkParts.components()) {
            int w = glyph.right - glyph.left + 1, h = glyph.bottom - glyph.top + 1;
            float center = (glyph.left + glyph.right) * .5f;
            float separation = (y - glyph.bottom) / gap;
            if (glyph.left <= left || glyph.right >= right || glyph.top <= top || glyph.bottom >= bottom
                    || h < .80f * gap || h > 1.55f * gap || w < .45f * gap || w > 1.12f * gap
                    || Math.abs(center - x) > .33f * gap || separation < .72f || separation > 1.65f) continue;
            if (result != null) return null;
            result = new WordDigit(glyph.left, glyph.top, glyph.right, glyph.bottom);
        }
        return result;
    }

    private static void includeDetachedOpenStringZeros(List<Mark> marks, List<Head> heads,
            byte[] raw, byte[] normalized, int width, int height) {
        if (raw == null || normalized == null || raw.length != (long) width * height
                || normalized.length != raw.length) return;
        var occupied = new HashSet<Integer>();
        for (var mark : marks)
            if (mark.placement() == Placement.BELOW) occupied.add(mark.noteIndex());
        for (var head : heads) {
            var note = head.note();
            if (occupied.contains(head.index()) || head.harmonic() || note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || note.stemDirection() != 1 || note.staffIndex() != 0 || note.staffCount() != 1
                    || note.beamCount() != 0 || note.unbeamedDurationBeats() != 2 || note.augmentationDots() != 1
                    || note.staffStep() > -1 || note.boundaryTies() != 0
                    || note.visualSize() != ScoreNoteEvent.VisualSize.FULL
                    || (note.articulations() & NoteOrnament.GRACE) != 0) continue;
            float gap = (float) (head.gap() * 8 / 8.2);
            if (gap < 10 || gap > 24) continue;
            var a = detachedOpenStringZero(raw, width, height, head, gap);
            if (a == null || !singleBeamDigitOwner(heads, head, a, gap)) continue;
            var b = raw == normalized ? a : detachedOpenStringZero(normalized, width, height, head, gap);
            if (b != null && a.agrees(b)) marks.add(new Mark(head.index(), 0, Placement.BELOW));
        }
    }

    private static WordDigit detachedOpenStringZero(byte[] ink, int width, int height, Head head, float gap) {
        float x = (float) head.x(), y = (float) head.y();
        int left = Math.round(x - gap), right = Math.round(x + gap);
        int top = Math.round(y + .65f * gap), bottom = Math.round(y + 2.65f * gap);
        if (left < 0 || right >= width || top < 0 || bottom >= height) return null;
        var components = RawNumeralComponents.capture(ink, width, height, left, top, right, bottom,
                165, () -> {}, () -> {}).components();
        WordDigit result = null;
        for (var g : components) {
            int w = g.right - g.left + 1, h = g.bottom - g.top + 1;
            if (g.left <= left || g.right >= right || g.top <= top || g.bottom >= bottom
                    || w < .62f * gap || w > 1.05f * gap || h < .92f * gap || h > 1.30f * gap
                    || g.top - y < .80f * gap || g.top - y > 1.24f * gap
                    || Math.abs((g.left + g.right) * .5f - x) > .23f * gap) continue;
            var fit = JoinedDigitTemplates.inspect(ink, width, height, new BitSet(),
                    g.left, g.top, g.right, g.bottom, () -> {});
            if (fit == null || fit.scores()[0] != fit.best() || fit.best() < .71f
                    || fit.best() - fit.runner() < .055f || !hasTallClosedHole(ink, width, g)) continue;
            if (result != null) return null;
            result = new WordDigit(g.left, g.top, g.right, g.bottom);
        }
        if (result == null) return null;
        var budget = new PrintedBeamShafts.Budget(60_000);
        var shafts = PrintedBeamShafts.at(ink, width, height, x, y, gap, budget);
        return !budget.refused() && shafts.size() == 1 && shafts.get(0).direction() == -1 ? result : null;
    }

    private static boolean hasTallClosedHole(byte[] ink, int width, RawNumeralComponents.Component g) {
        int center = (g.left + g.right) / 2;
        int first = -1, last = -1, wideRows = 0;
        int w = g.right - g.left + 1, h = g.bottom - g.top + 1;
        for (int y = g.top; y <= g.bottom; y++) {
            if ((ink[y * width + center] & 255) <= 165) continue;
            int a = center, b = center;
            while (a >= g.left && (ink[y * width + a] & 255) > 165) a--;
            while (b <= g.right && (ink[y * width + b] & 255) > 165) b++;
            if (a < g.left || b > g.right
                    || a < g.left + .15f * w || b > g.right - .15f * w) return false;
            if (last >= 0 && y != last + 1) return false;
            if (first < 0) first = y;
            last = y;
            if (b - a - 1 >= .18f * w) wideRows++;
        }
        return first >= g.top + 2 && first <= g.top + .30f * h && last <= g.bottom - 2
                && last >= g.bottom - .30f * h && wideRows >= .55f * h;
    }

    private record Crossing(WordDigit box, int firstRuleRow, int lastRuleRow) {}

    private static void includeStaffCrossedDigits(List<Mark> marks, List<Head> heads,
            byte[] raw, byte[] normalized, int width, int height, List<DetachedFingerReference> references) {
        if (references.size() < 3) return;
        var above = new HashSet<Integer>();
        var below = new HashSet<Integer>();
        for (var mark : marks)
            (mark.placement() == Placement.ABOVE ? above : below).add(mark.noteIndex());
        for (var head : heads) {
            var note = head.note();
            if (head.harmonic() || note.stemDirection() != 1) continue;
            boolean beamed = note.beamCount() >= 1 && note.beamCount() <= 2 && note.augmentationDots() == 0
                    && ClosedMonophonicSixteenths.regularBeamHead(note, note.beamCount());
            boolean upper = note.staffStep() == -1 && !above.contains(head.index())
                    && (beamed || note.beamCount() == 0 && below.contains(head.index())
                    && note.unbeamedDurationBeats() == 2 && note.augmentationDots() == 1);
            boolean lower = beamed && note.staffStep() >= 2 && note.staffStep() <= 5
                    && !below.contains(head.index());
            if (!upper && !lower) continue;
            float gap = (float) (head.gap() * 8 / 8.2);
            if (gap < 10 || gap > 24) continue;
            float staffBottom = (float) head.y() + note.staffStep() * gap / 2;
            int digit = 0;
            for (int line = upper ? 3 : 0; line <= (upper ? 4 : 0); line++) {
                float rule = staffBottom - line * gap;
                var a = staffCrossedBox(raw, width, height, head, gap, rule, upper);
                if (a == null || !singleBeamDigitOwner(heads, head, a.box(), gap)) continue;
                var b = raw == normalized ? a : staffCrossedBox(normalized, width, height, head, gap, rule, upper);
                if (b == null || !a.box().agrees(b.box()) || Math.abs(a.firstRuleRow() - b.firstRuleRow()) > 1
                        || Math.abs(a.lastRuleRow() - b.lastRuleRow()) > 1) continue;
                int found = matchStaffCrossedDigit(raw, normalized, width, head, a, b, references);
                if (found == 0) continue;
                if (digit != 0 && digit != found) {
                    digit = 0;
                    break;
                }
                digit = found;
            }
            if (digit != 0) marks.add(new Mark(head.index(), digit, upper ? Placement.ABOVE : Placement.BELOW));
        }
    }

    private static Crossing staffCrossedBox(byte[] ink, int width, int height, Head head,
            float gap, float rule, boolean upper) {
        float x = (float) head.x(), y = (float) head.y();
        int left = Math.round(x - .99f * gap), right = Math.round(x + .99f * gap);
        int flank = Math.round(.54f * gap);
        var budget = new PrintedBeamShafts.Budget(60_000);
        var shafts = PrintedBeamShafts.at(ink, width, height, x, y, gap, budget);
        if (budget.refused() || shafts.size() != 1 || shafts.get(0).direction() != -1) return null;
        var shaft = shafts.get(0);
        int tip = shaft.endY();
        if (upper) {
            if (Math.abs(rule - tip) > 1.20f * gap) return null;
            right = Math.min(right, shaft.left() - 3);
        }
        if (left - flank < 0 || right + flank >= width || rule - 1.6f * gap < 0
                || rule + 1.6f * gap >= height || right - left < gap) return null;
        int first = -1, last = -1;
        for (int row = Math.round(rule - .27f * gap); row <= Math.round(rule + .27f * gap); row++) {
            if (!isFingeringRuleRow(ink, width, row, left, right, flank)) continue;
            if (last >= 0 && row != last + 1) return null;
            if (first < 0) first = row;
            last = row;
        }
        if (first < 0 || last - first + 1 < 2 || last - first + 1 > .29f * gap) return null;
        if (hasRuleShoulder(ink, width, first - 1, left, right)) first--;
        if (hasRuleShoulder(ink, width, last + 1, left, right)) last++;
        int top = first - Math.round((upper ? 1.02f : .67f) * gap);
        int bottom = last + Math.round(.78f * gap);
        if (upper) bottom = Math.min(bottom, Math.round(tip + .89f * gap));
        else top = Math.max(top, Math.round(y + .71f * gap));
        int l = right, r = left, t = bottom, b = top;
        int highInk = 0, lowInk = 0;
        for (int row = top; row <= bottom; row++) {
            if (row >= first && row <= last || isFingeringRuleRow(ink, width, row, left, right, flank))
                continue;
            for (int col = left; col <= right; col++) {
                if ((ink[row * width + col] & 255) > 165) continue;
                l = Math.min(l, col);
                r = Math.max(r, col);
                t = Math.min(t, row);
                b = Math.max(b, row);
                if (row < first) highInk++;
                else lowInk++;
            }
        }
        if (l <= left || r >= right || Math.min(highInk, lowInk) < .055f * gap * gap
                || r - l + 1 < .42f * gap || r - l + 1 > 1.12f * gap
                || b - t + 1 < .82f * gap || b - t + 1 > 1.35f * gap
                || Math.abs((l + r) * .5f - x) > .43f * gap) return null;
        return new Crossing(new WordDigit(l, t, r, b), first, last);
    }

    private static boolean isFingeringRuleRow(byte[] ink, int width, int row, int left, int right, int flank) {
        int before = 0, after = 0;
        for (int i = 1; i <= flank; i++) {
            if ((ink[row * width + left - i] & 255) <= 165) before++;
            if ((ink[row * width + right + i] & 255) <= 165) after++;
        }
        return Math.min(before, after) >= .74f * flank;
    }

    private static boolean hasRuleShoulder(byte[] ink, int width, int row, int left, int right) {
        int run = 0;
        for (int x = left; x <= right; x++) {
            run = (ink[row * width + x] & 255) <= 165 ? run + 1 : 0;
            if (run >= .51f * (right - left + 1)) return true;
        }
        return false;
    }

    private static int matchStaffCrossedDigit(byte[] raw, byte[] normalized, int width, Head head,
            Crossing first, Crossing second, List<DetachedFingerReference> references) {
        return matchStaffCrossedDigit(raw, normalized, width, head, first, second, references, .105f);
    }

    private static int matchStaffCrossedDigit(byte[] raw, byte[] normalized, int width, Head head,
            Crossing first, Crossing second, List<DetachedFingerReference> references, float minMargin) {
        var scores = new float[5];
        int measure = head.note().measureIndex();
        for (int left = -1; left <= 1; left++) for (int right = -1; right <= 2; right++)
            for (int top = -1; top <= 1; top++) for (int bottom = -1; bottom <= 1; bottom++) {
                var a = sampleStaffCrossed(raw, width, first, left, top, right, bottom);
                var b = raw == normalized ? a : sampleStaffCrossed(normalized, width, second, left, top, right, bottom);
                var byDigit = new float[5];
                var bySecondBar = new float[5];
                var bestBars = new int[] {-1, -1, -1, -1, -1};
                for (var reference : references) {
                    int digit = reference.digit();
                    var glyph = reference.glyph();
                    int bar = glyph.head().note().measureIndex();
                    if (bar == measure || digit < 1 || digit > 4) continue;
                    float alike = Math.min(visibleFingerSimilarity(a, glyph.raw()),
                            visibleFingerSimilarity(b, glyph.normalized()));
                    if (alike > byDigit[digit]) {
                        if (bar != bestBars[digit]) bySecondBar[digit] = byDigit[digit];
                        byDigit[digit] = alike;
                        bestBars[digit] = bar;
                    } else if (bar != bestBars[digit]) {
                        bySecondBar[digit] = Math.max(bySecondBar[digit], alike);
                    }
                }
                for (int d = 1; d <= 4; d++) {
                    if (byDigit[d] < .80f || bySecondBar[d] < .76f) continue;
                    float rival = 0;
                    for (int other = 1; other <= 4; other++)
                        if (other != d) rival = Math.max(rival, byDigit[other]);
                    scores[d] = Math.max(scores[d], (byDigit[d] + bySecondBar[d]) * .5f - rival);
                }
            }
        int digit = 0;
        for (int d = 1; d <= 4; d++) {
            if (scores[d] < minMargin) continue;
            if (digit != 0) return 0;
            digit = d;
        }
        return digit;
    }

    private static RuledFingerInk sampleStaffCrossed(byte[] ink, int width, Crossing crossing,
            int left, int top, int right, int bottom) {
        var box = crossing.box();
        int l = box.left() + left, t = box.top() + top, r = box.right() + right, b = box.bottom() + bottom;
        var visible = new BitSet(640);
        var pixels = new BitSet(640);
        for (int dy = 0; dy < 32; dy++) {
            int y = t + (2 * dy + 1) * (b - t + 1) / 64;
            if (y >= crossing.firstRuleRow() && y <= crossing.lastRuleRow()) continue;
            visible.set(dy * 20, dy * 20 + 20);
            for (int dx = 0; dx < 20; dx++) {
                int x = l + (2 * dx + 1) * (r - l + 1) / 40;
                if ((ink[y * width + x] & 255) <= 165) pixels.set(dy * 20 + dx);
            }
        }
        return new RuledFingerInk(visible, pixels);
    }

    private static float visibleFingerSimilarity(RuledFingerInk glyph, FingerMask reference) {
        var visible = (BitSet) reference.bits().clone();
        visible.and(glyph.visible());
        var shared = (BitSet) visible.clone();
        shared.and(glyph.pixels());
        int overlap = shared.cardinality();
        return overlap / (float) Math.max(1, visible.cardinality() + glyph.pixels().cardinality() - overlap);
    }




    private static void includeMixedBeamFingerings(List<Mark> marks, List<Head> heads,
            ScorePageInterpretation score, byte[] raw, byte[] normalized, int width, int height) {
        if (raw == null || normalized == null || raw.length != (long) width * height
                || normalized.length != raw.length) return;
        var above = new HashSet<Integer>();
        var below = new HashSet<Integer>();
        for (var mark : marks) (mark.placement() == Placement.ABOVE ? above : below).add(mark.noteIndex());
        var byOwner = new Head[score.notes().size()];
        for (var head : heads) byOwner[head.index()] = head;
        var rows = new HashMap<Integer, List<List<Head>>>();
        for (var beam : score.beamSource().resolve().groups()) {
            var source = beam.source();
            if (source.tupletMark() != null || !source.hooks().isEmpty()
                    || !(source.bridges().equals(List.of(1, 3)) || source.bridges().equals(List.of(3, 3, 3)))
                    || beam.columns().stream().anyMatch(column -> !column.usable() || column.owners().size() != 1))
                continue;
            var group = beam.columns().stream().map(column -> byOwner[column.owners().get(0)]).toList();
            var first = group.get(0);
            if (first == null || group.stream().anyMatch(h -> h == null || h.harmonic()
                    || h.note().measureIndex() != first.note().measureIndex()
                    || h.note().kind() != ScoreNoteEvent.Kind.PITCHED || h.note().staffCount() != 1
                    || h.note().stemDirection() != first.note().stemDirection()
                    || h.note().tupletDivisor() != 1 || h.note().augmentationDots() != 0
                    || h.note().visualSize() != ScoreNoteEvent.VisualSize.FULL)) continue;
            rows.computeIfAbsent(first.note().measureIndex(), unused -> new ArrayList<>()).add(group);
        }
        for (var entry : rows.entrySet()) {
            var groups = entry.getValue();
            if (groups.size() != 4 || groups.stream().filter(g -> g.size() == 3).count() != 2) continue;
            var row = groups.stream().flatMap(List::stream).toList();
            if (row.stream().map(Head::index).distinct().count() != row.size()
                    || score.notes().stream().filter(n -> n.measureIndex() == entry.getKey()).count() != row.size()
                    || score.rests().stream().anyMatch(r -> r.measureIndex() == entry.getKey())) continue;
            var proposed = new ArrayList<Mark>();
            for (var h : row) {
                if (h.note().stemDirection() != 1) continue;
                if (!above.contains(h.index())) {
                    int digit = h.note().beamCount() == 2 ? mixedBeamUpperDigit(raw, width, height, h) : 0;
                    if (digit != 0 && digit == mixedBeamUpperDigit(normalized, width, height, h))
                        proposed.add(new Mark(h.index(), digit, Placement.ABOVE));
                    else if (mixedBeamRuledOne(raw, width, height, h, true)
                            && mixedBeamRuledOne(normalized, width, height, h, true))
                        proposed.add(new Mark(h.index(), 1, Placement.ABOVE));
                }
                if (below.contains(h.index())) continue;
                if (mixedBeamRuledOne(raw, width, height, h, false)
                        && mixedBeamRuledOne(normalized, width, height, h, false))
                    proposed.add(new Mark(h.index(), 1, Placement.BELOW));
                else if (mixedBeamOpenStringZero(raw, width, height, h)
                        && mixedBeamOpenStringZero(normalized, width, height, h))
                    proposed.add(new Mark(h.index(), 0, Placement.BELOW));
            }
            boolean retainedBothSides = row.stream().anyMatch(h -> above.contains(h.index()))
                    && row.stream().anyMatch(h -> below.contains(h.index()));
            // Without existing marks on both sides, require independent ink on an opposed pair
            // and a separate upper mark in another retained beam group.
            boolean corroborated = groups.stream().filter(group -> proposed.stream().anyMatch(mark ->
                    mark.placement() == Placement.ABOVE && group.stream().anyMatch(h -> h.index() == mark.noteIndex())))
                    .count() >= 2 && proposed.stream().anyMatch(mark -> mark.placement() == Placement.BELOW
                    && proposed.contains(new Mark(mark.noteIndex(), 1, Placement.ABOVE)));
            if (retainedBothSides || corroborated) marks.addAll(proposed);
        }
    }

    private static int mixedBeamUpperDigit(byte[] ink, int width, int height, Head head) {
        float gap = (float) (head.gap() * 8 / 8.2);
        if (gap < 10 || gap > 24) return 0;
        var budget = new PrintedBeamShafts.Budget(40000);
        var shafts = PrintedBeamShafts.at(ink, width, height, (float) head.x(), (float) head.y(), gap, budget);
        if (budget.refused() || shafts.size() != 1 || shafts.get(0).direction() >= 0) return 0;
        int tip = shafts.get(0).endY();
        int left = (int) Math.round(head.x() - .76 * gap), right = (int) Math.round(head.x() + .76 * gap);
        int top = tip - Math.round(2.1f * gap), bottom = tip - 2;
        if (left < 0 || right >= width || top < 0 || bottom >= height) return 0;
        var boxes = PrintedFingeringWordEvidence.wordDigits(ink, width, height, left, top, right, bottom);
        if (boxes.size() != 1) return 0;
        var box = boxes.get(0);
        if (Math.abs(box.x() - head.x()) > .30 * gap || !PrintedFingeringWordEvidence.upperDigitAtTip(box, gap, tip)) return 0;
        var fit = JoinedDigitTemplates.inspect(ink, width, height, new BitSet(),
                box.left(), box.top(), box.right(), box.bottom(), () -> {});
        if (fit == null) return 0;
        if (fit.scores()[1] == fit.best() && fit.best() >= .64f && fit.best() - fit.runner() >= .10f) return 1;
        if (fit.scores()[3] == fit.best() && fit.best() >= .71f && fit.best() - fit.runner() >= .04f) return 3;
        return 0;
    }

    private static boolean mixedBeamRuledOne(byte[] ink, int width, int height, Head h, boolean above) {
        double gap = h.gap();
        if (gap < 10 || gap > 24) return false;
        int x = (int) Math.round(h.x());
        int carrier = (int) Math.round(above ? h.top() + 2.1 * gap : h.bottom() - 2.1 * gap);
        if (above ? h.y() - carrier < 2.5 * gap : carrier - h.y() < 1.15 * gap) return false;
        int near = (int) Math.round(.83 * gap), far = (int) Math.round(1.43 * gap);
        if (x - far < 0 || x + far >= width || carrier < 2 * gap || carrier + 2 * gap >= height)
            return false;
        int first = -1, last = -1;
        boolean fullCarrier = false;
        int search = (int) Math.round(.21 * gap);
        for (int row = carrier - search; row <= carrier + search; row++) {
            int left = 0, right = 0;
            for (int dx = near; dx <= far; dx++) {
                if ((ink[row * width + x - dx] & 255) < 155) left++;
                if ((ink[row * width + x + dx] & 255) < 155) right++;
            }
            int span = far - near + 1;
            if (Math.min(left, right) < .60 * span || Math.max(left, right) < .80 * span) continue;
            fullCarrier |= Math.min(left, right) >= .80 * span;
            if (last >= 0 && row != last + 1) return false;
            if (first < 0) first = row;
            last = row;
        }
        if (!fullCarrier || last - first + 1 > .25 * gap) return false;

        int l = x - (int) Math.round(.72 * gap), r = 2 * x - l;
        int t = first - (int) Math.round((above ? .84 : .48) * gap);
        int b = last + (int) Math.round((above ? .47 : .69) * gap);
        var masked = new BitSet();
        int left = r, right = l, top = b, bottom = t;
        for (int y = t; y <= b; y++) {
            if (y >= first && y <= last) {
                masked.set(y * width + l, y * width + r + 1);
                continue;
            }
            for (int col = l; col <= r; col++) {
                if ((ink[y * width + col] & 255) > 165) continue;
                left = Math.min(left, col);
                right = Math.max(right, col);
                top = Math.min(top, y);
                bottom = Math.max(bottom, y);
            }
        }
        if (left <= l || right >= r || top <= t || bottom >= b || top >= first - 2 || bottom <= last + 2
                || bottom - top < .91 * gap || bottom - top > 1.35 * gap
                || right - left < .44 * gap || right - left > .83 * gap
                || Math.abs((left + right) * .5 - h.x()) > .32 * gap) return false;
        var fit = JoinedDigitTemplates.inspect(ink, width, height, masked, left, top, right, bottom, () -> {});
        return fit != null && fit.scores()[1] == fit.best() && fit.best() >= .65f
                && fit.best() - fit.runner() >= .095f;
    }

    private static boolean mixedBeamOpenStringZero(byte[] ink, int width, int height, Head h) {
        double gap = h.gap();
        if (gap < 10 || gap > 24 || h.y() <= h.bottom() - 1.85 * gap) return false;
        int l = (int) Math.round(h.x() - .70 * gap), r = (int) Math.round(h.x() + .70 * gap);
        int t = (int) Math.round(h.y() + .60 * gap), b = (int) Math.round(h.y() + 1.91 * gap);
        if (l < 0 || r >= width || t < 0 || b >= height) return false;
        var boxes = PrintedFingeringWordEvidence.wordDigits(ink, width, height, l, t, r, b);
        if (boxes.size() != 1) return false;
        var box = boxes.get(0);
        if (Math.abs(box.x() - h.x()) > .23 * gap || box.bottom() - box.top() < .90 * gap
                || box.right() - box.left() < .66 * gap) return false;
        int center = Math.round(box.x());
        int centerY = (box.top() + box.bottom()) / 2;
        for (int y = centerY - 3; y <= centerY + 3; y++)
            if ((ink[y * width + center] & 255) < 205
                    || (ink[y * width + center - 5] & 255) > 165
                    || (ink[y * width + center + 5] & 255) > 165) return false;
        var fit = JoinedDigitTemplates.inspect(ink, width, height, new BitSet(),
                box.left(), box.top(), box.right(), box.bottom(), () -> {});
        return fit != null && fit.scores()[0] == fit.best() && fit.best() >= .69f;
    }




    private static void includeHighLedgerTripletRunFingerings(List<Mark> marks, List<Head> heads,
            ScorePageInterpretation score, byte[] raw, byte[] normalized, int width, int height) {
        if (raw == null || normalized == null || raw.length != (long) width * height
                || raw.length != normalized.length) return;
        var indexed = new Head[score.notes().size()];
        for (var head : heads) indexed[head.index()] = head;
        var rows = new HashMap<Integer, List<List<Head>>>();
        for (var beam : score.beamSource().resolve().groups()) {
            var printed = beam.source();
            if (!printed.bridges().equals(List.of(1, 1)) || !printed.hooks().isEmpty()
                    || printed.tupletMark() == ScoreBeamSource.TupletMark.NUMBERED
                    || beam.columns().stream().anyMatch(c -> !c.usable() || c.owners().size() != 1))
                continue;
            var group = beam.columns().stream().map(c -> indexed[c.owners().get(0)]).toList();
            var first = group.get(0);
            if (first == null) continue;
            var note = first.note();
            if (group.stream().anyMatch(h -> h == null || h.harmonic() || h.note().staffStep() < 10
                    || h.note().stemDirection() != -1 || h.note().kind() != ScoreNoteEvent.Kind.PITCHED
                    || h.note().visualSize() != ScoreNoteEvent.VisualSize.FULL || h.note().staffCount() != 1
                    || h.note().measureIndex() != note.measureIndex() || h.note().augmentationDots() != 0
                    || h.note().beamCount() != 1 || h.note().crossStaffBeam()
                    || (h.note().articulations() & NoteOrnament.GRACE) != 0
                    || h.note().tupletDivisor() != note.tupletDivisor()
                    || h.note().tupletNormalNotes() != note.tupletNormalNotes())
                    || !(note.tupletDivisor() == 1 && note.tupletNormalNotes() == 1
                        || note.tupletDivisor() == 3 && note.tupletNormalNotes() == 2)) continue;
            rows.computeIfAbsent(note.measureIndex(), unused -> new ArrayList<>()).add(group);
        }
        if (rows.isEmpty()) return;
        var above = new HashMap<Integer, Integer>();
        for (var mark : marks)
            if (mark.placement() == Placement.ABOVE) above.put(mark.noteIndex(), mark.digit());
        List<ObservedFingering> references = null;
        for (var entry : rows.entrySet()) {
            var groups = entry.getValue();
            int measure = entry.getKey();
            if (groups.size() != 4 || score.rests().stream().anyMatch(rest -> rest.measureIndex() == measure)
                    || score.notes().stream().filter(n -> n.measureIndex() == measure).count() != 12
                    || groups.stream().flatMap(List::stream).map(Head::index).distinct().count() != 12)
                continue;
            var corroborated = new HashSet<Integer>();
            var proposals = new ArrayList<Mark>();
            var pending = new ArrayList<LedgerFingeringCrop>();
            int groupsWithDigits = 0;
            for (var group : groups) {
                boolean hasDigit = false;
                for (var h : group) {
                    var existing = above.get(h.index());
                    if (existing != null) {
                        corroborated.add(existing);
                        hasDigit = true;
                        continue;
                    }
                    var a = PrintedFingeringWordEvidence.highLedgerDigit(raw, width, height, h, false);
                    var b = PrintedFingeringWordEvidence.highLedgerDigit(normalized, width, height, h, false);
                    if (a == null || b == null || !a.agrees(b)) continue;
                    int digit = PrintedFingeringWordEvidence.readHighLedgerDigit(raw, width, height, a, List.of(), List.of(), false);
                    if (digit > 0 && digit == PrintedFingeringWordEvidence.readHighLedgerDigit(normalized, width, height, b, List.of(), List.of(), true)) {
                        corroborated.add(digit);
                        hasDigit = true;
                        proposals.add(new Mark(h.index(), digit, Placement.ABOVE));
                    } else {
                        pending.add(new LedgerFingeringCrop(h.index(), a, b));
                    }
                }
                if (hasDigit) groupsWithDigits++;
            }
            if (groupsWithDigits < 2 || corroborated.size() < 2) continue;
            if (!pending.isEmpty() && references == null)
                references = ownedLedgerFingeringSamples(heads, above, raw, normalized, width, height);
            for (var crop : pending) {
                if (PrintedFingeringWordEvidence.readHighLedgerDigit(raw, width, height, crop.raw(), List.of(), references, false) == 3
                        && PrintedFingeringWordEvidence.readHighLedgerDigit(normalized, width, height, crop.normalized(), List.of(), references, true) == 3)
                    proposals.add(new Mark(crop.owner(), 3, Placement.ABOVE));
            }
            marks.addAll(proposals);
        }
    }

    private record LedgerFingeringCrop(int owner, WordDigit raw, WordDigit normalized) {}

    private static List<ObservedFingering> ownedLedgerFingeringSamples(List<Head> heads,
            Map<Integer, Integer> above, byte[] raw, byte[] normalized, int width, int height) {
        var samples = new ArrayList<ObservedFingering>();
        for (var head : heads) {
            var digit = above.get(head.index());
            if (digit == null || digit <= 0 || digit > 4 || head.note().stemDirection() != -1) continue;
            var a = PrintedFingeringWordEvidence.highLedgerDigit(raw, width, height, head, true);
            var b = PrintedFingeringWordEvidence.highLedgerDigit(normalized, width, height, head, true);
            if (a == null || b == null || !a.agrees(b)) continue;
            samples.add(new ObservedFingering(digit,
                    PrintedFingeringWordEvidence.ruledFingerInk(raw, width, new BitSet(), a.left(), a.top(), a.right(), a.bottom()),
                    PrintedFingeringWordEvidence.ruledFingerInk(normalized, width, new BitSet(), b.left(), b.top(), b.right(), b.bottom())));
        }
        return samples;
    }

    /** Keeps the source's unnumbered engraving on a complete four-beat high-ledger run. */
    static ScorePageInterpretation retainUnnumberedHighLedgerRuns(ScorePageInterpretation score,
            List<Mark> marks, byte[] raw, byte[] normalized, int width, int height,
            java.util.function.IntPredicate continuationAdjacent) {
        if (raw == null || normalized == null || raw.length != (long) width * height
                || raw.length != normalized.length || score.meterChanges().isEmpty()) return score;
        var notes = score.notes();
        var bars = score.measures();
        var upper = new HashMap<Integer, Integer>();
        for (var mark : marks)
            if (mark.placement() == Placement.ABOVE && notes.get(mark.noteIndex()).staffStep() >= 10)
                upper.put(mark.noteIndex(), mark.digit());
        if (upper.size() < 2) return score;
        var beams = score.beamSource();
        var rows = new HashMap<Integer, List<ScoreBeamSource.ResolvedGroup>>();
        for (var group : beams.resolve().groups()) {
            if (!group.source().bridges().equals(List.of(1, 1))
                    || !group.source().hooks().isEmpty()
                    || group.columns().stream().anyMatch(c -> !c.usable() || c.owners().size() != 1)) continue;
            var members = group.columns().stream().map(c -> notes.get(c.owners().get(0))).toList();
            int measure = members.get(0).measureIndex();
            if (members.stream().anyMatch(n -> n.measureIndex() != measure || n.staffStep() < 10
                    || n.stemDirection() != -1 || n.staffCount() != 1 || n.kind() != ScoreNoteEvent.Kind.PITCHED
                    || n.visualSize() != ScoreNoteEvent.VisualSize.FULL || n.beamCount() != 1
                    || n.crossStaffBeam() || n.augmentationDots() != 0 || n.harmonicSemitones() != 0
                    || n.openStringTouch() != null || (n.articulations() & NoteOrnament.GRACE) != 0
                    || !(n.tupletDivisor() == 1 && n.tupletNormalNotes() == 1
                        || n.tupletDivisor() == 3 && n.tupletNormalNotes() == 2))) continue;
            rows.computeIfAbsent(measure, ignored -> new ArrayList<>()).add(group);
        }
        var unnumbered = new HashSet<String>();
        for (var entry : rows.entrySet()) {
            int measure = entry.getKey();
            var groups = entry.getValue();
            if (groups.size() != 4 || measure < 0 || measure >= bars.size()
                    || bars.get(measure).cadenceQuarterBeats() != 0
                    || score.rests().stream().anyMatch(r -> r.measureIndex() == measure)
                    || continuationAdjacent.test(measure)
                    || notes.stream().filter(n -> n.measureIndex() == measure).count() != 12
                    || groups.stream().flatMap(g -> g.columns().stream())
                            .map(c -> c.owners().get(0)).distinct().count() != 12) continue;
            var meter = score.meterChanges().stream().filter(m -> m.measureIndex() <= measure)
                    .max(Comparator.comparingInt(ScoreMeterChange::measureIndex)).orElse(null);
            if (meter == null || meter.numerator() != 4 || meter.denominator() != 4) continue;
            if (groups.stream().filter(g -> g.columns().stream().anyMatch(c ->
                    upper.containsKey(c.owners().get(0)))).count() < 2) continue;
            var bar = bars.get(measure);
            for (var group : groups) {
                if (group.source().tupletMark() != null) continue;
                var members = group.columns().stream().map(c -> c.owners().get(0)).toList();
                if (clearHighLedgerTripletNumber(raw, width, height, bar, notes, members, upper)
                        && clearHighLedgerTripletNumber(normalized, width, height, bar, notes, members, upper))
                    unnumbered.add(group.source().id());
            }
        }
        if (unnumbered.isEmpty()) return score;
        return score.withBeamSource(new ScoreBeamSource(beams.groups().stream().map(g ->
                unnumbered.contains(g.id()) ? new ScoreBeamSource.Group(
                        g.id(), g.columns(), g.bridges(), g.hooks(), ScoreBeamSource.TupletMark.UNNUMBERED) : g).toList(),
                beams.detachedColumns(), beams.noteOrigins()));
    }

    private static boolean clearHighLedgerTripletNumber(byte[] raster, int width, int height,
            MeasureRegion bar, List<ScoreNoteEvent> notes, List<Integer> owners, Map<Integer,Integer> upper) {
        double top = (double) bar.top() * height, bottom = (double) bar.bottom() * height;
        double zoneGap = (bottom - top) / 8;
        float gap = (float) (zoneGap * 8 / 8.2);
        if (gap < 10 || gap > 24) return false;
        var track = WrappedMeasureBoundaries.closedTripletStaff(raster, width, height, bar);
        if (track == null) return false;
        var budget = new PrintedBeamShafts.Budget(100_000);
        float[] xs = new float[3];
        float headTop = Float.POSITIVE_INFINITY, headBottom = 0, shaftBottom = 0;
        var crops = new ArrayList<WordDigit>(2);
        long ownedCount = owners.stream().filter(upper::containsKey).count();
        for (int i = 0; i < 3; i++) {
            int owner = owners.get(i);
            var note = notes.get(owner);
            float x = (bar.left() + note.positionInMeasure() * (bar.right() - bar.left())) * width;
            float y = note.pageY() * height;
            var shafts = PrintedBeamShafts.at(raster, width, height, x, y, gap, budget);
            if (budget.refused() || shafts.size() != 1 || shafts.get(0).direction() != 1) return false;
            xs[i] = x;
            headTop = Math.min(headTop, y);
            headBottom = Math.max(headBottom, y);
            shaftBottom = Math.max(shaftBottom, shafts.get(0).endY());
            if (ownedCount < 2 || !upper.containsKey(owner)) continue;
            var head = new Head(owner, note, x, y, 0, top, bottom, zoneGap, false);
            var digit = PrintedFingeringWordEvidence.highLedgerDigit(raster, width, height, head, false);
            if (digit != null) crops.add(digit);
        }
        if (headTop - gap * 3.4f < 0 || shaftBottom + gap * 3.65f >= height) return false;
        byte[] ink = raster;
        if (!crops.isEmpty()) {
            ink = raster.clone();
            for (var crop : crops)
                for (int y = crop.top(); y <= crop.bottom(); y++)
                    java.util.Arrays.fill(ink, y * width + crop.left(), y * width + crop.right() + 1, (byte) 255);
        }
        var rows = new UnnumberedTripletInk.Rows(0, height - 1);
        return !UnnumberedTripletInk.bracketBesideBeam(ink, width, height, gap,
                        xs[0], xs[2], headTop, headBottom, shaftBottom, rows, track, true)
                && !UnnumberedTripletInk.centeredNumeralCandidate(ink, width, height, xs[1],
                        headTop - gap * 3.4f, headTop - gap * .40f, gap, rows, track)
                && !UnnumberedTripletInk.centeredNumeralCandidate(ink, width, height, xs[1],
                        shaftBottom + gap * .35f, shaftBottom + gap * 3.65f, gap, rows, track);
    }

    // A staff rule can cut through the four, while the two starts close enough to
    // share foreground pixels. Test neighboring splits against both full templates.

    private record FingerMask(int left, int top, int right, int bottom, BitSet bits) {
        float centerX() { return (left + right) * .5f; }
    }

    private record FingerReference(int digit, FingerMask raw, FingerMask normalized) {}

    private static void assignHighTripletFingerings(byte[] raw, byte[] normalized, int width, int height,
            ScorePageInterpretation score, List<Head> heads, List<WordBox> boxes, Mark[] marks, boolean[] ambiguous) {
        var source = score.beamSource();
        var owners = new HashMap<ScoreBeamSource.Anchor, Integer>();
        for (int i=0; i<source.noteOrigins().size(); i++) {
            var anchor = source.noteOrigins().get(i);
            if (anchor.isPresent()) owners.merge(anchor.get(), i, (first, second) -> -1);
        }
        var locations = new Head[marks.length];
        for (var head : heads) locations[head.index()] = head;
        List<FingerReference> references = null;
        var ruledOffers = new ArrayList<RuledFingerOffer>();
        for (var group : source.groups()) {
            if (group.tupletMark() == null || !group.bridges().equals(List.of(1,1)) || !group.hooks().isEmpty()
                    || group.columns().stream().anyMatch(c -> c.members().size() != 1)) continue;
            var members = new ArrayList<Head>(3);
            for (var column : group.columns()) {
                int owner = owners.getOrDefault(column.members().get(0), -1);
                if (owner >= 0 && locations[owner] != null) members.add(locations[owner]);
            }
            if (members.size() != 3 || members.stream().anyMatch(h -> h.harmonic()
                    || h.note().kind() != ScoreNoteEvent.Kind.PITCHED
                    || h.note().visualSize() != ScoreNoteEvent.VisualSize.FULL
                    || h.note().tupletDivisor() != 3 || h.note().tupletNormalNotes() != 2
                    || h.note().beamCount() != 1 || h.note().crossStaffBeam()
                    || h.note().measureIndex() != members.get(0).note().measureIndex())) continue;
            boolean numbered = group.tupletMark().numbered();
            if (!numbered) {
                if (references == null)
                    references = highFingerReferences(raw, normalized, width, height, heads, boxes, marks, ambiguous);
                assignUnnumberedTerminalFinger(raw, normalized, width, height, score, members,
                        heads, boxes, marks, ambiguous, references, ruledOffers);
            }
            if (numbered && members.stream().anyMatch(h -> h.note().stemDirection() != 1)) continue;
            for (int i = numbered ? 0 : 1; i < (numbered ? 3 : 2); i++) {
                var head=members.get(i);
                if (marks[head.index()] != null || ambiguous[head.index()]
                        || !numbered && head.note().stemDirection() != -1) continue;
                float gap = (float) head.gap() * 8f / 8.2f;
                if (gap < 10 || gap > 26) continue;
                WordBox word = null;
                if (numbered) {
                    for (var box : boxes) {
                        if ((box.digit() != 2 && box.digit() != 4) || Math.abs(box.x()-head.x()) > .35f*gap
                                || head.y()-box.y() < 4.2f*gap || head.y()-box.y() > 7.2f*gap) continue;
                        if (word != null) { word = null; break; }
                        word = box;
                    }
                    if (word == null) continue;
                }
                var a=highTripletDigit(raw,width,height,members,i,gap,word);
                var b=highTripletDigit(normalized,width,height,members,i,gap,word);
                if (a == null || b == null || a.left()!=b.left() || a.right()!=b.right()
                        || a.top()!=b.top() || a.bottom()!=b.bottom()) continue;
                if (references == null)
                    references=highFingerReferences(raw,normalized,width,height,heads,boxes,marks,ambiguous);
                int digit = word == null ? 1 : word.digit();
                if (matchesKnownFinger(a,references,digit,false) && matchesKnownFinger(b,references,digit,true))
                    marks[head.index()] = new Mark(head.index(),digit,Placement.ABOVE);
            }
        }
        for (var offer : ruledOffers) {
            if (marks[offer.owner()] != null || ambiguous[offer.owner()]) continue;
            var peers = ruledOffers.stream().filter(peer -> peer.measure() == offer.measure()
                    && peer.digit() == offer.digit() && peer.strong()
                    && peer.owner() != offer.owner()).toList();
            if (peers.stream().anyMatch(peer -> peer.raw().matches(offer.raw())
                    && peer.normalized().matches(offer.normalized())))
                marks[offer.owner()] = new Mark(offer.owner(), offer.digit(), Placement.BELOW);
        }
    }

    private record TerminalDigit(int digit, int left, int top, int right, int bottom,
            boolean accepted, boolean strong, RuledFingerInk ruled) {
        boolean sameGlyph(TerminalDigit other) {
            return other != null && digit == other.digit && left == other.left && top == other.top
                    && right == other.right && bottom == other.bottom;
        }
    }

    private record RuledFingerOffer(int owner, int measure, int digit, boolean strong,
            RuledFingerInk raw, RuledFingerInk normalized) {}

    private static void assignUnnumberedTerminalFinger(byte[] raw, byte[] normalized, int width, int height,
            ScorePageInterpretation score, List<Head> group, List<Head> heads, List<WordBox> boxes,
            Mark[] marks, boolean[] ambiguous, List<FingerReference> references, List<RuledFingerOffer> ruledOffers) {
        var head = group.get(2);
        var note = head.note();
        if (marks[head.index()] != null || ambiguous[head.index()] || note.staffCount() != 1
                || Math.abs(note.stemDirection()) != 1
                || group.stream().anyMatch(h -> h.note().stemDirection() != note.stemDirection())) return;
        float gap = (float) head.gap() * 8f / 8.2f;
        if (gap < 10 || gap > 25) return;
        boolean above = note.stemDirection() == -1 && group.stream().allMatch(h -> h.note().staffStep() >= 10);
        for (int i = firstHeadAt(heads, head.x() - gap * .95f);
                i < heads.size() && heads.get(i).x() <= head.x() + gap * .95f; i++) {
            var rival = heads.get(i);
            if (rival.index() != head.index() && Math.abs(rival.y() - head.y()) < gap * 5.5f) return;
        }
        var tokens = boxes.stream().filter(box -> Math.abs(box.x() - head.x()) <= gap * .55f
                && (above ? head.y() - box.y() : box.y() - head.y()) >= gap * .68f
                && Math.abs(box.y() - head.y()) <= gap * 4.25f).toList();
        if (tokens.size() > 1) return;
        var token = tokens.isEmpty() ? null : tokens.get(0);
        if (token != null && (token.digit() < 1 || token.digit() > 4) || token == null && !above) return;
        var region = score.measures().get(note.measureIndex());
        var a = terminalDigit(raw, width, height, region, head, token, gap, above, references, false);
        var b = terminalDigit(normalized, width, height, region, head, token, gap, above, references, true);
        if (a == null || !a.sameGlyph(b)) return;
        if (a.accepted() && b.accepted())
            marks[head.index()] = new Mark(head.index(), a.digit(), above ? Placement.ABOVE : Placement.BELOW);
        if (a.ruled() != null && b.ruled() != null)
            ruledOffers.add(new RuledFingerOffer(head.index(), note.measureIndex(), a.digit(),
                    a.strong() && b.strong(), a.ruled(), b.ruled()));
    }

    private static TerminalDigit terminalDigit(byte[] ink, int width, int height, MeasureRegion bar,
            Head head, WordBox word, float gap, boolean above, List<FingerReference> references, boolean normalized) {
        int left = (int) Math.round(head.x() - gap * .97f), right = (int) Math.round(head.x() + gap * .97f);
        int top = (int) Math.round(head.y() - gap * 2.9f), bottom = (int) Math.round(head.y() - gap * .8f);
        var excluded = new BitSet();
        if (!above && head.note().stemDirection() == -1) {
            var shafts = PrintedBeamShafts.at(ink, width, height, (float) head.x(), (float) head.y(),
                    gap, new PrintedBeamShafts.Budget(50_000));
            if (shafts.size() != 1 || shafts.get(0).direction() != 1) return null;
            top = shafts.get(0).endY() + 1;
            bottom = (int) Math.round(Math.min(word.bottom(), head.y() + gap * 4.8f));
        }
        if (!above && head.note().stemDirection() == 1) {
            left = (int) Math.round(word.x() - gap * .77f);
            right = (int) Math.round(word.x() + gap * .77f);
            top = (int) Math.round(Math.max(word.top(), head.y() + gap * .86f));
            bottom = (int) Math.round(Math.min(word.bottom(), head.y() + gap * 2.72f));
            if (!maskFingeringStaffRules(ink, width, height, bar, head, gap, left, top, right, bottom, excluded))
                return null;
        }
        if (left < 0 || right >= width || top < 0 || bottom >= height || bottom <= top) return null;
        int l = right, r = left, t = bottom, b = top, area = 0;
        for (int y = top; y <= bottom; y++) {
            for (int x = left; x <= right; x++) {
                int pixel = y * width + x;
                if (excluded.get(pixel) || (ink[pixel] & 255) > 165) continue;
                l = Math.min(l, x); r = Math.max(r, x);
                t = Math.min(t, y); b = Math.max(b, y);
                area++;
            }
        }
        boolean boundedBeforeGlyph = above || head.note().stemDirection() == 1;
        if (l <= left || r >= right || boundedBeforeGlyph && t <= top || b >= bottom || b - t < gap * .63f || b - t > gap * 1.26f
                || r - l < gap * .36f || r - l > gap * 1.1f || area < gap * gap * .22f
                || Math.abs((l + r) * .5 - head.x()) > gap * .60f) return null;
        var reading = JoinedDigitTemplates.inspect(ink, width, height, excluded, l, t, r, b, () -> {});
        if (reading == null) return null;
        int digit = word == null ? reading.digit() : word.digit();
        boolean accepted = true, strong = false;
        RuledFingerInk ruled = null;
        if (word == null) {
            var mask = fingerMask(ink, width, height, l - 1, t - 1, r + 1, b + 1, gap);
            int match = -1;
            if (mask != null) for (int n = 1; n <= 4; n++) {
                if (!matchesKnownFinger(mask, references, n, normalized)) continue;
                if (match >= 0) return null;
                match = n;
            }
            if (match >= 0) digit = match;
            else if (digit < 1 || digit > 4 || reading.best() < .65f || reading.best() - reading.runner() < .085f)
                return null;
        } else {
            float[] scores = reading.scores();
            float rival = 0;
            for (int n = 0; n < scores.length; n++) if (n != digit) rival = Math.max(rival, scores[n]);
            accepted = scores[digit] >= .60f && scores[digit] - rival >= .035f;
            strong = accepted && scores[digit] - rival >= .085f;
            if (excluded.isEmpty()) {
                if (!accepted) return null;
            } else {
                if (!accepted && (scores[digit] < .58f || scores[digit] < rival - .025f)) return null;
                ruled = PrintedFingeringWordEvidence.ruledFingerInk(ink, width, excluded, l, t, r, b);
            }
        }
        return new TerminalDigit(digit, l, t, r, b, accepted, strong, ruled);
    }

    private static boolean maskFingeringStaffRules(byte[] ink, int width, int height, MeasureRegion bar,
            Head head, float gap, int left, int top, int right, int bottom, BitSet excluded) {
        int flank = Math.round(gap * .6f);
        if (left - flank < 0 || right + flank >= width || top < 0 || bottom >= height) return false;
        var staff = WrappedMeasureBoundaries.verifiedStaffPockets(ink, width, height, bar, true);
        if (staff == null) return false;
        var frame = staff.at((float) head.x());
        for (int line = 0; line < 5; line++) {
            int nominal = Math.round(frame[0] - line * frame[1]), band = Math.round(gap * .22f);
            int linked = 0;
            for (int y = Math.max(top, nominal - band); y <= Math.min(bottom, nominal + band); y++) {
                int before = 0, after = 0;
                for (int n = 1; n <= flank; n++) {
                    if ((ink[y * width + left - n] & 255) <= 165) before++;
                    if ((ink[y * width + right + n] & 255) <= 165) after++;
                }
                if (Math.min(before, after) >= flank * .72f) {
                    if (++linked > gap * .28f) return false;
                    excluded.set(y * width + left, y * width + right + 1);
                }
            }
        }
        return true;
    }

    private static FingerMask highTripletDigit(byte[] image, int width, int height,
            List<Head> group, int index, float gap, WordBox word) {
        var h = group.get(index);
        if (word == null) {
            var stem=PrintedBeamShafts.at(image,width,height,(float)h.x(),(float)h.y(),gap,
                    new PrintedBeamShafts.Budget(50_000));
            if (stem.size()!=1 || stem.get(0).direction()!=1) return null;
            int l=(int)Math.round(h.x()-.52f*gap), r=(int)Math.round(h.x()+.52f*gap);
            int t=(int)Math.round(h.y()-4.45f*gap), b=(int)Math.round(h.y()-2.35f*gap);
            if (l<0 || r>=width || t<0 || b>=height) return null;
            var bits=RawNumeralComponents.capture(image,width,height,l,t,r,b,165,()->{},()->{});
            var one=bits.components().stream().filter(g -> g.size()>=gap*gap*.16f
                    && g.left>l && g.right<r && g.top>t && g.bottom<b
                    && UnnumberedTripletInk.isUnambiguousOne(image,width,g)).toList();
            if (one.size()!=1) return null;
            var g=one.get(0);
            return fingerMask(image,width,height,g.left-1,g.top-1,g.right+1,g.bottom+1,gap);
        }
        var a=OpeningShaftTrace.scan(image,width,height,(float)group.get(0).x(),
                (float)group.get(0).y(),gap,-1);
        var c=OpeningShaftTrace.scan(image,width,height,(float)group.get(group.size() - 1).x(),
                (float)group.get(group.size() - 1).y(),gap,-1);
        if (a==null || c==null) return null;
        var stem=index==0?a:index==2?c:OpeningShaftTrace.anchored(image,width,height,
                (float)h.x(),(float)h.y(),gap,a,c);
        if (stem==null) return null;
        var ink=fingerMask(image,width,height,(int)Math.round(word.left()),(int)Math.round(word.top()),
                (int)Math.round(word.right()),(int)Math.round(word.bottom()),gap);
        if (ink==null || Math.abs(ink.centerX()-h.x()) > .35f*gap
                || stem.endY()-ink.bottom()<gap*.5f || stem.endY()-ink.bottom()>gap*2.1f) return null;
        return ink;
    }

    private static List<FingerReference> highFingerReferences(byte[] raw, byte[] normalized, int width, int height,
            List<Head> heads, List<WordBox> boxes, Mark[] marks, boolean[] ambiguous) {
        var result = new ArrayList<FingerReference>();
        for (var box : boxes) {
            if (box.digit() < 1 || box.digit() > 4) continue;
            int matches=0;
            float gap=0;
            for (int i=firstHeadAt(heads,box.x()-14);
                    i<heads.size() && heads.get(i).x()<=box.x()+14; i++) {
                var h=heads.get(i);
                var mark=marks[h.index()];
                double distance=h.y()-box.y();
                if (mark == null || ambiguous[h.index()] || mark.digit()!=box.digit()
                        || Math.abs(box.x()-h.x()) > .36f*h.gap()
                        || Math.abs(distance)<h.gap()*1.15f || Math.abs(distance)>h.gap()*3.3f
                        || (distance>0)!=(mark.placement()==Placement.ABOVE)) continue;
                gap=(float)h.gap();
                matches++;
            }
            if (matches!=1) continue;
            int l=(int)Math.round(box.left()),t=(int)Math.round(box.top());
            int r=(int)Math.round(box.right()),b=(int)Math.round(box.bottom());
            var a=fingerMask(raw,width,height,l,t,r,b,gap);
            var n=fingerMask(normalized,width,height,l,t,r,b,gap);
            if (a!=null && n!=null) result.add(new FingerReference(box.digit(),a,n));
        }
        return List.copyOf(result);
    }

    private static boolean matchesKnownFinger(FingerMask mask, List<FingerReference> references, int digit,
            boolean normalized) {
        float best = 0, rival = 0;
        int agreeing = 0;
        for (var reference : references) {
            var other=normalized?reference.normalized():reference.raw();
            float similarity = fingerSimilarity(mask, other);
            if (reference.digit()==digit) {
                best=Math.max(best,similarity);
                if (similarity>=.74f) agreeing++;
            } else rival=Math.max(rival,similarity);
        }
        return agreeing>=2 && best>=.78f && best-rival>=.10f;
    }

    private static float fingerSimilarity(FingerMask first, FingerMask second) {
        var shared = (BitSet) first.bits().clone();
        shared.and(second.bits());
        int overlap = shared.cardinality();
        return overlap / (float) (first.bits().cardinality() + second.bits().cardinality() - overlap);
    }

    private static FingerMask fingerMask(byte[] gray,int w,int h,int left,int top,int right,int bottom,float gap) {
        if (left<0 || top<0 || right>=w || bottom>=h || right<=left || bottom<=top
                || right-left>gap*2.3f || bottom-top>gap*2.9f) return null;
        int l=right, r=left, t=bottom, b=top;
        for (int y=top;y<=bottom;y++) for (int x=left;x<=right;x++) {
            if ((gray[y*w+x]&255)>165) continue;
            l=Math.min(l,x); r=Math.max(r,x); t=Math.min(t,y); b=Math.max(b,y);
        }
        if (l<=left || r>=right || t<=top || b>=bottom || b-t<gap*.65f || b-t>gap*1.65f
                || r-l<gap*.30f || r-l>gap*1.15f) return null;
        return sampleFingerMask(gray, w, l, t, r, b);
    }

    private static FingerMask sampleFingerMask(byte[] gray, int w, int l, int t, int r, int b) {
        var bits=new BitSet(640);
        for (int dy=0;dy<32;dy++) for (int dx=0;dx<20;dx++) {
            int x=l+Math.min(r-l, (2*dx+1)*(r-l+1)/40);
            int y=t+Math.min(b-t, (2*dy+1)*(b-t+1)/64);
            if ((gray[y*w+x]&255)<=165) bits.set(dy*20+dx);
        }
        return bits.isEmpty()?null:new FingerMask(l,t,r,b,bits);
    }

    private static void assignStaffCrossedTripletThrees(
            byte[] raw, byte[] normalized, int width, int height, List<PlayingTechniqueDetector.Word> words,
            ScorePageInterpretation score, List<Head> heads, Mark[] candidates) {
        for (var token : words) {
            if (!token.text().equals("8") && !token.text().equals("9")) continue;
            float x = (token.left() + token.right()) * width * .5f;
            float y = (token.top() + token.bottom()) * height * .5f;
            var nearby = heads.stream().filter(head -> {
                var note = head.note();
                double gap = head.gap();
                return candidates[head.index()] == null && note.kind() == ScoreNoteEvent.Kind.PITCHED
                        && note.stemDirection() == -1 && note.staffIndex() == 0 && note.staffCount() == 1
                        && note.beamCount() == 1 && note.tupletDivisor() == 3 && note.tupletNormalNotes() == 2
                        && !head.harmonic() && !note.crossStaffBeam()
                        && Math.abs(head.x() - x) <= gap * .25 && y - head.y() >= gap * 4.2
                        && y - head.y() <= gap * 8 && y <= head.bottom();
            }).toList();
            if (nearby.size() != 1) continue;
            var head = nearby.get(0);
            var bar = score.measures().get(head.note().measureIndex());
            if (!FingeringAnnotationFilter.crossedFingeringThreeInk(words, bar, raw, normalized,
                    width, height, x, y)) continue;

            // Both planes must preserve the real downstem and a clear gap from its beam to the numeral.
            float gap = (bar.bottom() - bar.top()) * height / 8.2f;
            var printed = PairedTremoloInk.stem(raw, width, height, (float) head.x(), (float) head.y(), gap, -1);
            var corrected = PairedTremoloInk.stem(normalized, width, height,
                    (float) head.x(), (float) head.y(), gap, -1);
            if (printed == null || corrected == null || Math.abs(printed.x() - corrected.x()) > gap * .12f
                    || Math.abs(printed.endY() - corrected.endY()) > gap * .17f
                    || printed.endY() > y - gap * 1.15f || corrected.endY() > y - gap * 1.15f) continue;
            candidates[head.index()] = new Mark(head.index(), 3, Placement.BELOW);
        }
    }

    private static void assignRuleCrossingTwos(byte[] raw, byte[] normalized, int width, int height,
            ScorePageInterpretation score, List<Head> heads, double widestGap,
            List<WordBox> boxes, Mark[] candidates) {
        double radius = .33 * widestGap;
        for (var box : boxes) {
            if (box.digit() != 2) continue;
            Head owner = null;
            for (int index = firstHeadAt(heads, box.x() - radius);
                    index < heads.size() && heads.get(index).x() <= box.x() + radius; index++) {
                var head = heads.get(index);
                var region = score.measures().get(head.note().measureIndex());
                if (!ordinaryAttack(head) || !BeamedStaffFingeringTwo.owns(head.note(), region,
                        normalized, raw, width, height, (float) box.left(), (float) box.top(),
                        (float) box.right(), (float) box.bottom())) continue;
                if (owner != null) {
                    owner = null;
                    break;
                }
                owner = head;
            }
            if (owner != null && candidates[owner.index()] == null)
                candidates[owner.index()] = new Mark(owner.index(), 2, Placement.BELOW);
        }
    }

    static boolean ordinaryAttack(Head head) {
        var note = head.note();
        return note.kind() == ScoreNoteEvent.Kind.PITCHED
                && note.visualSize() == ScoreNoteEvent.VisualSize.FULL && !head.harmonic()
                && !note.tiedFromPrevious() && (note.articulations() & NoteOrnament.GRACE) == 0;
    }

    /** A detached terminal of an engraved 2 can look like a distant staccato. */
    static boolean ownsTwoTerminal(
            byte[] gray, int width, int height, float x, float y, float gap,
            int left, int top, int right, int bottom) {
        float rise = (y - (top + bottom) * .5f) / gap;
        if (gap < 8 || gap > 32 || rise < 2.7f || rise > 4.3f || right >= x) return false;
        int l = Math.round(x - gap * .92f), r = Math.round(x + gap * .85f);
        int t = Math.round(top - gap * .48f), b = Math.round(y - gap * .80f);
        if (l < 0 || r >= width || t < 0 || b >= height || t >= b) return false;
        var crop = RawNumeralComponents.capture(gray, width, height, l, t, r, b, () -> {}, () -> {});
        RawNumeralComponents.Component two = null, zero = null;
        boolean terminal = false;
        for (var part : crop.components()) {
            int partHeight = part.bottom - part.top + 1;
            if (partHeight < gap * .70f) {
                terminal |= part.left <= left && part.right >= right
                        && part.top <= top && part.bottom >= bottom
                        && partHeight <= gap * .57f && part.right - part.left + 1 <= gap * .57f;
                continue;
            }
            if (part.top <= top && part.bottom >= bottom && part.left <= right
                    && right <= (part.left + part.right) * .5f && part.right > right) {
                if (two != null) return false;
                two = part;
            } else if (part.top > bottom) {
                if (zero != null) return false;
                zero = part;
            } else return false;
        }
        if (!terminal || two == null || zero == null) return false;
        float split = (zero.top - two.bottom) / gap;
        return split >= .12f && split <= .58f && top - two.top <= gap * .35f
                && bottom <= (two.top + two.bottom) * .5f
                && OctaveFingeringEvidence.stackDigit(gray, width, height, l, t, r, b, two, gap, x, 2)
                && OctaveFingeringEvidence.stackDigit(gray, width, height, l, t, r, b, zero, gap, x, 0);
    }

    record HarmonicStack(int touch, int stopped, boolean provedTouch,
            List<RawNumeralComponents.Component> raw, List<RawNumeralComponents.Component> normalized) {
        java.util.Map<String, Object> fingering(String placement) {
            return java.util.Map.of("base", stopped, "touch", touch, "placement", placement);
        }
    }

    /** Two vertically separate retained fingerings in the OCR extent of one harmonic column. */
    static HarmonicStack harmonicStack(List<PlayingTechniqueDetector.Word> words,
            byte[] original, byte[] normalized, int width, int height,
            float x, float top, float bottom, float gap) {
        var nearby = words.stream().filter(word -> word.text() != null && word.text().matches("[1-4]{1,2}")
                        && Math.abs((word.left() + word.right()) * width * .5f - x) <= gap * .54f
                        && (word.top() + word.bottom()) * height * .5f >= top
                        && (word.top() + word.bottom()) * height * .5f <= bottom)
                .sorted(Comparator.comparingDouble(PlayingTechniqueDetector.Word::top)).toList();
        String text = String.join("", nearby.stream().map(PlayingTechniqueDetector.Word::text).toList());
        int code = OctaveFingeringEvidence.stackCode(text);
        if (code < 11 || code % 10 < 1) return null;
        int l = Math.round(nearby.stream().map(PlayingTechniqueDetector.Word::left).min(Float::compare).orElseThrow() * width);
        int r = Math.round(nearby.stream().map(PlayingTechniqueDetector.Word::right).max(Float::compare).orElseThrow() * width) - 1;
        int t = Math.round(nearby.get(0).top() * height);
        int b = Math.round(nearby.stream().map(PlayingTechniqueDetector.Word::bottom).max(Float::compare).orElseThrow() * height) - 1;
        return readHarmonicStack(original, normalized, width, height, x, gap, l, t, r, b, code);
    }

    /** Independently recognize the matching pair on a proved harmonic shaft when OCR omitted it. */
    static HarmonicStack matchingHarmonicStack(byte[] original, byte[] normalized, int width, int height,
            float x, float top, float bottom, float gap, HarmonicStack precedent) {
        if (precedent == null || !precedent.provedTouch()) return null;
        int code = precedent.touch() * 10 + precedent.stopped();
        return readHarmonicStack(original, normalized, width, height, x, gap,
                Math.round(x - 1.15f * gap), Math.round(top), Math.round(x + 1.15f * gap),
                Math.round(bottom), code);
    }

    private static HarmonicStack readHarmonicStack(byte[] original, byte[] normalized, int width, int height,
            float x, float gap, int l, int t, int r, int b, int code) {
        if (l < 0 || r >= width || t < 0 || b >= height || r - l < gap || r - l > gap * 2.45
                || b - t < gap * 2.15 || b - t > gap * 4 || (r - l + 1L) * (b - t + 1) > 16_384) return null;
        var raw = OctaveFingeringEvidence.stackComponents(original, width, height, l, t, r, b, gap, 154);
        var norm = OctaveFingeringEvidence.stackComponents(normalized, width, height, l, t, r, b, gap, 154);
        if (code / 10 == 4 && raw.size() == 3 && norm.size() == 3) {
            raw = OctaveFingeringEvidence.stackComponents(original, width, height, l, t, r, b, gap, 175);
            norm = OctaveFingeringEvidence.stackComponents(normalized, width, height, l, t, r, b, gap, 175);
        }
        if (raw.size() != 2 || norm.size() != 2 || !OctaveFingeringEvidence.sameStack(raw, norm)) return null;
        var upper = raw.get(0);
        var lower = raw.get(1);
        if (lower.top - upper.bottom < gap * .10 || lower.top - upper.bottom > gap * .65
                || Math.abs(upper.left + upper.right - lower.left - lower.right) > .56 * gap
                || raw.stream().anyMatch(c -> !withinHarmonicStack(c, l, t, r, b, gap, x))
                || norm.stream().anyMatch(c -> !withinHarmonicStack(c, l, t, r, b, gap, x))) return null;
        int stopped = code % 10, touch = code / 10;
        if (!harmonicStackDigit(original, width, height, l, t, r, b, gap, x, raw, 1, stopped)
                || !harmonicStackDigit(normalized, width, height, l, t, r, b, gap, x, norm, 1, stopped))
            return null;
        boolean provedTouch = harmonicStackDigit(original, width, height, l, t, r, b, gap, x, raw, 0, touch)
                && harmonicStackDigit(normalized, width, height, l, t, r, b, gap, x, norm, 0, touch);
        return new HarmonicStack(touch, stopped, provedTouch, raw, norm);
    }

    private static boolean withinHarmonicStack(RawNumeralComponents.Component glyph, int l, int t, int r, int b,
            double gap, double x) {
        double h = (glyph.bottom - glyph.top + 1) / gap;
        return glyph.left > l && glyph.right < r && glyph.top > t && glyph.bottom < b
                && h >= .83 && h <= 1.35 && Math.abs((glyph.left + glyph.right) * .5 - x) <= .48 * gap;
    }

    private static boolean harmonicStackDigit(byte[] ink, int width, int height, int l, int t, int r, int b,
            double gap, double x, List<RawNumeralComponents.Component> owners, int row, int digit) {
        for (int threshold : new int[] {154, 165, 135, 125}) {
            var glyphs = threshold == 154 ? owners : OctaveFingeringEvidence.stackComponents(ink, width, height, l, t, r, b, gap, threshold);
            if (glyphs.size() != 2 || !OctaveFingeringEvidence.sameStack(owners, glyphs)) continue;
            var glyph = glyphs.get(row);
            if (!withinHarmonicStack(glyph, l, t, r, b, gap, x)) continue;
            if (OctaveFingeringEvidence.stackDigit(ink, width, height, l, t, r, b, glyph, gap, x, digit)) return true;
            if (digit != 1) continue;
            var reading = JoinedDigitTemplates.inspect(ink, width, height, new BitSet(),
                    glyph.left, glyph.top, glyph.right, glyph.bottom, () -> {});
            if (reading != null && reading.digit() == 1) return true;
        }
        return false;
    }

    /** Match the curled copy of a three against a separately verified three in this pair of chords. */
    static boolean repeatedHarmonicThree(HarmonicStack a, HarmonicStack b, int width) {
        if (a.touch() != 3 || b.touch() != 3 || !(a.provedTouch() || b.provedTouch())) return false;
        return repeatedThree(a.raw().get(0), b.raw().get(0), width)
                && repeatedThree(a.normalized().get(0), b.normalized().get(0), width);
    }

    private static boolean repeatedThree(
            RawNumeralComponents.Component a, RawNumeralComponents.Component b, int sourceWidth) {
        var left = harmonicGlyphMask(a, sourceWidth);
        var right = harmonicGlyphMask(b, sourceWidth);
        for (int shift = -1; shift <= 1; shift++) {
            int matches = 0;
            for (int y = 0; y < 24; y++)
                for (int x = 0; x < 16; x++) {
                    int other = x + shift;
                    if (other >= 0 && other < 16 && left.get(y * 16 + x) && right.get(y * 16 + other))
                        matches++;
                }
            if (matches * 2 >= (left.cardinality() + right.cardinality()) * .89) return true;
        }
        return false;
    }

    private static BitSet harmonicGlyphMask(RawNumeralComponents.Component glyph, int sourceWidth) {
        int w = glyph.right - glyph.left + 1, h = glyph.bottom - glyph.top + 1;
        var source = new BitSet(w * h);
        for (int i = 0; i < glyph.size(); i++) {
            int pixel = glyph.pixel(i);
            source.set((pixel / sourceWidth - glyph.top) * w + pixel % sourceWidth - glyph.left);
        }
        var normalized = new BitSet(16 * 24);
        for (int y = 0; y < 24; y++)
            for (int x = 0; x < 16; x++)
                if (source.get((2 * y + 1) * h / 48 * w + (2 * x + 1) * w / 32))
                    normalized.set(y * 16 + x);
        return normalized;
    }

    static WordBox toPixels(PlayingTechniqueDetector.Word word, int width, int height) {
        int digit = switch (word.text()) {
            case "0" -> 0;
            case "1" -> 1;
            case "2" -> 2;
            case "3" -> 3;
            case "4" -> 4;
            default -> OctaveFingeringEvidence.stackCode(word.text());
        };
        double l = (double) word.left() * width, t = (double) word.top() * height;
        double r = (double) word.right() * width, b = (double) word.bottom() * height;
        return new WordBox(digit, l, t, r, b, (l + r) / 2, (t + b) / 2);
    }

    private static Head uniqueOffer(WordBox box, List<Head> heads, double widestGap) {
        double radius = widestGap * .52;
        Head owner = null;
        for (int i = firstHeadAt(heads, box.x() - radius);
                i < heads.size() && heads.get(i).x() <= box.x() + radius; i++) {
            var head = heads.get(i);
            double gap = head.gap(), dy = Math.abs(box.y() - head.y()) / gap;
            double w = (box.right() - box.left()) / gap, h = (box.bottom() - box.top()) / gap;
            if (Math.abs(box.x() - head.x()) > .52 * gap || dy < 1.2 || dy > 4.2
                    || w < .66 || w > 3.6 || h < .75 || h > 2.9
                    || box.y() < head.top() - 5 * gap || box.y() > head.bottom() + 5 * gap) continue;
            if (owner != null) return null;
            owner = head;
        }
        return owner;
    }

    private static boolean isolated(WordBox box, Head head, List<Head> heads, List<WordBox> words) {
        var note = head.note();
        double gap = head.gap(), h = (box.bottom() - box.top()) / gap;
        if (note.kind() != ScoreNoteEvent.Kind.PITCHED || note.visualSize() != ScoreNoteEvent.VisualSize.FULL
                || (note.articulations() & NoteOrnament.GRACE) != 0 || head.harmonic()
                || h < .9 || h > 2.2 || Math.abs(box.x() - head.x()) > .36 * gap
                || Math.abs(box.y() - head.y()) > 3.3 * gap) return false;
        // A genuine 3 can own a group. Admit it as fingering only on the head side.
        if (box.digit() == 3 && note.stemDirection() * (box.y() - head.y()) <= 0) return false;
        for (int i = firstHeadAt(heads, box.x() - gap);
                i < heads.size() && heads.get(i).x() <= box.x() + gap; i++) {
            var other = heads.get(i);
            if (other == head || other.note().measureIndex() != note.measureIndex()) continue;
            if (Math.abs(other.x() - box.x()) <= .74 * gap && Math.abs(other.y() - box.y()) <= 4.8 * gap)
                return false;
            if (Math.abs(other.x() - head.x()) <= .60 * gap
                    && (Math.abs(other.onset() - head.onset()) <= 1.0 / 48
                        || Math.abs(other.y() - head.y()) <= 5.5 * gap)) return false;
        }
        int left = 0, right = words.size();
        while (left < right) {
            int mid = (left + right) >>> 1;
            if (words.get(mid).x() < box.x() - .8 * gap) left = mid + 1;
            else right = mid;
        }
        for (int i = left; i < words.size() && words.get(i).x() < box.x() + .8 * gap; i++) {
            var other = words.get(i);
            if (!other.equals(box) && Math.abs(other.x() - box.x()) < .8 * gap
                    && Math.abs(other.y() - box.y()) < 2.2 * gap) return false;
        }
        return true;
    }

    static int firstHeadAt(List<Head> heads, double x) {
        int left = 0, right = heads.size();
        while (left < right) {
            int mid = (left + right) >>> 1;
            if (heads.get(mid).x() < x) left = mid + 1;
            else right = mid;
        }
        return left;
    }

    static boolean retainsDigitInk(byte[] gray, int width, int height, WordBox box, double gap) {
        int l = (int) Math.round(box.left()), t = (int) Math.round(box.top());
        int r = (int) Math.round(box.right()) - 1, b = (int) Math.round(box.bottom()) - 1;
        if (l > r || t > b || (long) (r - l + 1) * (b - t + 1) > 16384) return false;
        var source = RawNumeralComponents.capture(gray, width, height, l, t, r, b, 139, () -> {}, () -> {});
        RawNumeralComponents.Component glyph = null;
        for (var component : source.components()) {
            int glyphHeight = component.bottom - component.top + 1;
            if (component.size() < 12 || glyphHeight <= .5 * gap || glyphHeight >= 1.75 * gap) continue;
            if (glyph != null) return false;
            glyph = component;
        }
        if (glyph == null || glyph.left == l || glyph.right == r || glyph.top == t || glyph.bottom == b)
            return false;
        double aspect = (glyph.right - glyph.left + 1.0) / (glyph.bottom - glyph.top + 1);
        if (!(aspect > .27 && aspect < 1.25)) return false;
        if (box.digit() == 3) return TripletRhythmDetector.isIsolatedThree(glyph, width);
        return box.digit() != 1 || (aspect >= .35 && aspect <= .72);
    }
}
