// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;

/** Build-selected touch corridor and competing evidence. */
final class HarmonicTouchSourcePolicy {
    private HarmonicTouchSourcePolicy() {}

    static final boolean THIRD_BEAM_VETO = true;
    static final boolean EXCLUDE_PRINTED_CONTINUATIONS = false;
    static final boolean STEMLESS_WHOLE_EVENT_FOURTH = true;

    static boolean hasPrintedContinuation(ScorePageInterpretation score, int index) {
        return false;
    }

    static boolean isolatedQuarterTouch(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            ScoreNoteEvent stopped,
            ScoreNoteEvent touch,
            MeasureRegion measure,
            PlayingTechniqueDetector.Staff staff,
            float x,
            float y,
            float gap) {
        boolean wholeLikeTouch =
                touch.beamCount() == 0
                        && touch.unbeamedDurationBeats() == ScoreNoteEvent.DURATION_WHOLE;
        if (stopped.beamCount() != 0
                || stopped.unbeamedDurationBeats() != 1
                || touch.stemDirection() != 0
                || !(wholeLikeTouch || touch.beamCount() == 1 && touch.unbeamedDurationBeats() == 0)
                || !ArtificialHarmonics.ordinaryIsolatedHarmonicHead(stopped)
                || !ArtificialHarmonics.ordinaryIsolatedHarmonicHead(touch)) return false;

        int index = stopped.measureIndex();
        if (index > 0 && !ArtificialHarmonics.onSameStaff(measure, measures.get(index - 1), height, gap)
                || index == 0) return false;
        if (index + 1 < measures.size()
                && ArtificialHarmonics.onSameStaff(measure, measures.get(index + 1), height, gap)) return false;
        if (notes.stream().filter(note -> note.measureIndex() == index).count() != 2) return false;

        float left = measure.left() * width, right = measure.right() * width;
        if (right - left < gap * 3.5f || right - left > gap * 8) return false;
        var rails = PrintedDirectionStaff.printedRules(
                gray, width, height, right - 2.6f * gap, staff.bottom(), gap);
        if (rails == null) return false;
        float localGap = rails[1];
        if (Math.abs(rails[0] - touch.pageY() * height) > localGap * .7f) return false;
        var local = new PlayingTechniqueDetector.Staff(
                rails[0] - 4 * localGap, rails[0], localGap, 0, 1);
        if (PrintedCadenceDurations.boundaryColumn(
                    gray, width, local, left - localGap * .53f, true, false) < 0
                || PrintedCadenceDurations.boundaryColumn(gray, width, local, right, false, true) < 0)
            return false;

        int direction = stopped.stemDirection();
        if (!ArtificialHarmonics.joinedQuarterStem(gray, width, height, x, y, localGap, direction)) return false;
        float touchX = left + touch.positionInMeasure() * (right - left);
        float touchY = touch.pageY() * height;
        for (int offset = Math.round(localGap * .35f); offset <= Math.round(localGap * .8f); offset++) {
            int shaft = Math.round(x) + direction * offset;
            if (!ArtificialHarmonics.darkRun(gray, width, height, shaft, touchY - localGap * .18f, y - localGap * .2f))
                continue;
            float tip = direction > 0 ? touchY - localGap * 2.65f : y + localGap * 1.65f;
            if (!ArtificialHarmonics.unflaggedQuarterTip(gray, width, height, shaft, touchY, y, tip, direction, local))
                continue;
            if (wholeLikeTouch) {
                if (ArtificialHarmonics.joinsWiderQuarterTouch(
                                gray, width, height, touchX, touchY, shaft, direction, local)
                        && ArtificialHarmonics.symbolDiamond(labels, gray, width, height, touchX, touchY, localGap))
                    return true;
            } else if (ArtificialHarmonics.shaftCrossedDiamond(
                    gray, width, height, touchX, touchY, localGap, shaft, direction, true))
                return true;
        }
        return false;
    }
}
