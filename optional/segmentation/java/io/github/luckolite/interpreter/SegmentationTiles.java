// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Applies the stock overlap rule to standalone model predictions. */
final class SegmentationTiles {
    private static final int WINDOW = SegmentationTileGeometry.WINDOW;
    private static final byte[] EDGE_SCORES = SegmentationTileGeometry.edgeScores();

    private SegmentationTiles() {}

    /** Farthest tile edge wins, including equal weights in the caller's tile order. */
    static void stitch(long[] output, byte[] labels, byte[] confidence,
            int width, int height, int left, int top) {
        int copyWidth = Math.min(WINDOW, width - left);
        int copyHeight = Math.min(WINDOW, height - top);
        for (int y = 0; y < copyHeight; y++)
            for (int x = 0; x < copyWidth; x++) {
                int destination = (top + y) * width + left + x;
                // Prefer the prediction farthest from a tile edge. This preserves the overlap's
                // reliable center without numerically averaging unrelated class IDs.
                int score = EDGE_SCORES[y * WINDOW + x] & 255;
                if (score >= (confidence[destination] & 0xff)) {
                    labels[destination] = (byte) output[y * WINDOW + x];
                    confidence[destination] = (byte) score;
                }
            }
    }

    /** Only predictions selected by the overlap rule need a label check. */
    static boolean validWinningClasses(
            long[] prediction, byte[] confidence, int width, int height, int left, int top) {
        int rows = Math.min(WINDOW, height - top), columns = Math.min(WINDOW, width - left);
        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < columns; x++) {
                int local = y * WINDOW + x, destination = (top + y) * width + left + x;
                long value = prediction[local];
                if ((value < 0 || value > 5)
                        && (EDGE_SCORES[local] & 255) >= (confidence[destination] & 255)) return false;
            }
        }
        return true;
    }
}
