// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;

/** A complete grand staff can prove local two-quarter spans without a meter glyph. */
final class WrittenTwoBeatSpans {
    private static final float CHORD = .02f;

    private WrittenTwoBeatSpans() {}

    static ScorePageInterpretation apply(ScorePageInterpretation score, ScoreMeterChange initialMeter,
            byte[] gray, byte[] source, int width, int height, float[] spans) {
        if (initialMeter.numerator() != 4 || initialMeter.denominator() != 4
                || !score.meterChanges().isEmpty() || spans.length < 3
                || gray == null || source == null || gray.length != (long) width * height
                || source.length != gray.length) return score;
        var regions = score.measures();
        var bars = new ArrayList<List<ScoreNoteEvent>>(spans.length);
        for (int i = 0; i < spans.length; i++) bars.add(new ArrayList<>());
        for (var note : score.notes())
            if (note.measureIndex() >= 0 && note.measureIndex() < bars.size())
                bars.get(note.measureIndex()).add(note);
        var restBars = new BitSet(spans.length);
        var correctedBassBars = new BitSet(spans.length);
        var openingRests = new java.util.LinkedHashMap<Integer, OpeningRestAndBeamPair.Repair>();
        for (var rest : score.rests()) restBars.set(rest.measureIndex());

        for (int start = 0; start < spans.length; ) {
            int end = start + 1;
            while (end < spans.length && WrittenThreeBeatSpans.sameRow(regions.get(end - 1), regions.get(end)))
                end++;
            int musicEnd = end;
            // A narrow note-free box after a divider can contain a courtesy signature.
            if (end - start > 4 && bars.get(end - 1).isEmpty()
                    && widthOf(regions.get(end - 1)) < widthOf(regions.get(end - 2)) * .45f)
                musicEnd--;
            int musicBars = musicEnd - start;
            if (musicBars >= 3 && mixedEighthQuarterRow(score, bars, restBars, spans,
                    start, musicEnd, end, gray, source, width, height)
                    || musicBars >= 4 && (qualifies(score, bars, restBars, spans, start, musicEnd,
                            end, gray, source, width, height)
                            || parallelEighthRow(score, bars, restBars, spans, start, musicEnd, end,
                                    gray, source, width, height)
                            || opposedSixteenthRow(score, bars, restBars, spans, start, musicEnd, end,
                                    gray, source, width, height)
                            || unnumberedTripletRow(score, bars, restBars, spans, start, musicEnd, end,
                                    gray, source, width, height)))
                Arrays.fill(spans, start, musicEnd, 2);
            else {
                int span = WrittenAlternatingRestSpans.prove(score, bars, spans, start, musicEnd, end,
                        gray, source, width, height);
                if (span > 0) Arrays.fill(spans, start, musicEnd, span);
                else applyRepeatedRestRuns(score, bars, spans, start, musicEnd, end, gray, source, width, height);
            }
            for (int bar = start; bar < musicEnd; bar++) {
                if (spans[bar] != 4) continue;
                boolean proved;
                if (restBars.get(bar)) {
                    proved = eighthAndRestsUnderSixteenths(score, bars.get(bar), bar, start, end,
                            gray, source, width, height);
                    if (!proved && opposedOpeningBeforeQuarter(score, bars.get(bar), bar, start, end,
                            gray, source, width, height)) {
                        correctedBassBars.set(bar);
                        proved = true;
                    }
                } else {
                    proved = opposedEighthPairsBar(regions, bars.get(bar), bar, start, end,
                            gray, source, width, height)
                            || pairedSixteenthQuartets(regions, bars.get(bar), bar, start, end,
                                    gray, source, width, height);
                }
                if (!proved) {
                    var repair = OpeningRestAndBeamPair.prove(score, bars.get(bar), bar, start, end,
                            gray, source, width, height);
                    if (repair != null) {
                        openingRests.put(bar, repair);
                        proved = true;
                    }
                }
                if (proved) spans[bar] = 2;
            }
            start = end;
        }
        return OpeningRestAndBeamPair.restore(OpposedRestLedDuple.restoreBass(score, correctedBassBars), openingRests);
    }

    /** Two independently beamed, aligned voices close only when both full staves prove the same span. */
    static boolean pairedSixteenthQuartets(List<MeasureRegion> regions, List<ScoreNoteEvent> notes,
            int measure, int rowStart, int rowEnd, byte[] gray, byte[] source, int width, int height) {
        var bar = regions.get(measure);
        if (notes.size() != 16 || bar.cadenceQuarterBeats() != 0 || notes.stream().anyMatch(n -> !ordinary(n)
                || n.beamCount() != 2 || n.augmentationDots() != 0 || n.tiedFromPrevious()))
            return false;
        var upper = lane(notes, 0);
        var lower = lane(notes, 1);
        if (upper.size() != 8 || lower.size() != 8) return false;
        float first = upper.get(0).positionInMeasure(), last = upper.get(7).positionInMeasure();
        float pulse = (last - first) / 7;
        if (first > .20f || last < .85f || pulse < .092f || pulse > .145f) return false;
        int widened = -1;
        for (int i = 0; i < upper.size(); i++) {
            float up = upper.get(i).positionInMeasure(), down = lower.get(i).positionInMeasure();
            if (Math.abs(up - down) > .046f) return false;
            if (i == 0) continue;
            float spacing = up - upper.get(i - 1).positionInMeasure();
            if (spacing < pulse * .62f || spacing > pulse * 1.68f) return false;
            if (spacing > pulse * 1.48f) {
                if (widened >= 0 || upper.get(i).writtenAccidental() != ScoreNoteEvent.ACCIDENTAL_SHARP)
                    return false;
                widened = i;
            }
        }
        float left = measure == rowStart ? bar.left() : (regions.get(measure - 1).right() + bar.left()) * .5f;
        float right = measure + 1 == rowEnd ? bar.right() : (bar.right() + regions.get(measure + 1).left()) * .5f;
        if (!WrittenThreeBeatSpans.separator(bar, left, gray, source, width, height)
                || !WrittenThreeBeatSpans.separator(bar, right, gray, source, width, height)) return false;
        float gap = provedQuartets(upper, bar, source, width, height);
        if (gap == 0 || !contrastedDivider(bar, left, source, width, height, gap)
                || !contrastedDivider(bar, right, source, width, height, gap)
                || provedQuartets(lower, bar, source, width, height) == 0) return false;
        if (widened < 0) return true;
        var note = upper.get(widened);
        float previousX = (bar.left() + widthOf(bar) * upper.get(widened - 1).positionInMeasure()) * width;
        float x = (bar.left() + widthOf(bar) * note.positionInMeasure()) * width;
        return AccidentalSlurSpines.confirmsPrintedSharp(gray, source, width, height,
                previousX, x, note.pageY() * height, gap);
    }

