// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;

/** Local playback spans proved by complete written lanes, without a printed meter decision. */
final class WrittenThreeBeatSpans {
    private static final float CHORD = .02f;

    private WrittenThreeBeatSpans() {}

    static void apply(ScorePageInterpretation score, byte[] gray, byte[] source,
            int width, int height, float[] spans) {
        if (!score.meterChanges().isEmpty() || gray == null || source == null
                || gray.length != (long) width * height
                || source.length != gray.length || spans.length != score.measures().size()) return;
        var recovered = new BitSet(spans.length);
        if (spans.length >= 3) applyCompleteRows(score, gray, source, width, height, spans, recovered);
        applyTerminalDottedHalf(score, gray, source, width, height, spans);
        for (int bar = recovered.nextSetBit(0); bar >= 0; bar = recovered.nextSetBit(bar + 1))
            spans[bar] = 3;
    }

    private static void applyCompleteRows(ScorePageInterpretation score, byte[] gray, byte[] source,
            int width, int height, float[] spans, BitSet recovered) {

        List<List<ScoreNoteEvent>> bars = new ArrayList<>(spans.length);
        boolean[][] rests = new boolean[spans.length][2];
        for (int i = 0; i < spans.length; i++) bars.add(new ArrayList<>());
        for (var note : score.notes())
            if (note.measureIndex() >= 0 && note.measureIndex() < bars.size())
                bars.get(note.measureIndex()).add(note);
        for (var rest : score.rests())
            if (rest.kind() == ScoreRestEvent.Kind.LITERAL && rest.staffCount() == 2
                    && rest.staffIndex() >= 0 && rest.staffIndex() < 2
                    && rest.measureIndex() >= 0 && rest.measureIndex() < spans.length)
                rests[rest.measureIndex()][rest.staffIndex()] = true;

        var regions = score.measures();
        for (int start = 0; start < spans.length; ) {
            int end = start + 1;
            while (end < spans.length && sameRow(regions.get(end - 1), regions.get(end))) end++;
            if (end - start >= 4 && (qualifies(regions, bars, rests, spans, start, end,
                    gray, source, width, height)
                    || mixedWrittenRow(regions, bars, score.rests(), spans, start, end,
                            gray, source, width, height))
                    || end - start >= 3 && dottedPulseRow(regions, bars, score.rests(), spans,
                            start, end, gray, source, width, height))
                Arrays.fill(spans, start, end, 3);
            else if (end - start >= 3) {
                applyPairedLiteralRuns(regions, bars, score.rests(), spans, recovered, start, end, gray, source, width, height);
                applyShortPairedRuns(regions, bars, score.rests(), score.playbackDirections(),
                        spans, recovered, start, end, gray, source, width, height);
            }
            start = end;
        }
    }

    /** Two printed dotted-quarter bass beats corroborate complete compound subdivisions above. */
    private static boolean dottedPulseRow(List<MeasureRegion> regions, List<List<ScoreNoteEvent>> bars,
            List<ScoreRestEvent> rests, float[] spans, int start, int end, byte[] gray, byte[] source,
            int width, int height) {
        int matchingUpper = 0;
        for (int i = start; i < end; i++) {
            final int measure = i;
            if (spans[i] != 4 || bars.get(i).stream().anyMatch(note -> note.staffCount() != 2
                    || note.staffIndex() < 0 || note.staffIndex() > 1 || note.crossStaffBeam()
                    || note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || note.visualSize() != ScoreNoteEvent.VisualSize.FULL || note.tupletDivisor() != 1
                    || (note.articulations() & NoteOrnament.GRACE) != 0)) return false;
            var region = regions.get(i);
            var lower = lane(bars.get(i), 1);
            if (lower.size() < 2) return false;
            var barRests = rests.stream().filter(rest -> rest.measureIndex() == measure).toList();
            if (barRests.stream().anyMatch(rest -> rest.staffIndex() != 0
                    || rest.kind() != ScoreRestEvent.Kind.LITERAL)) return false;
            float first = lower.get(0).positionInMeasure();
            int split = 1;
            while (split < lower.size() && lower.get(split).positionInMeasure() - first <= .035f) split++;
            if (first > .20f || split == lower.size()) return false;
            float second = lower.get(split).positionInMeasure(), beatDistance = second - first;
            if (beatDistance < .36f || beatDistance > .58f
                    || lower.get(lower.size() - 1).positionInMeasure() - second > .036f) return false;
            if (!opticalDottedPulse(lower.subList(0, split), region, gray, source, width, height)
                    || !opticalDottedPulse(lower.subList(split, lower.size()), region, gray, source, width, height))
                return false;

            var up = lane(bars.get(i), 0);
            double[] pulses = upperCompoundPulses(up, barRests, second - .045f);
            if (pulses != null && pulses[0] == 1.5 && pulses[1] == 1.5) matchingUpper++;
            if (pulses != null && pulses[0] + pulses[1] > 3) return false;
            float cut = i + 1 < end ? (region.right() + regions.get(i + 1).left()) * .5f : region.right();
            if (!separator(region, cut, gray, source, width, height)
                    && (i + 1 < end || !separator(region, cut + .012f, gray, source, width, height)))
                return false;
        }
        return matchingUpper >= Math.max(2, (end - start + 1) / 2);
    }

