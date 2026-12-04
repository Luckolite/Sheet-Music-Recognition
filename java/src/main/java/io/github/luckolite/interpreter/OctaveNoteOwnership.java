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

    static PlayingTechniqueDetector.Staff owner(
            PlayingTechniqueDetector.Word word,
            List<PlayingTechniqueDetector.Staff> staffs,
            int shift,
            int height,
            boolean printed,
            byte[] gray,
            int width) {
        PlayingTechniqueDetector.Staff best = null;
        float distance = Float.POSITIVE_INFINITY;
        for (var staff : staffs) {
            float d =
                    shift > 0
                            ? (staff.top() - word.bottom() * height) / staff.gap()
                            : (word.top() * height - staff.bottom()) / staff.gap();
            if (d > 12 || d >= distance) continue;
            if (d < .25f) {
                // Raster boxes round to whole pixels. Only a proved printed mark with
                // a continuing dash chain can use the fractional-pixel clearance band.
                float clearance =
                        shift > 0
                                ? staff.top() - Math.round(word.bottom() * height)
                                : Math.round(word.top() * height) - staff.bottom();
                if (!printed
                        || clearance < 1
                        || clearance < Math.floor(staff.gap() * .25f)
                        || OctaveDashInk.dashEnd(
                                        gray,
                                        width,
                                        height,
                                        word.right() * width,
                                        word.top() * height,
                                        word.bottom() * height,
                                        staff.gap())
                                < word.right() * width + staff.gap() * 2) continue;
            }
            distance = d;
            best = staff;
        }
        return best;
    }

    static boolean onStaff(
            ScoreNoteEvent note,
            PlayingTechniqueDetector.Staff staff,
            List<PlayingTechniqueDetector.Staff> staffs,
            int height) {
        return staff.equals(nearestStaff(note, staffs, height));
    }

    private static PlayingTechniqueDetector.Staff nearestStaff(
            ScoreNoteEvent note, List<PlayingTechniqueDetector.Staff> staffs, int height) {
        PlayingTechniqueDetector.Staff nearest = null;
        float best = Float.POSITIVE_INFINITY;
        for (var candidate : staffs)
            if (note.staffIndex() == candidate.index() && note.staffCount() == candidate.count()) {
                float y = note.pageY() * height,
                        distance =
                                Math.max(0, Math.max(candidate.top() - y, y - candidate.bottom()))
                                        / candidate.gap();
                if (distance <= 7 && distance < best) {
                    best = distance;
                    nearest = candidate;
                }
            }
        return nearest;
    }

    static boolean onStaff(
            ScoreNoteEvent note,
            PlayingTechniqueDetector.Staff staff,
            List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures,
            int height) {
        PlayingTechniqueDetector.Staff nearest;
        if (OctaveMarkInkPolicy.INLINE_STAFF_OWNER_SCAN) {
            nearest = null;
            float best = Float.POSITIVE_INFINITY;
            for (var candidate : staffs)
                if (note.staffIndex() == candidate.index() && note.staffCount() == candidate.count()) {
                    float y = note.pageY() * height,
                            distance =
                                    Math.max(0, Math.max(candidate.top() - y, y - candidate.bottom()))
                                            / candidate.gap();
                    if (distance <= 7 && distance < best) {
                        best = distance;
                        nearest = candidate;
                    }
                }
        } else {
            nearest = nearestStaff(note, staffs, height);
        }
        if (nearest != null && note.staffCount() == 1 && Math.abs(note.staffStep()) > 8) {
            var measure = measures.get(note.measureIndex());
            float top = measure.top() * height, bottom = measure.bottom() * height;
            if (nearest.bottom() < top || nearest.top() > bottom) {
                var ledgerOwner = OctaveNoteOwnership.ledgerStaff(note, staffs, height, top, bottom);
                if (ledgerOwner != null) nearest = ledgerOwner;
            }
        }
        return staff.equals(nearest);
    }
}
