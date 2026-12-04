// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Checks a detached flag against its shaft, ignoring ink shared by long staff rules. */
final class BracketShafts {
    private BracketShafts() {}

    enum Shape { UNKNOWN, BARE, FLAGGED }

    static Shape read(byte[] gray, int width, int height, float x, float y, float gap, int stem) {
        if (gap < 8 || gap > 28 || Math.abs(stem) != 1) return Shape.UNKNOWN;
        int low = Math.round(x + Math.min(stem * .77f, stem * .31f) * gap);
        int high = Math.round(x + Math.max(stem * .77f, stem * .31f) * gap);
        int bestStem = -1, longest = 0;
        for (int c = low; c <= high; c++) {
            if (c < 1 || c + Math.ceil(gap * 1.6f) >= width) continue;
            int blanks = 0, ink = 0, end = 0;
            int start = Math.round(gap * .63f);
            for (int d = start; d <= gap * 4.25f; d++) {
                int row = Math.round(y) - stem * d;
                if (row < 1 || row + 1 >= height) break;
                if ((gray[row * width + c] & 255) < 165) {
                    ink++; end = d; blanks = 0;
                } else if (++blanks > Math.round(gap * .16f)) break;
            }
            if (end > longest && ink >= (end - start + 1) * .85f) {
                longest = end;
                bestStem = c;
            }
        }
        if (bestStem < 0 || longest < gap * 2.42f || longest > gap * 4.14f) return Shape.UNKNOWN;
        int rows = 0, strong = 0;
        for (int d = Math.round(gap * 1.05f); d <= longest + Math.round(gap * .13f); d++) {
            int row = Math.round(y) - stem * d;
            if (row < 0 || row >= height) return Shape.UNKNOWN;
            if (FlagRootStaffRule.matches(gray, width, height, row, bestStem, gap, 155)) continue;
            int lateral = 0;
            for (int col = bestStem + Math.round(gap * .43f); col <= bestStem + gap * 1.42f; col++)
                if ((gray[row * width + col] & 255) < 155) lateral++;
            if (lateral >= Math.round(gap * .22f)) rows++;
            if (lateral >= Math.round(gap * .37f)) strong++;
        }
        if (rows <= 1) return Shape.BARE;
        return rows >= gap * .33f && strong >= Math.round(gap * .17f) ? Shape.FLAGGED : Shape.UNKNOWN;
    }
}