    private static boolean opticalDottedPulse(List<ScoreNoteEvent> notes, MeasureRegion bar,
            byte[] gray, byte[] source, int width, int height) {
        boolean printed = false;
        for (var note : notes) {
            if (mixedWrittenDuration(note) != 1.5) return false;
            if (!printed) printed = physicalDuration(note, bar, gray, source, width, height, true);
        }
        return printed;
    }

    private static double[] upperCompoundPulses(List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests,
            float split) {
        if (notes.size() < 4) return null;
        double[] totals = new double[2];
        for (int i = 0; i < notes.size(); ) {
            float onset = notes.get(i).positionInMeasure();
            double rhythm = Double.POSITIVE_INFINITY;
            do {
                var note = notes.get(i++);
                double duration = mixedWrittenDuration(note);
                if ((duration == .25 || duration == .5) && note.stemDirection() != 0)
                    rhythm = Math.min(rhythm, duration);
            } while (i < notes.size() && notes.get(i).positionInMeasure() - onset <= .035f);
            if (!Double.isFinite(rhythm)) return null;
            totals[onset < split ? 0 : 1] += rhythm;
        }
        for (var rest : rests) {
            if (rest.durationBeats() != .25 && rest.durationBeats() != .5) return null;
            totals[rest.positionInMeasure() < split ? 0 : 1] += rest.durationBeats();
        }
        return totals;
    }

    private record LiteralColumn(float position, double onset, double duration, boolean rest) {}

    /** Repeated independently complete lanes can prove a subrun within a varied printed system. */
    private static void applyPairedLiteralRuns(List<MeasureRegion> regions, List<List<ScoreNoteEvent>> bars,
            List<ScoreRestEvent> rests, float[] spans, BitSet recovered, int start, int end,
            byte[] gray, byte[] source, int width, int height) {
        int first = start;
        for (int bar = start; bar <= end; bar++) {
            if (bar < end && spans[bar] == 4
                    && provesPairedLiteralBar(regions.get(bar), bars.get(bar), rests, bar, gray, source, width, height)
                    && literalBoundary(regions, bar, end, gray, source, width, height)) continue;
            if (bar - first >= 3 && (first == start
                    || literalBoundary(regions, first - 1, end, gray, source, width, height)))
                recovered.set(first, bar);
            first = bar + 1;
        }
    }

    private static boolean literalBoundary(List<MeasureRegion> regions, int bar, int end,
            byte[] gray, byte[] source, int width, int height) {
        var region = regions.get(bar);
        float cut = bar + 1 < end ? (region.right() + regions.get(bar + 1).left()) * .5f : region.right();
        return separator(region, cut, gray, source, width, height)
                || bar + 1 == end && separator(region, cut + .012f, gray, source, width, height);
    }

    private static boolean provesPairedLiteralBar(MeasureRegion region, List<ScoreNoteEvent> notes,
            List<ScoreRestEvent> rests, int bar, byte[] gray, byte[] source, int width, int height) {
        if (!notes.stream().allMatch(n -> n.staffCount() == 2
                && n.staffIndex() >= 0 && n.staffIndex() < 2 && !n.crossStaffBeam()
                && n.kind() == ScoreNoteEvent.Kind.PITCHED && n.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && n.tupletDivisor() == 1 && (n.articulations() & NoteOrnament.GRACE) == 0
                && NoteOrnament.tremoloBeams(n.articulations()) == 0)) return false;
        var printedRests = rests.stream().filter(n -> n.measureIndex() == bar).toList();
        if (printedRests.stream().anyMatch(r -> r.staffCount() != 2
                || r.staffIndex() < 0 || r.staffIndex() > 1 || r.kind() != ScoreRestEvent.Kind.LITERAL
                || r.durationBeats() != .25 && r.durationBeats() != .5 && r.durationBeats() != 1)) return false;
        var upper = literalLane(lane(notes, 0), printedRests, 0, false);
        var lower = literalLane(lane(notes, 1), printedRests, 1, false);
        if (upper == null || lower == null) return false;
        float gap = (region.bottom() - region.top()) * height / 20;
        float barWidth = (region.right() - region.left()) * width;
        if (Math.max(upper.get(0).position(), lower.get(0).position()) * barWidth > gap * 5)
            return false;

        int aligned = 0, complementaryRests = 0;
        for (var above : upper) {
            for (var below : lower) {
                if (above.onset() != below.onset()) continue;
                if (Math.abs(above.position() - below.position()) * barWidth > gap * .85f) return false;
                aligned++;
                if (above.rest() != below.rest()) complementaryRests++;
            }
        }
        var moving = upper.size() >= lower.size() ? upper : lower;
        if (!closesNearDivider(moving)) return false;
        if (aligned >= 2) {
            boolean longValue = upper.stream().anyMatch(column -> column.duration() >= 1.5)
                    || lower.stream().anyMatch(column -> column.duration() >= 1.5);
            return longValue ? opticalSustain(notes, 0, region, gray, source, width, height)
                    || opticalSustain(notes, 1, region, gray, source, width, height) : complementaryRests >= 2;
        }
        // A single opening chord has no later shared attack. Its own dotted hollow heads
        // must account for all three beats independently of the opposite moving staff.
        return upper.size() == 1 && lower.size() >= 2
                        && opticalSustain(notes, 0, region, gray, source, width, height)
                || lower.size() == 1 && upper.size() >= 2
                        && opticalSustain(notes, 1, region, gray, source, width, height);
    }

