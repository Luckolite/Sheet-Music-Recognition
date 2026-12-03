// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import org.junit.Test;

public final class DeskewedStaffRuleStepTest {
    private static final int WIDTH = 640;
    private static final int HEIGHT = 250;
    private static final int TOP = 80;
    private static final int GAP = 16;

    @Test
    public void snappedRuleKeepsItsContinuityAcrossAdjacentRows() {
        byte[] gray = staff(true);
        assertEquals(0, RawStaffLineDetector.detect(gray, WIDTH, HEIGHT).size());
        var traced = RawStaffLineDetector.detectDeskewed(gray, WIDTH, HEIGHT);
        assertEquals(1, traced.size());
        assertEquals(TOP, traced.get(0).top());
        assertEquals(GAP, traced.get(0).gap(), .25);
    }

    @Test
    public void separatedFragmentsDoNotCompleteTheFifthRule() {
        assertEquals(0, RawStaffLineDetector.detectDeskewed(staff(false), WIDTH, HEIGHT).size());
    }

    private static byte[] staff(boolean continuous) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        for (int x = 80; x < 560; x++) {
            for (int line = 0; line < 4; line++) gray[(TOP + line * GAP) * WIDTH + x] = 32;
            int phase = (x - 80) % 44;
            if (continuous || phase < 32) {
                int row = TOP + 4 * GAP + (phase < 32 ? 0 : 1);
                gray[row * WIDTH + x] = 32;
            }
        }
        return gray;
    }
}
