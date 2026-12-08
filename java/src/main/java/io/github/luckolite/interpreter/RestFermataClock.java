// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;

/** The written silent-slot proof used for rest fermatas and release owners. */
final class RestFermataClock {
    private RestFermataClock() {}

    static final boolean CAPTURE_RESOLUTION_LANE = false;

    static double provedOnset(
            ScoreRestEvent target,
            List<ScoreRestEvent> rests,
            List<ScoreNoteEvent> notes,
            float beats) {

        if (target.isFullMeasure())
            return Double.isFinite(target.resolvedDurationBeats(beats)) ? 0 : Double.NaN;
        if (!Double.isFinite(target.durationBeats())
                || target.durationBeats() <= 0
                || target.durationBeats() > beats) return Double.NaN;

        boolean parallelHalf = target.staffCount() == 2 && target.staffIndex() == 1 && target.durationBeats() == 2
                && rests.stream().filter(r -> r.measureIndex() == target.measureIndex()
                        && r.staffIndex() == target.staffIndex() && r.staffCount() == target.staffCount())
                        .limit(2).count() == 1
               ;
        if (parallelHalf && beats == 4) {
            double parallel = parallelLowerHalfOnset(target, notes, beats);
            if (Double.isFinite(parallel)) return parallel;
            var lower = notes.stream().filter(note -> note.measureIndex() == target.measureIndex()
                    && note.staffCount() == 2 && note.staffIndex() == 1).toList();
            double ledger = ledgerLowerHalfOnset(target, ledgerHalfVoice(lower), notes, beats);
            if (Double.isFinite(ledger)) return ledger;
        }

        var witnesses = new ArrayList<ScoreNoteEvent>();

        float before = -1, after = 2;

        for (var note : notes)
            if (note.measureIndex() == target.measureIndex()
                    && note.staffIndex() == target.staffIndex()
                    && note.staffCount() == target.staffCount()) {

                witnesses.add(note);

                if (Math.abs(note.positionInMeasure() - target.positionInMeasure()) <= .018f)
                    return Double.NaN;

                if (note.positionInMeasure() < target.positionInMeasure())
                    before = Math.max(before, note.positionInMeasure());
                else after = Math.min(after, note.positionInMeasure());
            }

        double start = 0, end = beats;

        double[] starts = new double[witnesses.size()];
        double[] finishes = new double[witnesses.size()];
        for (int i = 0; i < witnesses.size(); i++) {
            var note = witnesses.get(i);
            double onset = ScoreNoteTiming.beatInMeasure(note, notes, beats);
            double duration = ScoreNoteTiming.resolvedWrittenDurationBeats(note, notes, beats);
            if (!Double.isFinite(onset) || !Double.isFinite(duration) || duration <= 0) return Double.NaN;
            starts[i] = onset;
            finishes[i] = onset + duration;
            if (note.positionInMeasure() == before) start = Math.max(start, finishes[i]);
            if (note.positionInMeasure() == after) end = Math.min(end, onset);
        }

        double prior = 0, total = 0;

        for (var rest : rests)
            if (!rest.isFullMeasure()
                    && rest.measureIndex() == target.measureIndex()
                    && rest.staffIndex() == target.staffIndex()
                    && rest.staffCount() == target.staffCount()
                    && rest.positionInMeasure() > before
                    && rest.positionInMeasure() < after) {

                if (!Double.isFinite(rest.durationBeats()) || rest.durationBeats() <= 0)
                    return Double.NaN;

                total += rest.durationBeats();
                if (rest.positionInMeasure() < target.positionInMeasure())
                    prior += rest.durationBeats();
            }

        if (Math.abs(end - start - total) > 1e-7) return Double.NaN;

        for (int i = 0; i < starts.length; i++)
            if (starts[i] < end - 1e-7 && finishes[i] > start + 1e-7) return Double.NaN;

        return start + prior;
    }

    // The shared resolver uses the four-argument route in this build.
    static double provedOnset(ScoreRestEvent target, List<ScoreRestEvent> rests,
            List<ScoreNoteEvent> notes, float beats, boolean captureLane) {
        return provedOnset(target, rests, notes, beats);
    }
    record LedgerHalfVoice(ScoreNoteEvent opening, ScoreNoteEvent low, List<ScoreNoteEvent> quarters) {}

