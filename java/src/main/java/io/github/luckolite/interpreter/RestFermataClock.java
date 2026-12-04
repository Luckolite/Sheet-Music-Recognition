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
}