    private enum ShortBarProof { NONE, CLOCK_ONLY, ATTACHED_BEAM }

    /** Two independently complete pitch lanes plus repeated physical beams can certify a short run. */
    private static void applyShortPairedRuns(List<MeasureRegion> regions, List<List<ScoreNoteEvent>> bars,
            List<ScoreRestEvent> rests, List<ScorePlaybackDirection> directions,
            float[] spans, BitSet recovered, int start, int end,
            byte[] gray, byte[] source, int width, int height) {
        int first = start, beamBars = 0;
        for (int bar = start; bar <= end; bar++) {
            var proof = bar < end && spans[bar] == 4 && !recovered.get(bar)
                    ? shortPairedBar(regions.get(bar), bars.get(bar), rests, bar, directions, bar == end - 1,
                            gray, source, width, height)
                    : ShortBarProof.NONE;
            if (proof != ShortBarProof.NONE && literalBoundary(regions, bar, end, gray, source, width, height)) {
                if (proof == ShortBarProof.ATTACHED_BEAM) beamBars++;
                continue;
            }
            if (bar - first >= 3 && beamBars >= 2 && (first == start
                    || literalBoundary(regions, first - 1, end, gray, source, width, height)))
                recovered.set(first, bar);
            first = bar + 1;
            beamBars = 0;
        }
    }

    /** Distinguishes a corroborating beam from geometric agreement alone. */
    private static ShortBarProof shortPairedBar(MeasureRegion region, List<ScoreNoteEvent> notes,
            List<ScoreRestEvent> rests, int bar, List<ScorePlaybackDirection> directions, boolean rowEnd,
            byte[] gray, byte[] source, int width, int height) {
        if (!notes.stream().allMatch(n -> n.staffCount() == 2
                && n.staffIndex() >= 0 && n.staffIndex() < 2 && !n.crossStaffBeam()
                && n.kind() == ScoreNoteEvent.Kind.PITCHED && n.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && n.tupletDivisor() == n.tupletNormalNotes() && n.stemDirection() != 0
                && n.leadingRestBeats() == 0
                && (n.articulations() & NoteOrnament.GRACE) == 0
                && NoteOrnament.tremoloBeams(n.articulations()) == 0)) return ShortBarProof.NONE;
        var printedRests = rests.stream().filter(n -> n.measureIndex() == bar).toList();
        if (printedRests.size() > 1 || printedRests.stream().anyMatch(r -> r.staffCount() != 2
                || r.staffIndex() < 0 || r.staffIndex() > 1 || r.kind() != ScoreRestEvent.Kind.LITERAL
                || r.durationBeats() != .5 && r.durationBeats() != 1)) return ShortBarProof.NONE;
        var upperNotes = lane(notes, 0);
        var lowerNotes = lane(notes, 1);
        var upper = literalLane(upperNotes, printedRests, 0, true);
        var lower = literalLane(lowerNotes, printedRests, 1, true);
        if (upper == null || lower == null || upper.size() < 4 || lower.size() < 4) return ShortBarProof.NONE;
        float gap = (region.bottom() - region.top()) * height / 21;
        float barWidth = (region.right() - region.left()) * width;
        if (gap < 6 || gap > 28 || Math.max(upper.get(0).position(), lower.get(0).position()) > .20f)
            return ShortBarProof.NONE;
        boolean closes = closesNearDivider(upper) && closesNearDivider(lower);
        // A verified outgoing repeat adds engraving space beyond the last sounding column.
        if (!closes && !(rowEnd && closesNearDivider(upper, 2.15) && closesNearDivider(lower, 2.15)
                && directions.stream().anyMatch(direction -> direction.measureBoundary() == bar + 1
                        && direction.kind() == ScorePlaybackDirection.Kind.REPEAT_END
                        && direction.details().evidence().stream().anyMatch(e -> e.staffCount() == 2
                                && e.sourceId().startsWith("printed-repeat:")
                                && Math.abs(e.visualX() - region.right()) * width <= gap * .6f)))) return ShortBarProof.NONE;
        int aligned = 0;
        for (var a : upper) {
            for (var b : lower) {
                float distance = (a.position() - b.position()) * barWidth;
                if (a.onset() == b.onset()) {
                    if (Math.abs(distance) > .85f * gap) return ShortBarProof.NONE;
                    aligned++;
                } else if (Math.abs(distance) < .45f * gap
                        || (a.onset() - b.onset()) * distance < 0) return ShortBarProof.NONE;
            }
        }
        if (aligned < 4 || crossesEndOfClock(upperNotes, upper) || crossesEndOfClock(lowerNotes, lower))
            return ShortBarProof.NONE;
        return attachedShortBeam(upperNotes, region, gray, source, width, height, gap)
                || attachedShortBeam(lowerNotes, region, gray, source, width, height, gap) ? ShortBarProof.ATTACHED_BEAM : ShortBarProof.CLOCK_ONLY;
    }

