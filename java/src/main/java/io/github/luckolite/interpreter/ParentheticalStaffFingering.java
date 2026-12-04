// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.ParentheticalFingerings.Result;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/** Checks staff-crossed twos at the start of printed fingering groups. */
final class ParentheticalStaffFingering {
    private ParentheticalStaffFingering() {}

    static List<PrintedFingeringDigits.Mark> staffCrossedTwos(
            Result groups, List<PrintedFingeringDigits.Mark> retained, ScorePageInterpretation score,
            byte[] raw, byte[] normalized, int width, int height) {
        var above = PrintedFingeringDigits.Placement.ABOVE;
        var notes = score.notes();
        var measures = score.measures();
        var result = new ArrayList<PrintedFingeringDigits.Mark>();
        for (var group : groups.groups()) {
            if (group.placement() != above) continue;
            int owner = group.startNoteIndex();
            if (ParentheticalStaffFingeringPolicy.RETAIN_EXISTING_STAFF_TWO) {
                var existingTwo = new PrintedFingeringDigits.Mark(owner, 2, above);
                if (retained.contains(existingTwo)) {
                    result.add(existingTwo);
                    continue;
                }
            }
            var head = notes.get(owner);
            int measure = head.measureIndex();
            if (head.stemDirection() != -1 || head.beamCount() != 2
                    || retained.stream().anyMatch(row -> row.noteIndex() == owner
                            && row.placement() == above && row.digit() != 3)) continue;
            var box = measures.get(measure);
            var rawProof = PrintedFingeringTwoEvidence.staffCrossedTwo(raw, width, height, box, head);
            var normalizedProof = PrintedFingeringTwoEvidence.staffCrossedTwo(normalized, width, height, box, head);
            if (rawProof == null || normalizedProof == null
                    || !ParentheticalFingeringOwnership.sameBox(rawProof.box(), normalizedProof.box())) continue;
            int matches = 0;
            var supportingMeasures = new HashSet<Integer>();
            for (var ref : retained) {
                if (ref.digit() != 2 || ref.placement() != above) continue;
                var reference = notes.get(ref.noteIndex());
                if (reference.measureIndex() == measure) continue;
                var region = measures.get(reference.measureIndex());
                var a = PrintedFingeringTwoEvidence.upperTwo(raw, width, height, region, reference);
                var b = PrintedFingeringTwoEvidence.upperTwo(normalized, width, height, region, reference);
                if (!PrintedFingeringTwoEvidence.matchesObservedTwo(rawProof, a) || !PrintedFingeringTwoEvidence.matchesObservedTwo(normalizedProof, b)) continue;
                matches++;
                supportingMeasures.add(reference.measureIndex());
                if (matches >= 3 && supportingMeasures.size() >= 2) break;
            }
            if (matches >= 3 && supportingMeasures.size() >= 2)
                result.add(new PrintedFingeringDigits.Mark(owner, 2, above));
        }
        return List.copyOf(result);
    }
}
