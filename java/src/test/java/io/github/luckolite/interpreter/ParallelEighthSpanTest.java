// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class ParallelEighthSpanTest {
    private static final int W = 180, H = 220, X = 84, Y = 101;
    private static final float GAP = 18;
    private static final MeasureRegion BAR = new MeasureRegion(0, 1, .1f, .9f);
    private static final ScoreNoteEvent HALF =
            new ScoreNoteEvent(0, X / (float) W, 8, 1, 2, Y / (float) H,
                    false, 0, 0, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 2).withStemDirection(-1);

    private static byte[] head(boolean filled, boolean clipped) {
        var gray = new byte[W * H];
        Arrays.fill(gray, (byte) 255);
        for (int y = Y - 18; y <= Y + 18; y++)
            for (int x = X - 18; x <= X + 18; x++) {
                float dx = (x - X) / GAP, dy = (y - Y) / GAP;
                float u = (dx - .52f * dy) / 1.364f, v = dy + .70f * u;
                double r = Math.pow(u / .55f, 2) + Math.pow(v / .26f, 2);
                if ((!clipped || v < 0) && r <= 1.12 && (filled || r >= .48)) gray[y * W + x] = 0;
            }
        return gray;
    }

    @Test public void corroboratesBothPrintedRimsOfTheHeldHalf() {
        byte[] gray = head(false, false);
        assertTrue(WrittenTwoBeatSpans.pairedOpenHalf(HALF, BAR, gray, gray.clone(), W, H, GAP));
    }

    @Test public void declinesAWhiteCenterWithoutBothDarkRims() {
        byte[] clipped = head(false, true);
        assertFalse(WrittenTwoBeatSpans.pairedOpenHalf(HALF, BAR, clipped, clipped, W, H, GAP));
    }

    @Test public void requiresTheHeldHeadOnTheOriginalRasterToo() {
        assertFalse(WrittenTwoBeatSpans.pairedOpenHalf(HALF, BAR, head(false, false), head(true, false), W, H, GAP));
    }
}
