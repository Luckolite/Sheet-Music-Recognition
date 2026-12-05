// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class PairedOpeningFourInkTest {
    private static final int WIDTH = 840, HEIGHT = 640, FIRST = 90, GAP = 32;
    private static final int UPPER = 150, LOWER = 460, METER = 256;

    @Test
    public void ownsTheRepeatedOpeningDigitsAndKeepsTheFirstPlayedChord() {
        var bounds = find(page(true, true));
        assertNotNull(bounds);
        assertTrue(bounds.owns(METER, UPPER + GAP, METER - 4, METER + 6));
        assertTrue(bounds.owns(METER, LOWER + 3 * GAP, METER - 5, METER + 6));
        assertFalse(bounds.owns(METER + 76, UPPER + GAP, METER + 65, METER + 88));
        assertFalse(bounds.owns(METER + 29, UPPER + GAP, METER + 17, METER + 60));
    }

    @Test
    public void refusesAnUnmatchedDigitOrAnUnjoinedOpening() {
        assertNull(find(page(false, true)));
        assertNull(find(page(true, false)));
    }

    @Test
    public void recoversThePhysicalJoinWhenMeasureStartsInsideThePairedMeter() {
        float clipped = METER - GAP;
        assertNull(PairedOpeningFourInk.find(page(true, true), WIDTH, HEIGHT,
                clipped, UPPER + 4 * GAP, LOWER + 4 * GAP, GAP));
        var header = clipped(page(true, true), clipped);
        assertNotNull(header);
        assertTrue(Math.abs(header.left() - FIRST) <= GAP * .16f);
        assertTrue(header.meter().owns(METER, UPPER + GAP, METER - 4, METER + 6));
        assertFalse(header.meter().owns(METER + 76, UPPER + GAP, METER + 65, METER + 88));
        assertNull(clipped(page(false, true), clipped));
        assertNull(clipped(page(true, false), clipped));
        assertNull(clipped(page(true, true), METER + GAP * 1.5f));
    }

    private static PairedOpeningFourInk.Header clipped(byte[] gray, float left) {
        return PairedOpeningFourInk.clippedStart(
                gray, WIDTH, HEIGHT, left, UPPER + 4 * GAP, LOWER + 4 * GAP, GAP);
    }

    @Test
    public void rejectsARuleOnlyIslandAndPreservesPaleOrHollowHeads() {
        int x = 408, y = UPPER + GAP;
        var bounds = new PairedOpeningFourInk.Bounds(METER - 35, METER + 35, UPPER, LOWER, GAP);
        var gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 250);
        for (int left = x - 60; left < x + 70; left += 16) {
            for (int row = y - 2; row <= y + 2; row++)
                Arrays.fill(gray, row * WIDTH + left, row * WIDTH + left + 9, (byte) 165);
        }
        assertTrue(bounds.ownsDashedRuleHead(gray, WIDTH, HEIGHT, x, y, WIDTH - 20));
        assertFalse(bounds.ownsDashedRuleHead(gray, WIDTH, HEIGHT, x, y + GAP / 2, WIDTH - 20));
        assertFalse(bounds.ownsDashedRuleHead(gray, WIDTH, HEIGHT, x, y, x + GAP));

        gray[(y - 9) * WIDTH + x] = (byte) 205;
        assertFalse(bounds.ownsDashedRuleHead(gray, WIDTH, HEIGHT, x, y, WIDTH - 20));
        gray[(y - 9) * WIDTH + x] = (byte) 250;
        for (int d = -12; d <= 12; d++) {
            gray[(y - 9) * WIDTH + x + d] = (byte) 170;
            gray[(y + 8) * WIDTH + x + d] = (byte) 170;
        }
        assertFalse(bounds.ownsDashedRuleHead(gray, WIDTH, HEIGHT, x, y, WIDTH - 20));
    }

    private static PairedOpeningFourInk.Bounds find(byte[] gray) {
        return PairedOpeningFourInk.find(gray, WIDTH, HEIGHT, FIRST, UPPER + 4 * GAP, LOWER + 4 * GAP, GAP);
    }

    private static byte[] page(boolean complete, boolean joined) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 250);
        for (int top : new int[] {UPPER, LOWER}) {
            for (int rule = 0; rule < 5; rule++)
                line(gray, top + rule * GAP, FIRST, WIDTH - 60);
            four(gray, top);
            if (complete || top == UPPER) four(gray, top + 2 * GAP);
        }
        if (joined) for (int y = UPPER; y <= LOWER + 4 * GAP; y++) line(gray, y, FIRST, FIRST + 2);
        return gray;
    }

    private static void four(byte[] gray, int top) {
        String[] shape = {
            "   ####   ", "   ####   ", "   ####   ", "  #####   ", "  #####   ",
            " ### ###  ", " #######  ", " #######  ", "    ####  ", "    ####  "
        };
        float left = METER - 1.15f * GAP;
        for (int row = 0; row < shape.length; row++)
            for (int x = 0; x < shape[row].length(); x++) {
                if (shape[row].charAt(x) != '#') continue;
                int start = Math.round(left + x * .23f * GAP);
                int end = Math.round(left + (x + 1) * .23f * GAP);
                for (int y = Math.round(top + row * GAP / 5f);
                        y < Math.round(top + (row + 1) * GAP / 5f); y++) line(gray, y, start, end);
            }
    }

    private static void line(byte[] gray, int y, int from, int to) {
        Arrays.fill(gray, y * WIDTH + from, y * WIDTH + to, (byte) 45);
    }
}
