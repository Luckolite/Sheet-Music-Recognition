// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.MeterSignatureGeometry.SignatureStaff;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Bounded crops of stacked signature glyphs, including signatures inside a system. */
public final class MeterChangeDetector {
    public record Crop(int left, int top, int right, int bottom, int firstLine, float gap) {}

    /** Engraved C / cut-C signs, independent of digit OCR; conflicting staff copies abstain. */
    public static List<ScoreMeterChange> commonTimeReadings(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes) {
        return uniqueRasterReadings(
                rasterCandidates(labels, gray, width, height, measures, notes, false, null, null));
    }

    /** Raster C, cut-C and complete stacked fours share one conflict decision per measure. */
    public static List<ScoreMeterChange> rasterMeterReadings(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes) {
        return uniqueRasterReadings(
                rasterMeterCandidates(labels, gray, width, height, measures, notes));
    }

    /** Preserve competing raster choices until the caller has merged its OCR evidence. */
    public static List<ScoreMeterChange> rasterMeterCandidates(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes) {
        return rasterCandidates(labels, gray, width, height, measures, notes, true, null, null);
    }

    private static List<ScoreMeterChange> uniqueRasterReadings(List<ScoreMeterChange> candidates) {
        var counts = new java.util.HashMap<Integer, Integer>();
        for (var candidate : candidates) counts.merge(candidate.measureIndex(), 1, Integer::sum);
        if (MeterCandidateSourcePolicy.MUTABLE_OCR_LISTS)
            return candidates.stream()
                    .filter(candidate -> counts.get(candidate.measureIndex()) == 1)
                    .collect(java.util.stream.Collectors.toList());
        return candidates.stream()
                .filter(candidate -> counts.get(candidate.measureIndex()) == 1)
                .toList();
    }

    static List<ScoreMeterChange> rasterCandidates(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            boolean numeric, List<Crop> retained, Set<Crop> boundarySeeds) {
        if (labels == null
                || gray == null
                || labels.length != width * height
                || gray.length != width * height) return List.of();
        var readings = new java.util.TreeMap<Integer, java.util.Set<ScoreMeterChange>>();
        var rawStaffs = RawStaffLineDetector.detectPrepared(gray, width, height);
        var staffs = MeterSignatureGeometry.signatureStaffs(labels, gray, width, height, rawStaffs);
        for (var geometry : staffs)
            for (var reading :
                    CommonTimeMeter.candidates(
                            labels,
                            gray,
                            width,
                            height,
                            geometry.lines().top(),
                            geometry.lines().gap(),
                            geometry.slope())) {
                var crop = reading.crop();
                int measure = followingMeasure(crop, width, height, measures);
                if (measure < 0
                        || !precedesNotes(
                                crop, labels, gray, width, height, measure, measures, notes))
                    continue;
                readings.computeIfAbsent(measure, ignored -> new java.util.HashSet<>())
                        .add(new ScoreMeterChange(measure, reading.numerator(), reading.numerator()));
            }
        for (var proof : PairedInlineCommonTime.prove(labels, gray, width, height, measures, rawStaffs)) {
            boolean precedes = true;
            for (var crop : proof.copies())
                if (!precedesNotes(crop, width, height, proof.measureIndex(), measures, notes))
                    precedes = false;
            if (precedes)
                readings.computeIfAbsent(proof.measureIndex(), ignored -> new java.util.HashSet<>())
                        .add(new ScoreMeterChange(proof.measureIndex(), 4, 4));
        }
        if (numeric) {
            var crops = eligibleCrops(labels, gray, width, height, measures, notes, rawStaffs, staffs, boundarySeeds);
            if (retained != null) retained.addAll(crops);
            for (var crop : crops) {
                int measure = followingMeasure(crop, width, height, measures);
                if (measure < 0) continue;
                int lastLine;
                if (MeterCandidateSourcePolicy.HOIST_NUMERIC_LAST_LINE)
                    lastLine = Math.round(crop.firstLine() + 4 * crop.gap());
                boolean four = false;
                for (int x = crop.left(); x < crop.right() && !four; x++)
                    four =
                            OmrMeasurePostProcessor.stackedFourMeterCounters(
                                    gray,
                                    width,
                                    height,
                                    x,
                                    crop.firstLine(),
                                    MeterCandidateSourcePolicy.HOIST_NUMERIC_LAST_LINE
                                            ? lastLine : Math.round(crop.firstLine() + 4 * crop.gap()),
                                    crop.gap());
                if (four)
                    readings.computeIfAbsent(measure, ignored -> new java.util.HashSet<>())
                            .add(new ScoreMeterChange(measure, 4, 4));
                int middle = (crop.left() + crop.right()) / 2;
                int end = Math.min(crop.right(), Math.round(middle + crop.gap() * .65f));
                for (int x = middle; x < end; x++) {
                    if (!OmrMeasurePostProcessor.twoOverFourCounters(
                            gray, width, height, x, crop.firstLine(),
                            MeterCandidateSourcePolicy.HOIST_NUMERIC_LAST_LINE
                                    ? lastLine : Math.round(crop.firstLine() + 4 * crop.gap()),
                            crop.gap())) continue;
                    readings.computeIfAbsent(measure, ignored -> new java.util.HashSet<>())
                            .add(new ScoreMeterChange(measure, 2, 4));
                    break;
                }
            }
        }
        if (MeterCandidateSourcePolicy.OPENING_CUT_RAIL_PHASE
                && !measures.isEmpty() && !readings.containsKey(0)
                && MeterSignatureGeometry.openingCutAtAdjacentRailPhase(
                        labels, gray, width, height, measures, notes, staffs))
            readings.put(0, java.util.Set.of(new ScoreMeterChange(0, 2, 2)));
        var result = new ArrayList<ScoreMeterChange>();
        var meterOrder = java.util.Comparator.comparingInt(ScoreMeterChange::numerator)
                .thenComparingInt(ScoreMeterChange::denominator);
        for (var values : readings.values())
            values.stream().sorted(meterOrder).forEach(result::add);
        return List.copyOf(result);
    }

