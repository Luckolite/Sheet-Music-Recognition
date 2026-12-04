// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Rejects an inferred separator contradicted by two complete written voices. */
final class PrintedMeasureRhythmGuard {
    private PrintedMeasureRhythmGuard() {}

    static List<MeasureRegion> reconcile(
            List<MeasureRegion> raw,
            List<MeasureRegion> fitted,
            byte[] labels,
            byte[] gray,
            int width,
            int height) {
        return reconcile(raw, fitted, labels, gray, width, height, new HashSet<>());
    }

    static List<MeasureRegion> reconcile(
            List<MeasureRegion> raw,
            List<MeasureRegion> fitted,
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            Set<Float> rejectedAnchorTops) {
        return reconcile(raw, fitted, labels, gray, width, height, rejectedAnchorTops, List.of());
    }

    static List<MeasureRegion> reconcile(
            List<MeasureRegion> raw, List<MeasureRegion> fitted, byte[] labels, byte[] gray,
            int width, int height, Set<Float> rejectedAnchorTops,
            List<PlayingTechniqueDetector.Word> words) {
        raw = WrittenMeasureRowPreservation.rejectOverlappingRows(raw);
        fitted = WrittenMeasureRowPreservation.rejectOverlappingRows(fitted);
        fitted = WrittenMeasureRowPreservation.preserveCountNeutralRows(raw, fitted, gray, width, height);
        fitted = preservePrintedBoundaries(raw, fitted, labels, gray, width, height);
        fitted = WrittenMeasureRowPreservation.preserveShiftedBoundary(raw, fitted, gray, width, height);
        fitted = rejectUnprintedRows(raw, fitted, labels, gray, width, height, rejectedAnchorTops);
        fitted = restoreThreeBeatRows(raw, fitted, labels, gray, width, height);
        fitted = WrittenMeasureRowPreservation.preserveFinalRestRow(raw, fitted, labels, gray, width, height);
        if (gray != null && !fitted.isEmpty()) {
            int last = fitted.size() - 1;
            var cadence = terminalHalfNoteCadence(fitted.get(last), labels, gray, width, height);
            if (cadence.isEmpty())
                cadence = terminalTripletBar(fitted.get(last), labels, gray, width, height);
            if (!cadence.isEmpty()) {
                var withCadence = new ArrayList<>(fitted.subList(0, last));
                withCadence.addAll(cadence);
                fitted = withCadence;
            }
        }
        final var guarded = fitted;
        boolean split = raw.stream().anyMatch(region -> WrittenMeasureRowPreservation.fragments(region, guarded).size() == 2);
        if (!split && WrittenMeasureRowPreservation.mergedOpening(raw, fitted).isEmpty())
            return appendTerminalQuarter(fitted, labels, gray, width, height);
        var analysis = OmrScoreInterpreter.analyze(labels, gray, width, height, raw);
        var notes = analysis.notes();
        if (FingeringAnnotationFilter.hasSegueWord(words)) {
            var staffs = OmrScoreInterpreter.techniqueStaffs(labels, gray, width, height, raw);
            notes = FingeringAnnotationFilter.detachedSegueBeamAliases(
                    words, staffs, raw, notes, gray, width, height);
        }
        fitted =
                WrittenMeasureRowPreservation.preservePartialWrittenBars(
                        raw, fitted, notes, analysis.rests(), gray, width, height);
        fitted = preserveClosedThreeBeatDyads(raw, fitted, notes, gray, width, height);
        var preserved = WrittenMeasureRowPreservation.preserveWrittenOpening(raw, fitted, notes);
        if (!split) return appendTerminalQuarter(preserved, labels, gray, width, height);
        var aligned = WrittenMeasureRowPreservation.alignPrintedSeparators(raw, preserved, notes, gray, width, height);
        return appendTerminalQuarter(
                preserveCompleteRuns(raw, aligned, notes, analysis.rests(), labels, gray, width, height),
                labels, gray, width, height);
    }

    private static List<MeasureRegion> appendTerminalQuarter(
            List<MeasureRegion> fitted, byte[] labels, byte[] gray, int width, int height) {
        if (gray == null || fitted.isEmpty()) return fitted;
        fitted = BeamedFlatBarline.join(fitted, labels, gray, width, height);
        fitted = InlineHalfDyadCadence.recover(fitted, labels, gray, width, height);
        fitted = StraightDyadCadenceBoundaries.recover(fitted, labels, gray, width, height);
        fitted = HalfDyadBeforeSixteenthBar.recover(fitted, labels, gray, width, height);
        fitted = DottedDyadMeasureSeparator.recover(fitted, labels, gray, width, height);
        fitted = SystemHalfDyadCadence.recover(fitted, labels, gray, width, height);
        fitted = SystemQuarterCadence.recover(fitted, labels, gray, width, height);
        fitted = DottedHalfAfterSixteenths.recover(fitted, labels, gray, width, height);
        int last = fitted.size() - 1;
        var cadence = terminalCadence(fitted.get(last), labels, gray, width, height, true);
        if (cadence.isEmpty()) return fitted;
        var result = new ArrayList<>(fitted.subList(0, last));
        result.addAll(cadence);
        return List.copyOf(result);
    }

    private static List<MeasureRegion> terminalTripletBar(
            MeasureRegion region, byte[] labels, byte[] gray, int width, int height) {
        float left = region.left() * width, right = region.right() * width;
        float gap = (region.bottom() - region.top()) * height / 8.2f;
        if (gap < 6 || right - left < gap * 26 || right + gap >= width) return List.of();
        float bottom = region.bottom() * height - 2.1f * gap;
        for (float inset : new float[] {2, 2.5f, 3, 4}) {
            var rails = PrintedDirectionStaff.printedRules(gray, width, height, right - inset * gap, bottom, gap);
            if (rails == null) continue;
            var staff = new PlayingTechniqueDetector.Staff(rails[0] - 4 * rails[1], rails[0], rails[1], 0, 1);
            if (PrintedCadenceDurations.boundaryColumn(gray, width, staff, right, false, true) < 0) continue;
            int first = -1, end = -1;
            int searchStart = Math.round(Math.max(left + 10 * gap, right - 20 * gap));
            for (int x = searchStart; x <= right - 12 * gap; x++) {
                int top = Math.round(staff.top()), base = Math.round(staff.bottom());
                if (!OmrMeasurePostProcessor.verticalRuleAt(gray, width, x, top, base, staff.gap())
                        || ClosedHeadBarlineGuard.attached(gray, width, height, x, top, base, staff.gap())) continue;
                if (first < 0) first = x;
                if (end >= 0 && x > end + 1) {
                    first = -1;
                    break;
                }
                end = x;
            }
            if (first < 0 || end - first > gap) continue;
            int cut = (first + end) / 2, padding = Math.max(2, Math.round(gap * .45f));
            var before = new MeasureRegion(region.left(), (cut - padding) / (float) width,
                    region.top(), region.bottom());
            var after = new MeasureRegion((cut + padding) / (float) width, region.right(),
                    region.top(), region.bottom());
            var analysis = OmrScoreInterpreter.analyze(labels, gray, width, height, List.of(before, after));
            if (analysis.rests().stream().anyMatch(rest -> rest.measureIndex() == 1)) continue;
            var score = new ScorePageInterpretation(List.of(before, after), analysis.notes());
            // The geometry pass has no inherited meter. A separate written 4/4 region
            // is proved by two connected three-note groups and the closing half note.
            var recognized = ClosingTripletRhythm.apply(
                    score, new ScoreMeterChange(0, 4, 4), labels, gray, width, height);
            if (recognized != score) return List.of(before, after);
        }
        return List.of();
    }

    private static List<MeasureRegion> terminalHalfNoteCadence(
            MeasureRegion region, byte[] labels, byte[] gray, int width, int height) {
        return terminalCadence(region, labels, gray, width, height, false);
    }

