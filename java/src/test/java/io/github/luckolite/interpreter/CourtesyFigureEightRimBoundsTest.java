// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import org.junit.Test;
import static org.junit.Assert.*;

public class CourtesyFigureEightRimBoundsTest {
    @Test
    public void openingCounterAbsorbsModelHaloButKeepsSeparateHead() {
        var p = MeterOnlyCourtesyTailTest.page();
        MeterOnlyCourtesyTailTest.rect(p, 218, 93, 4, 9, 2, 0);
        MeterOnlyCourtesyTailTest.rect(p, 222, 95, 8, 7, 2, 255);
        MeterOnlyCourtesyTailTest.rect(p, 222, 109, 7, 3, 2, 255);
        MeterOnlyCourtesyTailTest.rect(p, 248, 110, 8, 5, 2, 0);
        var tail = CourtesyFigureEightRim.capture(p.labels(), p.gray(), 300, 180, 180, 270, 16, 35, 150);
        var opening = CourtesyFigureEightRim.captureOpening(
                p.labels(), p.gray(), 300, 180, 180, 270, 16, 35, 150);
        assertFalse(tail.owns(220, 96));
        assertTrue(opening.owns(220, 96));
        assertTrue(opening.owns(227, 97));
        assertFalse(opening.owns(251, 111));

        MeterOnlyCourtesyTailTest.rect(p, 218, 95, 5, 7, 2, 255);
        opening = CourtesyFigureEightRim.captureOpening(
                p.labels(), p.gray(), 300, 180, 180, 270, 16, 35, 150);
        assertFalse(opening.owns(227, 97));
    }

    @Test
    public void oversizedDomainAbstainsBeforeAllocation() {
        byte[] l = new byte[300 * 1000], g = new byte[l.length];
        var p = CourtesyFigureEightRim.capture(l, g, 300, 1000, 180, 270, 16, 0, 999);
        assertFalse(p.owns(218, 96));
        assertEquals(0, p.members().length);
    }

    @Test
    public void nonFiniteScaleCannotGrantOwnership() {
        var p = MeterOnlyCourtesyTailTest.page();
        var proof =
                CourtesyFigureEightRim.capture(
                        p.labels(), p.gray(), 300, 180, 180, 270, Float.NaN, 35, 150);
        assertFalse(proof.owns(218, 96));
        assertEquals(0, proof.members().length);
    }

    @Test
    public void distantPaperCannotBorrowOnePixelFringe() {
        var p = MeterOnlyCourtesyTailTest.page();
        MeterOnlyCourtesyTailTest.rect(p, 235, 110, 1, 1, 2, 242);
        assertFalse(MeterOnlyCourtesyTailTest.detect(p));
    }
}
