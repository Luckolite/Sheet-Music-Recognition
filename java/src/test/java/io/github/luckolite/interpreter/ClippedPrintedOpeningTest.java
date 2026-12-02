// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

public final class ClippedPrintedOpeningTest {
    private static final int W = 560, H = 280, TOP = 108, GAP = 16;
    private static final List<MeasureRegion> CLIPPED =
            List.of(new MeasureRegion(240f / W, 505f / W, 75f / H, 206f / H, 2));

    private static byte[] raster(boolean repeat, boolean interveningRule) {
        byte[] gray = new byte[W * H];
        Arrays.fill(gray, (byte) 255);
        for (int x = 30; x < 510; x++) {
            int shift = Math.round((x - 144) * .026f);
            for (int y = TOP + shift; y <= TOP + shift + GAP * 4; y += GAP) {
                gray[y * W + x] = 0;
                gray[(y + 1) * W + x] = 0;
            }
        }
        if (repeat) {
            rectangle(gray, 134, TOP, 7, GAP * 4 + 1, (byte) 0);
            rectangle(gray, 144, TOP, 2, GAP * 4 + 1, (byte) 0);
            for (int y : new int[]{TOP + 24, TOP + 40})
                for (int dy = -3; dy <= 3; dy++)
                    for (int dx = -3; dx <= 3; dx++)
                        if (dx * dx + dy * dy <= 9) gray[(y + dy) * W + 157 + dx] = 0;
        }
        rectangle(gray, 176, 145, 10, 7, (byte) 0);
        rectangle(gray, 205, 128, 10, 7, (byte) 0);
        if (interveningRule)
            rectangle(gray, 227, TOP, 2, GAP * 4 + 1, (byte) 0);
        return gray;
    }

    private static byte[] labels(boolean bothHeads) {
        byte[] labels = new byte[W * H];
        rectangle(labels, 176, 145, 10, 7, OmrMeasurePostProcessor.NOTEHEAD);
        if (bothHeads) rectangle(labels, 205, 128, 10, 7, OmrMeasurePostProcessor.NOTEHEAD);
        return labels;
    }

    private static void rectangle(byte[] image, int x, int y, int width, int height, byte ink) {
        for (int dy = 0; dy < height; dy++)
            Arrays.fill(image, (y + dy) * W + x, (y + dy) * W + x + width, ink);
    }

    @Test
    public void restoresOnlyThePlayableOpeningAndRetainsCadence() {
        byte[] original = raster(true, false);
        var restored = PrintedRepeatGlyphs.restoreClippedOpening(
                CLIPPED, labels(true), original.clone(), original, W, H);
        assertEquals(List.of(new MeasureRegion(156f / W, 505f / W, 75f / H, 206f / H, 2)), restored);
    }

    @Test
    public void requiresBothRastersTwoHeadsAndNoInterveningRule() {
        byte[] original = raster(true, false);
        assertSame(CLIPPED, PrintedRepeatGlyphs.restoreClippedOpening(
                CLIPPED, labels(true), raster(false, false), original, W, H));
        assertSame(CLIPPED, PrintedRepeatGlyphs.restoreClippedOpening(
                CLIPPED, labels(false), original.clone(), original, W, H));
        assertSame(CLIPPED, PrintedRepeatGlyphs.restoreClippedOpening(
                CLIPPED, labels(true), original.clone(), raster(true, true), W, H));
    }
}
