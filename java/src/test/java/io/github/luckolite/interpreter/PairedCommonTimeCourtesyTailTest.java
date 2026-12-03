// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.*;

import java.util.Arrays;
import org.junit.Test;

public class PairedCommonTimeCourtesyTailTest {
    private static final int WIDTH = 360, HEIGHT = 240, GAP = 16;
    private static final int DIVIDER = 64, LEFT = 76, RIGHT = 306, C = 266;
    private final byte[] labels = new byte[WIDTH * HEIGHT];
    private final byte[] gray = new byte[WIDTH * HEIGHT];

    private void block(int x0, int y0, int x1, int y1, int label) {
        for (int y = y0; y <= y1; y++)
            for (int x = x0; x <= x1; x++) {
                labels[y * WIDTH + x] = (byte) label;
                gray[y * WIDTH + x] = 0;
            }
    }

    private void staff(int top, boolean commonTime) {
        for (int y = top; y <= top + 4 * GAP; y += GAP) block(20, y, RIGHT, y, 4);
        for (int i = 0; i < 5; i++) {
            int x = LEFT + 12 + i * 26, y = top + 21 + (i & 1) * 12;
            block(x, y - 14, x + 2, y + 15, 3);
            block(x, y + 3, x + 9, y + 6, 3);
            block(x + 7, y + 3, x + 9, y + 10, 3);
        }
        if (!commonTime) return;
        int mid = top + 2 * GAP;
        for (int y = mid - 24; y <= mid + 24; y++)
            for (int x = C - 16; x <= C + 16; x++) {
                double outer = Math.pow((x - C) / 16.0, 2) + Math.pow((y - mid) / 24.0, 2);
                double inner = Math.pow((x - C) / 10.0, 2) + Math.pow((y - mid) / 18.0, 2);
                if (outer <= 1 && inner >= 1 && !(x > C && Math.abs(y - mid) < 9))
                    block(x, y, x, y, Math.abs(y - mid) <= 4 ? 2 : 5);
            }
    }

    private void page(boolean lower, boolean doubleBar) {
        Arrays.fill(gray, (byte) 255);
        staff(35, true);
        staff(140, lower);
        block(DIVIDER - 6, 35, DIVIDER - 4, 204, 1);
        if (doubleBar) block(DIVIDER + 2, 35, DIVIDER + 5, 204, 1);
    }

    private boolean ownsTail() {
        return MeterOnlyCourtesyTail.matchesPairedCommonTimeAfterKey(labels, gray, WIDTH, HEIGHT,
                DIVIDER, LEFT, RIGHT, new int[] {35, 140}, new int[] {99, 204}, new float[] {GAP, GAP});
    }

    @Test
    public void pairedCommonTimeAfterAWideKeyOwnsTheTerminalFragments() {
        page(true, true);
        assertTrue(ownsTail());
    }

    @Test
    public void requiresBothCopies() {
        page(false, true);
        assertFalse(ownsTail());
    }

    @Test
    public void requiresTheClosingDoubleBar() {
        page(true, false);
        assertFalse(ownsTail());
    }

    @Test
    public void leavesASeparateTerminalNote() {
        page(true, true);
        block(291, 70, 302, 77, 2);
        assertFalse(ownsTail());
    }

    @Test
    public void leavesAStemBeyondTheCSign() {
        page(true, true);
        block(C - 14, 63, C - 12, 101, 1);
        assertFalse(ownsTail());
    }
}
