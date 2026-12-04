// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;

/** Selects the recognized closed arpeggio lanes at compile time. */
final class ClosedArpeggioTripletPolicy {
    private ClosedArpeggioTripletPolicy() {}

    static final boolean RECOVER_DOTTED_TRANSITIONS = true;

    static int unnumberedOpenings(byte[] ink, int width, int height, MeasureRegion bar,
            UnnumberedTripletInk.Rows rows, List<ScoreNoteEvent> notes) {
        float left = bar.left() * width, span = (bar.right() - bar.left()) * width;
        float gap = (bar.bottom() - bar.top()) * height / 8.2f;
        var staff = WrappedMeasureBoundaries.closedTripletStaff(ink, width, height, bar);
        if (staff == null) return 0;
        int hidden = 0;
        var budget = new PrintedBeamShafts.Budget(140_000);
        for (int start : new int[] {0, 3}) {
            float top = Float.POSITIVE_INFINITY, bottom = Float.NEGATIVE_INFINITY;
            int tip = 0;
            var x = new float[3];
            int witnessed = 0;
            for (int i = 0; i < x.length; i++) {
                var note = notes.get(start + i);
                x[i] = left + span * note.positionInMeasure();
                float y = note.pageY() * height;
                var shafts = PrintedBeamShafts.at(ink, width, height, x[i], y, gap, budget);
                if (shafts.size() != 1 || shafts.get(0).direction() != 1 || budget.refused()) break;
                top = Math.min(top, y);
                bottom = Math.max(bottom, y);
                tip = Math.max(tip, shafts.get(0).endY());
                witnessed++;
            }
            if (witnessed == 3 && top - 1.5f * gap >= rows.first() && tip + 1.5f * gap <= rows.last()
                    && !UnnumberedTripletInk.bracketBesideBeam(
                            ink, width, height, gap, x[0], x[2], top, bottom, tip, rows, staff, true)
                    && !UnnumberedTripletInk.centeredNumeralCandidate(
                            ink, width, height, x[1], top - 3.4f * gap, top - .4f * gap, gap, rows, staff)
                    && !UnnumberedTripletInk.centeredNumeralCandidate(
                            ink, width, height, x[1], tip + .35f * gap, tip + 3.65f * gap, gap, rows, staff))
                hidden |= 1 << (start / 3);
        }
        return hidden;
    }
}