    private static float provedQuartets(List<ScoreNoteEvent> notes, MeasureRegion bar,
            byte[] source, int width, int height) {
        int direction = 0;
        for (var note : notes) {
            int shaft = note.stemDirection();
            if (shaft == 0) continue;
            if (direction != 0 && shaft != direction) return 0;
            direction = shaft;
        }
        if (direction > 0) return ShortSixteenthMeasure.sourceUpwardQuartets(notes, bar, source, width, height);
        if (direction < 0) return ShortSixteenthMeasure.sourceDownwardQuartets(notes, bar, source, width, height);
        return 0;
    }

    private static boolean opposedOpeningBeforeQuarter(ScorePageInterpretation score, List<ScoreNoteEvent> notes,
            int measure, int rowStart, int rowEnd, byte[] gray, byte[] source, int width, int height) {
        if (notes.size() < 10 || notes.size() > 16 || score.measures().get(measure).cadenceQuarterBeats() != 0)
            return false;
        var rhythm = OpposedSixteenthVoice.eighthAroundQuarter(lane(notes, 0));
        if (rhythm == null) return false;
        var rests = score.rests().stream().filter(r -> r.measureIndex() == measure).toList();
        if (rests.size() != 1) return false;
        var rest = rests.get(0);
        if (rest.staffCount() != 2 || rest.staffIndex() != 1 || rest.kind() != ScoreRestEvent.Kind.LITERAL
                || Math.abs(rest.positionInMeasure() - rhythm.following().positionInMeasure()) > .055f) return false;
        var bass = lane(notes, 1);
        if (bass.isEmpty() || Math.abs(bass.get(0).positionInMeasure() - rhythm.opening().positionInMeasure()) > .05f)
            return false;
        var regions = score.measures();
        var bar = regions.get(measure);
        float left = measure == rowStart ? bar.left() : (regions.get(measure - 1).right() + bar.left()) * .5f;
        float right = measure + 1 == rowEnd ? bar.right() : (bar.right() + regions.get(measure + 1).left()) * .5f;
        float gap = rhythm.gap(height);
        if (gap < 10 || gap > 25 || !WrittenThreeBeatSpans.separator(bar, left, gray, source, width, height)
                || !WrittenThreeBeatSpans.separator(bar, right, gray, source, width, height)) return false;
        return contrastedDivider(bar, left, source, width, height, gap)
                && contrastedDivider(bar, right, source, width, height, gap)
                && rhythm.printed(bar, source, width, height, gap)
                && OpposedRestLedDuple.provesBass(bass, rest, bar, gray, source, width, height, gap);
    }

    static boolean eighthAndRestsUnderSixteenths(ScorePageInterpretation score, List<ScoreNoteEvent> notes,
            int measure, int rowStart, int rowEnd, byte[] gray, byte[] source, int width, int height) {
        if (notes.size() != 9 || score.measures().get(measure).cadenceQuarterBeats() != 0) return false;
        var upper = lane(notes, 0);
        var lower = lane(notes, 1);
        if (upper.size() != 8 || lower.size() != 1 || upper.stream().anyMatch(n -> !ordinary(n)
                || n.beamCount() < 2 || n.beamCount() > 3 || n.stemDirection() < 0
                || n.augmentationDots() != 0 || n.tiedFromPrevious())) return false;
        var bass = lower.get(0);
        if (!ordinary(bass) || bass.beamCount() != 1 || bass.augmentationDots() != 0 || bass.stemDirection() < 0
                || Math.abs(bass.positionInMeasure() - upper.get(0).positionInMeasure()) > .05f) return false;
        var rests = score.rests().stream().filter(r -> r.measureIndex() == measure)
                .sorted(Comparator.comparingDouble(ScoreRestEvent::positionInMeasure)).toList();
        if (rests.size() != 2 || rests.stream().anyMatch(r -> r.staffCount() != 2 || r.staffIndex() != 1
                || r.kind() != ScoreRestEvent.Kind.LITERAL)
                || rests.get(0).durationBeats() != .5 || rests.get(1).durationBeats() != 1
                || Math.abs(rests.get(0).positionInMeasure() - upper.get(2).positionInMeasure()) > .06f
                || Math.abs(rests.get(1).positionInMeasure() - upper.get(4).positionInMeasure()) > .06f) return false;

        float first = upper.get(0).positionInMeasure(), last = upper.get(7).positionInMeasure();
        float step = (last - first) / 7;
        if (first > .17f || last < .84f || step < .095f || step > .15f) return false;
        for (int i = 1; i < upper.size(); i++) {
            float spacing = upper.get(i).positionInMeasure() - upper.get(i - 1).positionInMeasure();
            if (spacing < .66f * step || spacing > 1.4f * step) return false;
        }

        var regions = score.measures();
        var bar = regions.get(measure);
        float left = measure == rowStart ? bar.left() : (regions.get(measure - 1).right() + bar.left()) * .5f;
        float right = measure + 1 == rowEnd ? bar.right() : (bar.right() + regions.get(measure + 1).left()) * .5f;
        if (!WrittenThreeBeatSpans.separator(bar, left, gray, source, width, height)
                || !WrittenThreeBeatSpans.separator(bar, right, gray, source, width, height)) return false;
        float gap = ShortSixteenthMeasure.sourceUpwardQuartets(upper, bar, source, width, height);
        return gap > 0 && contrastedDivider(bar, left, source, width, height, gap)
                && contrastedDivider(bar, right, source, width, height, gap)
                && OpposedSixteenthVoice.sourceStem(bass, bar, source, width, height, gap, 1) != null
                && restBody(rests.get(0), bar, source, width, height, gap)
                && restBody(rests.get(1), bar, source, width, height, gap);
    }

    /** Gray paper can look dark at the absolute divider cutoff. Require a stroke against both flanks. */
    static boolean contrastedDivider(MeasureRegion bar, float cut, byte[] source,
            int width, int height, float gap) {
        int center = Math.round(cut * width), radius = Math.round(gap * .42f);
        int top = Math.round(bar.top() * height + gap), bottom = Math.round(bar.bottom() * height - gap);
        int mid = (top + bottom) / 2, flank = Math.round(gap * .45f);
        if (center - radius - flank < 0 || center + radius + flank >= width || top < 0
                || bottom >= height || bottom <= top) return false;
        for (int x = center - radius; x <= center + radius; x++) {
            int upper = 0, lower = 0;
            for (int y = top; y <= bottom; y++) {
                int at = y * width + x;
                int dark = Math.min(source[at] & 255, Math.min(source[at - 1] & 255, source[at + 1] & 255));
                int surround = Math.min(source[at - flank] & 255, source[at + flank] & 255);
                if (dark >= 158 || surround - dark < 18) continue;
                if (y < mid) upper++;
                else lower++;
            }
            if (upper >= (mid - top) * .65f && lower >= (bottom - mid + 1) * .65f) return true;
        }
        return false;
    }