    private static boolean crossesEndOfClock(List<ScoreNoteEvent> notes, List<LiteralColumn> columns) {
        for (var column : columns) {
            if (column.rest()) continue;
            for (var note : notes)
                if (Math.abs(note.positionInMeasure() - column.position()) <= CHORD
                        && column.onset() + mixedWrittenDuration(note) > 3) return true;
        }
        return false;
    }

    private static boolean attachedShortBeam(List<ScoreNoteEvent> notes, MeasureRegion region,
            byte[] gray, byte[] source, int width, int height, float gap) {
        for (int i = 0; i < notes.size(); ) {
            int first = i++;
            while (i < notes.size()
                    && notes.get(i).positionInMeasure() - notes.get(first).positionInMeasure() <= CHORD) i++;
            if (i == notes.size()) return false;
            int end = i + 1;
            while (end < notes.size()
                    && notes.get(end).positionInMeasure() - notes.get(i).positionInMeasure() <= CHORD) end++;
            for (int a = first; a < i; a++)
                for (int b = i; b < end; b++)
                    if (notes.get(a).beamCount() == 1 && notes.get(b).beamCount() == 1
                            && WrittenTwoBeatSpans.attachedEighthPair(notes.get(a), notes.get(b), region,
                                    gray, source, width, height, gap)) return true;
        }
        return false;
    }

    private static boolean opticalSustain(List<ScoreNoteEvent> notes, int staff, MeasureRegion region,
            byte[] gray, byte[] source, int width, int height) {
        float position = -1;
        boolean confirmed = false;
        for (var note : lane(notes, staff)) {
            double duration = mixedWrittenDuration(note);
            if (duration < 1.5) continue;
            if (note.positionInMeasure() - position > CHORD) {
                if (position >= 0 && !confirmed) return false;
                position = note.positionInMeasure();
                confirmed = false;
            }
            if (!confirmed)
                confirmed = duration == 1.5 ? physicalDuration(note, region, gray, source, width, height, true)
                        : physicalDuration(note, region, gray, source, width, height, false)
                                && (duration == 2 || physicalDuration(note, region, gray, source, width, height, true));
        }
        return confirmed;
    }

    private static List<LiteralColumn> literalLane(List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests, int staff, boolean shortVoices) {
        if (notes.isEmpty()) return null;
        var positions = new ArrayList<LiteralColumn>();
        for (int i = 0; i < notes.size(); ) {
            var first = notes.get(i);
            double duration = mixedWrittenDuration(first);
            if (!Double.isFinite(duration)) return null;
            float position = first.positionInMeasure();
            do {
                var note = notes.get(i++);
                double value = mixedWrittenDuration(note);
                if (shortVoices) {
                    // Opposed stems can use different values at one attack.
                    if (value != .5 && value != 1) return null;
                    duration = Math.min(duration, value);
                } else if (value != duration) return null;
            } while (i < notes.size() && notes.get(i).positionInMeasure() - position <= CHORD);
            positions.add(new LiteralColumn(position, 0, duration, false));
        }
        for (var rest : rests)
            if (rest.staffIndex() == staff)
                positions.add(new LiteralColumn(rest.positionInMeasure(), 0, rest.durationBeats(), true));
        positions.sort(Comparator.comparingDouble(LiteralColumn::position));
        double onset = 0;
        float previous = -1;
        for (int i = 0; i < positions.size(); i++) {
            var column = positions.get(i);
            if (column.position() - previous <= CHORD) return null;
            positions.set(i, new LiteralColumn(column.position(), onset, column.duration(), column.rest()));
            onset += column.duration();
            previous = column.position();
        }
        return onset == 3 ? positions : null;
    }

    private static boolean closesNearDivider(List<LiteralColumn> columns) {
        return closesNearDivider(columns, 1.30);
    }

    private static boolean closesNearDivider(List<LiteralColumn> columns, double maxMargin) {
        if (columns.size() < 2) return false;
        var spacings = new double[columns.size() - 1];
        for (int i = 0; i < spacings.length; i++) {
            var column = columns.get(i);
            spacings[i] = (columns.get(i + 1).position() - column.position()) / column.duration();
        }
        Arrays.sort(spacings);
        var last = columns.get(columns.size() - 1);
        double remaining = (1 - last.position()) / (last.duration() * spacings[spacings.length / 2]);
        return remaining >= .40 && remaining <= maxMargin;
    }