    static LedgerHalfVoice ledgerHalfVoice(List<ScoreNoteEvent> lower) {
        if (lower.size() != 7) return null;
        var quarters = new ArrayList<ScoreNoteEvent>(6);
        ScoreNoteEvent low = null;
        for (var note : lower) {
            if (note.kind() != ScoreNoteEvent.Kind.PITCHED || note.beamCount() != 0
                    || note.tupletDivisor() != 1 || note.augmentationDots() != 0
                    || (note.articulations() & NoteOrnament.GRACE) != 0
                    || note.leadingRestBeats() != 0 || note.followingRestBeats() != 0
                    || note.crossStaffBeam() || note.stemDirection() != -1) return null;
            if (note.unbeamedDurationBeats() == 2 && note.staffStep() < -2 && low == null) low = note;
            else if (note.unbeamedDurationBeats() == 1 && note.staffStep() >= 4) quarters.add(note);
            else return null;
        }
        if (low == null || quarters.size() != 6) return null;
        quarters.sort(java.util.Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure));
        var opening = quarters.get(0);
        if (opening.positionInMeasure() > .26f
                || Math.abs(opening.positionInMeasure() - quarters.get(1).positionInMeasure()) > .026f
                || Math.abs(low.positionInMeasure() - quarters.get(3).positionInMeasure()) > .026f
                || Math.abs(low.positionInMeasure() - quarters.get(4).positionInMeasure()) > .026f)
            return null;
        return new LedgerHalfVoice(opening, low, quarters);
    }

    static double ledgerLowerHalfOnset(ScoreRestEvent rest, LedgerHalfVoice voice,
            List<ScoreNoteEvent> notes, float beats) {
        if (voice == null || beats != 4 || !Float.isFinite(rest.pageY()) || !(rest.pageHeight() > 0)
                || !Float.isFinite(rest.positionInMeasure())
                || Math.abs(rest.positionInMeasure() - voice.opening().positionInMeasure()) > .05f
                || rest.pageY() >= voice.low().pageY()) return Double.NaN;
        int[] onset = {0, 0, 1, 2, 2, 3};
        for (int i = 0; i < onset.length; i++) {
            var note = voice.quarters().get(i);
            if (note.pageY() >= rest.pageY() - rest.pageHeight()
                    || ScoreNoteTiming.beatInMeasure(note, notes, beats) != onset[i]
                    || ScoreNoteTiming.resolvedWrittenDurationBeats(note, notes, beats) != 1)
                return Double.NaN;
        }
        return ScoreNoteTiming.beatInMeasure(voice.low(), notes, beats) == 2
                && ScoreNoteTiming.resolvedWrittenDurationBeats(voice.low(), notes, beats) == 2
                ? 0 : Double.NaN;
    }

    /** A complete low half voice can start with silence while two higher quarters sound. */
    static double parallelLowerHalfOnset(ScoreRestEvent rest, List<ScoreNoteEvent> notes, float beats) {
        if (beats != 4 || rest.kind() != ScoreRestEvent.Kind.LITERAL || rest.durationBeats() != 2
                || rest.staffIndex() != 1 || rest.staffCount() != 2 || !(rest.pageHeight() > 0)
                || !Float.isFinite(rest.positionInMeasure()) || !Float.isFinite(rest.pageY()))
            return Double.NaN;
        var quarters = new ArrayList<ScoreNoteEvent>(2);
        var halves = new ArrayList<ScoreNoteEvent>(5);
        ScoreNoteEvent low = null;
        for (var note : notes) {
            if (note.measureIndex() != rest.measureIndex()
                    || note.staffIndex() != rest.staffIndex() || note.staffCount() != rest.staffCount())
                continue;
            if (note.kind() != ScoreNoteEvent.Kind.PITCHED || note.beamCount() != 0
                    || note.tupletDivisor() != 1 || note.augmentationDots() != 0
                    || (note.articulations() & NoteOrnament.GRACE) != 0
                    || note.leadingRestBeats() != 0 || note.followingRestBeats() != 0
                    || note.crossStaffBeam()) return Double.NaN;
            if (note.unbeamedDurationBeats() == 1) {
                if (quarters.size() == 2 || note.staffStep() < 7) return Double.NaN;
                quarters.add(note);
            } else if (note.unbeamedDurationBeats() == 2) {
                if (halves.size() == 6) return Double.NaN;
                halves.add(note);
                if (note.staffStep() <= 0) {
                    if (low != null) return Double.NaN;
                    low = note;
                }
            } else return Double.NaN;
        }
        if (quarters.size() != 2 || halves.size() < 3 || low == null || !(low.pageY() > rest.pageY()))
            return Double.NaN;
        if (quarters.get(0).positionInMeasure() > quarters.get(1).positionInMeasure())
            java.util.Collections.swap(quarters, 0, 1);
        var first = quarters.get(0);
        var second = quarters.get(1);
        if (first.stemDirection() != 1 || second.stemDirection() < 0
                || Math.abs(first.positionInMeasure() - rest.positionInMeasure()) > .08f
                || second.positionInMeasure() - first.positionInMeasure() < .10f
                || low.positionInMeasure() - second.positionInMeasure() < .08f
                || Math.max(first.pageY(), second.pageY()) >= rest.pageY()
                || ScoreNoteTiming.beatInMeasure(first, notes, beats) != 0
                || ScoreNoteTiming.beatInMeasure(second, notes, beats) != 1
                || ScoreNoteTiming.resolvedWrittenDurationBeats(first, notes, beats) != 1
                || ScoreNoteTiming.resolvedWrittenDurationBeats(second, notes, beats) != 1)
            return Double.NaN;
        for (var note : halves) {
            if (Math.abs(note.positionInMeasure() - low.positionInMeasure()) > .018f
                    || note != low && (note.staffStep() < low.staffStep() + 4
                        || !(note.pageY() < rest.pageY() - rest.pageHeight() * .5f))
                    || ScoreNoteTiming.beatInMeasure(note, notes, beats) != 2
                    || ScoreNoteTiming.resolvedWrittenDurationBeats(note, notes, beats) != 2)
                return Double.NaN;
        }
        return 0;
    }

}
