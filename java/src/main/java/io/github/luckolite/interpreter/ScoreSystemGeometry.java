// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.ScoreNoteTiming.SystemProfile;
import io.github.luckolite.interpreter.ScoreNoteTiming.MeasureLayout;
import java.util.ArrayList;
import java.util.List;

/** Measures the horizontal header offset retained by a printed system. */
final class ScoreSystemGeometry {
    private ScoreSystemGeometry() {}

    private static final float SYSTEM_CHANGE_Y = .06f;
    private static final float MIN_SYSTEM_HEADER_SHIFT = .035f;
    private static final float MAX_SYSTEM_HEADER_SHIFT = .30f;

    static SystemProfile systemProfile(List<ScoreNoteEvent> sameStaff) {
        if (sameStaff.stream().anyMatch(note -> !Float.isFinite(note.pageY()))) {
            List<ScoreNoteEvent> finite = new ArrayList<>();
            for (ScoreNoteEvent note : sameStaff)
                if (Float.isFinite(note.pageY())) finite.add(note);
            sameStaff = finite;
        }
        List<MeasureLayout> measures = new ArrayList<>();
        for (int start = 0; start < sameStaff.size(); ) {
            int measureIndex = sameStaff.get(start).measureIndex();
            float firstPosition = sameStaff.get(start).positionInMeasure();
            float yTotal = 0;
            int end = start;
            while (end < sameStaff.size() && sameStaff.get(end).measureIndex() == measureIndex) {
                yTotal += sameStaff.get(end).pageY();
                end++;
            }
            measures.add(
                    new MeasureLayout(
                            measureIndex, firstPosition, yTotal / Math.max(1, end - start)));
            start = end;
        }
        List<Float> systemFirstPositions = new ArrayList<>();
        List<Float> ordinaryFirstPositions = new ArrayList<>();
        java.util.Set<Integer> openingMeasures = new java.util.HashSet<>();
        for (int index = 0; index < measures.size(); index++) {
            MeasureLayout measure = measures.get(index);
            boolean startsSystem =
                    index == 0
                            || Math.abs(measure.centerY() - measures.get(index - 1).centerY())
                                    >= SYSTEM_CHANGE_Y;
            if (startsSystem) {
                systemFirstPositions.add(measure.firstPosition());
                openingMeasures.add(measure.measureIndex());
            } else ordinaryFirstPositions.add(measure.firstPosition());
        }
        if (systemFirstPositions.size() < 2 || ordinaryFirstPositions.isEmpty())
            return new SystemProfile(0, openingMeasures);
        float normalInset = lowerQuartile(ordinaryFirstPositions);
        float systemInset = lowerQuartile(systemFirstPositions);
        // systemInset = header + (1 - header) * normalInset. Solve for the
        // header rather than merely subtracting the two normalized positions.
        float shift = (systemInset - normalInset) / Math.max(.001f, 1 - normalInset);
        if (!Float.isFinite(shift) || shift < MIN_SYSTEM_HEADER_SHIFT) shift = 0;
        return new SystemProfile(Math.min(MAX_SYSTEM_HEADER_SHIFT, shift), openingMeasures);
    }

    static float correctedSystemPosition(float position, float headerShift) {
        float safe = Math.max(0, Math.min(1, position));
        if (headerShift <= 0 || headerShift >= 1) return safe;
        return Math.max(0, Math.min(1, (safe - headerShift) / (1 - headerShift)));
    }

    private static float lowerQuartile(List<Float> values) {
        if (values == null || values.isEmpty()) return Float.NaN;
        List<Float> sorted = new ArrayList<>(values);
        sorted.sort(Float::compare);
        return sorted.get((sorted.size() - 1) / 4);
    }
}