    private enum MixedClosure { NONE, HALF_AND_QUARTER, SHORT_DOTTED }

    /** A complete row can combine long attacks, short rests and independent chord voices. */
    private static boolean mixedWrittenRow(List<MeasureRegion> regions, List<List<ScoreNoteEvent>> bars,
            List<ScoreRestEvent> rests, float[] spans, int start, int end, byte[] gray, byte[] source,
            int width, int height) {
        boolean upperLong = false, lowerLong = false;
        int pairedMixed = 0;
        boolean writtenRest = false;
        for (int b = start; b < end; b++) {
            final int barIndex = b;
            var region = regions.get(b);
            if (spans[b] != 4 || bars.get(b).stream().anyMatch(n -> n.staffCount() != 2
                    || n.staffIndex() < 0 || n.staffIndex() > 1 || n.crossStaffBeam()
                    || n.kind() != ScoreNoteEvent.Kind.PITCHED
                    || n.visualSize() != ScoreNoteEvent.VisualSize.FULL || n.tupletDivisor() != 1
                    || (n.articulations() & NoteOrnament.GRACE) != 0
                    || NoteOrnament.tremoloBeams(n.articulations()) != 0)) return false;
            var barRests = rests.stream().filter(r -> r.measureIndex() == barIndex).toList();
            if (barRests.stream().anyMatch(r -> r.kind() != ScoreRestEvent.Kind.LITERAL
                    || r.staffCount() != 2 || r.staffIndex() < 0 || r.staffIndex() > 1
                    || r.durationBeats() != .25)) return false;
            var proof = new MixedClosure[2];
            for (int staff = 0; staff < 2; staff++) {
                final int staffIndex = staff;
                var staffRests = barRests.stream().filter(r -> r.staffIndex() == staffIndex).toList();
                proof[staff] = mixedWrittenLane(lane(bars.get(b), staff), staffRests, region,
                        gray, source, width, height);
                writtenRest |= proof[staff] == MixedClosure.SHORT_DOTTED && !staffRests.isEmpty();
            }
            if (proof[0] == MixedClosure.NONE && proof[1] == MixedClosure.NONE) return false;
            upperLong |= proof[0] == MixedClosure.HALF_AND_QUARTER;
            lowerLong |= proof[1] == MixedClosure.HALF_AND_QUARTER;
            if (proof[0] == MixedClosure.SHORT_DOTTED && proof[1] == MixedClosure.SHORT_DOTTED)
                pairedMixed++;
            float cut = b + 1 < end ? (region.right() + regions.get(b + 1).left()) * .5f
                    : region.right();
            if (!separator(region, cut, gray, source, width, height)
                    && (b + 1 < end || !separator(region, cut + .012f, gray, source, width, height)))
                return false;
        }
        return upperLong && lowerLong && pairedMixed >= 2 && writtenRest;
    }

    private static MixedClosure mixedWrittenLane(List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests,
            MeasureRegion bar, byte[] gray, byte[] source, int width, int height) {
        if (notes.size() < 2 || notes.get(0).positionInMeasure() > .22f
                || rests.size() > 1 || notes.stream().anyMatch(n -> n.leadingRestBeats() != 0))
            return MixedClosure.NONE;
        var columns = new ArrayList<List<ScoreNoteEvent>>(4);
        for (int i = 0; i < notes.size(); ) {
            int start = i++;
            while (i < notes.size() && notes.get(i).positionInMeasure()
                    - notes.get(start).positionInMeasure() <= CHORD) i++;
            columns.add(notes.subList(start, i));
            if (columns.size() > 4) return MixedClosure.NONE;
        }
        if (columns.size() == 2 && rests.isEmpty()) {
            double first = shortestWritten(columns.get(0)), second = shortestWritten(columns.get(1));
            if ((first == 1 && second == 2 || first == 2 && second == 1)
                    && columns.get(0).stream().allMatch(n -> mixedWrittenDuration(n) == first)
                    && columns.get(1).stream().allMatch(n -> mixedWrittenDuration(n) == second)
                    && columns.get(1).get(0).positionInMeasure() >= .26f
                    && (first == 2 ? columns.get(0) : columns.get(1)).stream().anyMatch(
                            n -> physicalDuration(n, bar, gray, source, width, height, false)))
                return MixedClosure.HALF_AND_QUARTER;
        }
        if (columns.size() != 4 || columns.get(3).get(0).positionInMeasure() < .65f) return MixedClosure.NONE;
        double first = shortestWritten(columns.get(0)), second = shortestWritten(columns.get(1));
        boolean hasRest = rests.size() == 1;
        if (first + second + (hasRest ? .25 : 0) != 1
                || first < .5 || first > .75 || second < .25 || second > .5
                || shortestWritten(columns.get(3)) != .5) return MixedClosure.NONE;
        if (hasRest && (rests.get(0).positionInMeasure() <= columns.get(0).get(0).positionInMeasure()
                || rests.get(0).positionInMeasure() >= columns.get(1).get(0).positionInMeasure()))
            return MixedClosure.NONE;
        for (var note : columns.get(2)) {
            if (mixedWrittenDuration(note) == 1.5
                    && physicalDuration(note, bar, gray, source, width, height, true)) return MixedClosure.SHORT_DOTTED;
        }
        return MixedClosure.NONE;
    }