    /** Corroborate a decoded rest with localized ink above and below its center. */
    private static boolean restBody(ScoreRestEvent rest, MeasureRegion bar, byte[] source,
            int width, int height, float gap) {
        int x = Math.round((bar.left() + rest.positionInMeasure() * widthOf(bar)) * width);
        int y = Math.round(rest.pageY() * height), spread = Math.round(gap * .55f);
        int flank = Math.round(gap * 1.05f), halfHeight = Math.round(rest.pageHeight() * height * .5f);
        if (halfHeight < .55f * gap || halfHeight > 1.55f * gap || x - flank < 0 || x + flank >= width
                || y - halfHeight < 0 || y + halfHeight >= height) return false;
        int above = 0, below = 0;
        for (int dy = -halfHeight; dy <= halfHeight; dy++) {
            int center = (y + dy) * width + x;
            int surround = Math.min(source[center - flank] & 255, source[center + flank] & 255);
            int ink = 0;
            for (int dx = -spread; dx <= spread; dx++) {
                int pixel = source[center + dx] & 255;
                if (pixel < 150 && surround - pixel >= 18) ink++;
            }
            if (ink < 2) continue;
            if (dy < 0) above++;
            else below++;
        }
        return Math.min(above, below) >= gap * .22f;
    }

    static boolean opposedEighthPairsBar(List<MeasureRegion> regions, List<ScoreNoteEvent> notes,
            int measure, int rowStart, int rowEnd, byte[] gray, byte[] source, int width, int height) {
        if (notes.size() != 13) return false;
        var rhythm = OpposedSixteenthVoice.eighthsOverSixteenths(lane(notes, 0));
        var lower = lane(notes, 1);
        if (rhythm == null || lower.size() != 1) return false;
        var bass = lower.get(0);
        if (!ordinary(bass) || bass.beamCount() != 0 || bass.unbeamedDurationBeats() != 2
                || bass.augmentationDots() != 0 || bass.stemDirection() == 0
                || Math.abs(bass.positionInMeasure() - rhythm.sixteenths().get(0).positionInMeasure()) > .05f)
            return false;
        var bar = regions.get(measure);
        float gap = rhythm.gap(height);
        if (gap < 9 || gap > 27) return false;
        float left = measure == rowStart ? bar.left() : (regions.get(measure - 1).right() + bar.left()) * .5f;
        float right = measure + 1 == rowEnd ? bar.right() : (bar.right() + regions.get(measure + 1).left()) * .5f;
        return WrittenThreeBeatSpans.separator(bar, left, gray, source, width, height)
                && WrittenThreeBeatSpans.separator(bar, right, gray, source, width, height)
                && (pairedOpenHalf(bass, bar, gray, gray, width, height, gap)
                        || closedHalfPocket(bass, bar, gray, gray, width, height, gap))
                && OpposedSixteenthVoice.sourceStem(bass, bar, source, width, height, gap,
                        bass.stemDirection()) != null
                && rhythm.printedRails(bar, source, width, height, gap);
    }

    private static void applyRepeatedRestRuns(ScorePageInterpretation score, List<List<ScoreNoteEvent>> bars,
            float[] spans, int start, int end, int rowEnd, byte[] gray, byte[] source, int width, int height) {
        var run = new ArrayList<WrittenAlternatingRestSpans.RestPair>();
        for (int bar = start; bar <= end; bar++) {
            var pair = bar < end && spans[bar] == 4
                    ? alternatingUpperRestBar(score, bars.get(bar), bar, gray, source, width, height) : null;
            if (pair != null && restRunDivider(score.measures(), bar, rowEnd, gray, source, width, height)) {
                run.add(pair);
                continue;
            }
            if (run.size() >= 3 && run.stream().filter(WrittenAlternatingRestSpans.RestPair::bothAttacks).count() >= 3
                    && run.stream().filter(p -> !p.bothAttacks()).count() <= 1
                    && (run.get(0).bar() == start
                            || restRunDivider(score.measures(), run.get(0).bar() - 1, rowEnd, gray, source, width, height))
                    && WrittenAlternatingRestSpans.repeatedUpperRests(score, run, gray, source, width, height))
                Arrays.fill(spans, run.get(0).bar(), bar, 2);
            run.clear();
        }
    }

    private static boolean restRunDivider(List<MeasureRegion> regions, int bar, int rowEnd,
            byte[] gray, byte[] source, int width, int height) {
        var region = regions.get(bar);
        float cut = bar + 1 == rowEnd ? region.right() : (region.right() + regions.get(bar + 1).left()) * .5f;
        return WrittenThreeBeatSpans.separator(region, cut, gray, source, width, height);
    }

    private static WrittenAlternatingRestSpans.RestPair alternatingUpperRestBar(ScorePageInterpretation score,
            List<ScoreNoteEvent> notes, int measure, byte[] gray, byte[] source, int width, int height) {
        var upper = lane(notes, 0);
        var lower = lane(notes, 1);
        // A detached upper attack may lose its flag in segmentation. Only the repeated
        // printed rests and complete bass eighths decide the span.
        if (upper.size() < 2 || lower.size() != 4 || !score.tremoloSource().pairs().isEmpty()
                || notes.stream().anyMatch(n -> !ordinary(n, n.staffIndex() == 0)
                        || n.augmentationDots() != 0 || n.beamCount() > 2
                        || n.beamCount() == 0 && (n.staffIndex() != 0 || n.stemDirection() == 0 || n.unbeamedDurationBeats() != 1))
                || lower.stream().anyMatch(n -> n.beamCount() != 1)) return null;

        float a = lower.get(0).positionInMeasure(), b = lower.get(1).positionInMeasure();
        float c = lower.get(2).positionInMeasure(), d = lower.get(3).positionInMeasure();
        float step = (d - a) / 3;
        if (a > .22f || step < .17f || step > .28f || Math.abs(b - a - step) > .21f * step
                || Math.abs(d - c - step) > .21f * step || (1 - d) / step < .55f || (1 - d) / step > 1.2f)
            return null;

        boolean atSecond = false, atFourth = false;
        for (var note : upper) {
            if (Math.abs(note.positionInMeasure() - b) <= .04f) atSecond = true;
            else if (Math.abs(note.positionInMeasure() - d) <= .04f) atFourth = true;
            else return null;
        }
        for (var rest : score.rests()) {
            if (rest.measureIndex() == measure && (rest.staffIndex() != 0 || rest.staffCount() != 2
                    || rest.kind() != ScoreRestEvent.Kind.LITERAL || rest.durationBeats() != .5
                    || Math.abs(rest.positionInMeasure() - a) > .04f && Math.abs(rest.positionInMeasure() - c) > .04f))
                return null;
        }
        var region = score.measures().get(measure);
        float gap = (region.bottom() - region.top()) * height / 21;
        if (gap < 9 || gap > 27 || !attachedEighthPair(lower.get(0), lower.get(1), region, gray, source, width, height, gap)
                || !attachedEighthPair(lower.get(2), lower.get(3), region, gray, source, width, height, gap)) return null;
        return new WrittenAlternatingRestSpans.RestPair(measure, a, c, atSecond && atFourth);
    }

