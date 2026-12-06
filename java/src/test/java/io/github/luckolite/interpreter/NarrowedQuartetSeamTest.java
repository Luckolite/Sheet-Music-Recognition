// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NarrowedQuartetSeamTest {
    private static final int W = 260, H = 250;
    private static final float GAP = 20;
    private static final float[] X = {63, 105, 147, 189};
    private static final float[] Y = {110, 121, 132, 143};
    private static final PairedGraceBeamInk.ClosedDoubleBeam PRINTED =
            new PairedGraceBeamInk.ClosedDoubleBeam(.1f, 115, 174, 203, 130);

    @Test
    public void preparedImageStillNeedsBothRailsAndASeamInEachInterval() {
        byte[] ink = new byte[W * H];
        Arrays.fill(ink, (byte) 245);
        stripe(ink, 52, 179, 174, 186, 60);
        stripe(ink, 52, 179, 191, 204, 66);
        for (int i = 0; i < X.length; i++) {
            int shaft = Math.round(X[i] - GAP * .54f);
            int end = 180 + Math.round(PRINTED.offset(shaft));
            for (int y = Math.round(Y[i]); y < end; y++)
                Arrays.fill(ink, y * W + shaft - 1, y * W + shaft + 2, (byte) 72);
        }
        for (int x : new int[]{60, 102, 144}) stripe(ink, x, x + 12, 184, 193, 65);
        assertTrue(PairedGraceBeamInk.corroboratesNarrowedQuartetSeam(ink, W, H, X, Y, GAP, PRINTED));

        byte[] fused = ink.clone();
        stripe(fused, 95, 137, 183, 194, 65);
        assertFalse(PairedGraceBeamInk.corroboratesNarrowedQuartetSeam(fused, W, H, X, Y, GAP, PRINTED));

        byte[] absentSecond = ink.clone();
        stripe(absentSecond, 145, 171, 191, 208, 245);
        assertFalse(PairedGraceBeamInk.corroboratesNarrowedQuartetSeam(absentSecond, W, H, X, Y, GAP, PRINTED));
    }

    private static void stripe(byte[] plane, int left, int right, int first, int last, int tone) {
        for (int x = left; x < right; x++) {
            int offset = Math.round(PRINTED.offset(x));
            for (int y = first; y < last; y++) plane[(y + offset) * W + x] = (byte) tone;
        }
    }
}
