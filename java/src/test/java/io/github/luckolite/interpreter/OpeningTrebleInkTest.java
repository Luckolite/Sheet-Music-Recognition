// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;

import java.util.Arrays;
import org.junit.Test;

public class OpeningTrebleInkTest {
    private static final int WIDTH = 740, HEIGHT = 620, OPENING = 120, TOP = 150, GAP = 30;
    private static final int HEAD = 260 * WIDTH + 302;
    private static final int CROWN = 124 * WIDTH + 201;
    private static final PairedOpeningFourInk.Bounds METER =
            new PairedOpeningFourInk.Bounds(250, 312, TOP, 460, GAP);

    @Test
    public void marksOnlyTheProvedInkAndKeepsTheFirstHead() {
        byte[] labels = new byte[WIDTH * HEIGHT];
        labels[HEAD] = labels[CROWN] = OmrMeasurePostProcessor.NOTEHEAD;
        byte[] result = OpeningTrebleInk.normalize(labels, page(true), WIDTH, HEIGHT, OPENING, METER);
        assertNotSame(labels, result);
        assertEquals(OmrMeasurePostProcessor.CLEF_OR_KEY, result[CROWN]);
        assertEquals(OmrMeasurePostProcessor.NOTEHEAD, result[HEAD]);
        assertEquals(OmrMeasurePostProcessor.NOTEHEAD, labels[CROWN]);
    }

    @Test
    public void doesNotMarkAStemAndCurlWithoutAnOpenCrown() {
        byte[] labels = new byte[WIDTH * HEIGHT];
        labels[CROWN] = OmrMeasurePostProcessor.NOTEHEAD;
        assertSame(labels, OpeningTrebleInk.normalize(labels, page(false), WIDTH, HEIGHT, OPENING, METER));
    }

    private static byte[] page(boolean crownCounter) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 250);
        for (int rail = 0; rail < 5; rail++)
            Arrays.fill(gray, (TOP + rail * GAP) * WIDTH + OPENING, (TOP + rail * GAP) * WIDTH + 620, (byte) 40);
        for (int y = 110; y < 315; y++)
            for (int x = 130; x < 240; x++) {
                boolean crown = ellipse(x, y, 201, 150, 19, 31)
                        && (!crownCounter || !ellipse(x, y, 201, 150, 10, 18));
                boolean curl = ellipse(x, y, 182, 229, 42, 47) && !ellipse(x, y, 178, 231, 19, 30);
                boolean shaft = x >= 204 && x <= 211 && y >= 170 && y <= 309;
                if (crown || curl || shaft) gray[y * WIDTH + x] = 45;
            }
        return gray;
    }

    private static boolean ellipse(int x, int y, int centerX, int centerY, double rx, double ry) {
        double dx = (x - centerX) / rx, dy = (y - centerY) / ry;
        return dx * dx + dy * dy <= 1;
    }
}
