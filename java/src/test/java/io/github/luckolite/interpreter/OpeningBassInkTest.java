// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;

import java.util.Arrays;
import org.junit.Test;

public class OpeningBassInkTest {
    private static final int WIDTH = 760, HEIGHT = 620, OPENING = 120, UPPER = 120, LOWER = 400, GAP = 30;
    private static final int BULB = 427 * WIDTH + 148, CURL = 438 * WIDTH + 204;
    private static final int RULE = 501 * WIDTH + 122, HEAD = 497 * WIDTH + 307;
    private static final PairedOpeningFourInk.Bounds METER =
            new PairedOpeningFourInk.Bounds(250, 312, UPPER, LOWER, GAP);

    @Test
    public void restoresTheBoundedFClefAndClearsOnlyTheProvedRule() {
        byte[] labels = labels();
        byte[] result = read(labels, page(true));
        assertNotSame(labels, result);
        assertEquals(OmrMeasurePostProcessor.CLEF_OR_KEY, result[BULB]);
        assertEquals(OmrMeasurePostProcessor.CLEF_OR_KEY, result[CURL]);
        assertEquals(0, result[RULE]);
        assertEquals(OmrMeasurePostProcessor.NOTEHEAD, result[HEAD]);
        assertEquals(OmrMeasurePostProcessor.NOTEHEAD, labels[RULE]);
    }

    @Test
    public void refusesTheCurlAndRuleWithoutBothBassDots() {
        byte[] labels = labels();
        assertSame(labels, read(labels, page(false)));
    }

    @Test
    public void ownsOnlyTheBulbPhysicallyJoinedToTheClefShoulder() {
        var head = new OpeningTrebleInk.Box(140, 424, 157, 440);
        var actual = page(true);
        var labels = new byte[actual.length];
        for (int y = 397; y <= 424; y++)
            for (int x = 137; x <= 190; x++)
                if ((actual[y * WIDTH + x] & 255) < 80 && y != LOWER)
                    labels[y * WIDTH + x] = OmrMeasurePostProcessor.CLEF_OR_KEY;
        assertTrue(OpeningBassInk.linkedBulb(labels, actual, WIDTH, HEIGHT, head, 208, GAP, 130));

        var separated = actual.clone();
        for (int y = 417; y <= 423; y++)
            Arrays.fill(separated, y * WIDTH + 134, y * WIDTH + 165, (byte) 245);
        assertFalse(OpeningBassInk.linkedBulb(labels, separated, WIDTH, HEIGHT, head, 208, GAP, 130));
        assertFalse(OpeningBassInk.linkedBulb(labels, actual, WIDTH, HEIGHT,
                new OpeningTrebleInk.Box(176, 424, 193, 440), 208, GAP, 130));
    }

    private static byte[] read(byte[] labels, byte[] gray) {
        return OpeningBassInk.normalize(labels, gray, WIDTH, HEIGHT, OPENING, METER);
    }

    private static byte[] labels() {
        byte[] labels = new byte[WIDTH * HEIGHT];
        labels[BULB] = labels[CURL] = labels[HEAD] = OmrMeasurePostProcessor.NOTEHEAD;
        for (int y = 484; y <= 512; y++)
            Arrays.fill(labels, y * WIDTH + 114, y * WIDTH + 126, OmrMeasurePostProcessor.NOTEHEAD);
        return labels;
    }

    private static byte[] page(boolean bothDots) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 250);
        for (int top : new int[] {UPPER, LOWER})
            for (int i = 0; i < 5; i++)
                Arrays.fill(gray, (top + i * GAP) * WIDTH + OPENING, (top + i * GAP) * WIDTH + 625, (byte) 35);
        for (int y = UPPER; y <= LOWER + 4 * GAP; y++)
            Arrays.fill(gray, y * WIDTH + OPENING - 1, y * WIDTH + OPENING + 4, (byte) 35);

        int[][] curve = {{152, 404}, {174, 403}, {191, 406}, {202, 420}, {205, 437},
                {199, 452}, {187, 470}, {171, 486}, {145, 500}};
        for (int i = 0; i + 1 < curve.length; i++) {
            int[] a = curve[i], b = curve[i + 1];
            for (int step = 0; step <= 20; step++)
                disk(gray, a[0] + Math.round((b[0] - a[0]) * step / 20f),
                        a[1] + Math.round((b[1] - a[1]) * step / 20f), 6, 6);
        }
        disk(gray, 148, 427, 12, 15);
        disk(gray, 220, 416, 6, 6);
        if (bothDots) disk(gray, 220, 446, 6, 6);
        return gray;
    }

    private static void disk(byte[] gray, int x, int y, int rx, int ry) {
        for (int row = -ry; row <= ry; row++)
            for (int col = -rx; col <= rx; col++)
                if ((double) row * row / (ry * ry) + (double) col * col / (rx * rx) <= 1)
                    gray[(y + row) * WIDTH + x + col] = 45;
    }
}