    private static double shortestWritten(List<ScoreNoteEvent> notes) {
        double shortest = Double.POSITIVE_INFINITY;
        for (var note : notes) shortest = Math.min(shortest, mixedWrittenDuration(note));
        return shortest;
    }

    private static double mixedWrittenDuration(ScoreNoteEvent note) {
        if (note.augmentationDots() > 1 || note.beamCount() > 2) return Double.NaN;
        double base = note.beamCount() == 0 ? note.unbeamedDurationBeats()
                : note.beamCount() == 1 ? .5 : .25;
        return base <= 0 || base > 2 ? Double.NaN : base * (note.augmentationDots() == 1 ? 1.5 : 1);
    }

    private static boolean physicalDuration(ScoreNoteEvent note, MeasureRegion bar,
            byte[] gray, byte[] source, int width, int height, boolean dotted) {
        if (note.stemDirection() == 0) return false;
        float gap = (bar.bottom() - bar.top()) * height / 20;
        float x = (bar.left() + note.positionInMeasure() * (bar.right() - bar.left())) * width;
        float y = note.pageY() * height;
        if (gap < 10 || gap > 27) return false;
        if (!dotted) return PrintedCadenceDurations.hollowPocket(gray, width, height, x, y, gap)
                && PrintedCadenceDurations.hollowPocket(source, width, height, x, y, gap);
        var a = WrappedTripletDotInk.singleAugmentationCore(gray, width, height, x, y, bar.right() * width, gap);
        var b = WrappedTripletDotInk.singleAugmentationCore(source, width, height, x, y, bar.right() * width, gap);
        return a != null && b != null && Math.abs(a.x() - b.x()) <= gap * .18f
                && Math.abs(a.y() - b.y()) <= gap * .18f;
    }

    /** A final, fermata-marked attack may write fewer beats than the surrounding meter. */
    private static void applyTerminalDottedHalf(ScorePageInterpretation score, byte[] gray, byte[] source,
            int width, int height, float[] spans) {
        int last = spans.length - 1;
        if (last < 1 || spans[last] != 4 || spans[last - 1] != 4) return;
        var bar = score.measures().get(last);
        var previous = score.measures().get(last - 1);
        if (!sameRow(previous, bar) || score.rests().stream().anyMatch(r -> r.measureIndex() == last))
            return;
        var notes = score.notes().stream().filter(n -> n.measureIndex() == last).toList();
        if (notes.stream().anyMatch(n -> n.staffCount() != 2 || n.staffIndex() < 0 || n.staffIndex() > 1
                || n.kind() != ScoreNoteEvent.Kind.PITCHED || n.visualSize() != ScoreNoteEvent.VisualSize.FULL
                || n.crossStaffBeam() || n.tiedFromPrevious() || n.stemDirection() == 0
                || n.tupletDivisor() != 1 || (n.articulations() & NoteOrnament.GRACE) != 0
                || n.beamCount() != 0 || n.unbeamedDurationBeats() != 2 || literal(n) != 3))
            return;
        var upper = lane(notes, 0);
        var lower = lane(notes, 1);
        if (upper.size() < 2 || lower.size() < 2) return;
        float gap = (bar.bottom() - bar.top()) * height / 20;
        float barWidth = (bar.right() - bar.left()) * width;
        float first = Math.min(upper.get(0).positionInMeasure(), lower.get(0).positionInMeasure());
        float finalHead = Math.max(upper.get(upper.size() - 1).positionInMeasure(),
                lower.get(lower.size() - 1).positionInMeasure());
        if (gap < 6 || gap > 30 || (finalHead - first) * barWidth > gap * .33f
                || first * barWidth < gap * 1.55f || (1 - finalHead) * barWidth < gap * 2)
            return;
        boolean fermata = score.expressiveEvents().stream().anyMatch(e -> e.staffIndex() == 0
                && ScoreFermataDetector.owns(e)
                && ScoreFermataDetector.targetIndices(score, e).stream()
                        .anyMatch(i -> score.notes().get(i).measureIndex() == last));
        if (!fermata) return;
        float leftRule = (previous.right() + bar.left()) * .5f;
        if (!separator(bar, leftRule, gray, source, width, height)) return;
        if (!terminalLane(upper, bar, gray, source, width, height, gap, first, true)
                || !terminalLane(lower, bar, gray, source, width, height, gap, first, false)) return;
        spans[last] = 3;
    }