    static boolean attachedEighthPair(ScoreNoteEvent first, ScoreNoteEvent second, MeasureRegion bar,
            byte[] gray, byte[] source, int width, int height, float gap) {
        int direction = first.stemDirection();
        if (direction == 0 || direction != second.stemDirection()) return false;
        var a = new EighthColumn(first.positionInMeasure(), List.of(first));
        var b = new EighthColumn(second.positionInMeasure(), List.of(second));
        return printedMixedPair(a, b, bar, gray, width, height, gap, direction)
                && (gray == source || printedMixedPair(a, b, bar, source, width, height, gap, direction));
    }


    private static boolean opposedSixteenthRow(ScorePageInterpretation score, List<List<ScoreNoteEvent>> bars,
            BitSet restBars, float[] spans, int start, int end, int rowEnd,
            byte[] gray, byte[] source, int width, int height) {
        int upperClosed = 0;
        int opposed = 0;
        int paired = 0;
        for (int i = start; i < end; i++) {
            if (spans[i] != 4 || restBars.get(i)) return false;
            var notes = bars.get(i);
            var clock = OpposedSixteenthVoice.find(lane(notes, 1));
            if (clock == null) return false;
            var upper = lane(notes, 0);
            if (upper.isEmpty() || upper.stream().anyMatch(n -> !ordinary(n))) return false;
            if (clock.upperCloses(upper)) upperClosed++;
            var bar = score.measures().get(i);
            int rails = clock.printedRails(bar, gray, width, height);
            if (gray != source) rails &= clock.printedRails(bar, source, width, height);
            if (rails == 0) return false;
            if ((rails & (rails >> 2)) != 0) opposed++;
            if ((rails & 3) == 3 || (rails & 12) == 12) paired++;
        }
        int repeated = end - start - 1;
        return upperClosed >= repeated && opposed >= repeated && paired >= repeated
                && printedSeparators(score.measures(), start, end, rowEnd, gray, source, width, height);
    }


    private static float widthOf(MeasureRegion bar) {
        return bar.right() - bar.left();
    }

    private static boolean qualifies(ScorePageInterpretation score, List<List<ScoreNoteEvent>> bars,
            BitSet restBars, float[] spans, int start, int musicEnd, int end,
            byte[] gray, byte[] source, int width, int height) {
        var regions = score.measures();
        int verifiedSustains = 0;
        for (int i = start; i < musicEnd; i++) {
            var notes = bars.get(i);
            if (spans[i] != 4 || restBars.get(i) || notes.stream().anyMatch(n -> !ordinary(n)))
                return false;
            var upper = lane(notes, 0);
            var lower = lane(notes, 1);
            if (upper.isEmpty() || lower.isEmpty()
                    || upper.get(0).positionInMeasure() > .22f
                    || Math.abs(upper.get(0).positionInMeasure() - lower.get(0).positionInMeasure()) > CHORD)
                return false;
            var bar = regions.get(i);
            if (i == start) {
                if (!dottedOpening(upper) || !dottedOpening(lower)) return false;
            } else {
                var attacks = upperAttacks(upper);
                if (attacks.isEmpty() || !supportsLowerLane(lower, attacks)) return false;
                if (visibleOpeningHalfDyad(lower, bar, gray, source, width, height))
                    verifiedSustains++;
            }
        }
        if (verifiedSustains < 2 || !hasRepeatedTwoRailGroups(score, start + 1, musicEnd))
            return false;
        return printedSeparators(regions, start, musicEnd, end, gray, source, width, height);
    }

    private static boolean printedSeparators(List<MeasureRegion> regions, int start, int musicEnd, int end,
            byte[] gray, byte[] source, int width, int height) {
        for (int i = start; i < musicEnd - 1; i++) {
            var bar = regions.get(i);
            var next = regions.get(i + 1);
            if (!WrittenThreeBeatSpans.separator(bar, (bar.right() + next.left()) * .5f,
                    gray, source, width, height)) return false;
        }
        var last = regions.get(musicEnd - 1);
        float edge = musicEnd < end
                ? (last.right() + regions.get(musicEnd).left()) * .5f
                : last.right();
        return WrittenThreeBeatSpans.separator(last, edge, gray, source, width, height);
    }

