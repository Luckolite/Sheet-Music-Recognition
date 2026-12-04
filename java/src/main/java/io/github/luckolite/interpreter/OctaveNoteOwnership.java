// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;

/** Resolves written-note and staff ownership for octave span assignment. */
final class OctaveNoteOwnership {
    private OctaveNoteOwnership() {}

    static void carryIsolatedTies(
            List<ScoreNoteEvent> source,
            List<ScoreNoteEvent> result,
            boolean[] carry,
            boolean[] explicit) {
        for (int i = 0; i < source.size(); i++) {
            var current = source.get(i);
            if (explicit[i]
                    || current.octaveShift() != 0
                    || !current.tiedFromPrevious()
                    || current.kind() != ScoreNoteEvent.Kind.PITCHED
                    || current.leadingRestBeats() > 0) continue;
            int owner = -1, copies = 0;
            for (int j = i - 1; j >= 0; j--) {
                var earlier = source.get(j);
                int bars = current.measureIndex() - earlier.measureIndex();
                if (bars < 0
                        || bars > 1
                        || earlier.kind() != ScoreNoteEvent.Kind.PITCHED
                        || earlier.staffIndex() != current.staffIndex()
                        || earlier.staffCount() != current.staffCount()
                        || earlier.staffStep() + earlier.clefBottomDiatonic()
                                != current.staffStep() + current.clefBottomDiatonic()
                        || bars == 0
                                && earlier.positionInMeasure()
                                        >= current.positionInMeasure() - .018f) continue;
                if (owner < 0
                        || earlier.measureIndex() > source.get(owner).measureIndex()
                        || earlier.measureIndex() == source.get(owner).measureIndex()
                                && earlier.positionInMeasure()
                                        > source.get(owner).positionInMeasure() + .018f) {
                    owner = j;
                    copies = 1;
                } else if (earlier.measureIndex() == source.get(owner).measureIndex()
                        && Math.abs(
                                        earlier.positionInMeasure()
                                                - source.get(owner).positionInMeasure())
                                <= .018f) copies++;
            }
            if (owner < 0
                    || copies != 1
                    || !carry[owner]
                    || source.get(owner).followingRestBeats() > 0
                    || current.writtenAccidental() != ScoreNoteEvent.ACCIDENTAL_FROM_KEY
                            && current.writtenAccidental() != source.get(owner).writtenAccidental())
                continue;
            result.set(i, current.withOctaveShift(result.get(owner).octaveShift()));
            carry[i] = true;
        }
    }

    static PlayingTechniqueDetector.Staff ledgerStaff(
            ScoreNoteEvent note,
            List<PlayingTechniqueDetector.Staff> staffs,
            int height,
            float top,
            float bottom) {
        PlayingTechniqueDetector.Staff owner = null;
        float y = note.pageY() * height;
        for (var candidate : staffs) {
            float gap = candidate.gap();
            if (candidate.count() != 1
                    || candidate.index() != note.staffIndex()
                    || candidate.top() < top
                    || candidate.bottom() > bottom
                    || Math.abs(y + note.staffStep() * gap * .5f - candidate.bottom()) > gap * .65f
                    || y < candidate.top() - 7 * gap
                    || y > candidate.bottom() + 7 * gap) continue;
            if (owner != null) return null;
            owner = candidate;
        }
        return owner;
    }
}
