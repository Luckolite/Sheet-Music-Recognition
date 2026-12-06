// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class SeparatedAugmentationTieTest {
    private static final int WIDTH = 160, HEIGHT = 160;
    private static final float GAP = 18;
    private final StaffPitchTrack staff = StaffPitchTrack.fromVerifiedSamples(List.of(
            new float[] {30, 89, GAP}, new float[] {60, 89, GAP}, new float[] {90, 89, GAP}));

    @Test
    public void separateDotAndRulesKeepTheTwoAttacks() {
        assertTrue(separated(raster(true, false), raster(true, false)));
    }

    @Test
    public void visibleTieOnEitherPlaneKeepsTieEvidence() {
        assertFalse(separated(raster(true, true), raster(true, false)));
        assertFalse(separated(raster(true, false), raster(true, true)));
    }

    @Test
    public void dotNeedsCorroboration() {
        assertFalse(separated(raster(true, false), raster(false, false)));
        assertFalse(separated(raster(false, false), raster(true, false)));
    }

    private boolean separated(byte[] prepared, byte[] original) {
        return ShadedCompactTieRidge.isSeparatedAugmentationDot(prepared, original, WIDTH, HEIGHT,
                34, 80, 90, 45, 79, GAP, staff);
    }

    private static byte[] raster(boolean dot, boolean arc) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 232);
        for (int staff = 0; staff < 5; staff++) {
            int row = 89 - staff * 18;
            for (int x = 16; x < 120; x++) gray[row * WIDTH + x] = 70;
        }
        if (dot) {
            for (int y = 76; y <= 84; y++)
                for (int x = 56; x <= 64; x++)
                    if ((x - 60) * (x - 60) + (y - 80) * (y - 80) <= 16)
                        gray[y * WIDTH + x] = 55;
        }
        if (arc) {
            for (int x = 45; x <= 79; x++) {
                float phase = (x - 45) / 34f;
                int y = Math.round(91 + 7 * 4 * phase * (1 - phase));
                gray[y * WIDTH + x] = 90;
                gray[(y + 1) * WIDTH + x] = 105;
            }
        }
        return gray;
    }
}
