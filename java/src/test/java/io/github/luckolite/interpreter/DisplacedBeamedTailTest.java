// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public final class DisplacedBeamedTailTest {
    private static final int WIDTH = 600, HEIGHT = 260, GAP = 18, TOP = 88, BOTTOM = TOP + GAP * 4;

    @Test public void findsTheRealClosingStrokeBeyondTheOriginalDistanceWindow() {
        assertEquals(405, closing(217, 405, BOTTOM - GAP * 2, 0));
    }

    @Test public void acceptsTheDeeperPhaseWithinTheOriginalDistanceWindow() {
        assertEquals(348, closing(240, 348, BOTTOM - GAP * 2, 0));
    }

    @Test public void requiresTheRawClosingStroke() {
        assertEquals(217, closing(217, 405, BOTTOM - GAP * 2, -1));
    }

    @Test public void willNotExtendAcrossAValidEarlierPrintedDivider() {
        assertEquals(217, closing(217, 405, BOTTOM - GAP * 2, 305));
    }

    private static int closing(int right, int ending, float seed, int control) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        byte[] labels = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 243);
        for (int y = TOP; y <= BOTTOM; y += GAP)
            Arrays.fill(gray, y * WIDTH + 90, y * WIDTH + ending + 1, (byte) 32);
        for (int y = TOP; y <= BOTTOM; y++) {
            int at = y * WIDTH + ending;
            labels[at] = OmrMeasurePostProcessor.STEM_OR_REST;
            if (control >= 0) gray[at] = 26;
            if (control > 0) gray[y * WIDTH + control] = 26;
        }
        return CurvedStaffTail.closingBarAfterBeamedTail(labels, gray, WIDTH, HEIGHT,
                right, seed, GAP);
    }
}
