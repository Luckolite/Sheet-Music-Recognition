// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class FragmentedTrebleReturnTest {
    private static final int W = 310, H = 210;
    private final byte[] labels = new byte[W * H];
    private final byte[] gray = new byte[W * H];

    private void fill(int left, int top, int right, int bottom, byte label) {
        if (label == OmrMeasurePostProcessor.CLEF_OR_KEY) {
            left += 40;
            right += 40;
        }
        for (int y = top; y <= bottom; y++) {
            Arrays.fill(gray, y * W + left, y * W + right + 1, (byte) 0);
            Arrays.fill(labels, y * W + left, y * W + right + 1, label);
        }
    }

    private void render(boolean crown, boolean shaft) {
        Arrays.fill(gray, (byte) 255);
        for (int i = 0; i < 5; i++) fill(24, 72 + i * 18, 280, 72 + i * 18,
                OmrMeasurePostProcessor.STAFF);
        byte clef = OmrMeasurePostProcessor.CLEF_OR_KEY;
        if (shaft) fill(139, 47, 141, 69, clef);
        fill(124, 73, 126, 103, clef);
        fill(134, 73, 136, 101, clef);
        if (crown) fill(124, 73, 136, 75, clef);
        fill(124, 99, 136, 101, clef);
        fill(119, 101, 128, 110, clef);
        fill(110, 108, 115, 139, clef);
        fill(142, 108, 147, 140, clef);
        fill(110, 107, 147, 111, clef);
        fill(110, 140, 147, 144, clef);
        fill(134, 145, 139, 163, clef);
        fill(116, 153, 123, 162, clef);
        fill(120, 159, 138, 164, clef);
    }

    private boolean recognizes() {
        return CompactTrebleClef.matchesFragmentedReturn(
                labels, gray, W, H, 150, 107, 187, 164, 47, 181, 144, 18);
    }

    @Test public void completeCountersSurviveASeparateTallStem() {
        render(true, true);
        assertTrue(recognizes());
    }

    @Test public void fusedStemCannotSupplyTheMissingCrown() {
        render(false, true);
        assertFalse(recognizes());
    }

    @Test public void theFusedStemFallbackRequiresAnExcludedShaft() {
        render(true, false);
        assertFalse(recognizes());
    }
}
