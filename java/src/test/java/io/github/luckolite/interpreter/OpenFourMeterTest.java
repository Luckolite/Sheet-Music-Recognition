// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class OpenFourMeterTest {
    private static final int WIDTH = 220;
    private static final int HEIGHT = 150;
    private static final int TOP = 30;
    private static final int COLUMN = 100;
    private static final float GAP = 16;
    private final byte[] gray = new byte[WIDTH * HEIGHT];
    private final byte[] labels = new byte[WIDTH * HEIGHT];

    private void rectangle(int left, int right, int top, int bottom) {
        for (int y = top; y < bottom; y++) {
            for (int x = left; x < right; x++) {
                int i = (TOP + y) * WIDTH + COLUMN + x;
                gray[i] = 0;
                labels[i] = OmrMeasurePostProcessor.SYMBOL;
            }
        }
    }

    private boolean read(boolean upperFoot, boolean lowerShaft) {
        Arrays.fill(gray, (byte) 255);
        Arrays.fill(labels, (byte) 0);
        rectangle(-11, 3, 3, 6);
        rectangle(-12, -8, 6, 15);
        rectangle(0, 5, 6, 18);
        for (int y = 17; y < 29; y++) {
            int left = 2 - (y - 17);
            rectangle(left, left + 5, y, y + 1);
        }
        if (upperFoot) rectangle(-14, 6, 29, 34);
        if (lowerShaft) rectangle(1, 6, 36, 65);
        rectangle(-15, -10, 43, 51);
        rectangle(-12, 14, 49, 54);
        return OmrMeasurePostProcessor.twoOverOpenFour(labels, gray, WIDTH, HEIGHT,
                COLUMN - 1, TOP + 2, GAP);
    }

    @Test
    public void recognizesOpenFourBelowCompleteTwo() {
        assertTrue(read(true, true));
    }

    @Test
    public void requiresTheTwoFootAndFourShaft() {
        assertFalse(read(false, true));
        assertFalse(read(true, false));
    }
}
