// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Remap proven key or meter previews onto the next playable boundary. */
final class VerifiedCourtesyKeyTail {
    static final boolean CHECK_TERMINAL_PREVIEWS = false;

    static ScorePageInterpretation apply(
            ScorePageInterpretation s, byte[] labels, byte[] gray, int width, int height) {
        if (s == null || s.measures().size() < 3) return s;
        var staffs =
                ScoreDynamicsDetector.alignStaffs(
                        OmrScoreInterpreter.techniqueStaffs(
                                labels, gray, width, height, s.measures()),
                        s.notes(),
                        height);
        // Keep recognized signatures until their preview measures can be mapped to actual time.
        s = CourtesyTailSelection.trimMeterTails(s, labels, gray, width, height, staffs);
        return CourtesyTailSelection.trimKeyTails(s, labels, gray, width, height, staffs);
    }
}
