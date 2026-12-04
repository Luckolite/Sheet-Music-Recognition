// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;

/** Determines whether a printed rest belongs to a separate attack. */
final class WrittenRestAttackOwnership {
    private WrittenRestAttackOwnership() {}

    /** A rest sharing a note's column belongs to another voice, even for quarter notes. */
    static boolean restIsSeparateAttack(ScoreRestEvent rest, ScoreNoteEvent note) {
        if (rest.isFullMeasure()) return false;
        return Math.abs(rest.positionInMeasure() - note.positionInMeasure()) > .018f;
    }

    /** An attack in the same beamed voice occupies its column, even beside another voice's rest. */
    static boolean restIsSeparateAttack(
            ScoreRestEvent rest,
            ScoreNoteEvent note,
            List<ScoreNoteEvent> notes,
            MeasureRegion region,
            byte[] gray,
            int width,
            int height,
            float gap) {
        if (!restIsSeparateAttack(rest, note)) return false;
        if (rest.durationBeats() < 1
                || rest.durationBeats() > 1.75
                || note.beamCount() < 1
                || note.beamCount() > 2
                || note.crossStaffBeam()
                || (note.articulations() & NoteOrnament.GRACE) != 0) return true;
        int direction = restVoiceDirection(note, region, gray, width, height, gap);
        if (direction == 0
                || !restAttachedBeam(note, notes, region, gray, width, height, gap, direction))
            return true;
        for (var other : notes) {
            if (other == note
                    || other.measureIndex() != note.measureIndex()
                    || other.staffIndex() != note.staffIndex()
                    || other.staffCount() != note.staffCount()
                    || other.beamCount() != note.beamCount()
                    || other.crossStaffBeam()
                    || (other.articulations() & NoteOrnament.GRACE) != 0
                    || Math.abs(other.positionInMeasure() - rest.positionInMeasure()) > .018f
                    || Math.abs(other.pageY() - rest.pageY()) * height <= gap * .65f) continue;
            if (restVoiceDirection(other, region, gray, width, height, gap) == direction
                    && restAttachedBeam(other, notes, region, gray, width, height, gap, direction))
                return false;
        }
        return true;
    }

    private static int restVoiceDirection(
            ScoreNoteEvent note,
            MeasureRegion region,
            byte[] gray,
            int width,
            int height,
            float gap) {
        if (note.stemDirection() != 0) return note.stemDirection();
        float x =
                (region.left() + note.positionInMeasure() * (region.right() - region.left()))
                        * width;
        return PrintedStemDirection.detect(gray, width, height, x, note.pageY() * height, gap);
    }

    private static boolean restAttachedBeam(
            ScoreNoteEvent note,
            List<ScoreNoteEvent> notes,
            MeasureRegion region,
            byte[] gray,
            int width,
            int height,
            float gap,
            int direction) {
        float x =
                (region.left() + note.positionInMeasure() * (region.right() - region.left()))
                        * width;
        for (var other : notes) {
            if (other == note
                    || other.measureIndex() != note.measureIndex()
                    || other.staffIndex() != note.staffIndex()
                    || other.staffCount() != note.staffCount()
                    || other.beamCount() != note.beamCount()
                    || other.crossStaffBeam()
                    || (other.articulations() & NoteOrnament.GRACE) != 0
                    || restVoiceDirection(other, region, gray, width, height, gap) != direction)
                continue;
            float ox =
                    (region.left() + other.positionInMeasure() * (region.right() - region.left()))
                            * width;
            if (Math.abs(ox - x) < gap * .8f || Math.abs(ox - x) > gap * 26) continue;
            if (PrintedTupletBeamOwner.connectedHeads(
                    gray,
                    width,
                    height,
                    Math.min(x, ox),
                    (x < ox ? note.pageY() : other.pageY()) * height,
                    Math.max(x, ox),
                    (x < ox ? other.pageY() : note.pageY()) * height,
                    gap,
                    direction)) return true;
        }
        return false;
    }

    static boolean restSharesStemVoice(
            float restY, float staffMiddle, float gap, int stemDirection) {
        if (stemDirection < 0 && restY > staffMiddle + gap * 1.25f) return false;
        if (stemDirection > 0 && restY < staffMiddle - gap * 1.25f) return false;
        return true;
    }
}