    /** Repeated beamed triplets can be unnumbered once two regular bass beats establish the pulse. */
    private static boolean unnumberedTripletRow(ScorePageInterpretation score,
            List<List<ScoreNoteEvent>> bars, BitSet restBars, float[] spans, int start, int end, int rowEnd,
            byte[] gray, byte[] source, int width, int height) {
        int quarterBars = 0, halfBars = 0, visibleGroups = 0, ambiguousBassBars = 0;
        var regions = score.measures();
        for (int i = start; i < end; i++) {
            var notes = bars.get(i);
            if (spans[i] != 4 || restBars.get(i) || notes.stream().anyMatch(n -> !ordinary(n)
                    || n.staffIndex() < 0 || n.staffIndex() > 1 || n.augmentationDots() != 0
                    || n.tiedFromPrevious())) return false;
            var upper = unnumberedTripletColumns(lane(notes, 0));
            if (upper.isEmpty()) return false;
            var lower = lane(notes, 1);
            if (lower.isEmpty()) return false;
            var bar = regions.get(i);
            float gap = chordGap(upper.get(0), height);
            if (gap < 10 || gap > 26) gap = (bar.bottom() - bar.top()) * height / 19;
            if (gap < 10 || gap > 26) return false;
            if (lower.stream().anyMatch(n -> n.beamCount() != 0)) return false;
            float first = upper.get(0).position(), second = upper.get(3).position();
            if (lower.stream().allMatch(n -> n.unbeamedDurationBeats() == 2
                    && Math.abs(n.positionInMeasure() - first) <= .055f)) {
                boolean half = false;
                for (var note : lower)
                    if (note.stemDirection() != 0 && (pairedOpenHalf(note, bar, gray, source, width, height, gap)
                            || closedHalfPocket(note, bar, gray, source, width, height, gap))) half = true;
                if (!half) return false;
                halfBars++;
            } else {
                boolean opening = false, middle = false, possibleDot = false;
                float lastX = bar.right() * width;
                for (var note : lower) {
                    if (note.unbeamedDurationBeats() != 1) return false;
                    boolean atOpening = Math.abs(note.positionInMeasure() - first) <= .045f;
                    boolean atMiddle = Math.abs(note.positionInMeasure() - second) <= .045f;
                    if (!atOpening && !atMiddle) return false;
                    possibleDot |= hasContraryDot(note, bar, gray, source, width, height, gap,
                            atOpening ? (bar.left() + second * widthOf(bar)) * width : lastX);
                    opening |= atOpening;
                    middle |= atMiddle;
                }
                if (!opening || !middle) return false;
                // Near ledger or slur ink can leave one bass bar optically ambiguous.
                if (possibleDot) {
                    if (++ambiguousBassBars > 1) return false;
                } else quarterBars++;
            }
            if (tripletRails(upper, bar, gray, width, height, gap)
                    && (gray == source || tripletRails(upper, bar, source, width, height, gap))) visibleGroups++;
        }
        return quarterBars >= 2 && halfBars >= 1 && visibleGroups >= Math.max(2, (end - start) / 2)
                && printedSeparators(regions, start, end, rowEnd, gray, source, width, height);
    }

    private static List<EighthColumn> unnumberedTripletColumns(List<ScoreNoteEvent> upper) {
        var columns = new ArrayList<EighthColumn>(6);
        for (var note : upper) {
            if (note.stemDirection() < 0 || note.beamCount() > 1) return List.of();
            float pos = note.positionInMeasure();
            if (columns.isEmpty() || pos - columns.get(columns.size() - 1).position() > .036f) {
                if (columns.size() == 6) return List.of();
                columns.add(new EighthColumn(pos, new ArrayList<>()));
            }
            columns.get(columns.size() - 1).notes().add(note);
        }
        if (columns.size() != 6 || columns.get(0).position() > .20f || columns.get(5).position() < .78f)
            return List.of();
        for (int i = 0; i < 6; i++) {
            var column = columns.get(i);
            if (column.notes().stream().noneMatch(n -> n.beamCount() == 1)
                    || column.notes().stream().noneMatch(n -> n.stemDirection() == 1))
                return List.of();
            if (i > 0) {
                float distance = column.position() - columns.get(i - 1).position();
                if (distance < .10f || distance > .23f) return List.of();
            }
        }
        return columns;
    }

    private static boolean tripletRails(List<EighthColumn> columns, MeasureRegion bar,
            byte[] gray, int width, int height, float gap) {
        for (int i = 1; i < columns.size(); i++) {
            boolean linked = printedMixedPair(columns.get(i - 1), columns.get(i), bar, gray, width, height, gap, 1);
            if (linked == (i == 3)) return false;
        }
        return true;
    }

    private static boolean closedHalfPocket(ScoreNoteEvent note, MeasureRegion bar,
            byte[] gray, byte[] source, int width, int height, float gap) {
        float x = headX(note, bar, width), y = note.pageY() * height;
        return PrintedCadenceDurations.hollowPocket(gray, width, height, x, y, gap)
                && (gray == source || PrintedCadenceDurations.hollowPocket(source, width, height, x, y, gap));
    }

    private static boolean hasContraryDot(ScoreNoteEvent note, MeasureRegion bar, byte[] gray,
            byte[] source, int width, int height, float gap, float nextX) {
        float x = headX(note, bar, width), y = note.pageY() * height;
        return WrappedTripletDotInk.singleAugmentationCore(gray, width, height, x, y, nextX, gap) != null
                || (gray != source && WrappedTripletDotInk.singleAugmentationCore(
                        source, width, height, x, y, nextX, gap) != null);
    }

    /** Two independently beamed eighth voices can close a row over longer simultaneous notes. */
    private static boolean parallelEighthRow(ScorePageInterpretation score,
            List<List<ScoreNoteEvent>> bars, BitSet restBars, float[] spans, int start, int end, int rowEnd,
            byte[] gray, byte[] source, int width, int height) {
        int opposedUpper = 0, visibleHalves = 0;
        for (int i = start; i < end; i++) {
            var notes = bars.get(i);
            if (spans[i] != 4 || restBars.get(i) || notes.stream().anyMatch(n -> !ordinary(n))) return false;
            var bar = score.measures().get(i);
            var upper = lane(notes, 0);
            var lower = lane(notes, 1);
            var columns = fourEighthColumns(upper);
            if (columns.isEmpty()) return false;
            float estimate = (bar.bottom() - bar.top()) * height / 22;
            if (estimate < 9 || estimate > 28) return false;
            var anchor = columns.get(0).notes().stream().filter(n -> n.stemDirection() == 1)
                    .min(Comparator.comparingDouble(ScoreNoteEvent::pageY)).orElse(null);
            if (anchor == null) return false;
            float x = headX(anchor, bar, width);
            var sourceRules = PrintedDirectionStaff.printedRules(source, width, height, x,
                    anchor.pageY() * height + anchor.staffStep() * estimate * .5f, estimate);
            if (sourceRules == null) return false;
            float gap = sourceRules[1];
            var lowerColumns = lowerEighthColumns(lower, columns);
            if (lowerColumns.isEmpty()
                    || !pairedRail(columns, bar, gray, source, width, height, gap, 1, false)
                    || !pairedRail(lowerColumns, bar, gray, source, width, height, gap, 1, true))
                return false;
            if (pairedRail(columns, bar, gray, source, width, height, gap, -1, false)) opposedUpper++;
            if (lower.stream().anyMatch(n -> half(n) && n.stemDirection() == -1
                    && Math.abs(n.positionInMeasure() - columns.get(0).position()) <= .085f
                    && pairedOpenHalf(n, bar, gray, source, width, height, gap))) visibleHalves++;
        }
        return opposedUpper >= 2 && visibleHalves >= 2
                && printedSeparators(score.measures(), start, end, rowEnd, gray, source, width, height);
    }

