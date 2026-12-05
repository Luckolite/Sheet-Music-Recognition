// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Uses a local vertically reflected window to read a slashed downstem flag. */
final class ShortDownstemGrace {
    private ShortDownstemGrace() {}

    static boolean proves(byte[] gray, int width, int height, float x, float y, float gap) {
        if (gap < 8 || gap > 30) return false;
        var reflected = reflect(gray, width, height, x, y, gap);
        if (reflected == null) return false;
        int proved = 0;
        for (int stem = Math.round(x - gap * .63f); stem <= Math.round(x - gap * .26f); stem++) {
            if (!shortStroke(gray, width, height, stem, y, gap, 1)) continue;
            if (reflected.count(x, y, stem, gap) >= 1)
                proved++;
        }
        return proved >= 2;
    }

    /** Agree on the same neighboring shaft columns before changing the flag count. */
    static boolean singleFlag(byte[] source, byte[] normalized, int width, int height,
            float x, float y, float gap, int direction) {
        if (gap < 8 || gap > 30 || direction != 1 && direction != -1) return false;
        var original = direction > 0 ? reflect(source, width, height, x, y, gap) : null;
        var prepared = direction > 0 ? reflect(normalized, width, height, x, y, gap) : null;
        if (direction > 0 && (original == null || prepared == null)) return false;
        int left = direction > 0 ? Math.round(x - gap * .63f) : (int) Math.floor(x + gap * .24f);
        int right = Math.round(x + gap * (direction > 0 ? -.26f : .75f));
        int single = 0, multiple = 0;
        boolean agrees = false;
        for (int stem = left; stem <= right; stem++) {
            int a = 0, b = 0;
            if (shortStroke(source, width, height, stem, y, gap, direction)
                    && shortStroke(normalized, width, height, stem, y, gap, direction)) {
                a = original == null ? upFlag(source, width, height, x, y, stem, gap)
                        : original.count(x, y, stem, gap);
                b = prepared == null ? upFlag(normalized, width, height, x, y, stem, gap)
                        : prepared.count(x, y, stem, gap);
            }
            single = a == 1 && b == 1 ? single + 1 : 0;
            multiple = a > 1 || b > 1 ? multiple + 1 : 0;
            if (multiple >= 2) return false;
            agrees |= single >= 2;
        }
        return agrees;
    }

    private record ReflectedFlagWindow(byte[] gray, int width, int height, int left, int bottom) {
        int count(float x, float y, int stem, float gap) {
            return SlashedGraceFlagInk.count(gray, width, height, x - left, bottom - y, stem - left, gap);
        }
    }

    private static ReflectedFlagWindow reflect(byte[] gray, int width, int height, float x, float y, float gap) {
        int left = Math.max(0, Math.round(x - 3.6f * gap));
        int right = Math.min(width - 1, Math.round(x + 3.3f * gap));
        int top = Math.max(0, Math.round(y - gap));
        int bottom = Math.min(height - 1, Math.round(y + 3.8f * gap));
        int w = right - left + 1, h = bottom - top + 1;
        if (w < 4 * gap || h < 3.5f * gap) return null;
        byte[] reflected = new byte[w * h];
        for (int row = top; row <= bottom; row++)
            System.arraycopy(gray, row * width + left, reflected, (bottom - row) * w, w);
        return new ReflectedFlagWindow(reflected, w, h, left, bottom);
    }

    static boolean provesUpstem(byte[] gray, int width, int height, float x, float y, float gap) {
        if (gap < 8 || gap > 30) return false;
        for (int stem = (int) Math.floor(x + gap * .24f); stem <= Math.round(x + gap * .75f); stem++) {
            if (shortStroke(gray, width, height, stem, y, gap, -1)
                    && upFlag(gray, width, height, x, y, stem, gap) == 1)
                return true;
        }
        return false;
    }

    private static int upFlag(byte[] gray, int width, int height, float x, float y, int stem, float gap) {
        int physical = SlashedGraceFlagInk.count(gray, width, height, x, y, stem, gap);
        if (physical != 0) return physical;
        // The adjacent inner edge can expose the returning flag when antialiasing moves
        // its first independent column. The caller already proved this printed shaft.
        return SlashedGraceFlagInk.count(gray, width, height, x, y, stem - 1, gap) == 1 ? 1 : 0;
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