    /** Resolve contradictory staff copies only when two complete written bars support one reading. */
    static ScoreMeterChange resolveConflict(
            java.util.Set<ScoreMeterChange> choices, List<ScoreNoteEvent> notes, int nextChange) {
        ScoreMeterChange winner = null;
        for (var choice : choices) {
            int supportedBars = 0;
            for (int bar = choice.measureIndex();
                    bar < Math.min(nextChange, choice.measureIndex() + 3);
                    bar++) {
                java.util.Map<Integer, List<ScoreNoteEvent>> lanes = new java.util.HashMap<>();
                for (var note : notes)
                    if (note.measureIndex() == bar)
                        lanes.computeIfAbsent(
                                        note.staffCount() * 16 + note.staffIndex(),
                                        ignored -> new ArrayList<>())
                                .add(note);
                boolean supported = false;
                for (var lane : lanes.values()) {
                    lane.sort(
                            java.util.Comparator.comparingDouble(
                                    ScoreNoteEvent::positionInMeasure));
                    double total = 0, duration = 0;
                    float position = -1;
                    boolean reliable = true;
                    for (var note : lane) {
                        if (note.crossStaffBeam()
                                || (note.beamCount() == 0 && note.unbeamedDurationBeats() == 0)) {
                            reliable = false;
                            break;
                        }
                        if (position < 0 || note.positionInMeasure() - position > .018f) {
                            total += duration;
                            duration = 0;
                            position = note.positionInMeasure();
                        }
                        duration =
                                Math.max(
                                        duration,
                                        ScoreNoteTiming.writtenDurationBeats(note)
                                                + note.followingRestBeats()
                                                + note.leadingRestBeats());
                    }
                    if (reliable && Math.abs(total + duration - choice.quarterBeats()) < .01)
                        supported = true;
                }
                if (supported) supportedBars++;
            }
            if (supportedBars >= 2) {
                if (winner != null)
                    return null; // Equal-duration alternatives such as 3/4 and 6/8 stay ambiguous.
                winner = choice;
            }
        }
        return winner;
    }

