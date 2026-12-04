// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Reads the printed strokes at the terminal end of an octave line. */
final class OctaveDashInk {
    private OctaveDashInk() {}

    static boolean thinDashBridge(
            byte[] gray, int width, int height, int left, int right, int y, float gap) {
        int flank = Math.max(3, Math.round(gap * .33f));
        if (y < flank || y + flank >= height) return false;
        int thick = 0;
        for (int x = left; x < right; x++)
            if ((gray[(y - flank) * width + x] & 255) < 165
                    || (gray[(y + flank) * width + x] & 255) < 165) thick++;
        return thick <= Math.max(2, (right - left) * .32f);
    }

    static boolean terminalHook(
            byte[] gray, int width, int height, int left, int right, int y, float gap) {
        if (right - left + 1 < gap * .3f) return false;
        boolean hook = false;
        for (int x = left; x <= right; x++) {
            int a = y, b = y;
            while (a > 0 && (gray[(a - 1) * width + x] & 255) < 165) a--;
            while (b + 1 < height && (gray[(b + 1) * width + x] & 255) < 165) b++;
            if (b - a + 1 > Math.max(3, gap * .35f)) {
                if (x < right - Math.max(2, gap * .2f) || b - a + 1 > gap * 1.3f) return false;
                hook = true;
            }
        }
        return hook;
    }

    /** The terminal vertical stroke points toward its staff: upward for 8vb, downward for 8va. */
    static int hookDirection(
            byte[] gray,
            int width,
            int height,
            float dashRight,
            float top,
            float bottom,
            float gap) {
        int end = Math.round(dashRight - gap * .55f), direction = 0;
        int y1 = Math.max(0, Math.round(top - gap * .15f)),
                y2 = Math.min(height - 1, Math.round(bottom + gap * .4f));
        for (int x = Math.max(3, end - 1); x <= Math.min(width - 1, end + 1); x++)
            for (int y = y1; y <= y2; y++) {
                if ((gray[y * width + x] & 255) >= 165
                        || (gray[y * width + x - 2] & 255) >= 165
                        || (gray[y * width + x - 3] & 255) >= 165) continue;
                int a = y, b = y;
                while (a > 0 && (gray[(a - 1) * width + x] & 255) < 165) a--;
                while (b + 1 < height && (gray[(b + 1) * width + x] & 255) < 165) b++;
                int up = y - a, down = b - y;
                if (b - a + 1 > gap * 1.3f) continue;
                int candidate =
                        up >= Math.max(3, gap * .35f) && up > down * 2 + 1
                                ? -1
                                : down >= Math.max(3, gap * .35f) && down > up * 2 + 1 ? 1 : 0;
                if (candidate == 0) continue;
                if (direction != 0 && candidate != direction) return 0;
                direction = candidate;
            }
        if (OctaveMarkInkPolicy.READ_DISPLACED_DOWNWARD_HOOK) {
            if (dashRight < 0) return direction;
            if (direction <= 0 && displacedDownwardDottedHook(gray, width, height, end, y1, y2, gap))
                return 1;
            if (direction != 0) return direction;
        } else if (direction != 0 || dashRight < 0) return direction;
        int dotted = dottedHookDirection(gray, width, height, end, y1, y2, gap);
        if (dotted != 0) return dotted;
        return joinedDashHookDirection(gray, width, height, end, y1, y2, gap);
    }

    static int joinedDashHookDirection(
            byte[] gray, int width, int height, int end, int top, int bottom, float gap) {
        int direction = 0;
        int radius = Math.max(1, Math.round(gap * .36f));
        for (int x = Math.max(2, end - radius); x <= Math.min(width - 1, end + radius); x++) {
            for (int y = top; y <= bottom; y++) {
                if (!endsHorizontalDashes(gray, width, x, y, gap)) continue;
                for (int step = -1; step <= 1; step += 2) {
                    if (!hasJoinedDashHook(gray, width, height, x, y, step, gap)) continue;
                    if (direction != 0 && direction != step) return 0;
                    direction = step;
                }
            }
        }
        return direction;
    }

    static boolean hasJoinedDashHook(
            byte[] gray, int width, int height, int x, int y, int step, float gap) {
        return hasJoinedDashHook(gray, width, height, x, y, step, gap, .45f);
    }

    static boolean hasJoinedDashHook(
            byte[] gray, int width, int height, int x, int y, int step, float gap, float firstRun) {
        if (x < 0 || x >= width) return false;
        int maxRun = Math.max(3, Math.round(gap * .45f));
        int minInk = Math.max(2, Math.round(gap * .1f));
        int limit = y + step * Math.round(gap * 2.25f);
        if (limit < 0 || limit >= height) return false;
        int row = y;
        while (row != limit && (gray[row * width + x] & 255) < 165) row += step;
        if (Math.abs(row - y) > Math.max(3, Math.round(gap * firstRun))) return false;
        // Require separated vertical ink after the horizontal chain's last dash.
        for (int dash = 0; dash < 2; dash++) {
            int start = row;
            while (row != limit && (gray[row * width + x] & 255) >= 165) row += step;
            int space = Math.abs(row - start);
            if (space < 2 || space > maxRun || row == limit) return false;
            start = row;
            while (row != limit && (gray[row * width + x] & 255) < 165) row += step;
            int ink = Math.abs(row - start);
            if (ink < minInk || ink > maxRun * 2 + 1 || row == limit) return false;
        }
        return true;
    }