    private static boolean terminalLane(List<ScoreNoteEvent> lane, MeasureRegion bar, byte[] gray,
            byte[] source, int width, int height, float gap, float first, boolean requireOpeningSilence) {
        for (var note : lane) {
            float x = (bar.left() + note.positionInMeasure() * (bar.right() - bar.left())) * width;
            float y = note.pageY() * height;
            float bottom = y + note.staffStep() * gap * .5f;
            float right = bar.right() * width;
            var a = PrintedDirectionStaff.printedRules(gray, width, height, x + 2 * gap, bottom, gap);
            var b = PrintedDirectionStaff.printedRules(source, width, height, x + 2 * gap, bottom, gap);
            if (a == null || b == null || Math.abs(a[0] - b[0]) > gap * .2f
                    || Math.abs(a[1] - b[1]) > gap * .08f
                    || !PrintedCadenceDurations.hollowPocket(gray, width, height, x, y, a[1])
                    || !PrintedCadenceDurations.hollowPocket(source, width, height, x, y, b[1])) continue;
            var effectiveDot = WrappedTripletDotInk.dottedHalfCore(gray, width, height, x, y, right, a[1]);
            var originalDot = WrappedTripletDotInk.dottedHalfCore(source, width, height, x, y, right, b[1]);
            if (effectiveDot == null || originalDot == null
                    || Math.abs(effectiveDot.x() - originalDot.x()) > gap * .18f
                    || Math.abs(effectiveDot.y() - originalDot.y()) > gap * .18f) continue;
            if (!PrintedBarlineStyles.terminalRule(gray, width, height, right, a)
                    || !PrintedBarlineStyles.terminalRule(source, width, height, right, b)) return false;
            if (!requireOpeningSilence) return true;
            float attack = (bar.left() + first * (bar.right() - bar.left())) * width;
            return clearOpening(gray, width, height, bar.left() * width, attack, a)
                    && clearOpening(source, width, height, bar.left() * width, attack, b);
        }
        return false;
    }

    private static boolean clearOpening(byte[] gray, int width, int height,
            float left, float attack, float[] rails) {
        float bottom = rails[0], gap = rails[1];
        int start = Math.max(0, Math.round(left + gap * .18f));
        int end = Math.min(width - 1, Math.round(attack - gap * .85f));
        if (end - start < gap * .65f) return false;
        int top = Math.max(0, Math.round(bottom - gap * 4.6f));
        int last = Math.min(height - 1, Math.round(bottom + gap * .6f));
        int inkRun = Math.max(3, Math.round(gap * .23f));
        for (int x = start; x <= end; x++) {
            int run = 0;
            for (int y = top; y <= last; y++) {
                float line = (bottom - y) / gap;
                if (line >= -.16f && line <= 4.16f && Math.abs(line - Math.round(line)) <= .16f
                        || (gray[y * width + x] & 255) >= 175) run = 0;
                else if (++run >= inkRun) return false;
            }
        }
        return true;
    }

    private static boolean qualifies(List<MeasureRegion> regions, List<List<ScoreNoteEvent>> bars,
            boolean[][] rests, float[] spans, int start, int end,
            byte[] gray, byte[] source, int width, int height) {
        boolean pairedSustain = false;
        for (int i = start; i < end; i++) {
            if (spans[i] != 4 || bars.get(i).stream().anyMatch(n -> n.staffCount() != 2
                    || n.crossStaffBeam() || n.kind() != ScoreNoteEvent.Kind.PITCHED
                    || n.visualSize() != ScoreNoteEvent.VisualSize.FULL
                    || n.tupletDivisor() != 1 || (n.articulations() & NoteOrnament.GRACE) != 0))
                return false;
            var notes = bars.get(i);
            var bar = regions.get(i);
            var upper = lane(notes, 0);
            var lower = lane(notes, 1);
            boolean closesUpper = !rests[i][0] && closes(upper);
            boolean closesLower = !rests[i][1] && closes(lower);
            if (!closesUpper && !closesLower && !(i == end - 1
                    && !rests[i][0] && !rests[i][1]
                    && terminalChord(upper, lower, bar, regions.get(i - 1), width, height))) return false;
            if (closesUpper && closesLower && !pairedSustain)
                pairedSustain = supportsSustain(lower, bar, gray, source, width, height)
                        || supportsSustain(upper, bar, gray, source, width, height);
        }
        if (!pairedSustain) return false;

        for (int i = start; i < end - 1; i++) {
            var left = regions.get(i);
            var right = regions.get(i + 1);
            float cut = (left.right() + right.left()) * .5f;
            if (!separator(left, cut, gray, source, width, height)) return false;
        }
        var last = regions.get(end - 1);
        return separator(last, last.right(), gray, source, width, height)
                || separator(last, last.right() + .012f, gray, source, width, height);
    }

    static boolean sameRow(MeasureRegion one, MeasureRegion two) {
        float height = Math.min(one.bottom() - one.top(), two.bottom() - two.top());
        return two.left() > one.right() && two.left() - one.right() < .03f
                && Math.abs(two.top() - one.top()) <= height * .15f
                && Math.abs(two.bottom() - one.bottom()) <= height * .15f;
    }

