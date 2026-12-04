// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;
import java.util.ArrayList;

/** Reliable written-lane durations for meter corroboration. */
final class WrittenMeterLaneEvidence {
    private WrittenMeterLaneEvidence() {}

    static List<Double> reliableLaneTotals(List<ScoreNoteEvent> notes, int bar) {
        java.util.Map<Integer, List<ScoreNoteEvent>> lanes = new java.util.HashMap<>();
        for (var note : notes)
            if (note.measureIndex() == bar)
                lanes.computeIfAbsent(
                                note.staffCount() * 16 + note.staffIndex(),
                                ignored -> new ArrayList<>())
                        .add(note);
        var totals = new ArrayList<Double>();
        for (var lane : lanes.values()) {
            lane.sort(java.util.Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure));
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
            if (reliable && position >= 0) totals.add(total + duration);
        }
        return totals;
    }

    static boolean closeDuration(double left, double right) {
        return Math.abs(left - right) < .04;
    }

    /** Resolve a text/font disagreement using the first written bars after an opening multi-rest. */
    static String corroborateOpeningRestMeter(int measure, String ocr,
            List<MeasureRegion> measures, List<ScoreNoteEvent> notes,
            java.util.function.Supplier<String> readFont) {
        if (measure != 0 || measures.size() < 4 || !ocr.matches("[1-9][0-9]?/(?:2|4|8|16|32)"))
            return ocr;
        int firstWritten = 1;
        while (firstWritten < measures.size() && measures.get(0).equals(measures.get(firstWritten)))
            firstWritten++;
        if (firstWritten == 1 || firstWritten + 1 >= measures.size()) return ocr;
        int limit = Math.min(measures.size(), firstWritten + 3);
        var textMeter = meterAt(firstWritten, ocr);
        if (!MeterChangeDetector.contradictedByWrittenBars(textMeter, notes, limit)) return ocr;

        String font = readFont.get();
        if (font.equals(ocr) || !font.matches("[1-9][0-9]?/(?:2|4|8|16|32)")) return ocr;
        var printedMeter = meterAt(firstWritten, font);
        return printedMeter.denominator() == textMeter.denominator()
                        && MeterChangeDetector.resolveConflict(java.util.Set.of(printedMeter), notes, limit) != null
                ? font : ocr;
    }

    private static ScoreMeterChange meterAt(int measure, String meter) {
        int slash = meter.indexOf('/');
        return new ScoreMeterChange(measure, Integer.parseInt(meter.substring(0, slash)),
                Integer.parseInt(meter.substring(slash + 1)));
    }

    static boolean supportsWrittenBar(ScoreMeterChange meter, List<ScoreNoteEvent> notes) {
        return reliableLaneTotals(notes, meter.measureIndex()).stream()
                .anyMatch(total -> closeDuration(total, meter.quarterBeats()));
    }
}
