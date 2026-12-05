// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import org.junit.Test;
import static org.junit.Assert.*;

public class LedgerSpacePhaseTest {
    @Test
    public void lowerSpaceHasNoThirdLedger() {
        assertEquals(-5, LedgerSpacePhase.resolve(-5.6f, 214, 20, Float.NaN, 200, 180));
    }

    @Test
    public void asymmetricLowerOvalCanSitNearTheOuterQuarter() {
        assertEquals(-3, LedgerSpacePhase.resolve(-3.78f, 218, 20, Float.NaN, 200, 180));
    }

    @Test
    public void upperSpaceIsSymmetric() {
        assertEquals(11, LedgerSpacePhase.resolve(11.6f, 186, 20, Float.NaN, 200, 220));
    }

    @Test
    public void existingOuterRuleRetainsLinePitch() {
        assertEquals(-6, LedgerSpacePhase.resolve(-5.6f, 214, 20, 214, 200, 180));
    }

    @Test
    public void oneLedgerCannotEstablishSpace() {
        assertEquals(-6, LedgerSpacePhase.resolve(-5.6f, 214, 20, Float.NaN, 200, Float.NaN));
    }

    @Test
    public void wrongInnerSpacingCannotEstablishSpace() {
        assertEquals(-6, LedgerSpacePhase.resolve(-5.6f, 214, 20, Float.NaN, 200, 170));
    }

    @Test
    public void lineCenteredHeadKeepsPitch() {
        assertEquals(-6, LedgerSpacePhase.resolve(-5.9f, 214, 20, Float.NaN, 200, 180));
    }

    @Test
    public void existingSpaceKeepsPitch() {
        assertEquals(-5, LedgerSpacePhase.resolve(-5.2f, 214, 20, Float.NaN, 200, 180));
    }

    @Test
    public void insideStaffIsNotLedgerEvidence() {
        assertEquals(4, LedgerSpacePhase.resolve(3.6f, 186, 20, Float.NaN, 200, 220));
    }

    @Test
    public void provesThreeUpperRulesAndRejectsALineThroughTheHead() {
        int width = 160, height = 144, x = 80, headY = 62, top = 118;
        byte[] ink = new byte[width * height];
        java.util.Arrays.fill(ink, (byte) 255);
        for (int row = top - 1; row <= top + 1; row++)
            java.util.Arrays.fill(ink, row * width + 3, row * width + width - 3, (byte) 45);
        for (int ledger : new int[] {70, 86, 102})
            for (int row = ledger - 1; row <= ledger + 1; row++)
                java.util.Arrays.fill(ink, row * width + 63, row * width + 93, (byte) 45);
        for (int dy = -10; dy <= 10; dy++) for (int dx = -10; dx <= 10; dx++)
            if (dx * dx / 100.0 + (dy + .4 * dx) * (dy + .4 * dx) / 49 <= 1)
                ink[(headY + dy) * width + x + dx] = 45;
        assertTrue(LedgerSpacePhase.provesSpaceAboveThreeLedgers(ink, width, height, x, headY, top, 16));

        var fourth = ink.clone();
        for (int row = headY - 1; row <= headY + 1; row++)
            java.util.Arrays.fill(fourth, row * width + 63, row * width + 93, (byte) 45);
        assertFalse(LedgerSpacePhase.provesSpaceAboveThreeLedgers(fourth, width, height, x, headY, top, 16));

        for (int row = 85; row <= 87; row++)
            java.util.Arrays.fill(ink, row * width + 63, row * width + 93, (byte) 255);
        assertFalse(LedgerSpacePhase.provesSpaceAboveThreeLedgers(ink, width, height, x, headY, top, 16));
    }
}