    /**
     * Reject a lone OCR meter reading only when two later printed bars independently agree on
     * the same different duration. Sparse or partly unreadable passages remain inconclusive.
     */
    public static boolean contradictedByWrittenBars(
            ScoreMeterChange choice, List<ScoreNoteEvent> notes, int nextChange) {
        var alternatives = new ArrayList<Double>();
        for (int bar = choice.measureIndex();
                bar < Math.min(nextChange, choice.measureIndex() + 3);
                bar++) {
            List<Double> totals = WrittenMeterLaneEvidence.reliableLaneTotals(notes, bar);
            if (totals.stream().anyMatch(total -> WrittenMeterLaneEvidence.closeDuration(total, choice.quarterBeats())))
                return false;
            for (double total : totals) {
                if (total <= 0) continue;
                int supportingBars = 1;
                for (int later = bar + 1;
                        later < Math.min(nextChange, choice.measureIndex() + 3);
                        later++)
                    if (WrittenMeterLaneEvidence.reliableLaneTotals(notes, later).stream()
                            .anyMatch(other -> WrittenMeterLaneEvidence.closeDuration(other, total))) supportingBars++;
                if (supportingBars >= 2) alternatives.add(total);
            }
        }
        return !alternatives.isEmpty();
    }

    /** An OCR-only change can be a clef or other stacked ink in the same header slot. */
    public static List<ScoreMeterChange> filterContradictedOcrMeters(
            List<ScoreMeterChange> readings,
            java.util.Set<Integer> rasterMeasures,
            List<ScoreNoteEvent> notes,
            int measureCount) {
        var accepted = new ArrayList<ScoreMeterChange>(readings.size());
        for (int i = 0; i < readings.size(); i++) {
            var choice = readings.get(i);
            int next = i + 1 < readings.size() ? readings.get(i + 1).measureIndex() : measureCount;
            if (choice.measureIndex() == 0 || choice.denominator() != 2
                    || rasterMeasures.contains(choice.measureIndex())
                    || !contradictedByWrittenBars(choice, notes, next)) {
                accepted.add(choice);
            }
        }
        return List.copyOf(accepted);
    }

    /** Tiny stem/rest crops can OCR as 1/1, 2/1, 1/2 or 1/4. Reject those readings only
     * when multiple complete written bars contradict them. Other readings remain
     * unchanged: missed beams can make even genuine compound bars disagree. */
    public static List<ScoreMeterChange> filterWholeNoteOcrReadings(
            List<ScoreMeterChange> readings, List<ScoreNoteEvent> notes, int measureCount) {
        var sorted = MeterCandidateSourcePolicy.MUTABLE_OCR_LISTS
                ? readings.stream()
                        .sorted(java.util.Comparator.comparingInt(ScoreMeterChange::measureIndex))
                        .collect(java.util.stream.Collectors.toList())
                : readings.stream()
                        .sorted(java.util.Comparator.comparingInt(ScoreMeterChange::measureIndex))
                        .toList();
        var result = new ArrayList<ScoreMeterChange>();
        for (int i = 0; i < sorted.size(); i++) {
            var choice = sorted.get(i);
            int next = i + 1 < sorted.size() ? sorted.get(i + 1).measureIndex() : measureCount;
            boolean suspicious =
                    choice.denominator() == 1
                            || choice.numerator() == 1
                                    && (choice.denominator() == 2 || choice.denominator() == 4);
            if (!suspicious || !contradictedByWrittenBars(choice, notes, next)) result.add(choice);
        }
        return List.copyOf(result);
    }