    private static List<MeasureRegion> terminalCadence(
            MeasureRegion region, byte[] labels, byte[] gray, int width, int height,
            boolean quarter) {
        int left = Math.round(region.left() * width), right = Math.round(region.right() * width);
        float gap = (region.bottom() - region.top()) * height / 8.2f;
        if (gap < 6 || right - left < gap * 16 || right + 2 * gap >= width) return List.of();
        float bottom = region.bottom() * height - 2.1f * gap;
        var rails = PrintedDirectionStaff.printedRules(gray, width, height, right - 2 * gap, bottom, gap);
        if (rails == null)
            rails = PrintedDirectionStaff.printedRules(gray, width, height, right - 2.5f * gap, bottom, gap);
        if (!quarter && rails == null)
            rails = TerminalDirectionRails.read(
                    gray, width, height, right - 2 * gap, bottom, gap, region.left(), region.right());
        if (quarter && rails == null)
            rails = PrintedDirectionStaff.printedRules(gray, width, height, right - 4 * gap, bottom, gap);
        if (rails == null) return List.of();
        var staff = new PlayingTechniqueDetector.Staff(rails[0] - 4 * rails[1], rails[0], rails[1], 0, 1);
        int top = Math.round(staff.top()), base = Math.round(staff.bottom());
        if (top < 0 || base >= height) return List.of();
        gap = staff.gap();
        int closing = PrintedCadenceDurations.boundaryColumn(
                gray, width, staff, right + gap * .35f, false, true);
        if (closing < 0) return List.of();

        int firstRule = -1, lastRule = -1;
        for (int x = Math.round(right - gap * 10); x <= right - gap * 3; x++) {
            if (!OmrMeasurePostProcessor.verticalRuleAt(gray, width, x, top, base, gap)
                    || ClosedHeadBarlineGuard.attached(gray, width, height, x, top, base, gap)) continue;
            if (lastRule >= 0 && x - lastRule > 1) return List.of();
            if (firstRule < 0) firstRule = x;
            lastRule = x;
        }
        if (firstRule < 0 || lastRule - firstRule > gap) return List.of();
        if (!quarter) {
            for (int x = firstRule; x <= lastRule; x++)
                if (DottedDyadMeasureSeparator.continuesBeyondStaff(gray, width, height, x, top, base, gap))
                    return List.of();
        }
        int cut = (firstRule + lastRule) / 2;
        var analysis = OmrScoreInterpreter.analyze(labels, gray, width, height, List.of(region));
        float split = (cut - left) / (float) (right - left);
        // A rest in the preceding bar does not invalidate a proved cadence chord.
        if (analysis.rests().stream().anyMatch(rest -> rest.positionInMeasure() >= split))
            return List.of();
        var chord = analysis.notes().stream().filter(n -> n.positionInMeasure() > split).toList();
        if (chord.isEmpty() || chord.size() > 3 || analysis.notes().size() - chord.size() < 8)
            return List.of();
        float duration = quarter ? 1 : 2;
        if (quarter && (!analysis.rests().isEmpty()
                || !closedQuarterDyad(chord, analysis.notes(), split, right - left, gap)))
            return List.of();
        if (!chord.stream().allMatch(n -> n.kind() == ScoreNoteEvent.Kind.PITCHED
                        && n.staffCount() == 1 && n.beamCount() == 0 && n.tupletDivisor() == 1
                        && n.unbeamedDurationBeats() == duration
                        && n.augmentationDots() == chord.get(0).augmentationDots()
                        && n.augmentationDots() <= 1
                        && Math.abs(n.positionInMeasure() - chord.get(0).positionInMeasure()) <= .012f))
            return List.of();
        int padding = Math.max(2, Math.round(gap * .45f));
        return List.of(
                new MeasureRegion(region.left(), (cut - padding) / (float) width,
                        region.top(), region.bottom()),
                new MeasureRegion((cut + padding) / (float) width, Math.max(right, closing) / (float) width,
                        region.top(), region.bottom(), quarter ? 1 : 0));
    }