    /** Each staff independently fills the same four eighth slots, including through sustained chords. */
    private static boolean mixedEighthQuarterRow(ScorePageInterpretation score, List<List<ScoreNoteEvent>> bars,
            BitSet restBars, float[] spans, int start, int end, int rowEnd,
            byte[] gray, byte[] source, int width, int height) {
        int mixedBars = 0;
        int beamedStaves = 0;
        for (int i = start; i < end; i++) {
            var notes = bars.get(i);
            if (spans[i] != 4 || restBars.get(i) || notes.stream().anyMatch(n -> !ordinary(n)
                    || n.augmentationDots() != 0 || mixedDuration(n) == 0)) return false;
            var columns = new ArrayList<EighthColumn>();
            for (var note : notes.stream().sorted(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure))
                    .toList()) {
                if (columns.isEmpty() || note.positionInMeasure() - columns.get(columns.size() - 1).position() > CHORD)
                    columns.add(new EighthColumn(note.positionInMeasure(), new ArrayList<>()));
                columns.get(columns.size() - 1).notes().add(note);
            }
            if (columns.size() < 2 || columns.size() > 4 || columns.get(0).position() > .23f) return false;
            var slots = mixedSlots(columns);
            if (slots == null) return false;
            var upper = mixedSchedule(columns, slots, 0);
            var lower = mixedSchedule(columns, slots, 1);
            if (upper == null || lower == null) return false;
            var bar = score.measures().get(i);
            int staffMask = 0;
            if (printedMixedPair(columns, slots, upper, 0, bar, gray, source, width, height)) staffMask |= 1;
            if (printedMixedPair(columns, slots, lower, 1, bar, gray, source, width, height)) staffMask |= 2;
            if (staffMask != 0) mixedBars++;
            beamedStaves |= staffMask;
        }
        return mixedBars >= 2 && beamedStaves == 3
                && printedSeparators(score.measures(), start, end, rowEnd, gray, source, width, height);
    }

    private static int mixedDuration(ScoreNoteEvent note) {
        if (note.beamCount() == 1 && note.unbeamedDurationBeats() == 0) return 1;
        if (note.beamCount() == 0 && note.unbeamedDurationBeats() == 1) return 2;
        return 0;
    }

    private static int[] mixedSlots(List<EighthColumn> columns) {
        float first = columns.get(0).position();
        float last = columns.get(columns.size() - 1).position();
        int finalSpan = columns.get(columns.size() - 1).notes().stream().mapToInt(WrittenTwoBeatSpans::mixedDuration)
                .max().orElseThrow();
        int lastSlot = 4 - finalSpan;
        float slotWidth = (last - first) / lastSlot;
        float closeRatio = (1 - last) / (slotWidth * finalSpan);
        if (closeRatio < .42f || closeRatio > .98f) return null;
        int[] slots = new int[columns.size()];
        for (int i = 1; i < slots.length; i++) {
            float relative = (columns.get(i).position() - first) / slotWidth;
            slots[i] = Math.round(relative);
            if (slots[i] >= 4 || slots[i] <= slots[i - 1] || Math.abs(relative - slots[i]) > .20f) return null;
        }
        return slots;
    }

    private static int[] mixedSchedule(List<EighthColumn> columns, int[] slots, int staff) {
        int[] durations = new int[4];
        for (int i = 0; i < slots.length; i++) {
            int slot = slots[i];
            for (var note : columns.get(i).notes()) {
                if (note.staffIndex() != staff) continue;
                int length = mixedDuration(note);
                if (slot + length > durations.length) return null;
                durations[slot] |= length;
            }
        }
        int[] advances = new int[4];
        for (int slot = advances.length - 1; slot >= 0; slot--) {
            if ((durations[slot] & 1) != 0 && (slot == 3 || advances[slot + 1] != 0)) advances[slot] = 1;
            else if ((durations[slot] & 2) != 0 && (slot == 2 || advances[slot + 2] != 0)) advances[slot] = 2;
        }
        return advances[0] == 0 ? null : advances;
    }

    private static boolean printedMixedPair(List<EighthColumn> columns, int[] slots, int[] advances,
            int staff, MeasureRegion bar, byte[] gray, byte[] source, int width, int height) {
        // Find an eighth pair alongside a quarter in the same complete voice.
        int start;
        if (advances[0] == 1 && advances[1] == 1 && advances[2] == 2) start = 0;
        else if (advances[0] == 2 && advances[2] == 1 && advances[3] == 1) start = 2;
        else return false;
        int column = Arrays.binarySearch(slots, start);
        var first = mixedEighths(columns.get(column), staff);
        var second = mixedEighths(columns.get(column + 1), staff);
        float gap = chordGap(first, height);
        if (gap == 0) gap = chordGap(second, height);
        if (gap < 9 || gap > 28) return false;
        for (var anchor : first.notes()) {
            int direction = anchor.stemDirection();
            if (direction == 0) continue;
            if (printedMixedPair(first, second, bar, gray, width, height, gap, direction)
                    && (gray == source || printedMixedPair(first, second, bar, source,
                            width, height, gap, direction))) return true;
        }
        return false;
    }

    private static float chordGap(EighthColumn column, int height) {
        var low = column.notes().stream().min(Comparator.comparingInt(ScoreNoteEvent::staffStep)).orElse(null);
        var high = column.notes().stream().max(Comparator.comparingInt(ScoreNoteEvent::staffStep)).orElse(null);
        if (low == null || high.staffStep() - low.staffStep() < 2) return 0;
        return 2 * height * (low.pageY() - high.pageY()) / (high.staffStep() - low.staffStep());
    }

    private static EighthColumn mixedEighths(EighthColumn column, int staff) {
        return new EighthColumn(column.position(), column.notes().stream()
                .filter(n -> n.staffIndex() == staff && mixedDuration(n) == 1).toList());
    }

    private static boolean printedMixedPair(EighthColumn first, EighthColumn second, MeasureRegion bar,
            byte[] gray, int width, int height, float gap, int direction) {
        var left = railEndpoint(first, bar, gray, width, height, gap, direction, false);
        var right = railEndpoint(second, bar, gray, width, height, gap, direction, false);
        int inset = Math.max(1, Math.round(gap * .28f)) * direction;
        return left != null && right != null && left.x() < right.x()
                && BeamInkConnectivity.connected(gray, width, height,
                        left.x(), left.endY() + inset, right.x(), right.endY() + inset, gap);
    }

    private record EighthColumn(float position, List<ScoreNoteEvent> notes) {}

    private static List<EighthColumn> fourEighthColumns(List<ScoreNoteEvent> upper) {
        var columns = new ArrayList<EighthColumn>(4);
        int held = 0;
        for (var note : upper) {
            if (half(note)) {
                if (!columns.isEmpty() || ++held > 2) return List.of();
                continue;
            }
            if (note.beamCount() != 1 || note.augmentationDots() != 0) return List.of();
            float position = note.positionInMeasure();
            if (columns.isEmpty() || position - columns.get(columns.size() - 1).position() > .036f)
                columns.add(new EighthColumn(position, new ArrayList<>()));
            columns.get(columns.size() - 1).notes().add(note);
        }
        if (columns.size() != 4 || columns.get(0).position() > .23f || columns.get(3).position() < .72f)
            return List.of();
        for (int i = 0; i < columns.size(); i++) {
            var column = columns.get(i);
            if (column.notes().size() < 2 || column.notes().size() > 3) return List.of();
            if (i > 0) {
                float distance = column.position() - columns.get(i - 1).position();
                if (distance < .17f || distance > .33f) return List.of();
            }
        }
        return columns;
    }

    /** The held voice may push the filled opening head slightly to the right. */
    private static List<EighthColumn> lowerEighthColumns(List<ScoreNoteEvent> lower, List<EighthColumn> upper) {
        var result = new ArrayList<EighthColumn>(4);
        for (var column : upper) result.add(new EighthColumn(column.position(), new ArrayList<>()));
        int openingHalves = 0;
        for (var note : lower) {
            if (note.augmentationDots() > 0 || note.stemDirection() == 0) return List.of();
            int slot = -1;
            for (int i = 0; i < upper.size(); i++)
                if (Math.abs(note.positionInMeasure() - upper.get(i).position()) <= (i == 0 ? .085f : .04f))
                    slot = i;
            if (slot < 0) return List.of();
            if (note.stemDirection() == 1) {
                if (note.beamCount() != 1 && !(slot == 0 && half(note))) return List.of();
                result.get(slot).notes().add(note);
            } else if (half(note)) {
                if (slot != 0 || ++openingHalves > 2) return List.of();
            } else if (note.beamCount() > 1 || ScoreNoteTiming.writtenDurationBeats(note) > 1) {
                return List.of();
            }
        }
        return result.stream().allMatch(c -> c.notes().size() == 1) ? result : List.of();
    }

    private static boolean pairedRail(List<EighthColumn> columns, MeasureRegion bar,
            byte[] gray, byte[] source, int width, int height, float gap, int direction, boolean displaced) {
        return completeRail(columns, bar, gray, width, height, gap, direction, displaced)
                && (gray == source || completeRail(columns, bar, source, width, height, gap, direction, displaced));
    }

    private record RailJoint(int x, int y) {}

    private static boolean completeRail(List<EighthColumn> columns, MeasureRegion bar,
            byte[] gray, int width, int height, float gap, int direction, boolean displaced) {
        int inset = Math.max(1, Math.round(gap * .28f)) * direction;
        var first = railEndpoint(columns.get(0), bar, gray, width, height, gap, direction, displaced);
        var last = railEndpoint(columns.get(3), bar, gray, width, height, gap, direction, false);
        if (first == null || last == null || first.x() >= last.x()) return false;
        var start = new RailJoint(first.x(), first.endY() + inset);
        var end = new RailJoint(last.x(), last.endY() + inset);
        RailJoint previous = start;
        for (int i = 1; i < 4; i++) {
            var exact = i == 3 ? last : railEndpoint(columns.get(i), bar, gray, width, height, gap, direction, false);
            var next = exact == null
                    ? softMiddleJoint(columns.get(i), bar, gray, width, height, gap, direction, start, end)
                    : new RailJoint(exact.x(), exact.endY() + inset);
            if (next == null || !BeamInkConnectivity.connected(gray, width, height,
                    previous.x(), previous.y(), next.x(), next.y(), gap)) return false;
            previous = next;
        }
        return true;
    }

    /** A faint section inside a shaft can survive as one attached vertical stroke. */
    private static RailJoint softMiddleJoint(EighthColumn column, MeasureRegion bar,
            byte[] gray, int width, int height, float gap, int direction, RailJoint start, RailJoint end) {
        for (var n : column.notes()) {
            if (n.stemDirection() != direction) continue;
            int center = Math.round(headX(n, bar, width));
            int head = Math.round(n.pageY() * height);
            if (head < 0 || head >= height) continue;
            for (int d = Math.round(.27f * gap); d <= Math.round(.93f * gap); d++) {
                int x = center + direction * d;
                if (x <= start.x() || x >= end.x() || x < 0 || x >= width
                        || (gray[head * width + x] & 255) >= 175) continue;
                int rail = Math.round(start.y() + (end.y() - start.y()) * (x - start.x())
                        / (float) (end.x() - start.x()));
                int length = (head - rail) * direction;
                if (rail < 0 || rail >= height || length < gap * 2.1f || length > gap * 6
                        || (gray[rail * width + x] & 255) >= 175) continue;
                int ink = 0;
                for (int y = Math.min(rail, head); y <= Math.max(rail, head); y++)
                    if ((gray[y * width + x] & 255) < 175) ink++;
                if (ink >= (length + 1) * .81f) return new RailJoint(x, rail);
            }
        }
        return null;
    }
    private static PairedTremoloInk.Stem railEndpoint(EighthColumn column, MeasureRegion bar,
            byte[] gray, int width, int height, float gap, int direction, boolean displaced) {
        for (var n : column.notes()) {
            if (n.stemDirection() != direction) continue;
            float x = headX(n, bar, width), y = n.pageY() * height;
            var endpoint = PairedTremoloInk.stem(gray, width, height, x, y, gap, direction);
            if (endpoint == null && displaced)
                endpoint = PairedTremoloInk.stem(gray, width, height, x + gap * .36f, y, gap, direction);
            if (endpoint != null) return endpoint;
        }
        return null;
    }

    private static float headX(ScoreNoteEvent note, MeasureRegion bar, int width) {
        return (bar.left() + note.positionInMeasure() * widthOf(bar)) * width;
    }

    /** A diagonal hollow note can have two thin rim gaps after scanning. */
    static boolean pairedOpenHalf(ScoreNoteEvent n, MeasureRegion bar,
            byte[] gray, byte[] source, int width, int height, float gap) {
        float x = headX(n, bar, width), y = n.pageY() * height;
        if (x < gap || x >= width - gap || y < gap || y >= height - gap) return false;
        for (int dx = -4; dx <= 4; dx++)
            for (int dy = -4; dy <= 4; dy++)
                if (openHalfRims(gray, width, x + dx * gap * .05f, y + dy * gap * .05f, gap)
                        && (gray == source || openHalfRims(source, width,
                                x + dx * gap * .05f, y + dy * gap * .05f, gap)))
                    return true;
        return false;
    }

    private static boolean openHalfRims(byte[] gray, int width, float x, float y, float gap) {
        int middle = 0, upper = 0, lower = 0;
        for (int along = -7; along <= 7; along += 2) {
            float u = along * .05f;
            for (int across = -1; across <= 1; across++) {
                float v = across * .045f;
                if (diagonalSample(gray, width, x, y, gap, u, v) > 200) middle++;
                if (diagonalSample(gray, width, x, y, gap, u, -.23f + across * .04f) < 170) upper++;
                if (diagonalSample(gray, width, x, y, gap, u, .23f + across * .04f) < 170) lower++;
            }
        }
        return middle >= 21 && Math.min(upper, lower) >= 6;
    }

    private static int diagonalSample(byte[] gray, int width, float x, float y, float gap, float u, float v) {
        int xx = Math.round(x + (u + .52f * v) * gap), yy = Math.round(y + (v - .70f * u) * gap);
        return gray[yy * width + xx] & 255;
    }

    private static boolean ordinary(ScoreNoteEvent n) {
        return ordinary(n, false);
    }

    private static boolean ordinary(ScoreNoteEvent n, boolean allowSingleNoteTremolo) {
        return n.staffCount() == 2 && n.kind() == ScoreNoteEvent.Kind.PITCHED
                && n.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && !n.crossStaffBeam() && n.tupletDivisor() == 1
                && n.leadingRestBeats() == 0 && n.followingRestBeats() == 0
                && (n.articulations() & NoteOrnament.GRACE) == 0
                && (allowSingleNoteTremolo || NoteOrnament.tremoloBeams(n.articulations()) == 0);
    }

    private static List<ScoreNoteEvent> lane(List<ScoreNoteEvent> notes, int staff) {
        return notes.stream().filter(n -> n.staffIndex() == staff)
                .sorted(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure)).toList();
    }

    private static boolean dottedOpening(List<ScoreNoteEvent> notes) {
        float first = notes.get(0).positionInMeasure();
        int headCount = 0, dots = 0;
        while (headCount < notes.size() && notes.get(headCount).positionInMeasure() - first <= CHORD) {
            var n = notes.get(headCount++);
            if (n.beamCount() != 0 || n.unbeamedDurationBeats() != 1 || n.augmentationDots() > 1)
                return false;
            dots += n.augmentationDots();
        }
        if (headCount < 2 || dots * 4 < headCount * 3 || notes.size() - headCount < 2) return false;
        float closing = notes.get(headCount).positionInMeasure();
        return closing >= .50f && notes.subList(headCount, notes.size()).stream().allMatch(n ->
                n.positionInMeasure() - closing <= CHORD && n.beamCount() == 1 && n.augmentationDots() == 0);
    }

    /** Complete one-voice upper lane containing seven or eight distinct attacks. */
    private static List<Attack> upperAttacks(List<ScoreNoteEvent> notes) {
        var attacks = new ArrayList<Attack>();
        double elapsed = 0;
        for (var note : notes) {
            int beams = note.beamCount();
            if (note.augmentationDots() != 0 || beams < 1 || beams > 2 || note.stemDirection() == 0)
                return List.of();
            double duration = beams == 1 ? .5 : .25;
            if (!attacks.isEmpty()) {
                var last = attacks.get(attacks.size() - 1);
                if (note.positionInMeasure() - last.position() <= CHORD) {
                    if (attacks.size() != 1 || duration != last.duration()) return List.of();
                    continue;
                }
            }
            attacks.add(new Attack(note.positionInMeasure(), elapsed, duration));
            elapsed += duration;
        }
        return elapsed == 2 && attacks.size() >= 7
                && attacks.get(attacks.size() - 1).position() >= .70f ? attacks : List.of();
    }

    private record Attack(float position, double start, double duration) {}

    private static boolean half(ScoreNoteEvent note) {
        return note.beamCount() == 0 && note.unbeamedDurationBeats() == 2 && note.augmentationDots() == 0;
    }

    private static boolean supportsLowerLane(List<ScoreNoteEvent> notes, List<Attack> upper) {
        float first = upper.get(0).position();
        int halfHeads = 0;
        int pitch = Integer.MIN_VALUE;
        for (var note : notes) {
            if (half(note)) {
                if (Math.abs(note.positionInMeasure() - first) > CHORD || note.staffStep() == pitch)
                    return false;
                pitch = note.staffStep();
                halfHeads++;
            } else {
                double duration = ScoreNoteTiming.writtenDurationBeats(note);
                if (duration <= 0 || duration > 1 || upper.stream().noneMatch(a ->
                        Math.abs(a.position() - note.positionInMeasure()) <= CHORD
                                && a.start() + duration <= 2)) return false;
            }
        }
        return halfHeads == 2;
    }

    private static boolean visibleOpeningHalfDyad(List<ScoreNoteEvent> lower, MeasureRegion bar,
            byte[] gray, byte[] source, int width, int height) {
        float gap = (bar.bottom() - bar.top()) * height / 20;
        if (gap < 9 || gap > 27) return false;
        for (var note : lower) {
            if (!half(note)) continue;
            float x = (bar.left() + note.positionInMeasure() * widthOf(bar)) * width;
            float y = note.pageY() * height;
            if (!PrintedCadenceDurations.hollowPocket(gray, width, height, x, y, gap)
                    || !PrintedCadenceDurations.hollowPocket(source, width, height, x, y, gap))
                return false;
        }
        return true;
    }

    private static boolean hasRepeatedTwoRailGroups(ScorePageInterpretation score, int start, int end) {
        int[] groups = new int[end - start];
        var notes = score.notes();
        for (var group : score.beamSource().resolve().groups()) {
            if (!group.source().bridges().equals(List.of(3, 3, 3))
                    || group.columns().stream().anyMatch(c -> !c.usable() || c.owners().size() != 1))
                continue;
            int bar = notes.get(group.columns().get(0).owners().get(0)).measureIndex();
            if (bar < start || bar >= end || group.columns().stream().map(c -> notes.get(c.owners().get(0)))
                    .anyMatch(n -> n.staffIndex() != 0 || n.measureIndex() != bar)) continue;
            groups[bar - start]++;
        }
        return Arrays.stream(groups).filter(count -> count == 2).count() >= 2;
    }
}
