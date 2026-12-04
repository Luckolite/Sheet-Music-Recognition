// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Uses a local vertically reflected window to read a slashed downstem flag. */
final class ShortDownstemGrace {
    private ShortDownstemGrace() {}

    static boolean proves(byte[] gray, int width, int height, float x, float y, float gap) {
        if (gap < 8 || gap > 30) return false;
        int left = Math.max(0, Math.round(x - 3.6f * gap));
        int right = Math.min(width - 1, Math.round(x + 3.3f * gap));
        int top = Math.max(0, Math.round(y - gap));
        int bottom = Math.min(height - 1, Math.round(y + 3.8f * gap));
        int w = right - left + 1, h = bottom - top + 1;
        if (w < 4 * gap || h < 3.5f * gap) return false;
        byte[] reflected = new byte[w * h];
        for (int row = top; row <= bottom; row++)
            System.arraycopy(gray, row * width + left, reflected, (bottom - row) * w, w);
        int proved = 0;
        for (int stem = Math.round(x - gap * .63f); stem <= Math.round(x - gap * .26f); stem++) {
            if (!shortStroke(gray, width, height, stem, y, gap, 1)) continue;
            if (SlashedGraceFlagInk.count(reflected, w, h, x - left, bottom - y, stem - left, gap) >= 1)
                proved++;
        }
        return proved >= 2;
    }

    static boolean provesUpstem(byte[] gray, int width, int height, float x, float y, float gap) {
        if (gap < 8 || gap > 30) return false;
        for (int stem = Math.round(x + gap * .24f); stem <= Math.round(x + gap * .75f); stem++) {
            if (shortStroke(gray, width, height, stem, y, gap, -1)
                    && SlashedGraceFlagInk.count(gray, width, height, x, y, stem, gap) == 1)
                return true;
        }
        return false;
    }

    private static boolean shortStroke(byte[] gray, int w, int h, int x, float y, float gap, int direction) {
        int origin = Math.round(y);
        int last = (int) (gap * 3.2f);
        int far = origin + direction * last;
        if (x < 2 || x + 2 >= w || Math.min(origin, far) < 1 || Math.max(origin, far) + 1 >= h)
            return false;
        int ink = 0, furthest = 0;
        for (int d = Math.round(gap * .47f); d <= last; d++) {
            int row = origin + direction * d;
            if ((gray[row * w + x] & 255) >= 160
                    || (gray[row * w + x - 1] & 255) >= 175
                            && (gray[row * w + x + 1] & 255) >= 175) continue;
            // A lone staff line does not lengthen the shaft.
            if ((gray[(row - 1) * w + x] & 255) >= 170
                    || (gray[(row + 1) * w + x] & 255) >= 170) continue;
            if (Math.abs(row - y) > gap * 2.2f
                    && FlagRootStaffRule.matches(gray, w, h, row, x, gap, 150)) continue;
            ink++;
            furthest = d;
        }
        return ink >= gap * .70f && furthest >= gap * 1.36f && furthest <= gap * 2.23f;
    }
}