    static int dottedHookDirection(
            byte[] gray, int width, int height, int end, int top, int bottom, float gap) {
        int direction = 0;
        int radius = Math.max(1, Math.round(gap * .2f));
        for (int x = Math.max(2, end - radius); x <= Math.min(width - 1, end + radius); x++) {
            for (int y = top; y <= bottom; y++) {
                if (!endsHorizontalDashes(gray, width, x, y, gap)) continue;
                for (int step = -1; step <= 1; step += 2) {
                    if (!hasDottedHook(gray, width, height, x, y, step, gap)) continue;
                    if (direction != 0 && direction != step) return 0;
                    direction = step;
                }
            }
        }
        return direction;
    }

    static boolean endsHorizontalDashes(byte[] gray, int width, int x, int y, float gap) {
        int row = y * width;
        int left = Math.max(1, x - Math.round(gap * 1.2f));
        int column = x;
        while (column >= left && (gray[row + column] & 255) < 165) column--;
        if (x - column < 2 || column < left) return false;
        while (column >= left && (gray[row + column] & 255) >= 165) column--;
        return column >= left && (gray[row + column - 1] & 255) < 165;
    }

    static boolean hasDottedHook(
            byte[] gray, int width, int height, int x, int y, int step, float gap) {
        if (!OctaveMarkInkPolicy.SCAN_THREE_DOTS_DIRECTLY)
            return hasDottedHook(gray, width, height, x, y, step, gap, 3);
        int maxRun = Math.max(3, Math.round(gap * .45f));
        int minInk = Math.max(2, Math.round(gap * .1f));
        int limit = y + step * Math.round(gap * 2.25f);
        if (limit < 0 || limit >= height) return false;
        int row = y;
        while (row != limit && (gray[row * width + x] & 255) < 165) row += step;
        if (Math.abs(row - y) > maxRun) return false;
        // Three compact, separated dashes must continue from the horizontal chain's last dash.
        for (int dash = 0; dash < 3; dash++) {
            int start = row;
            while (row != limit && (gray[row * width + x] & 255) >= 165) row += step;
            int space = Math.abs(row - start);
            if (space < 2 || space > maxRun || row == limit) return false;
            start = row;
            while (row != limit && (gray[row * width + x] & 255) < 165) row += step;
            int ink = Math.abs(row - start);
            if (ink < minInk || ink > maxRun || row == limit) return false;
        }
        return true;
    }

    static boolean hasDottedHook(
            byte[] gray, int width, int height, int x, int y, int step, float gap, int count) {
        return hasDottedHook(gray, width, height, x, y, step, gap, count, .45f);
    }

    static boolean hasDottedHook(
            byte[] gray, int width, int height, int x, int y, int step, float gap,
            int count, float inkFraction) {
        return hasDottedHook(gray, width, height, x, y, step, gap, count, inkFraction, 2.25f, 2);
    }

    static boolean hasDottedHook(
            byte[] gray, int width, int height, int x, int y, int step, float gap,
            int count, float inkFraction, float reach, int minimumSpace) {
        int maxRun = Math.max(3, Math.round(gap * .45f));
        int minInk = Math.max(2, Math.round(gap * .1f));
        int maxInk = Math.max(maxRun, Math.round(gap * inkFraction));
        int limit = y + step * Math.round(gap * reach);
        if (limit < 0 || limit >= height) return false;
        int row = y;
        while (row != limit && (gray[row * width + x] & 255) < 165) row += step;
        if (Math.abs(row - y) > maxRun) return false;
        // Separated vertical dots must continue from the last horizontal dot.
        for (int dash = 0; dash < count; dash++) {
            int start = row;
            while (row != limit && (gray[row * width + x] & 255) >= 165) row += step;
            int space = Math.abs(row - start);
            if (space < minimumSpace || space > maxRun || row == limit) return false;
            start = row;
            while (row != limit && (gray[row * width + x] & 255) < 165) row += step;
            int ink = Math.abs(row - start);
            if (ink < minInk || ink > maxInk || row == limit) return false;
        }
        return true;
    }

    /** A dotted octave line can turn just to the right of the last horizontal dash. */
    private static boolean displacedDownwardDottedHook(
            byte[] gray, int width, int height, int end, int top, int bottom, float gap) {
        int limit = end + Math.round(gap * .48f);
        if (end < 4 || limit + 1 >= width || gap < 10 || gap > 32) return false;
        for (int y = top; y <= bottom; y++) {
            if (!endsHorizontalDashes(gray, width, end, y, gap)
                    || (gray[y * width + end + 1] & 255) < 165) continue;
            for (int x = end + 2; x < limit; x++) {
                if ((gray[y * width + x] & 255) < 165 || (gray[y * width + x + 1] & 255) < 165)
                    continue;
                if (hasDottedHook(gray, width, height, x, y, 1, gap)
                        && hasDottedHook(gray, width, height, x + 1, y, 1, gap)
                        && !hasDottedHook(gray, width, height, x, y, -1, gap)) return true;
            }
        }
        return false;
    }
}
