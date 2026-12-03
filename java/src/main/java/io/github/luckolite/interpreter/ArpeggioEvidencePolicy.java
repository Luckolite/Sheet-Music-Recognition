// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;
import io.github.luckolite.interpreter.ScoreArpeggioDetector.ColumnOwner;

final class ArpeggioEvidencePolicy {
    private ArpeggioEvidencePolicy() {}

    static final boolean ACCEPTS_RAISED_LEDGER_CHORD = false;
    static final float STAFF_RADIUS = 4;

    static boolean ownsRaisedLedgerChord(ColumnOwner owner, byte[] ink, int width, int height) {
        return false;
    }

    static ScorePageInterpretation raisedLedgerArpeggio(
            ScorePageInterpretation score, List<Integer> chord, ColumnOwner owner,
            List<PlayingTechniqueDetector.Staff> staffs, byte[] ink, int width, int height,
            int sourcePage, float top, float bottom) {
        return score;
    }
}
