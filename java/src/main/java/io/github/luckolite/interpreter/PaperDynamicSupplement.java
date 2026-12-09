// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;

/** Applies the standalone dynamic OCR reader and failure policy. */
final class PaperDynamicSupplement {
    private PaperDynamicSupplement() {}

    @FunctionalInterface
    interface Reader {
        OcrText read(PaperDynamicWord.Crop crop, int scale) throws Exception;
    }

    @FunctionalInterface
    interface ReadFailure<E extends Exception> {
        void handle(Exception error) throws E;
    }

    static <E extends Exception> void supplement(
            List<PlayingTechniqueDetector.Word> words,
            byte[] gray, int width, int height, List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures, List<ScoreNoteEvent> notes, Reader read,
            ReadFailure<E> onFailure) throws E {
        for (var proposal : ScoreDynamicsDetector.paperSymbolBoxes(gray, staffs, measures, notes, width, height)) {
            if (!PaperDynamicWord.unclaimed(proposal, words)) continue;
            var crop = PaperDynamicWord.crop(proposal, width, height);
            if (crop == null) continue;
            try {
                var twice = read.read(crop, 2);
                if (!PaperDynamicWord.firstScaleCovers(proposal, twice, crop, width, height)) continue;
                var thrice = read.read(crop, 3);
                var agreed = PaperDynamicWord.agree(proposal, twice, thrice, crop, width, height, words);
                if (agreed != null && ScoreDynamicsDetector.containsInk(agreed, gray, width, height))
                    words.add(agreed);
            } catch (Exception error) {
                onFailure.handle(error);
            }
        }
    }
}