    /** A separated terminal quarter follows a complete run of twelve written sixteenths. */
    private static boolean closedQuarterDyad(
            List<ScoreNoteEvent> chord, List<ScoreNoteEvent> notes,
            float cut, float span, float gap) {
        if (chord.size() != 2) return false;
        var first = chord.get(0);
        var second = chord.get(1);
        if (first.staffStep() == second.staffStep()
                || Math.abs(first.stemDirection()) != 1
                || first.stemDirection() != second.stemDirection()
                || chord.stream().anyMatch(n -> n.augmentationDots() != 0
                        || n.tiedFromPrevious() || n.boundaryTies() != 0
                        || n.crossStaffBeam() || (n.articulations() & NoteOrnament.GRACE) != 0)
                || Math.abs(first.positionInMeasure() - second.positionInMeasure()) * span > gap * .4f)
            return false;
        var run = notes.stream().filter(n -> n.positionInMeasure() <= cut)
                .sorted(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure)).toList();
        int columns = 0;
        int members = 0;
        float column = -1;
        // Local ties do not consume extra written slots. Their pitch ownership is checked later.
        for (var note : run) {
            if (note.kind() != ScoreNoteEvent.Kind.PITCHED || note.staffCount() != 1
                    || note.beamCount() != 2 || note.augmentationDots() != 0
                    || note.tupletDivisor() != 1 || note.crossStaffBeam()
                    || note.leadingRestBeats() != 0 || note.followingRestBeats() != 0
                    || note.boundaryTies() != 0
                    || (note.articulations() & NoteOrnament.GRACE) != 0)
                return false;
            if (columns == 0 || (note.positionInMeasure() - column) * span > gap * .4f) {
                column = note.positionInMeasure();
                columns++;
                members = 0;
            }
            if (++members > 2) return false;
        }
        return columns == 12;
    }

    /** Paper boundaries and complete double-beam groups outweigh an inferred count cut. */
    static List<MeasureRegion> preserveClosedThreeBeatDyads(
            List<MeasureRegion> raw, List<MeasureRegion> fitted, List<ScoreNoteEvent> notes,
            byte[] gray, int width, int height) {
        if (gray == null || gray.length != (long) width * height) return fitted;
        List<MeasureRegion> result = null;
        for (int i = 0; i + 2 < raw.size(); i++) {
            var left = raw.get(i);
            var right = raw.get(i + 1);
            var quarter = raw.get(i + 2);
            if (!WrittenMeasureRowPreservation.sameRow(left, right) || !WrittenMeasureRowPreservation.sameRow(right, quarter)
                    || i + 3 < raw.size() && WrittenMeasureRowPreservation.sameRow(quarter, raw.get(i + 3))) continue;
            float gap = (quarter.bottom() - quarter.top()) * height / 8.2f;
            float closeSpan = (quarter.right() - quarter.left()) * width;
            if (gap < 9 || gap > 27 || closeSpan < 5 * gap || closeSpan > 10 * gap
                    || (left.right() - left.left()) * width < 37 * gap
                    || (right.right() - right.left()) * width < 37 * gap) continue;
            var leftPieces = WrittenMeasureRowPreservation.fragments(left, fitted);
            var rightPieces = WrittenMeasureRowPreservation.fragments(right, fitted);
            if (leftPieces.size() + rightPieces.size() != 3
                    || leftPieces.size() == 1 && !leftPieces.get(0).equals(left)
                    || rightPieces.size() == 1 && !rightPieces.get(0).equals(right)
                    || !WrittenMeasureRowPreservation.fragments(quarter, fitted).equals(List.of(quarter))) continue;
            var pieces = leftPieces.size() == 2 ? leftPieces : rightPieces;
            if (pieces.size() != 2) continue;
            var original = leftPieces.size() == 2 ? left : right;
            float midpoint = (pieces.get(0).right() + pieces.get(1).left()) * .5f;
            if (Math.abs(pieces.get(0).left() - original.left()) > .003f
                    || Math.abs(pieces.get(1).right() - original.right()) > .003f
                    || Math.abs(midpoint - (original.left() + original.right()) * .5f)
                            > (original.right() - original.left()) * .15f
                    || PrintedMeasureBoundaryEvidence.printedBarline(original, midpoint, gray, width, height, true)) continue;

            float between = (left.right() + right.left()) * width * .5f;
            float beforeQuarter = (right.right() + quarter.left()) * width * .5f;
            float end = quarter.right() * width;
            float bottom = quarter.bottom() * height - gap * 2.1f;
            float[] rules = null;
            for (float seek : new float[]{between, beforeQuarter, end - gap * 2.5f}) {
                rules = DottedDyadMeasureSeparator.localRails(gray, width, height, Math.round(seek), bottom, gap);
                if (rules != null) break;
            }
            if (rules == null) continue;
            var frame = new PlayingTechniqueDetector.Staff(rules[0] - 4 * rules[1], rules[0], rules[1], 0, 1);
            boolean verticalInk = false;
            int cutPixel = Math.round(midpoint * width);
            for (int x = cutPixel - 4; x <= cutPixel + 4; x++)
                verticalInk |= DottedDyadMeasureSeparator.fullInk(gray, width, x, Math.round(frame.top()), frame.gap());
            if (verticalInk
                    || !ClosedSixteenthPairBeforeHalf.ownedSeparator(gray, width, height, frame, between)
                    || !ClosedSixteenthPairBeforeHalf.ownedSeparator(gray, width, height, frame, beforeQuarter)
                    || PrintedCadenceDurations.boundaryColumn(
                            gray, width, frame, end + gap * .35f, false, false) < 0
                    || !closedThreeBeatRun(notes, i, left, gray, width, height, frame)
                    || !closedThreeBeatRun(notes, i + 1, right, gray, width, height, frame)) continue;
            int finalBar = i + 2;
            var chord = notes.stream().filter(n -> n.measureIndex() == finalBar).toList();
            if (chord.size() != 2 || chord.stream().anyMatch(n ->
                    n.kind() != ScoreNoteEvent.Kind.PITCHED || n.beamCount() != 0
                    || n.staffCount() != 1 || n.unbeamedDurationBeats() != 1)
                    || chord.get(0).stemDirection() == 0
                    || chord.get(0).stemDirection() != chord.get(1).stemDirection()
                    || Math.abs(chord.get(0).positionInMeasure() - chord.get(1).positionInMeasure())
                            * closeSpan > gap * .25f) continue;
            if (result == null) result = new ArrayList<>(fitted);
            int at = result.indexOf(pieces.get(0));
            result.removeAll(pieces);
            result.add(at, original);
        }
        return result == null ? fitted : List.copyOf(result);
    }

    private static boolean closedThreeBeatRun(
            List<ScoreNoteEvent> notes, int index, MeasureRegion bar,
            byte[] gray, int width, int height, PlayingTechniqueDetector.Staff frame) {
        var heads = notes.stream().filter(n -> n.measureIndex() == index)
                .sorted(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure)).toList();
        if (heads.size() != 24) return false;
        float span = (bar.right() - bar.left()) * width;
        float gap = frame.gap();
        int supported = 0;
        for (int start = 0; start < heads.size(); start += 8) {
            var columns = new ClosedFourDyadBeam.Head[4];
            int direction = heads.get(start).stemDirection();
            for (int i = 0; i < columns.length; i++) {
                var a = heads.get(start + i * 2);
                var b = heads.get(start + 1 + i * 2);
                if (a.kind() != ScoreNoteEvent.Kind.PITCHED || b.kind() != ScoreNoteEvent.Kind.PITCHED
                        || a.staffCount() != 1 || b.staffCount() != 1
                        || a.beamCount() < 1 || b.beamCount() < 1
                        || Math.abs(a.staffStep() - b.staffStep()) < 2
                        || (b.positionInMeasure() - a.positionInMeasure()) * span > gap * .30f) return false;
                columns[i] = new ClosedFourDyadBeam.Head(
                        bar.left() * width + (a.positionInMeasure() + b.positionInMeasure()) * span * .5f,
                        height * Math.min(a.pageY(), b.pageY()), height * Math.max(a.pageY(), b.pageY()));
            }
            if (ClosedFourDyadBeam.provesOctaves(gray, width, height, columns, gap, frame.bottom(), -direction, true)
                    || ClosedFourDyadBeam.provesWithAccidentalSpacing(gray, width, height, columns, gap, -direction)
                    || WrappedSixteenthSource.provesGroup(gray, width, height, columns, gap)) supported++;
        }
        return supported >= 2;
    }

    /** A raw system can miss both true rules around two complete 3-beat dyad runs. */
    private static List<MeasureRegion> restoreThreeBeatRows(
            List<MeasureRegion> raw, List<MeasureRegion> fitted, byte[] labels,
            byte[] gray, int width, int height) {
        if (gray == null || labels == null || gray.length != (long) width * height
                || labels.length != gray.length) return fitted;
        List<MeasureRegion> result = null;
        for (var row : raw) {
            float gap = (row.bottom() - row.top()) * height / 8.2f;
            float left = row.left() * width, end = row.right() * width;
            if (gap < 8 || gap > 24 || end - left < gap * 50
                    || raw.stream().anyMatch(next -> WrittenMeasureRowPreservation.sameRow(row, next) && next.left() > row.left()))
                continue;
            var proposed = WrittenMeasureRowPreservation.fragments(row, fitted);
            if (proposed.size() != 3) continue;
            float firstCut = (proposed.get(0).right() + proposed.get(1).left()) * .5f;
            float secondCut = (proposed.get(1).right() + proposed.get(2).left()) * .5f;
            if (PrintedMeasureBoundaryEvidence.printedBarline(row, firstCut, gray, width, height, true)
                    || PrintedMeasureBoundaryEvidence.printedBarline(row, secondCut, gray, width, height, true)) continue;
            var candidate = separateThreeBeatRow(row, labels, gray, width, height, gap,
                    Math.round(firstCut * width), Math.round(secondCut * width));
            if (candidate.isEmpty()) continue;
            if (result == null) result = new ArrayList<>(fitted);
            int at = result.indexOf(proposed.get(0));
            result.removeAll(proposed);
            result.addAll(at, candidate);
        }
        return result == null ? fitted : List.copyOf(result);
    }

    private static List<MeasureRegion> separateThreeBeatRow(
            MeasureRegion row, byte[] labels, byte[] gray, int width, int height, float gap,
            int firstCountCut, int secondCountCut) {
        float left = row.left() * width, right = row.right() * width;
        float bottom = row.bottom() * height - gap * 2.1f;
        float[] rails = null;
        for (float inset : new float[]{1f, 2.5f, 3f, 5f}) {
            rails = DottedDyadMeasureSeparator.localRails(gray, width, height,
                    Math.round(right - inset * gap), bottom, gap);
            if (rails != null) break;
        }
        if (rails == null) return List.of();
        var staff = new PlayingTechniqueDetector.Staff(rails[0] - rails[1] * 4, rails[0], rails[1], 0, 1);
        gap = staff.gap();
        if (visibleCountCut(gray, width, staff, firstCountCut)
                || visibleCountCut(gray, width, staff, secondCountCut)) return List.of();
        int closing = PrintedCadenceDurations.boundaryColumn(
                gray, width, staff, right + gap * .25f, false, false);
        if (closing < 0) return List.of();
        int last = uniquePrintedCut(gray, width, height, staff, right - 8 * gap, right - 3 * gap);
        if (last < 0) return List.of();
        float middle = (left + last) * .5f;
        int first = uniquePrintedCut(gray, width, height, staff,
                middle - (last - left) * .13f, middle + (last - left) * .13f);
        if (first < 0) return List.of();
        int pad = Math.round(gap * .45f);
        var parts = List.of(
                new MeasureRegion(row.left(), (first - pad) / (float) width, row.top(), row.bottom()),
                new MeasureRegion((first + pad) / (float) width, (last - pad) / (float) width,
                        row.top(), row.bottom()),
                new MeasureRegion((last + pad) / (float) width, row.right(), row.top(), row.bottom(), 1));
        var analysis = OmrScoreInterpreter.analyze(labels, gray, width, height, parts);
        if (!analysis.rests().isEmpty()
                || !closedThreeBeatRun(analysis.notes(), 0, parts.get(0), gray, width, height, staff)
                || !closedThreeBeatRun(analysis.notes(), 1, parts.get(1), gray, width, height, staff))
            return List.of();
        var chord = analysis.notes().stream().filter(n -> n.measureIndex() == 2).toList();
        if (chord.size() != 2) return List.of();
        var a = chord.get(0);
        var b = chord.get(1);
        return chord.stream().allMatch(n -> n.kind() == ScoreNoteEvent.Kind.PITCHED
                        && n.staffCount() == 1 && n.beamCount() == 0 && n.unbeamedDurationBeats() == 1
                        && n.augmentationDots() == 0 && n.tupletDivisor() == 1
                        && !n.tiedFromPrevious() && n.boundaryTies() == 0
                        && n.leadingRestBeats() == 0 && n.followingRestBeats() == 0
                        && (n.articulations() & NoteOrnament.GRACE) == 0)
                && a.stemDirection() != 0 && a.stemDirection() == b.stemDirection()
                && a.staffStep() != b.staffStep()
                && Math.abs(a.positionInMeasure() - b.positionInMeasure()) * (right - last) < gap * .25f
                ? parts : List.of();
    }

    private static boolean visibleCountCut(byte[] gray, int width,
            PlayingTechniqueDetector.Staff staff, int cut) {
        int top = Math.round(staff.top()), bottom = Math.round(staff.bottom());
        int radius = Math.max(2, Math.round(staff.gap() * .25f));
        for (int x = Math.max(1, cut - radius); x <= Math.min(width - 2, cut + radius); x++) {
            int ink = 0;
            for (int y = top; y <= bottom; y++)
                if ((gray[y * width + x] & 255) < 155) ink++;
            if (ink >= (bottom - top + 1) * .9f
                    && DottedDyadMeasureSeparator.fullInk(gray, width, x, top, staff.gap())) return true;
        }
        return false;
    }

    private static int uniquePrintedCut(byte[] gray, int width, int height,
            PlayingTechniqueDetector.Staff staff, float left, float right) {
        int first = -1, last = -1, top = Math.round(staff.top()), bottom = Math.round(staff.bottom());
        float gap = staff.gap();
        for (int x = Math.max(1, Math.round(left)); x <= Math.min(width - 2, Math.round(right)); x++) {
            if (!DottedDyadMeasureSeparator.fullInk(gray, width, x, top, gap)
                    || ClosedHeadBarlineGuard.attached(gray, width, height, x, top, bottom, gap)
                    || DottedDyadMeasureSeparator.continuesBeyondStaff(
                            gray, width, height, x, top, bottom, gap)) continue;
            if (last >= 0 && x != last + 1) return -1;
            if (first < 0) first = x;
            last = x;
        }
        return first < 0 || last == first || last - first > gap * .6f ? -1 : (first + last) / 2;
    }

    /** Literal evidence only: no meter fill, multi-rest placeholders or mixed clocks. */
    static double literalWrittenCapacity(
            List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests, int measure) {
        var all = notes.stream().filter(n -> n.measureIndex() == measure).toList();
        var metrical =
                all.stream()
                        .filter(n -> (n.articulations() & NoteOrnament.GRACE) == 0)
                        .sorted(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure))
                        .toList();
        if (metrical.isEmpty()) return Double.NaN;
        var first = metrical.get(0);
        int direction = first.stemDirection();
        boolean whole = metrical.size() == 1 && first.beamCount() == 0
                && first.unbeamedDurationBeats() == ScoreNoteEvent.DURATION_WHOLE
                && first.augmentationDots() == 0 && first.visualSize() == ScoreNoteEvent.VisualSize.FULL;
        boolean mixedDirections = false;
        for (var n : all) {
            if (n.staffCount() != 1
                    || n.staffIndex() != 0
                    || n.crossStaffBeam()
                    || n.kind() != ScoreNoteEvent.Kind.PITCHED
                    || n.tupletDivisor() != 1
                    || n.tupletNormalNotes() != 1
                    || !Float.isFinite(n.positionInMeasure())) return Double.NaN;
            if ((n.articulations() & NoteOrnament.GRACE) != 0) {
                if (n.leadingRestBeats() != 0 || n.followingRestBeats() != 0) return Double.NaN;
            } else {
                if ((!whole && n.stemDirection() == 0)
                        || n.beamCount() < 0
                        || (n.beamCount() == 0 && !(n.unbeamedDurationBeats() > 0))) return Double.NaN;
                mixedDirections |= n.stemDirection() != direction;
            }
        }
        var spans = spans(metrical, measure);
        if (spans.size() != 1 || !Double.isFinite(spans.get(0).beats)) return Double.NaN;
        double pitched = 0;
        for (int start = 0; start < metrical.size(); ) {
            double duration = ScoreNoteTiming.writtenDurationBeats(metrical.get(start));
            if (!Double.isFinite(duration) || duration <= 0) return Double.NaN;
            int end = start + 1;
            while (end < metrical.size()
                    && metrical.get(end).positionInMeasure()
                                    - metrical.get(start).positionInMeasure()
                            <= .018f) {
                if (!same(duration, ScoreNoteTiming.writtenDurationBeats(metrical.get(end))))
                    return Double.NaN;
                end++;
            }
            // Opposed directions across separate attacks still describe one written line.
            // Simultaneous opposed voices do not establish a single measure capacity.
            if (mixedDirections && end - start > 1) return Double.NaN;
            pitched += duration;
            start = end;
        }
        double literal = 0;
        int restGroups = 0;
        for (var rest : rests)
            if (rest.measureIndex() == measure) {
                if (rest.isFullMeasure()
                        || rest.staffCount() != 1
                        || rest.staffIndex() != 0
                        || !Double.isFinite(rest.durationBeats())
                        || rest.durationBeats() <= 0
                        || !Float.isFinite(rest.positionInMeasure())) return Double.NaN;
                literal += rest.durationBeats();
                restGroups++;
            }
        var span = spans.get(0);
        if (mixedDirections && restGroups != 0) return Double.NaN;
        return (span.groups + restGroups >= 2 || (whole && restGroups == 0))
                && same(span.beats, pitched + literal) ? span.beats : Double.NaN;
    }

    /** Parallel fingering guides above a proved staff can seed an overlapping empty reading. */
    static List<MeasureRegion> rejectFingeringGuideRows(
            List<MeasureRegion> regions, byte[] gray, byte[] raw, int width, int height) {
        if (gray == null || raw == null || gray.length != (long) width * height
                || raw.length != gray.length || regions.size() < 4) return regions;
        List<RawStaffLineDetector.StaffLines> printedGray = null;
        List<RawStaffLineDetector.StaffLines> printedRaw = null;
        List<MeasureRegion> kept = null;
        for (int i = 0; i < regions.size(); i++) {
            var proposal = regions.get(i);
            float top = proposal.top() * height;
            float gap = (proposal.bottom() - proposal.top()) * height / 8.2f;
            float left = proposal.left() * width, right = proposal.right() * width;
            boolean guide = false;
            if (proposal.cadenceQuarterBeats() == 0 && gap >= 12 && gap <= 23
                    && right - left >= gap * 65 && i + 3 < regions.size()) {
                var next = regions.get(i + 1);
                float offset = next.top() * height - top;
                if (offset >= gap * 4.3f && offset <= gap * 5.5f
                        && Math.abs(regions.get(i + 2).top() - next.top()) * height <= gap * .4f
                        && Math.abs(regions.get(i + 3).top() - next.top()) * height <= gap * .4f
                        && next.left() < proposal.left() && regions.get(i + 3).right() > proposal.right()
                        && pairedGuideInk(gray, width, height, left, right, top, gap)
                        && pairedGuideInk(raw, width, height, left, right, top, gap)) {
                    if (printedGray == null) {
                        printedGray = RawStaffLineDetector.detect(gray, width, height);
                        printedRaw = RawStaffLineDetector.detect(raw, width, height);
                    }
                    float lowerGap = (next.bottom() - next.top()) * height / 8.2f;
                    float lowerTop = next.top() * height + 2.1f * lowerGap;
                    guide = staffBelowGuide(printedGray, top + gap * 2.1f, lowerTop, gap)
                            && staffBelowGuide(printedRaw, top + gap * 2.1f, lowerTop, gap);
                }
            }
            if (guide) {
                if (kept == null) kept = new ArrayList<>(regions.subList(0, i));
            } else if (kept != null) kept.add(proposal);
        }
        return kept == null ? regions : List.copyOf(kept);
    }

    private static boolean pairedGuideInk(byte[] gray, int width, int height,
            float left, float right, float top, float gap) {
        // The right part of a raised fingering guide is nearly horizontal. Its two
        // rules are separate and much thinner than a beam or a complete staff.
        int x0 = Math.round(left + (right - left) * .46f);
        int x1 = Math.round(left + (right - left) * .64f);
        int y0 = Math.round(top + gap * .95f), y1 = Math.round(top + gap * 4.2f);
        if (x0 < 0 || x1 >= width || y0 < 0 || y1 >= height) return false;
        int first = -1, second = -1, thickness = 0;
        int count = 0;
        for (int y = y0; y <= y1; y++) {
            int dark = 0;
            for (int x = x0; x <= x1; x++) if ((gray[y * width + x] & 255) < 160) dark++;
            boolean ink = dark >= (x1 - x0 + 1) * .72f;
            if (!ink) {
                thickness = 0;
                continue;
            }
            if (thickness++ == 0) {
                if (++count == 1) first = y;
                else if (count == 2) second = y;
                else return false;
            }
            if (thickness > gap * .32f) return false;
        }
        return count == 2 && second - first >= gap * 1.14f && second - first <= gap * 1.45f;
    }

    private static boolean staffBelowGuide(List<RawStaffLineDetector.StaffLines> printed,
            float upperTop, float lowerTop, float gap) {
        boolean lower = false;
        for (var staff : printed) {
            if (Math.abs(staff.top() - upperTop) <= gap * .65f) return false;
            if (Math.abs(staff.top() - lowerTop) <= gap * .65f) lower = true;
        }
        return lower;
    }

    /** A wide region across several proved lower measures can be built from their ledger lines. */
    static List<MeasureRegion> rejectUpperLedgerRows(
            List<MeasureRegion> regions, byte[] gray, int width, int height) {
        if (gray == null || regions.size() < 4) return regions;
        List<MeasureRegion> kept = null;
        for (int i = 0; i < regions.size(); i++) {
            var proposed = regions.get(i);
            if (upperLedgerRow(proposed, regions, gray, width, height)) {
                if (kept == null) kept = new ArrayList<>(regions.subList(0, i));
            } else if (kept != null) {
                kept.add(proposed);
            }
        }
        return kept == null ? regions : List.copyOf(kept);
    }

    private static boolean upperLedgerRow(
            MeasureRegion proposed, List<MeasureRegion> regions, byte[] gray, int width, int height) {
        float band = (proposed.bottom() - proposed.top()) * height;
        float gap = band / 8.2f;
        float left = proposed.left() * width, right = proposed.right() * width;
        if (gap < 9 || gap > 30 || right - left < gap * 52 || proposed.cadenceQuarterBeats() != 0)
            return false;

        var lower = new ArrayList<MeasureRegion>();
        for (var region : regions) {
            float separation = (region.top() - proposed.top()) * height;
            float overlap = (proposed.bottom() - region.top()) * height;
            if (separation < gap * 1.15f || overlap < band * .52f
                    || (region.bottom() - proposed.bottom()) * height < gap * 1.6f
                    || region.left() >= proposed.right() || region.right() <= proposed.left())
                continue;
            lower.add(region);
        }
        if (lower.size() < 3) return false;
        lower.sort(Comparator.comparingDouble(MeasureRegion::left));

        float upperBottom = proposed.bottom() * height - gap * 2.1f;
        int proved = 0;
        for (int i = 1; i < lower.size(); i++) {
            var before = lower.get(i - 1);
            var after = lower.get(i);
            float a = before.right() * width, b = after.left() * width;
            float x = (a + b) * .5f;
            if (b < a || b - a > gap * 1.65f || x - left < gap * 1.6f
                    || right - x < gap * 1.6f
                    || Math.abs(before.top() - after.top()) * height > gap * 1.1f) continue;
            float lowerGap = (before.bottom() - before.top() + after.bottom() - after.top())
                    * height / 16.4f;
            float lowerBottom = (before.bottom() + after.bottom()) * height * .5f - lowerGap * 2.1f;
            if (!lowerDividerWithoutUpperStaff(
                    gray, width, height, a, b, x, gap, upperBottom, lowerGap, lowerBottom))
                continue;
            if (++proved == 2) return true;
        }
        return false;
    }

    private static boolean lowerDividerWithoutUpperStaff(
            byte[] gray, int width, int height, float left, float right, float divider,
            float gap, float upperBottom, float lowerGap, float lowerBottom) {
        // Inside the measure boundary pocket, a separate printed upper staff must have
        // its own five-rule frame. A stack of detached ledger lines does not have one.
        for (int offset = -4; offset <= 4; offset++) {
            float x = divider + offset * gap * .5f;
            if (PrintedDirectionStaff.printedRules(gray, width, height, x, upperBottom, gap) != null)
                return false;
        }
        for (int offset = -4; offset <= 4; offset++) {
            float x = divider + offset * lowerGap * .5f;
            var rails = PrintedDirectionStaff.printedRules(gray, width, height, x, lowerBottom, lowerGap);
            if (rails == null || Math.abs(rails[0] - lowerBottom) > lowerGap * .5f
                    || rails[0] - upperBottom < gap * 1.2f
                    || rails[0] - upperBottom > gap * 3.9f) continue;
            int bottom = Math.round(rails[0]);
            int top = Math.round(rails[0] - 4 * rails[1]);
            if (top < 0 || bottom >= height) continue;
            for (int col = Math.max(1, Math.round(left)); col <= Math.min(width - 2, Math.round(right)); col++)
                if (OmrMeasurePostProcessor.verticalRuleAt(gray, width, col, top, bottom, rails[1]))
                    return true;
        }
        return false;
    }

    /** Number OCR may propose a missing row, but text in a footer is not a staff. */
    static List<MeasureRegion> rejectUnprintedRows(
            List<MeasureRegion> raw,
            List<MeasureRegion> fitted,
            byte[] labels,
            byte[] gray,
            int width,
            int height) {
        return rejectUnprintedRows(raw, fitted, labels, gray, width, height, new HashSet<>());
    }

    static List<MeasureRegion> rejectUnprintedRows(
            List<MeasureRegion> raw,
            List<MeasureRegion> fitted,
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            Set<Float> rejectedAnchorTops) {
        if (raw.isEmpty()
                || labels == null
                || gray == null
                || labels.length != width * height
                || gray.length != width * height) return fitted;
        List<MeasureRegion> result = new ArrayList<>();
        List<RawStaffLineDetector.StaffLines> printedStaffs = null;
        for (var region : fitted) {
            float top = region.top(), bottom = region.bottom();
            float middle = (top + bottom) * .5f;
            MeasureRegion above = null, below = null;
            boolean overlaps = false, observedRow = false;
            for (var observed : raw) {
                overlaps |= observed.top() <= bottom && observed.bottom() >= top;
                if (observed.top() <= middle && observed.bottom() >= middle) {
                    observedRow = true;
                    break;
                }
                if (observed.bottom() < middle
                        && (above == null || observed.bottom() > above.bottom())) above = observed;
                if (observed.top() > middle && (below == null || observed.top() < below.top()))
                    below = observed;
            }
            if (overlaps) {
                if (observedRow || above == null || below == null) {
                    result.add(region);
                    continue;
                }
                float gapTop = Math.max(top, above.bottom());
                float gapBottom = Math.min(bottom, below.top());
                if (2 * (gapBottom - gapTop) < bottom - top) {
                    result.add(region);
                    continue;
                }
                if (printedStaffs == null)
                    printedStaffs = RawStaffLineDetector.detect(gray, width, height);
                if (!ownsPrintedStaff(above, printedStaffs, height)
                        || !ownsPrintedStaff(below, printedStaffs, height)
                        || ownsPrintedStaff(region, printedStaffs, height)) {
                    result.add(region);
                    continue;
                }
                // An OCR row in the gap cannot borrow staff pixels from a neighboring measure.
                top = gapTop;
                bottom = gapBottom;
            }
            int left = Math.max(0, Math.round(region.left() * width));
            int right = Math.min(width, Math.round(region.right() * width));
            if (hasStaffInk(
                    labels,
                    gray,
                    width,
                    left,
                    right,
                    Math.max(0, Math.round(top * height)),
                    Math.min(height, Math.round(bottom * height)))) {
                result.add(region);
            } else if (overlaps) {
                // MeasureNumberReconciler places a generated row at the anchor's exact top.
                rejectedAnchorTops.add(region.top());
            }
        }
        return List.copyOf(result);
    }

    private static boolean ownsPrintedStaff(
            MeasureRegion region, List<RawStaffLineDetector.StaffLines> staffs, int height) {
        for (var staff : staffs) {
            float middle = (staff.top() + staff.bottom()) * .5f;
            if (middle >= region.top() * height && middle <= region.bottom() * height) return true;
        }
        return false;
    }

    private static boolean hasStaffInk(
            byte[] labels, byte[] gray, int width, int left, int right, int top, int bottom) {
        int w = right - left, h = bottom - top, staff = 0;
        if (w <= 0 || h <= 0) return false;
        byte[] crop = new byte[w * h];
        for (int y = top; y < bottom; y++)
            for (int x = left; x < right; x++) {
                int at = y * width + x;
                if (labels[at] == OmrMeasurePostProcessor.STAFF) staff++;
                crop[(y - top) * w + x - left] = gray[at];
            }
        return staff >= w * 2 || !RawStaffLineDetector.detect(crop, w, h).isEmpty();
    }

    /** OCR counts cannot erase separators visibly spanning the original measure row. */
    static List<MeasureRegion> preservePrintedBoundaries(
            List<MeasureRegion> raw,
            List<MeasureRegion> fitted,
            byte[] gray,
            int width,
            int height) {
        return preservePrintedBoundaries(raw, fitted, null, gray, width, height);
    }

    static List<MeasureRegion> preservePrintedBoundaries(
            List<MeasureRegion> raw,
            List<MeasureRegion> fitted,
            byte[] labels,
            byte[] gray,
            int width,
            int height) {
        if (gray == null || gray.length != width * height) return fitted;
        List<MeasureRegion> result = new ArrayList<>();
        for (var region : fitted) {
            var pieces = WrittenMeasureRowPreservation.fragments(region, raw);
            boolean complete =
                    pieces.size() > 1
                            && Math.abs(pieces.get(0).left() - region.left()) < .006f
                            && Math.abs(pieces.get(pieces.size() - 1).right() - region.right())
                                    < .006f;
            for (int i = 1; complete && i < pieces.size(); i++) {
                float cut = (pieces.get(i - 1).right() + pieces.get(i).left()) * .5f;
                complete = PrintedMeasureBoundaryEvidence.printedBarline(region, cut, gray, width, height)
                        || printedDoubleBarline(region, cut, gray, width, height)
                        || printedBarlineNearCut(region, cut, gray, width, height)
                        || finiteDetectedSeparator(region, cut, labels, gray, width, height)
                        || pieces.size() == 2 && provesDottedHalfClosingBar(
                                pieces.get(0), pieces.get(1), raw, labels, gray, width, height);
                if (!complete && pieces.size() == 2 && provesClosedOctaveQuarter(
                        pieces.get(0), pieces.get(1), raw, labels, gray, width, height)) {
                    var cadence = pieces.get(1);
                    pieces = List.of(pieces.get(0), new MeasureRegion(
                            cadence.left(), cadence.right(), cadence.top(), cadence.bottom(), 1));
                    complete = true;
                }
            }
            if (complete) result.addAll(pieces);
            else result.add(region);
        }
        return List.copyOf(result);
    }

    /** Preserve a separate quarter-note octave after a literal three-beat double-stop run. */
    private static boolean provesClosedOctaveQuarter(
            MeasureRegion before, MeasureRegion cadence, List<MeasureRegion> raw,
            byte[] labels, byte[] gray, int width, int height) {
        if (labels == null || labels.length != gray.length || cadence.cadenceQuarterBeats() != 0)
            return false;
        int index = raw.indexOf(cadence);
        if (index < 2 || index + 1 >= raw.size() || !raw.get(index - 1).equals(before)
                || !WrittenMeasureRowPreservation.sameRow(before, cadence) || WrittenMeasureRowPreservation.sameRow(cadence, raw.get(index + 1))) return false;
        var header = raw.get(index - 2);
        if (!WrittenMeasureRowPreservation.sameRow(header, before)) return false;
        float left = cadence.left() * width, right = cadence.right() * width;
        float border = before.right() * width;
        float gap = (cadence.bottom() - cadence.top()) * height / 8.2f;
        if (gap < 10 || gap > 28 || right - left < gap * 5.5f || right - left > gap * 8f
                || border - before.left() * width < gap * 26f
                || left - border < gap * .55f || left - border > gap * 1.5f) return false;
        float center = (left + right) * .5f;
        float hint = cadence.bottom() * height - 2.1f * gap;
        var lead = PrintedDirectionStaff.printedRules(gray, width, height, center - gap * .5f, hint, gap);
        var tail = PrintedDirectionStaff.printedRules(gray, width, height, center, hint, gap);
        if (lead == null || tail == null || Math.abs(lead[0] - tail[0]) > gap * .2f
                || Math.abs(lead[1] - tail[1]) > gap * .08f) return false;
        var staff = new PlayingTechniqueDetector.Staff(tail[0] - 4 * tail[1], tail[0], tail[1], 0, 1);
        if (!ClosedSixteenthPairBeforeHalf.ownedSeparator(
                        gray, width, height, staff, (left + border) * .5f)
                || PrintedCadenceDurations.boundaryColumn(gray, width, staff, right, false, true) < 0)
            return false;

        var local = List.of(header, before, cadence);
        var analyzed = OmrScoreInterpreter.analyze(labels, gray, width, height, local);
        if (analyzed.rests().stream().anyMatch(rest -> rest.measureIndex() > 0)) return false;
        var run = completeSixteenthOctaves(analyzed.notes(), 1, before, width, height);
        if (run.size() != 24) return false;
        if (run.stream().anyMatch(note -> note.stemDirection() == 0))
            run = verifyOctaveShaft(run, before, gray, width, height, staff.gap());
        if (!ClosedSixteenthPairBeforeHalf.closedOctaveRailsBeforeTieValidation(
                run, before, gray, width, height, staff.gap(), staff.bottom())) return false;
        var chord = analyzed.notes().stream().filter(note -> note.measureIndex() == 2).toList();
        if (chord.size() != 2 || chord.stream().anyMatch(note -> !plainQuarterOwner(note))) return false;
        var a = chord.get(0);
        var b = chord.get(1);
        if (Math.abs(a.staffStep() - b.staffStep()) != 7 || a.stemDirection() != b.stemDirection())
            return false;
        float ax = left + a.positionInMeasure() * (right - left);
        float bx = left + b.positionInMeasure() * (right - left);
        float first = Math.min(ax, bx), last = Math.max(ax, bx);
        if (last - first > gap * .22f || first - left < gap * 1.45f || first - left > gap * 3.3f
                || right - last < gap * 2.7f
                || !PrintedCadenceDurations.emptyOutsideChord(
                        gray, width, staff, left, right, first, last, false)) return false;
        var budget = new PrintedBeamShafts.Budget(30_000);
        var firstShaft = PrintedBeamShafts.at(gray,width,height,ax,a.pageY() * height,staff.gap(),budget);
        var secondShaft = PrintedBeamShafts.at(gray,width,height,bx,b.pageY() * height,staff.gap(),budget);
        if (firstShaft.size() != 1 || secondShaft.size() != 1) return false;
        var one = firstShaft.get(0);
        var two = secondShaft.get(0);
        if (one.direction() != -a.stemDirection() || two.direction() != one.direction()
                || Math.max(one.left(), two.left()) > Math.min(one.right(), two.right())
                || Math.abs(one.endY() - two.endY()) > gap * .12f) return false;
        return MeterFontMatcher.standaloneReadings(labels, gray, width, height, local, analyzed.notes())
                .contains(new ScoreMeterChange(0, 3, 4));
    }

    private static boolean plainQuarterOwner(ScoreNoteEvent note) {
        return note.kind() == ScoreNoteEvent.Kind.PITCHED
                && note.staffIndex() == 0 && note.staffCount() == 1
                && note.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && note.unbeamedDurationBeats() == 1 && note.beamCount() == 0
                && note.augmentationDots() == 0 && note.tupletDivisor() == 1
                && note.stemDirection() != 0 && !note.crossStaffBeam()
                && !note.tiedFromPrevious() && note.boundaryTies() == 0
                && note.leadingRestBeats() == 0 && note.followingRestBeats() == 0
                && note.writtenAccidental() == ScoreNoteEvent.ACCIDENTAL_FROM_KEY
                && (note.articulations() & NoteOrnament.GRACE) == 0;
    }

    /** A lone dotted half can authenticate a separator on a former system-ending bar. */
    private static boolean provesDottedHalfClosingBar(
            MeasureRegion before,
            MeasureRegion cadence,
            List<MeasureRegion> raw,
            byte[] labels,
            byte[] gray,
            int width,
            int height) {
        if (labels == null || labels.length != gray.length) return false;
        int index = raw.indexOf(cadence);
        if (index < 1 || index + 1 == raw.size() || !raw.get(index - 1).equals(before)
                || WrittenMeasureRowPreservation.sameRow(cadence, raw.get(index + 1))) return false;
        float gap = (cadence.bottom() - cadence.top()) * height / 8.2f;
        float left = cadence.left() * width, right = cadence.right() * width;
        float precedingRight = before.right() * width;
        if (gap < 6 || gap > 32 || right - left < gap * 3.5f || right - left > gap * 8f
                || precedingRight - before.left() * width < gap * 12
                || left - precedingRight < gap * .55f || left - precedingRight > gap * 1.5f)
            return false;
        float hint = cadence.bottom() * height - 2.1f * gap;
        var rails = PrintedDirectionStaff.printedRules(gray, width, height, right - 2.5f * gap, hint, gap);
        if (rails == null) return false;
        gap = rails[1];
        var staff = new PlayingTechniqueDetector.Staff(rails[0] - 4 * gap, rails[0], gap, 0, 1);
        float seam = (precedingRight + left) * .5f;
        if (!hasClearSeamStroke(gray, width, height, staff, seam)
                || PrintedCadenceDurations.boundaryColumn(gray, width, staff, right, false, true) < 0)
            return false;

        var analysis = OmrScoreInterpreter.analyze(labels, gray, width, height, List.of(before, cadence));
        if (analysis.rests().stream().anyMatch(rest -> rest.measureIndex() == 1)) return false;
        var close = analysis.notes().stream().filter(note -> note.measureIndex() == 1).toList();
        if (close.size() != 1
                || analysis.notes().stream().filter(note -> note.measureIndex() == 0
                        && note.staffIndex() == 0 && note.staffCount() == 1
                        && (note.articulations() & NoteOrnament.GRACE) == 0).count() < 8)
            return false;
        var note = close.get(0);
        return note.kind() == ScoreNoteEvent.Kind.PITCHED
                && note.staffIndex() == 0 && note.staffCount() == 1
                && note.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && note.positionInMeasure() >= .15f && note.positionInMeasure() <= .65f
                && note.unbeamedDurationBeats() == 2 && note.augmentationDots() == 1
                && note.beamCount() == 0 && note.tupletDivisor() == 1 && note.stemDirection() != 0
                && !note.tiedFromPrevious() && !note.crossStaffBeam() && note.boundaryTies() == 0
                && note.leadingRestBeats() == 0 && note.followingRestBeats() == 0
                && (note.articulations() & NoteOrnament.GRACE) == 0;
    }

    private static boolean hasClearSeamStroke(
            byte[] gray, int width, int height, PlayingTechniqueDetector.Staff staff, float seam) {
        float gap = staff.gap();
        int top = Math.round(staff.top()), bottom = Math.round(staff.bottom());
        int near = Math.round(gap * .26f), far = Math.round(gap * .65f);
        int center = Math.round(seam);
        if (center - near < 0 || center + near >= width || top - far < 0 || bottom + far >= height)
            return false;
        boolean previous = false;
        for (int x = center - near; x <= center + near; x++) {
            int inside = 0, outside = 0;
            for (int y = top; y <= bottom; y++) if ((gray[y * width + x] & 255) < 150) inside++;
            for (int d = near; d <= far; d++) {
                if ((gray[(top - d) * width + x] & 255) < 150) outside++;
                if ((gray[(bottom + d) * width + x] & 255) < 150) outside++;
            }
            boolean stroke = inside >= (bottom - top + 1) * .95f && outside <= 1;
            if (stroke && previous) return true;
            previous = stroke;
        }
        return false;
    }

    /** A tilted staff can lose its rule peaks in the projection of a long merged measure. */
    private static boolean printedBarlineNearCut(
            MeasureRegion region, float cut, byte[] gray, int width, int height) {
        float estimatedGap = (region.bottom() - region.top()) * height / 8.2f;
        if (estimatedGap < 6) return false;
        float radius = estimatedGap * 8 / width;
        float left = Math.max(region.left(), cut - radius);
        float right = Math.min(region.right(), cut + radius);
        if (left == region.left() && right == region.right()
                || (cut - left) * width < estimatedGap * 5
                || (right - cut) * width < estimatedGap * 5) return false;
        var local = new MeasureRegion(left, right, region.top(), region.bottom());
        return PrintedMeasureBoundaryEvidence.printedBarline(local, cut, gray, width, height, true);
    }

    /** A detected two-rule separator can sit inside a crop with extra vertical padding. */
    private static boolean finiteDetectedSeparator(MeasureRegion bar, float cut,
            byte[] labels, byte[] gray, int width, int height) {
        float gap = (bar.bottom() - bar.top()) * height / 8f;
        if (gap < 8 || gap > 30) return false;
        float x = cut * width;
        float center = (bar.top() + bar.bottom()) * height * .5f;
        var staff = PrintedDirectionStaff.printedRules(gray, width, height, x, center + 2 * gap, gap);
        if (staff == null) return false;
        int[] rows = new int[5];
        for (int i = 0; i < rows.length; i++) rows[i] = Math.round(staff[0] - (4 - i) * staff[1]);
        return OmrMeasurePostProcessor.provesFiniteBarline(
                labels, gray, width, height, Math.round(x), rows, staff[1], 0);
    }

    private static boolean printedDoubleBarline(
            MeasureRegion region, float cut, byte[] gray, int width, int height) {
        int top = Math.max(0, Math.round(region.top() * height));
        int bottom = Math.min(height - 1, Math.round(region.bottom() * height));
        int center = Math.round(cut * width);
        int left = Math.max(0, center - Math.round(width * .065f));
        int right = Math.min(width - 1, center + Math.round(width * .065f));
        int cropWidth = right - left + 1, cropHeight = bottom - top + 1;
        if (cropWidth < 24 || cropHeight < 20) return false;
        byte[] crop = new byte[cropWidth * cropHeight];
        for (int y = top; y <= bottom; y++)
            System.arraycopy(gray, y * width + left, crop, (y - top) * cropWidth, cropWidth);
        var staffs = RawStaffLineDetector.detect(crop, cropWidth, cropHeight);
        if (staffs.size() != 1) return false;
        var staff = staffs.get(0);
        int a = top + staff.top(), b = top + staff.bottom();
        float gap = staff.gap();
        int reach = Math.max(3, Math.round(gap * .8f));
        int firstRail = -1, lastRail = -1;
        for (int x = Math.max(0, center - reach); x <= Math.min(width - 1, center + reach); x++) {
            int dark = 0;
            for (int y = a; y <= b; y++) if ((gray[y * width + x] & 255) < 150) dark++;
            if (dark < (b - a + 1) * .93f) continue;
            int outside = 0;
            for (int edge = 0; edge < 2; edge++)
                for (int distance = 3; distance <= Math.round(gap * .5f); distance++) {
                    int y = edge == 0 ? a - distance : b + distance;
                    if (y < 0 || y >= height || (gray[y * width + x] & 255) < 150) outside++;
                }
            if (outside > 2) continue;
            if (firstRail < 0) firstRail = x;
            lastRail = x;
        }
        if (firstRail < 0 || lastRail - firstRail < gap * .44f) return false;
        for (int x = firstRail + 2; x <= lastRail - 2; x++) {
            boolean clear = true;
            for (int space = 0; space < 4; space++) {
                int y = Math.round(a + (space + .5f) * (b - a) / 4);
                if ((gray[y * width + x] & 255) < 180) clear = false;
            }
            if (clear) return true;
        }
        return false;
    }

    private record Span(double beats, int groups, boolean allBeamed) {}

    static List<MeasureRegion> preserveCompleteRuns(
            List<MeasureRegion> raw,
            List<MeasureRegion> fitted,
            List<ScoreNoteEvent> notes,
            byte[] gray,
            int width,
            int height) {
        return preserveCompleteRuns(raw, fitted, notes, List.of(), null, gray, width, height);
    }

    static List<MeasureRegion> preserveCompleteRuns(
            List<MeasureRegion> raw,
            List<MeasureRegion> fitted,
            List<ScoreNoteEvent> notes,
            List<ScoreRestEvent> rests,
            byte[] labels,
            byte[] gray,
            int width,
            int height) {
        List<MeasureRegion> result = new ArrayList<>(fitted);
        List<RawStaffLineDetector.StaffLines> staffs = null;
        for (int index = 0; index < raw.size(); index++) {
            MeasureRegion region = raw.get(index);
            List<MeasureRegion> pieces = WrittenMeasureRowPreservation.fragments(region, result);
            if (pieces.size() != 2
                    || Math.abs(pieces.get(0).left() - region.left()) > .006f
                    || Math.abs(pieces.get(1).right() - region.right()) > .006f) continue;
            float cut = (pieces.get(0).right() + pieces.get(1).left()) * .5f;
            var octaves = completeSixteenthOctaves(notes, index, region, width, height);
            if (!octaves.isEmpty() && gray != null
                    && !PrintedMeasureBoundaryEvidence.printedBarline(region, cut, gray, width, height, true)) {
                if (staffs == null) staffs = RawStaffLineDetector.detect(gray, width, height);
                if (ownsSingleStaffRun(
                        raw, notes, rests, index, octaves, staffs, labels, gray, width, height, cut)) {
                    int at = result.indexOf(pieces.get(0));
                    result.removeAll(pieces);
                    result.add(at, region);
                    continue;
                }
            }
            if (PrintedMeasureBoundaryEvidence.printedBarline(region, cut, gray, width, height)) continue;
            List<Span> voices = spans(notes, index);
            boolean complete = false;
            for (Span voice : voices) {
                if (!voice.allBeamed || voice.groups < 8 || voice.beats < .5 || voice.beats > 16)
                    continue;
                if (voices.stream().filter(other -> same(other.beats, voice.beats)).count() < 2)
                    continue;
                int matchingBars = 0;
                for (int neighbor = 0; neighbor < raw.size(); neighbor++) {
                    if (neighbor == index
                            || !WrittenMeasureRowPreservation.sameRow(raw.get(neighbor), region)
                            || WrittenMeasureRowPreservation.fragments(raw.get(neighbor), fitted).size() != 1) continue;
                    if (spans(notes, neighbor).stream()
                            .anyMatch(other -> same(other.beats, voice.beats))) matchingBars++;
                }
                if (matchingBars >= 2) {
                    complete = true;
                    break;
                }
            }
            if (!complete) continue;
            int at = result.indexOf(pieces.get(0));
            result.removeAll(pieces);
            result.add(at, region);
        }
        return List.copyOf(result);
    }

    private static List<ScoreNoteEvent> completeSixteenthOctaves(
            List<ScoreNoteEvent> notes, int index, MeasureRegion region, int width, int height) {
        var local = notes.stream()
                .filter(n -> n.measureIndex() == index)
                .sorted(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure))
                .toList();
        if ((local.size() != 24 && local.size() != 32) || local.stream().anyMatch(n ->
                n.staffCount() != 1 || n.staffIndex() != 0
                || n.beamCount() != 2 || n.augmentationDots() != 0
                || n.tupletDivisor() != 1 || n.unbeamedDurationBeats() != 0))
            return List.of();
        float gap = (region.bottom() - region.top()) * height / 8.2f;
        float span = (region.right() - region.left()) * width;
        boolean unresolved = false;
        for (int i = 0; i < local.size(); i += 2) {
            var a = local.get(i);
            var b = local.get(i + 1);
            if (Math.abs(a.staffStep() - b.staffStep()) != 7
                    || (b.positionInMeasure() - a.positionInMeasure()) * span > gap * .33f)
                return List.of();
            int first = a.stemDirection(), second = b.stemDirection();
            if (local.size() == 24 && (first == 0 || second == 0)) {
                if (first == second || unresolved) return List.of();
                unresolved = true;
            } else if (first != second) return List.of();
        }
        return local;
    }

    private static boolean ownsSingleStaffRun(
            List<MeasureRegion> raw, List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests,
            int index, List<ScoreNoteEvent> octaves, List<RawStaffLineDetector.StaffLines> staffs,
            byte[] labels, byte[] gray, int width, int height, float cut) {
        var region = raw.get(index);
        var local = staffs.stream().filter(s -> s.center() > region.top() * height
                && s.center() < region.bottom() * height).toList();
        if (local.size() != 1) return false;
        var rails = local.get(0);
        var staff = new PlayingTechniqueDetector.Staff(rails.top(), rails.bottom(), rails.gap(), 0, 1);
        if (ClosedSixteenthPairBeforeHalf.ownedSeparator(gray, width, height, staff, cut * width))
            return false;
        if (octaves.size() == 24 && octaves.stream().anyMatch(note -> note.stemDirection() == 0)) {
            var verified = verifyOctaveShaft(octaves, region, gray, width, height, staff.gap());
            if (verified.isEmpty()) return false;
            if (ClosedSixteenthPairBeforeHalf.closedOctaveRailsBeforeTieValidation(
                    verified, region, gray, width, height, rails.gap(), rails.bottom()))
                return ownsInlineTriple(raw, rests, index, verified, staff, labels, gray, width, height);
            return ownsClippedInlineTripleBar(
                    raw, rests, index, verified, staff, labels, gray, width, height, cut);
        }
        boolean fourBeat = octaves.size() == 32;
        if (fourBeat) {
            if (rests.stream().anyMatch(rest -> rest.measureIndex() == index)
                    || !cutPassesThroughOwnedOctave(octaves, region, gray, width, height, staff, cut)
                    || !ClosedSixteenthPairBeforeHalf.closedFourBeatOctavesAtClippedHead(
                            octaves, region, gray, width, height, rails.gap(), rails.bottom()))
                return false;
        } else if (!ClosedSixteenthPairBeforeHalf.closedOctaveRailsBeforeTieValidation(
                octaves, region, gray, width, height, rails.gap(), rails.bottom())) {
            return ownsClippedInlineTripleBar(
                    raw, rests, index, octaves, staff, labels, gray, width, height, cut);
        }

        for (int other = 0; other < raw.size(); other++) {
            var peer = raw.get(other);
            if (other == index || !WrittenMeasureRowPreservation.sameRow(peer, region)) continue;
            var head = completeSixteenthOctaves(notes, other, peer, width, height);
            if (head.size() != octaves.size()) continue;
            if (!fourBeat && ClosedSixteenthPairBeforeHalf.closedOctaveRailsBeforeTieValidation(
                    head, peer, gray, width, height, rails.gap(), rails.bottom())) return true;
            float seam = (peer.left() > region.left()
                    ? peer.left() + region.right() : region.left() + peer.right()) * width * .5f;
            if (fourBeat && Math.abs(other - index) == 1
                    && ClosedSixteenthPairBeforeHalf.ownedSeparator(gray, width, height, staff, seam)
                    && ClosedSixteenthPairBeforeHalf.closedSixteenths(
                            head, peer, gray, width, height, rails.gap(), rails.bottom())) return true;
        }
        return !fourBeat && ownsInlineTriple(raw, rests, index, octaves, staff, labels, gray, width, height);
    }

    /** A missing model stem can contribute to the boundary proof only through its printed shaft. */
    private static List<ScoreNoteEvent> verifyOctaveShaft(
            List<ScoreNoteEvent> octaves,
            MeasureRegion region,
            byte[] gray,
            int width,
            int height,
            float gap) {
        for (int i = 0; i < octaves.size(); i += 2) {
            var a = octaves.get(i);
            var b = octaves.get(i + 1);
            if (a.stemDirection() != 0 && b.stemDirection() != 0) continue;
            int missing = a.stemDirection() == 0 ? i : i + 1;
            int direction = a.stemDirection() == 0 ? b.stemDirection() : a.stemDirection();
            float span = (region.right() - region.left()) * width;
            float firstX = region.left() * width + a.positionInMeasure() * span;
            float secondX = region.left() * width + b.positionInMeasure() * span;
            var budget = new PrintedBeamShafts.Budget(100_000);
            var first =
                    PrintedBeamShafts.at(gray, width, height, firstX, a.pageY() * height, gap, budget);
            var second =
                    PrintedBeamShafts.at(gray, width, height, secondX, b.pageY() * height, gap, budget);
            int matches = 0;
            for (var left : first) {
                if (left.direction() != -direction) continue;
                for (var right : second) {
                    if (right.direction() == left.direction()
                            && Math.max(left.left(), right.left()) <= Math.min(left.right(), right.right())
                            && Math.abs(left.endY() - right.endY()) < gap * .2f) {
                        if (++matches > 1) return List.of();
                    }
                }
            }
            if (matches != 1 || budget.refused()) return List.of();
            var verified = new ArrayList<>(octaves);
            verified.set(missing, verified.get(missing).withStemDirection(direction));
            if (verified.stream().anyMatch(note ->
                    !ClosedSixteenthPairBeforeHalf.writtenHead(note, false)
                            || (note.articulations() & NoteOrnament.GRACE) != 0)) return List.of();
            return verified;
        }
        return List.of();
    }

    private static boolean ownsClippedInlineTripleBar(
            List<MeasureRegion> raw, List<ScoreRestEvent> rests, int index,
            List<ScoreNoteEvent> octaves, PlayingTechniqueDetector.Staff staff,
            byte[] labels, byte[] gray, int width, int height, float cut) {
        // A sloping beam may touch a staff rule. Require the actual closing barline
        // and the shared shaft of the pair bisected by the proposed divider.
        if (index + 1 >= raw.size() || octaves.stream().anyMatch(n ->
                !ClosedSixteenthPairBeforeHalf.writtenHead(n, false)
                        || (n.articulations() & NoteOrnament.GRACE) != 0)) return false;
        var region = raw.get(index);
        var next = raw.get(index + 1);
        float right = region.right() * width, left = next.left() * width;
        return left > right && left - right <= staff.gap() * 1.5f && WrittenMeasureRowPreservation.sameRow(region, next)
                && ClosedSixteenthPairBeforeHalf.ownedSeparator(
                        gray, width, height, staff, (right + left) * .5f)
                && cutPassesThroughOwnedOctave(octaves, region, gray, width, height, staff, cut)
                && ownsInlineTriple(raw, rests, index, octaves, staff, labels, gray, width, height);
    }

    private static boolean cutPassesThroughOwnedOctave(
            List<ScoreNoteEvent> notes, MeasureRegion region, byte[] gray, int width, int height,
            PlayingTechniqueDetector.Staff staff, float cut) {
        float gap = staff.gap(), span = (region.right() - region.left()) * width;
        var budget = new PrintedBeamShafts.Budget(100_000);
        for (int i = 0; i < notes.size(); i += 2) {
            var a = notes.get(i);
            var b = notes.get(i + 1);
            float x1 = region.left() * width + a.positionInMeasure() * span;
            float x2 = region.left() * width + b.positionInMeasure() * span;
            if (Math.abs(x1 - cut * width) > gap * .35f || Math.abs(x2 - cut * width) > gap * .35f)
                continue;
            var one = PrintedBeamShafts.at(gray, width, height, x1, a.pageY() * height, gap, budget);
            var two = PrintedBeamShafts.at(gray, width, height, x2, b.pageY() * height, gap, budget);
            if (one.size() != 1 || two.size() != 1) continue;
            var first = one.get(0);
            var second = two.get(0);
            if (first.direction() == -a.stemDirection()
                    && second.direction() == first.direction()
                    && Math.max(first.left(), second.left()) <= Math.min(first.right(), second.right())
                    && Math.abs(first.endY() - second.endY()) < gap * .2f) return true;
        }
        return false;
    }

    private static boolean ownsInlineTriple(
            List<MeasureRegion> raw, List<ScoreRestEvent> rests, int index,
            List<ScoreNoteEvent> run, PlayingTechniqueDetector.Staff staff,
            byte[] labels, byte[] gray, int width, int height) {
        if (index == 0 || labels == null
                || rests.stream().anyMatch(rest -> rest.measureIndex() == index))
            return false;
        var region = raw.get(index);
        var previous = raw.get(index - 1);
        float left = region.left() * width;
        float priorRight = previous.right() * width;
        float gap = staff.gap();
        if (!WrittenMeasureRowPreservation.sameRow(region, previous) || left <= priorRight || left - priorRight > gap * 1.5f)
            return false;
        int owned = 0;
        for (var crop : MeterChangeDetector.candidates(labels, gray, width, height)) {
            if (crop.left() < left || crop.right() > left + gap * 4
                    || crop.right() - crop.left() > gap * 2.4f
                    || MeterChangeDetector.followingMeasure(crop, width, height, raw) != index
                    || !MeterChangeDetector.precedesNotes(
                            crop, labels, gray, width, height, index, raw, run)
                    || !InlineTripleMeterNoteAlias.provesPrintedTriple(
                            crop, gray, width, height, staff, (left + priorRight) * .5f))
                continue;
            if (++owned > 1) return false;
        }
        return owned == 1;
    }

    static boolean same(double a, double b) {
        return Math.abs(a - b) < .01;
    }

    private static List<Span> spans(List<ScoreNoteEvent> notes, int measure) {
        List<Span> result = new ArrayList<>();
        var lanes =
                notes.stream()
                        .filter(n -> n.measureIndex() == measure)
                        .map(n -> n.staffCount() * 16 + n.staffIndex())
                        .distinct()
                        .collect(java.util.stream.Collectors.toList());
        for (int lane : lanes) {
            var voice =
                    notes.stream()
                            .filter(
                                    n ->
                                            n.measureIndex() == measure
                                                    && n.staffCount() * 16 + n.staffIndex() == lane)
                            .sorted(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure))
                            .collect(java.util.stream.Collectors.toList());
            double beats = 0;
            int groups = 0;
            boolean beamed = true, valid = true;
            for (int start = 0; start < voice.size(); ) {
                int end = start;
                double duration = 0, rest = 0, leading = 0;
                while (end < voice.size()
                        && voice.get(end).positionInMeasure() - voice.get(start).positionInMeasure()
                                <= .018f) {
                    var note = voice.get(end++);
                    double written = ScoreNoteTiming.writtenDurationBeats(note);
                    if (!Double.isFinite(written)
                            || (note.articulations() & NoteOrnament.GRACE) != 0) valid = false;
                    duration = Math.max(duration, written);
                    rest = Math.max(rest, note.followingRestBeats());
                    leading = Math.max(leading, note.leadingRestBeats());
                    beamed &= note.beamCount() > 0 && rest == 0 && leading == 0;
                }
                beats += duration + rest + (groups == 0 ? leading : 0);
                groups++;
                start = end;
            }
            if (valid) result.add(new Span(beats, groups, beamed));
        }
        return result;
    }

    static boolean completeTerminalNumberedGrandStaffBar(
            MeasureRegion region, byte[] labels, byte[] gray, int width, int height) {
        if (gray == null || labels == null || gray.length != (long) width * height
                || labels.length != gray.length || region.cadenceQuarterBeats() != 0) return false;
        float span = region.right() - region.left();
        if (span < .5f || !PrintedMeasureBoundaryEvidence.printedBarline(region, region.right(), gray, width, height)
                || PrintedMeasureBoundaryEvidence.printedBarline(region, region.left() + span / 3f, gray, width, height)
                || PrintedMeasureBoundaryEvidence.printedBarline(region, region.left() + span * 2f / 3f, gray, width, height))
            return false;
        var analyzed = OmrScoreInterpreter.analyze(labels, gray, width, height, List.of(region));
        return synchronizedEighthLanes(analyzed.notes(), analyzed.rests());
    }

    /** Two source staves must carry the same eight literal attack or rest columns. */
    private static boolean synchronizedEighthLanes(List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests) {
        if (notes.stream().anyMatch(n -> n.staffCount() != 2 || n.staffIndex() < 0 || n.staffIndex() > 1
                || n.kind() != ScoreNoteEvent.Kind.PITCHED || n.visualSize() != ScoreNoteEvent.VisualSize.FULL
                || n.beamCount() != 1 || n.tupletDivisor() != 1 || n.tupletNormalNotes() != 1
                || n.stemDirection() == 0 || n.crossStaffBeam() || n.augmentationDots() != 0
                || (n.articulations() & NoteOrnament.GRACE) != 0)
                || rests.stream().anyMatch(r -> r.staffCount() != 2 || r.staffIndex() < 0
                        || r.staffIndex() > 1 || r.isFullMeasure() || r.durationBeats() != .5))
            return false;
        var upper = eighthColumns(0, notes, rests);
        var lower = eighthColumns(1, notes, rests);
        if (upper.size() != 8 || lower.size() != 8) return false;
        for (int i = 0; i < 8; i++)
            if (Math.abs(upper.get(i) - lower.get(i)) > .012f) return false;
        return true;
    }

    private static List<Float> eighthColumns(int staff, List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests) {
        var voice = notes.stream().filter(n -> n.staffIndex() == staff)
                .sorted(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure)).toList();
        if (voice.isEmpty()) return List.of();
        int stem = voice.get(0).stemDirection();
        var columns = new ArrayList<Float>();
        for (var note : voice) {
            if (note.stemDirection() != stem) return List.of();
            float x = note.positionInMeasure();
            if (columns.isEmpty() || x - columns.get(columns.size() - 1) > .012f) columns.add(x);
        }
        if (columns.size() < 6) return List.of();
        for (var rest : rests) {
            if (rest.staffIndex() != staff) continue;
            float x = rest.positionInMeasure();
            if (columns.stream().anyMatch(column -> Math.abs(column - x) <= .012f)) return List.of();
            columns.add(x);
        }
        columns.sort(Float::compare);
        return columns;
    }
}
