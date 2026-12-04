// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;

/** Full-tile geometry shared by stock and cropped segmentation. */
final class SegmentationTileGeometry {
    static final int WINDOW = 320;
    // Preserve the tuned overlap. It determines which tile owns the pixels at each seam.
    private static final int STEP = 192;

    private SegmentationTileGeometry() {}

    static List<Integer> tileStarts(int size) {
        var starts = new ArrayList<Integer>();
        int finalStart = Math.max(size, WINDOW) - WINDOW;
        for (int start = 0; start < finalStart; start += STEP) starts.add(start);
        starts.add(finalStart);
        return starts;
    }

    // Identical geometry for every tile; retain unsigned weights when read.
    static byte[] edgeScores() {
        byte[] weights = new byte[WINDOW * WINDOW];
        for (int y = 0; y < WINDOW; y++)
            for (int x = 0; x < WINDOW; x++)
                weights[y * WINDOW + x] =
                        (byte)
                                (Math.min(Math.min(x, WINDOW - 1 - x), Math.min(y, WINDOW - 1 - y))
                                        + 1);
        return weights;
    }
}
