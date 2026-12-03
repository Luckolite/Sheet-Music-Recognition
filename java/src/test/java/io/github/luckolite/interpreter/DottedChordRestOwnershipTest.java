// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

/** A ruled, repeated wave is physically distinct from an independent quarter rest. */
public class DottedChordRestOwnershipTest {
    private static final int WIDTH = 180, HEIGHT = 162, X = 74, GAP = 17;

    private static byte[] raster(boolean wave) {
        var gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        for (int y = 46; y <= 114; y += GAP)
            Arrays.fill(gray, y * WIDTH + 24, y * WIDTH + 145, (byte) 0);
        if (wave) {
            for (int y = 30; y <= 122; y++) {
                int center = X + Math.round(5f * (float) Math.sin(y * Math.PI / 6));
                Arrays.fill(gray, y * WIDTH + center - 2, y * WIDTH + center + 3, (byte) 0);
            }
        } else {
            // A real rest has a short diagonal body and two elbows, with no periodic wave.
            for (int y = 64; y <= 110; y++) {
                int center = X + (y < 80 ? (y - 64) / 3 : y < 95 ? (95 - y) / 3 - 4 : (y - 95) / 4);
                Arrays.fill(gray, y * WIDTH + center - 2, y * WIDTH + center + 4, (byte) 0);
            }
        }
        return gray;
    }

    @Test
    public void longArpeggioRetainsItsOwnInkAcrossMeasuredStaffRules() {
        assertTrue(ScoreArpeggioDetector.ownsQuarterRestBesideChord(
                raster(true), WIDTH, HEIGHT, X, 65, 110, 40, 115, GAP));
    }

    @Test
    public void ordinaryQuarterRestIsNotReassignedToTheChord() {
        assertFalse(ScoreArpeggioDetector.ownsQuarterRestBesideChord(
                raster(false), WIDTH, HEIGHT, X, 65, 110, 40, 115, GAP));
    }
}
