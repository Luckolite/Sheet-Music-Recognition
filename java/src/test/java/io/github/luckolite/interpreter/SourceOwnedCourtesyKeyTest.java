// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class SourceOwnedCourtesyKeyTest {
    @Test public void ignoresOnlyTheHeadMaskOnPaperAndKeepsAFaintPrintedHead() {
        int width = 260, height = 200, top = 64;
        float gap = 16;
        byte[] labels = new byte[width * height], gray = new byte[labels.length];
        Arrays.fill(gray, (byte) 255);
        for (int y = top; y <= top + 4 * gap; y += (int) gap)
            draw(labels, gray, width, 30, 202, y, y, OmrMeasurePostProcessor.STAFF, 0);
        for (int x : new int[] {100, 106})
            draw(labels, gray, width, x, x + 1, top, 128, OmrMeasurePostProcessor.STEM_OR_REST, 0);
        for (int x : new int[] {123, 143, 165})
            draw(labels, gray, width, x, x + 4, 74, 114, OmrMeasurePostProcessor.CLEF_OR_KEY, 0);
        assertTrue(CourtesyKeyTailInk.matches(labels, gray, width, height, 112, 201, top, gap));

        draw(labels, gray, width, 180, 185, 72, 76, OmrMeasurePostProcessor.NOTEHEAD, 255);
        assertFalse(CourtesyKeyTailInk.matches(labels, gray, width, height, 112, 201, top, gap));
        assertTrue(CourtesyKeyTailInk.matchesSourceOwned(labels, gray, width, height, 112, 201, top, gap));

        draw(labels, gray, width, 180, 185, 72, 76, OmrMeasurePostProcessor.NOTEHEAD, 220);
        assertFalse(CourtesyKeyTailInk.matchesSourceOwned(labels, gray, width, height, 112, 201, top, gap));
    }

    private static void draw(byte[] labels, byte[] gray, int width,
            int left, int right, int top, int bottom, byte type, int tone) {
        for (int y = top; y <= bottom; y++)
            for (int x = left; x <= right; x++) {
                labels[y * width + x] = type;
                gray[y * width + x] = (byte) tone;
            }
    }
}
