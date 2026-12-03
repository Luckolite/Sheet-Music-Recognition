// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class PairedTerminalMeterAliasTest {
    private static final int WIDTH = 160, HEIGHT = 150, TOP = 36, BOTTOM = 100;
    private static final int GAP = 16;

    @Test public void preservesStrictModeAndLimitsThePairedExceptionToTheNumeral() {
        byte[] labels = new byte[WIDTH * HEIGHT], gray = new byte[labels.length];
        Arrays.fill(gray, (byte) 255);
        for (int y = TOP; y <= BOTTOM; y += GAP)
            rect(labels, gray, 15, 112, y, y, OmrMeasurePostProcessor.STAFF);
        rect(labels, gray, 40, 40, TOP, BOTTOM, OmrMeasurePostProcessor.STEM_OR_REST);
        rect(labels, gray, 56, 60, 39, 73, OmrMeasurePostProcessor.CLEF_OR_KEY);
        rect(labels, gray, 90, 104, 40, 62, OmrMeasurePostProcessor.SYMBOL);
        rect(labels, gray, 90, 104, 73, 95, OmrMeasurePostProcessor.SYMBOL);
        assertTrue(strict(labels, gray));

        rect(labels, gray, 95, 102, 42, 49, OmrMeasurePostProcessor.NOTEHEAD);
        assertFalse(strict(labels, gray));
        assertTrue(paired(labels, gray));

        rect(labels, gray, 80, 85, 42, 49, OmrMeasurePostProcessor.NOTEHEAD);
        assertFalse(paired(labels, gray));
    }

    private static boolean strict(byte[] labels, byte[] gray) {
        return MeterOnlyCourtesyTail.matchesStackedSymbols(
                labels, gray, WIDTH, HEIGHT, 43, 115, TOP, BOTTOM, GAP);
    }

    private static boolean paired(byte[] labels, byte[] gray) {
        return MeterOnlyCourtesyTail.matchesPairedTerminalSymbols(
                labels, gray, WIDTH, HEIGHT, 43, 115, TOP, BOTTOM, GAP);
    }

    private static void rect(byte[] labels, byte[] gray,
            int left, int right, int top, int bottom, byte label) {
        for (int y = top; y <= bottom; y++)
            for (int x = left; x <= right; x++) {
                labels[y * WIDTH + x] = label;
                gray[y * WIDTH + x] = 0;
            }
    }
}
