// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import org.junit.Test;

public class UpperLedgerSourcePhaseTest {
    @Test
    public void preparationCannotPromoteUnphasedSourceTextureToAPitchedHead() {
        var page = new RemoteLedgerEvidenceTest.Page(true, false, true, true, false);
        byte[] source = page.gray.clone();
        int width = RemoteLedgerEvidenceTest.W;
        for (int row = 80; row <= 112; row += 16) {
            Arrays.fill(source, row * width + 85, row * width + 126, (byte) 255);
            Arrays.fill(source, (row + 7) * width + 85, (row + 7) * width + 126, (byte) 90);
        }
        assertEquals(1, decode(page, source));
    }

    @Test
    public void upperNoteWithPrintedLedgerPhaseSurvives() {
        var page = new RemoteLedgerEvidenceTest.Page(true, false, true, true, false);
        assertEquals(2, decode(page, page.gray.clone()));
    }

    private static int decode(RemoteLedgerEvidenceTest.Page page, byte[] source) {
        return OmrScoreInterpreter.analyzePage(
                        page.labels, page.gray, RemoteLedgerEvidenceTest.W, RemoteLedgerEvidenceTest.H,
                        RemoteLedgerEvidenceTest.M, source, java.util.List.of())
                .score().notes().size();
    }
}