    /** Reapply written-bar evidence to old sources which predate captured timing.
     * Explicit timing is authoritative, even when optical durations disagree. */
    public static ScorePageInterpretation repairLegacyInterpretation(
            ScorePageInterpretation score, boolean hasRetainedTiming) {
        if (hasRetainedTiming) return score;
        var meters =
                filterWholeNoteOcrReadings(
                        score.meterChanges(), score.notes(), score.measures().size());
        if (meters.equals(score.meterChanges())) return score;
        return new ScorePageInterpretation(
                        score.measures(),
                        score.notes(),
                        score.firstMeasureNumber(),
                        score.keyChanges(),
                        score.tempoChanges(),
                        meters,
                        score.rests(),
                        score.techniqueChanges(),
                        score.dynamicChanges(),
                        score.playbackDirections(),
                        score.expressiveEvents(),
                        score.slurSource(),
                        score.openingPickup(),
                        score.tremoloSource()).withBeamSource(score.beamSource())
                .carryMultiRestGroupsFrom(score);
    }

    public static List<Crop> candidates(byte[] labels, byte[] gray, int width, int height) {
        return MeterCandidateSearch.candidates(labels, gray, width, height, crop -> true, null, List.of(), null);
    }

    /** Apply note ownership before the bounded OCR budget, so body ink cannot starve later headers. */
    public static List<Crop> candidates(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes) {
        return eligibleCrops(labels, gray, width, height, measures, notes, null, null, null);
    }

    private static List<Crop> eligibleCrops(
            byte[] labels, byte[] gray, int width, int height,
            List<MeasureRegion> measures, List<ScoreNoteEvent> notes,
            List<RawStaffLineDetector.StaffLines> rawStaffs, List<SignatureStaff> staffs,
            Set<Crop> boundarySeeds) {
        if (labels == null || gray == null
                || labels.length != width * height || gray.length != width * height) return new ArrayList<>();
        if (rawStaffs == null) rawStaffs = RawStaffLineDetector.detect(gray, width, height);
        if (staffs == null) staffs = MeterSignatureGeometry.signatureStaffs(labels, gray, width, height, rawStaffs);
        java.util.function.Predicate<Crop> eligible = crop -> {
            int measure = followingMeasure(crop, width, height, measures);
            return measure >= 0
                    && precedesNotes(crop, labels, gray, width, height, measure, measures, notes);
        };
        var candidates = MeterCandidateSearch.candidates(
                labels, gray, width, height, eligible, staffs, measures, boundarySeeds);
        if (!MeterCandidateSourcePolicy.RESTART_INLINE_STAFF) {
            if (candidates.size() >= 48) return candidates;
            return MeterDoubleRuleCrop.supplement(
                    candidates, labels, gray, width, height, measures, notes, rawStaffs);
        }
        if (candidates.size() >= 48 || labels == null || gray == null
                || labels.length != (long) width * height || gray.length != labels.length) return candidates;
        var result = new ArrayList<>(candidates);
        for (var crop : MeterSignatureGeometry.restartedStaffCrops(labels, gray, width, height, measures, notes)) {
            MeterCandidateSearch.addCandidate(result, crop, eligible);
            if (result.size() >= 48) break;
        }
        return MeterDoubleRuleCrop.supplement(result, labels, gray, width, height, measures, notes, rawStaffs);
    }

    /** Signature precedes the first note of its bar; repeated multi-rest rectangles use the first. */
    public static int followingMeasure(
            Crop crop, int width, int height, List<MeasureRegion> measures) {
        float center = (crop.left() + crop.right()) * .5f / width;
        float y = (crop.top() + crop.bottom()) * .5f / height;
        int best = -1;
        float distance = Float.MAX_VALUE;
        for (int i = 0; i < measures.size(); i++) {
            MeasureRegion region = measures.get(i);
            if (y < region.top() || y > region.bottom() || center > region.right()) continue;
            float delta = Math.abs(center - region.left());
            if (center >= region.left() && center <= region.right()) delta = 0;
            if (delta > crop.gap() * 7 / width || delta >= distance) continue;
            best = i;
            distance = delta;
        }
        if (best < 0 && !measures.isEmpty()) {
            var opening = measures.get(0);
            if (y >= opening.top() && y <= opening.bottom() && center < opening.left()
                    && (opening.left() - center) * width <= crop.gap() * 21) return 0;
        }
        return best;
    }

