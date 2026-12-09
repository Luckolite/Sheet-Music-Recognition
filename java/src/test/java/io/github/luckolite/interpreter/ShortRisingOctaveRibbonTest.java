// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class ShortRisingOctaveRibbonTest {
    private static final int WIDTH = 220;
    private static final int HEIGHT = 190;
    private static final PlayingTechniqueDetector.Staff UPPER =
            new PlayingTechniqueDetector.Staff(98, 162, 16, 0, 2);

    @Test
    public void readsAnOpenCounterEightWithARisingRibbonAndDownturnedEnd() {
        var words = OctaveMarkDetector.printedWords(ribbon(), WIDTH, HEIGHT, List.of(UPPER));
        assertEquals(List.of("8va"), words.stream().map(PlayingTechniqueDetector.Word::text).toList());
    }

    @Test
    public void requiresTheNumeralUnbrokenRisingRailAndBothReturnDashes() {
        for (int[] cut : new int[][] {{30, 50, 39, 70}, {86, 114, 32, 46}, {148, 155, 44, 51}}) {
            var page = ribbon();
            paint(page, cut[0], cut[1], cut[2], cut[3], 255);
            assertTrue(Arrays.toString(cut), OctaveMarkDetector.printedWords(page, WIDTH, HEIGHT, List.of(UPPER)).isEmpty());
        }
    }

    private static byte[] ribbon() {
        var page = new byte[WIDTH * HEIGHT];
        Arrays.fill(page, (byte) 255);
        paint(page, 30, 50, 40, 42, 0);
        paint(page, 30, 32, 40, 69, 0);
        paint(page, 48, 50, 40, 46, 0);
        paint(page, 48, 50, 50, 69, 0);
        paint(page, 30, 50, 53, 55, 0);
        paint(page, 30, 50, 67, 69, 0);
        for (int i = 0; i < 11; i++) {
            int x = 58 + 9 * i, y = 45 - i;
            paint(page, x, x + 5, y, y + 3, 0);
        }
        paint(page, 149, 153, 45, 50, 0);
        paint(page, 149, 153, 55, 60, 0);
        return page;
    }

    private static void paint(byte[] page, int left, int right, int top, int bottom, int tone) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(page, y * WIDTH + left, y * WIDTH + right + 1, (byte) tone);
    }
}
