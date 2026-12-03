// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;

/** Complete silent bars veto a numbering-only pickup without guessing ambiguous contents. */
final class OpeningPickupContent {
    /** A verified paired compound header can precede a narrow, explicitly silent first bar. */
    static boolean provesPairedRestPickup(
            ScorePageInterpretation score, ScoreMeterChange ownedOpening, int physicalPage) {
        if (physicalPage != 0 || ownedOpening == null || ownedOpening.measureIndex() != 0
                || ownedOpening.numerator() != 6 || ownedOpening.denominator() != 8
                || score.firstMeasureNumber() > 1 || score.measures().size() < 3
                || score.meterChanges().stream().noneMatch(ownedOpening::equals)
                || score.notes().stream().anyMatch(note -> note.measureIndex() == 0)) return false;
        var rests = score.rests().stream().filter(rest -> rest.measureIndex() == 0).limit(3).toList();
        if (rests.size() != 2) return false;
        var a = rests.get(0);
        var b = rests.get(1);
        if (a.staffCount() != 2 || b.staffCount() != 2 || Math.min(a.staffIndex(), b.staffIndex()) != 0
                || Math.max(a.staffIndex(), b.staffIndex()) != 1 || a.isFullMeasure() || b.isFullMeasure()
                || a.durationBeats() != .5 || b.durationBeats() != .5
                || !Float.isFinite(a.positionInMeasure()) || !Float.isFinite(b.positionInMeasure())
                || a.positionInMeasure() < .35f || a.positionInMeasure() > .9f
                || b.positionInMeasure() < .35f || b.positionInMeasure() > .9f
                || Math.abs(a.positionInMeasure() - b.positionInMeasure()) > .06f) return false;
        var first = score.measures().get(0);
        float span = first.right() - first.left();
        float staffHeight = first.bottom() - first.top();
        if (span <= 0 || staffHeight <= 0) return false;
        float right = first.right();
        for (int bar = 1; bar <= 2; bar++) {
            var next = score.measures().get(bar);
            if (next.left() <= right || span > (next.right() - next.left()) * .45f
                    || Math.abs(next.top() - first.top()) > staffHeight * .20f
                    || Math.abs(next.bottom() - first.bottom()) > staffHeight * .20f) return false;
            final int measure = bar;
            int staves = 0;
            for (var note : score.notes()) {
                if (note.measureIndex() == measure && note.staffCount() == 2
                        && note.staffIndex() >= 0 && note.staffIndex() <= 1
                        && note.kind() == ScoreNoteEvent.Kind.PITCHED
                        && (note.articulations() & NoteOrnament.GRACE) == 0) staves |= 1 << note.staffIndex();
            }
            if (staves != 3) return false;
            right = next.right();
        }
        return true;
    }


    static boolean keepsNumberedPickup(
            List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests, List<ScoreMeterChange> meters) {
        if (notes == null || rests == null || meters == null) return true;
        int knownStaffCount = 0;
        for (var note : notes) {
            if (note == null || note.measureIndex() == 0) return true;
            knownStaffCount = Math.max(knownStaffCount, note.staffCount());
        }
        ScoreMeterChange opening = null;
        for (var meter : meters) {
            if (meter == null) return true;
            if (meter.measureIndex() != 0) continue;
            if (meter.numerator() <= 0 || meter.denominator() <= 0) return true;
            if (opening != null) return true;
            opening = meter;
        }
        if (opening == null) return true;
        double nominal = opening.numerator() * 4d / opening.denominator();
        if (!Double.isFinite(nominal) || nominal <= 0) return true;
        int count = 0;
        boolean[] present = null;
        for (var rest : rests) {
            if (rest == null) return true;
            knownStaffCount = Math.max(knownStaffCount, rest.staffCount());
            if (rest.measureIndex() != 0) continue;
            if (rest.staffCount() < 1
                    || rest.staffCount() > 16
                    || rest.staffIndex() < 0
                    || rest.staffIndex() >= rest.staffCount()
                    || !Float.isFinite(rest.positionInMeasure())
                    || rest.positionInMeasure() < 0
                    || rest.positionInMeasure() > 1
                    || !Float.isFinite(rest.pageY())
                    || rest.pageY() < 0
                    || rest.pageY() > 1
                    || !Float.isFinite(rest.pageHeight())
                    || rest.pageHeight() <= 0
                    || rest.pageHeight() > 1
                    || !Double.isFinite(rest.durationBeats())
                    || rest.durationBeats() <= 0) return true;
            if (present == null) {
                count = rest.staffCount();
                present = new boolean[count];
            }
            if (rest.staffCount() != count || present[rest.staffIndex()]) return true;
            if (!rest.isFullMeasure() && rest.durationBeats() != nominal) return true;
            present[rest.staffIndex()] = true;
        }
        if (present == null || knownStaffCount > count) return true;
        for (boolean lane : present) if (!lane) return true;
        return false;
    }
}
