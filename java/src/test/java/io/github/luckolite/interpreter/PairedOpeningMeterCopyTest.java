// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.*;

import java.util.Arrays;
import org.junit.Test;

public class PairedOpeningMeterCopyTest {
    private static final int WIDTH = 230, HEIGHT = 280, GAP = 16;
    private static final int TOP = 54, BOTTOM = 179;
    private final byte[] gray = new byte[WIDTH * HEIGHT];
    private static final MeterChangeDetector.Crop UPPER = crop(TOP, 80);
    private static final MeterChangeDetector.Crop LOWER = crop(BOTTOM, 85);

    private static MeterChangeDetector.Crop crop(int top, int x) {
        return new MeterChangeDetector.Crop(x - 15, top - 3, x + 15, top + 4 * GAP + 4, top, GAP);
    }

    private void drawRules() {
        Arrays.fill(gray, (byte) 255);
        for (int top : new int[] {TOP, BOTTOM})
            for (int row = top; row <= top + 4 * GAP; row += GAP)
                rectangle(12, row, WIDTH - 12, row + 2);
    }

    private void drawThree(int x, int y) {
        for (int dy : new int[] {4, 13, 26}) rectangle(x - 6, y + dy, x + 6, y + dy + 3);
        rectangle(x + 4, y + 4, x + 8, y + 28);
    }

    private void drawFour(int x, int y) {
        rectangle(x + 2, y + 4, x + 6, y + 29);
        rectangle(x - 8, y + 18, x + 8, y + 22);
        for (int i = 0; i < 16; i++) rectangle(x + 1 - i / 2, y + 5 + i, x + 4 - i / 2, y + 6 + i);
    }

    private void rectangle(int left, int top, int right, int bottom) {
        for (int y = top; y < bottom; y++)
            Arrays.fill(gray, y * WIDTH + left, y * WIDTH + right, (byte) 0);
    }

    private boolean agrees() {
        return MeterChangeDetector.samePrintedMeterPair(gray, WIDTH, HEIGHT, UPPER, LOWER);
    }

    @Test public void verifiesBothSlotsOnIndependentStaffsDespiteRegistrationError() {
        drawRules();
        drawThree(80, TOP);
        drawFour(80, TOP + 2 * GAP);
        drawThree(86, BOTTOM + 1);
        drawFour(86, BOTTOM + 2 * GAP + 1);
        assertTrue(agrees());
    }

    @Test public void matchingNumeratorsCannotReplaceIndependentDenominatorEvidence() {
        drawRules();
        drawThree(80, TOP);
        drawFour(80, TOP + 2 * GAP);
        drawThree(85, BOTTOM);
        drawThree(85, BOTTOM + 2 * GAP);
        assertFalse(agrees());
    }

    @Test public void repeatedStaffRulesAreNotRepeatedDigits() {
        drawRules();
        assertFalse(agrees());
    }
}