    public static boolean precedesNotes(
            Crop crop,
            int width,
            int height,
            int measure,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes) {
        MeasureRegion region = measures.get(measure);
        for (var note : notes) {
            if (note.measureIndex() != measure) continue;
            float y = note.pageY() * height;
            if (y < crop.top() - crop.gap() * 2 || y > crop.bottom() + crop.gap() * 2) continue;
            float x =
                    (region.left() + note.positionInMeasure() * (region.right() - region.left()))
                            * width;
            if (x < crop.left() - crop.gap() * .2f) return false;
        }
        return true;
    }

    /** A signature crop must precede the music and cannot reuse decoded head/accidental ink. */
    public static boolean precedesNotes(
            Crop crop,
            byte[] gray,
            int width,
            int height,
            int measure,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes) {
        return measure >= 0
                && measure < measures.size()
                && precedesNotes(crop, width, height, measure, measures, notes)
                && !MeterSignatureGeometry.overlapsRecognizedNote(crop, width, height, measure, measures, notes)
                && !belongsToNoteAccidental(crop, gray, width, height, measure, measures, notes);
    }

    /** The numeric crop cannot reuse a complete printed clef or grand-staff brace. */
    public static boolean precedesNotes(
            Crop crop,
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            int measure,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes) {
        return crop != null
                && precedesNotes(crop, gray, width, height, measure, measures, notes)
                && !MeterHeaderInkGuard.owns(crop, labels, gray, width, height)
                && (measure != 0
                        || measures.get(0).left() * width - (crop.left() + crop.right()) * .5f
                                <= crop.gap() * 7
                        || MeterSignatureGeometry.printedOpeningPrefix(crop, labels, gray, width, height, measures.get(0)));
    }

    enum HeaderPlacement {
        ELIGIBLE, BEFORE_NOTES_IN_ANOTHER_MEASURE, INELIGIBLE;

        boolean precedesNotes() {
            return this != INELIGIBLE;
        }
    }

    /**
     * The proposed crop has already passed the same ownership checks. A reader that
     * retains it can reuse that result. Check a changed crop at most once.
     */
    static HeaderPlacement placeAcceptedHeader(
            Crop proposed, Crop accepted, byte[] labels, byte[] gray, int width, int height,
            int measure, List<MeasureRegion> measures, List<ScoreNoteEvent> notes,
            boolean checkFont, boolean checkHeader) {
        if (accepted == proposed) return HeaderPlacement.ELIGIBLE;
        boolean sameMeasure = !checkFont || followingMeasure(accepted, width, height, measures) == measure;
        if ((sameMeasure || checkHeader)
                && precedesNotes(accepted, labels, gray, width, height, measure, measures, notes))
            return sameMeasure ? HeaderPlacement.ELIGIBLE : HeaderPlacement.BEFORE_NOTES_IN_ANOTHER_MEASURE;
        return HeaderPlacement.INELIGIBLE;
    }

    /** A decoded natural beside a chord owns its narrow glyph, even when OCR reads two digits. */
    public static boolean belongsToNoteAccidental(
            Crop crop,
            byte[] gray,
            int width,
            int height,
            int measure,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes) {
        if (measure < 0 || measure >= measures.size() || crop == null) return false;
        MeasureRegion region = measures.get(measure);
        for (var note : notes) {
            if (note.measureIndex() != measure
                    || note.writtenAccidental() != ScoreNoteEvent.ACCIDENTAL_NATURAL) continue;
            float y = note.pageY() * height;
            if (y < crop.top() - crop.gap() || y > crop.bottom() + crop.gap()) continue;
            float x =
                    (region.left() + note.positionInMeasure() * (region.right() - region.left()))
                            * width;
            if (crop.right() >= x || x - crop.right() > crop.gap() * 2f) continue;
            if (OmrScoreInterpreter.provesNaturalMeterInk(
                    gray,
                    width,
                    height,
                    crop.left(),
                    crop.right(),
                    y,
                    crop.gap(),
                    crop.firstLine())) return true;
        }
        return false;
    }

}
