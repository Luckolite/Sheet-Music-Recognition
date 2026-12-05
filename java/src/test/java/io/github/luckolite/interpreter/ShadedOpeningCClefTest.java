// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import org.junit.Test;

public class ShadedOpeningCClefTest {
    private static final int WIDTH = 240, HEIGHT = 220, X = 73, Y = 96, GAP = 17;
    private static final int LEFT = X + 6, RIGHT = X + 33, TOP = Y - 34, BOTTOM = Y + 34;

    @Test
    public void confirmsBothSourceAndPreparedCShape() {
        byte[] prepared = clef(true, false);
        byte[] source = clef(true, true);
        assertEquals(ScoreNoteEvent.CLEF_UNKNOWN,
                PrintedCClef.detectCompressed(source, WIDTH, HEIGHT, LEFT, RIGHT, TOP, BOTTOM, BOTTOM, GAP));
        assertEquals(ScoreNoteEvent.CLEF_ALTO, detect(source, prepared));
        assertEquals(ScoreNoteEvent.CLEF_UNKNOWN, detect(clef(false, true), prepared));
        assertEquals(ScoreNoteEvent.CLEF_UNKNOWN, detect(source, clef(false, false)));
    }

    private static int detect(byte[] source, byte[] prepared) {
        return PrintedCClef.detectShadedOpening(source, prepared,
                WIDTH, HEIGHT, LEFT, RIGHT, TOP, BOTTOM, BOTTOM, GAP);
    }

    private static byte[] clef(boolean printed, boolean shaded) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) (shaded ? 158 : 250));
        byte ink = (byte) (shaded ? 37 : 45);
        for (int row = TOP; row <= BOTTOM; row += GAP)
            Arrays.fill(gray, row * WIDTH + 25, row * WIDTH + 208, ink);
        if (!printed) return gray;
        for (int row = TOP + 1; row < BOTTOM; row++) {
            Arrays.fill(gray, row * WIDTH + X - 1, row * WIDTH + X + 2, ink);
            Arrays.fill(gray, row * WIDTH + X + 6, row * WIDTH + X + 9, ink);
        }
        int[][] outline = {{13, 4}, {20, 4}, {28, 8}, {30, 13}, {30, 21}, {28, 25}, {25, 30}};
        for (int direction : new int[]{-1, 1}) {
            for (int i = 1; i < outline.length; i++) {
                int[] a = outline[i - 1], b = outline[i];
                for (int p = 0; p <= 12; p++) {
                    int x = X + Math.round(a[0] + (b[0] - a[0]) * p / 12f);
                    int y = Y + direction * Math.round(a[1] + (b[1] - a[1]) * p / 12f);
                    for (int d = y - 1; d <= y + 1; d++)
                        Arrays.fill(gray, d * WIDTH + x - 1, d * WIDTH + x + 2, ink);
                }
            }
        }
        return gray;
    }
}
