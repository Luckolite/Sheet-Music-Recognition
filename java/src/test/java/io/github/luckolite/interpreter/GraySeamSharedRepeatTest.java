// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class GraySeamSharedRepeatTest {
    private static final int W = 640, H = 200, TOP = 60, GAP = 16;

    private static byte[] raster(int seamGray, boolean rightDots) {
        var gray = new byte[W * H];
        Arrays.fill(gray, (byte) 255);
        for (int y = TOP; y <= TOP + 4 * GAP; y++) {
            Arrays.fill(gray, y * W + 287, y * W + 297, (byte) 0);
            Arrays.fill(gray, y * W + 297, y * W + 302, (byte) seamGray);
            Arrays.fill(gray, y * W + 302, y * W + 312, (byte) 0);
        }
        for (int line = 0; line < 5; line++) {
            int row = (TOP + line * GAP) * W;
            Arrays.fill(gray, row + 20, row + W - 20, (byte) 0);
        }
        for (int y : new int[]{84, 100}) {
            dot(gray, 278, y);
            if (rightDots) dot(gray, 322, y);
        }
        return gray;
    }

    private static void dot(byte[] gray, int cx, int cy) {
        for (int y = cy - 3; y <= cy + 3; y++)
            for (int x = cx - 3; x <= cx + 3; x++)
                if ((x - cx) * (x - cx) + (y - cy) * (y - cy) <= 10) gray[y * W + x] = 0;
    }

    private static List<Float> centers(byte[] gray) {
        return PrintedRepeatGlyphs.sharedRepeatCenters(gray, W, H, TOP, TOP + 4 * GAP, GAP);
    }

    @Test public void fourDotsAndADistinctGraySeamStillOwnTheRepeat() {
        assertEquals(List.of(299f), centers(raster(110, true)));
    }

    @Test public void theExistingClearSeamStillOwnsTheSameBoundary() {
        assertEquals(List.of(299f), centers(raster(255, true)));
    }

    @Test public void twoDotsAndASolidBlackBandCannotUseTheFallback() {
        assertEquals(List.of(), centers(raster(110, false)));
        assertEquals(List.of(), centers(raster(0, true)));
    }
}
