// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import org.junit.Test;

public final class UnlabelledHollowShaftTest {
    private static final int WIDTH = 195;
    private static final int HEIGHT = 169;
    private static final int GAP = 16;
    private final byte[] labels = new byte[WIDTH * HEIGHT];

    @Test
    public void fullThinShaftCanIndependentlyCorroborateAPrintedOval() {
        byte[] gray = page(false);
        assertEquals(0, SymbolStemHeadRecovery.sparseOvals(labels, gray, WIDTH, HEIGHT, GAP, 20, 145).size());
        assertEquals(1,
                SymbolStemHeadRecovery.sparseOvals(labels, gray, WIDTH, HEIGHT, GAP, 20, 145, true).size());
    }

    @Test
    public void aDarkUprightWithoutContrastedFlanksCannotCorroborateTheShape() {
        byte[] gray = page(true);
        assertEquals(0,
                SymbolStemHeadRecovery.sparseOvals(labels, gray, WIDTH, HEIGHT, GAP, 20, 145, true).size());
    }

    private static byte[] page(boolean broad) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        for (int angle = 0; angle < 360; angle += 4) {
            double a = Math.toRadians(angle);
            double dx = Math.cos(a) * GAP * .69;
            int x = Math.round((float) (81 + dx));
            int y = Math.round((float) (105 + Math.sin(a) * GAP * .40 - dx * .40));
            for (int row = y - 1; row <= y + 1; row++)
                for (int col = x - 1; col <= x + 1; col++) gray[row * WIDTH + col] = 24;
        }
        for (int y = 57; y <= 101; y++)
            Arrays.fill(gray, y * WIDTH + (broad ? 86 : 91), y * WIDTH + (broad ? 99 : 93), (byte) 24);
        return gray;
    }
}