    static boolean separator(MeasureRegion region, float cut, byte[] gray, byte[] source,
            int width, int height) {
        return cut < 1 && PrintedMeasureRhythmGuard.printedBarline(region, cut, gray, width, height)
                && PrintedMeasureRhythmGuard.printedBarline(region, cut, source, width, height);
    }

    private static List<ScoreNoteEvent> lane(List<ScoreNoteEvent> notes, int staff) {
        return notes.stream().filter(n -> n.staffIndex() == staff)
                .sorted(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure)).toList();
    }

    private static boolean closes(List<ScoreNoteEvent> notes) {
        if (notes.size() < 3 || notes.get(0).positionInMeasure() > .22f
                || notes.get(notes.size() - 1).positionInMeasure() < .64f) return false;
        double beats = 0;
        int attacks = 0;
        for (int i = 0; i < notes.size(); ) {
            float position = notes.get(i).positionInMeasure();
            double advance = Double.POSITIVE_INFINITY;
            do {
                double value = literal(notes.get(i++));
                if (!Double.isFinite(value)) return false;
                advance = Math.min(advance, value);
            } while (i < notes.size() && notes.get(i).positionInMeasure() - position <= CHORD);
            beats += advance;
            attacks++;
        }
        return attacks >= 3 && beats == 3;
    }

    private static double literal(ScoreNoteEvent note) {
        if (note.leadingRestBeats() != 0 || note.followingRestBeats() != 0
                || NoteOrnament.tremoloBeams(note.articulations()) != 0) return Double.NaN;
        if (note.beamCount() == 1 && note.augmentationDots() == 0) return .5;
        if (note.beamCount() != 0 || note.augmentationDots() > 1
                || (note.unbeamedDurationBeats() != 1 && note.unbeamedDurationBeats() != 2))
            return Double.NaN;
        return note.unbeamedDurationBeats() * (note.augmentationDots() == 0 ? 1 : 1.5);
    }

    private static boolean terminalChord(List<ScoreNoteEvent> upper, List<ScoreNoteEvent> lower,
            MeasureRegion bar, MeasureRegion previous, int width, int height) {
        float span = bar.right() - bar.left();
        if (upper.size() < 2 || lower.size() < 2 || span > (previous.right() - previous.left()) * .6f)
            return false;
        float tolerance = (bar.bottom() - bar.top()) * height * .017f / (width * span);
        return hollowChord(upper, tolerance) && hollowChord(lower, tolerance)
                && Math.abs(upper.get(0).positionInMeasure() - lower.get(0).positionInMeasure()) <= tolerance;
    }

    private static boolean hollowChord(List<ScoreNoteEvent> notes, float tolerance) {
        float position = notes.get(0).positionInMeasure();
        return notes.stream().allMatch(note -> note.positionInMeasure() - position <= tolerance
                    && literal(note) >= 2)
                && notes.stream().anyMatch(note -> literal(note) == 3);
    }

    private static boolean supportsSustain(List<ScoreNoteEvent> lane, MeasureRegion bar,
            byte[] gray, byte[] source, int width, int height) {
        float opening = lane.get(0).positionInMeasure();
        float expectedGap = (bar.bottom() - bar.top()) * height / 20;
        if (expectedGap < 10 || expectedGap > 27) return false;
        for (var note : lane) {
            if (note.positionInMeasure() - opening > CHORD) break;
            if (literal(note) != 3 || note.stemDirection() == 0
                    || lane.stream().noneMatch(other -> Math.abs(other.positionInMeasure()
                            - note.positionInMeasure()) <= CHORD && literal(other) <= 1
                            && other.stemDirection() == -note.stemDirection())) continue;

            float x = (bar.left() + note.positionInMeasure() * (bar.right() - bar.left())) * width;
            float y = note.pageY() * height;
            float expectedBottom = y + note.staffStep() * expectedGap * .5f;
            float sample = x + 2 * expectedGap;
            var a = PrintedDirectionStaff.printedRules(gray, width, height, sample, expectedBottom, expectedGap);
            var b = PrintedDirectionStaff.printedRules(source, width, height, sample, expectedBottom, expectedGap);
            if (a == null || b == null || Math.abs(a[0] - b[0]) > expectedGap * .2f
                    || Math.abs(a[1] - b[1]) > expectedGap * .08f
                    || !PrintedCadenceDurations.hollowPocket(gray, width, height, x, y, a[1])
                    || !PrintedCadenceDurations.hollowPocket(source, width, height, x, y, b[1])) continue;
            float close = bar.right() * width;
            var dot = WrappedTripletDotInk.dottedHalfCore(gray, width, height, x, y, close, a[1]);
            var original = WrappedTripletDotInk.dottedHalfCore(source, width, height, x, y, close, b[1]);
            if (dot != null && original != null && Math.abs(dot.x() - original.x()) <= a[1] * .18f
                    && Math.abs(dot.y() - original.y()) <= a[1] * .18f) return true;
        }
        return false;
    }
}
