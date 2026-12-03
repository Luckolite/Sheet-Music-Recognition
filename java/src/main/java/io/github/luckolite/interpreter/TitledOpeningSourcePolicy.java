// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

final class TitledOpeningSourcePolicy {
    static final boolean ACCEPTS_SLOPING_OPENING = false;
    static final boolean RECOGNIZES_LEADING_SOLO = false;
    static final String TITLE_PATTERN = "[\\p{L}][\\p{L}\\p{M} .’'-]{5,90}";

    private TitledOpeningSourcePolicy() {}

    static int firstMeasureAfterTitledOpening(
            int recognizedStart, java.util.List<PlayingTechniqueDetector.Word> words,
            byte[] gray, int width, int height, java.util.List<MeasureRegion> measures,
            java.util.List<ScoreMeterChange> meters) {
        if (recognizedStart != 0 || meters.stream().noneMatch(meter -> meter.measureIndex() == 0))
            return recognizedStart;
        return TitledOpeningRecognition.hasTitledOpening(words, gray, width, height, measures) ? 1 : recognizedStart;
    }
}
