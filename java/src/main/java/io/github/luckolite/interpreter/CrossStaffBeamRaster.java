// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Finds supported shaft endpoints before tracing the connecting beam. */
final class CrossStaffBeamRaster {
    private CrossStaffBeamRaster() {}

    static final boolean INDEX_SHAFT_ENDPOINTS = true;

    static boolean connectedStems(
            byte[] gray, int width, int height, int stem1, float y1, int stem2, float y2,
            int top, int bottom, float gap) {
        int total = stem2 - stem1 - 5;
        if (top > bottom || total <= 0) return false;
        int verticalTolerance = (int) (gap * 1.8);
        boolean[] firstStem = shaftEnds(gray, width, height, stem1, y1, top, bottom, gap);
        boolean[] secondStem = null;
        for (int a = top; a <= bottom; a++) {
            if (!firstStem[a - top]) continue;
            if (secondStem == null)
                secondStem = shaftEnds(gray, width, height, stem2, y2, top, bottom, gap);
            for (int b = Math.max(top, a - verticalTolerance);
                    b <= Math.min(bottom, a + verticalTolerance);
                    b++) {
                if (!secondStem[b - top]) continue;
                if (hasBeamInk(gray, width, height, stem1, a, stem2, b, total)
                        && BeamInkConnectivity.connected(
                                gray, width, height, stem1, a, stem2, b, gap)) return true;
            }
        }
        return false;
    }

    private static boolean hasBeamInk(
            byte[] gray, int width, int height, int stem1, int a, int stem2, int b, int total) {
        double minimumHits = total * .93, minimumThick = total * .45;
        int hits = 0, thick = 0;
        for (int x = stem1 + 3; x < stem2 - 2; x++) {
            int y = Math.round(a + (b - a) * (x - stem1) / (float) (stem2 - stem1));
            if (dark(gray, width, height, x, y, 1)) hits++;
            if (dark(gray, width, height, x, y - 1, 0)
                    && dark(gray, width, height, x, y + 1, 0)) thick++;
            if (hits >= minimumHits && thick >= minimumThick) return true;
            int remaining = stem2 - 3 - x;
            if (hits + remaining < minimumHits || thick + remaining < minimumThick) return false;
        }
        return false;
    }

    private static boolean[] shaftEnds(
            byte[] gray, int w, int h, int x, float headY, int top, int bottom, float gap) {
        boolean[] ends = new boolean[bottom - top + 1];
        int blankLimit = Math.max(1, Math.round(gap * .16f));
        double minimumLength = gap * 1.4;
        int left = Math.max(0, x - 2), right = Math.min(w - 1, x + 2);
        if (left > right) return ends;

        // Every possible endpoint in one direction shares the same shaft prefix.
        for (int direction = -1; direction <= 1; direction += 2) {
            int start = Math.round(headY + direction * gap * .6f);
            int limit = direction < 0 ? top : bottom;
            if ((limit > headY) != (direction > 0)) continue;
            int hits = 0, blanks = 0, length = 0;
            for (int y = start; direction < 0 ? y >= limit : y <= limit; y += direction) {
                if (y >= top && y <= bottom && (y > headY) == (direction > 0))
                    ends[y - top] = length >= minimumLength && hits >= length * .92;
                if (y == limit) break;
                length++;
                if (darkRow(gray, w, h, left, right, y)) {
                    hits++;
                    blanks = 0;
                } else if (++blanks > blankLimit) break;
            }
        }
        return ends;
    }

    private static boolean dark(byte[] gray, int w, int h, int x, int y, int radius) {
        return darkRow(gray, w, h, Math.max(0, x - radius), Math.min(w - 1, x + radius), y);
    }

    private static boolean darkRow(byte[] gray, int w, int h, int left, int right, int y) {
        if (y < 0 || y >= h) return false;
        int row = y * w;
        for (int k = left; k <= right; k++)
            if ((gray[row + k] & 255) < 150) return true;
        return false;
    }
}
