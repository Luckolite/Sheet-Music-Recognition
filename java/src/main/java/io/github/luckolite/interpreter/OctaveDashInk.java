// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;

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

    private static final class DashSkewOffsets {
        private static final int[] VALUES = {-1, 1};
    }

    static float dashEnd(
            byte[] gray, int width, int height, float start, float top, float bottom, float gap) {
        return dashEnd(gray, width, height, start, top, bottom, gap, 3);
    }

    static float dashEnd(
            byte[] gray,
            int width,
            int height,
            float start,
            float top,
            float bottom,
            float gap,
            int minimum) {
        return dashEnd(gray, width, height, start, top, bottom, gap, minimum, null);
    }

    static float dashEnd(
            byte[] gray,
            int width,
            int height,
            float start,
            float top,
            float bottom,
            float gap,
            int minimum,
            java.util.BitSet acceptedInk) {
        if (gray == null || gray.length != width * height) return -1;
        int left = Math.max(0, Math.round(start - gap * .35f));
        int y1 = Math.max(0, Math.round(top - gap * .15f)),
                y2 = Math.min(height - 1, Math.round(bottom + gap * .4f));
        float bestWithLongHook;
        int best;
        if (OctaveMarkInkPolicy.RETAIN_LONG_DASH_END_HOOK) bestWithLongHook = -1;
        else best = -1;
        for (int y = y1; y <= y2; y++) {
            var runs = acceptedInk == null ? null : new ArrayList<int[]>();
            int[] terminalDash = null;
            int first = -1,
                    last = -1,
                    count = 0,
                    shortDots = 0,
                    interruptions = 0,
                    x = left,
                    scanY = y;
            int bridges = 0;
            boolean skippedSuffix = false;
            boolean longEnd;
            if (OctaveMarkInkPolicy.RETAIN_LONG_DASH_END_HOOK) longEnd = false;
            while (x < width) {
                int blank = 0;
                while (x < width && (gray[scanY * width + x] & 255) >= 165) {
                    // Once a real dashed chain is established, follow a one-pixel
                    // scan skew between dashes instead of dropping the octave mid-line.
                    boolean found = false;
                    if (count >= 3)
                        for (int offset : DashSkewOffsets.VALUES) {
                            int yy = scanY + offset;
                            if (yy >= 0
                                    && yy < height
                                    && Math.abs(yy - y) <= gap
                                    && x + 1 < width
                                    && (gray[yy * width + x] & 255) < 165
                                    && (gray[yy * width + x + 1] & 255) < 165) {
                                scanY = yy;
                                found = true;
                                break;
                            }
                        }
                    if (found) break;
                    blank++;
                    x++;
                }
                if (blank > gap * (count == 0 ? 2 : 1.6f)) break;
                int a = x;
                while (x < width && (gray[scanY * width + x] & 255) < 165) x++;
                int length = x - a;
                if (length < 2) continue;
                if (length > gap * 1.65f) {
                    if (count < 24 || length > gap * 3 || bridges >= 6
                            || !OctaveDashInk.thinDashBridge(gray, width, height, a, x, scanY, gap)) break;
                    bridges++;
                    continue;
                }
                boolean tall = false;
                for (int cx = a; cx < x; cx++) {
                    int ya = scanY, yb = scanY;
                    while (ya > 0 && (gray[(ya - 1) * width + cx] & 255) < 165) ya--;
                    while (yb + 1 < height && (gray[(yb + 1) * width + cx] & 255) < 165) yb++;
                    if (yb - ya + 1 > Math.max(3, gap * .35f)) {
                        tall = true;
                        break;
                    }
                }
                if (tall) {
                    if (OctaveMarkInkPolicy.RETAIN_LONG_DASH_END_HOOK) {
                        boolean longHook = count >= 6 && a - last >= gap * .25f && a - last <= gap
                                && longDownwardTerminalHook(gray, width, height, a, x - 1, scanY, gap);
                        if (count >= 3
                                && (count < 24 || !OctaveDashInk.thinDashBridge(gray, width, height, a, x, scanY, gap)
                                        || OctaveDashInk.hookDirection(gray, width, height, x - 1 + gap * .55f,
                                                scanY, scanY, gap) != 0)
                                && (OctaveDashInk.terminalHook(gray, width, height, a, x - 1, scanY, gap)
                                        || longHook)) {
                            longEnd = longHook;
                            if (acceptedInk != null) terminalDash = new int[] {a, x - 1, scanY};
                            last = x - 1;
                            count++;
                            break;
                        }
                    } else {
                        if (count >= 3
                                && (count < 24 || !OctaveDashInk.thinDashBridge(gray, width, height, a, x, scanY, gap)
                                        || OctaveDashInk.hookDirection(gray, width, height, x - 1 + gap * .55f,
                                                scanY, scanY, gap) != 0)
                                && OctaveDashInk.terminalHook(gray, width, height, a, x - 1, scanY, gap)) {
                            if (acceptedInk != null) terminalDash = new int[] {a, x - 1, scanY};
                            last = x - 1;
                            count++;
                            break;
                        }
                    }
                    // A superscript suffix may precede the dash chain of a proved eight.
                    // This fallback still requires six dashes and the two-counter numeral.
                    if (count == 0 && a < start) continue;
                    if (count == 0 && a < start + gap * 2) {
                        skippedSuffix = true;
                        continue;
                    }
                    if (count >= 24 && length <= gap * 1.65f
                            && OctaveDashInk.joinedDashHookDirection(gray, width, height, x - 1,
                                    Math.max(0, scanY - 2), Math.min(height - 1, scanY + 2),
                                    gap) != 0) {
                        if (acceptedInk != null) terminalDash = new int[] {a, x - 1, scanY};
                        last = x - 1;
                        count++;
                        break;
                    }
                    if (count >= 24 && length >= gap * .32f && bridges < 6
                            && OctaveDashInk.thinDashBridge(gray, width, height, a, x, scanY, gap)) {
                        bridges++;
                        continue;
                    }
                    if (count > 0 && ++interruptions <= 1) continue;
                    break;
                }
                if (count >= 24 && OctaveDashInk.joinedDashHookDirection(gray, width, height, x - 1,
                        Math.max(0, scanY - 2), Math.min(height - 1, scanY + 2), gap) != 0) {
                    if (acceptedInk != null) terminalDash = new int[] {a, x - 1, scanY};
                    last = x - 1;
                    count++;
                    break;
                }
                if (runs != null) runs.add(new int[] {a, x - 1, scanY});
                if (length < gap * .18f) shortDots++;
                if (first < 0) first = a;
                last = x - 1;
                count++;
            }
            if (count >= Math.max(minimum, skippedSuffix ? 6 : shortDots > count / 2 ? 5 : 3)
                    && last - first >= gap * 3) {
                if (OctaveMarkInkPolicy.RETAIN_LONG_DASH_END_HOOK)
                    bestWithLongHook = Math.max(bestWithLongHook, last + (longEnd ? 0 : gap * .55f));
                else best = Math.max(best, last);
                // Retain only the horizontal portion of a dash joined to its terminal hook.
                if (terminalDash != null)
                    for (int yy = Math.max(0, terminalDash[2] - 1);
                            yy <= Math.min(height - 1, terminalDash[2] + 1); yy++)
                        for (int xx = terminalDash[0]; xx <= terminalDash[1]; xx++)
                            if ((gray[yy * width + xx] & 255) < 165)
                                acceptedInk.set(yy * width + xx);
                if (acceptedInk != null)
                    for (int[] run : runs)
                        for (int column = run[0]; column <= run[1]; column++) {
                            // A previously visited seed already owns its full vertical ink segment.
                            if (acceptedInk.get(run[2] * width + column)) continue;
                            int a = run[2], b = a;
                            while (a > 0 && (gray[(a - 1) * width + column] & 255) < 165) a--;
                            while (b + 1 < height && (gray[(b + 1) * width + column] & 255) < 165)
                                b++;
                            for (int yInk = a; yInk <= b; yInk++)
                                acceptedInk.set(yInk * width + column);
                        }
            }
        }
        if (OctaveMarkInkPolicy.RETAIN_LONG_DASH_END_HOOK) return bestWithLongHook;
        return best < 0 ? -1 : best + gap * .55f;
    }

    /** A long downward hook needs the final dash, a thin vertical axis, and a clear end. */
    private static boolean longDownwardTerminalHook(
            byte[] gray, int width, int height, int left, int right, int y, float gap) {
        if (right - left + 1 < gap * .4f || right - left + 1 > gap
                || right + gap * .7f >= width) return false;
        for (int x = right + 1; x <= right + Math.round(gap * .65f); x++)
            if ((gray[y * width + x] & 255) < 165) return false;
        int longColumns = 0;
        for (int x = left; x <= right; x++) {
            int top = y, bottom = y;
            while (top > 0 && (gray[(top - 1) * width + x] & 255) < 165) top--;
            while (bottom + 1 < height && (gray[(bottom + 1) * width + x] & 255) < 165) bottom++;
            int length = bottom - top + 1;
            if (length <= Math.max(3, gap * .35f)) continue;
            if (right - x > gap * .25f || y - top > gap * .2f
                    || length <= gap * 1.3f || length > gap * 1.75f) return false;
            longColumns++;
        }
        return longColumns >= 2 && longColumns <= gap * .3f;
    }

    static int hookedOctaveDashBesideHead(
            byte[] gray, int width, int height, float right, float headX, float headY, float gap) {
        int reach = Math.round(gap * .40f);
        int left = Math.round(right) - reach, end = Math.round(right) + reach;
        int top = Math.round(headY - gap * 2.3f), bottom = Math.round(headY - gap * 1.2f);
        if (left < 3 || end >= width || top < 0 || headY + gap >= height) return -1;
        int first = -1, last = -1;
        for (int x = left; x <= end; x++) {
            if (x - headX < gap * 1.5f || x - headX > gap * 2.35f) continue;
            for (int y = top; y <= bottom; y++) {
                if (!OctaveDashInk.endsHorizontalDashes(gray, width, x, y, gap)
                        || !OctaveDashInk.hasJoinedDashHook(gray, width, height, x, y, 1, gap)
                        || OctaveDashInk.hasJoinedDashHook(gray, width, height, x, y, -1, gap)) continue;
                boolean lastDash = false;
                for (int yy = Math.round(headY - gap * .22f);
                        yy <= Math.round(headY + gap * .12f);
                        yy++) if ((gray[yy * width + x] & 255) < 165) lastDash = true;
                if (!lastDash) continue;
                if (first < 0) first = x;
                last = x;
                break;
            }
        }
        return first >= 0 && last - first <= gap * .32f ? (first + last) / 2 : -1;
    }

    static boolean dotBelongsToDashOrigin(
            byte[] gray,
            int width,
            int height,
            float headX,
            float headY,
            WrappedTripletDotInk.Center core,
            float gap) {
        if (core.x() - headX < gap * 1.1f || core.x() - headX > gap * 1.45f) return false;
        int left = Math.round(headX - gap * .6f), right = Math.round(core.x() + gap * 1.05f);
        int top = Math.round(Math.min(headY, core.y()) - gap * .55f);
        int bottom = Math.round(Math.max(headY, core.y()) + gap * 1.25f);
        if (left < 0 || right >= width || top < 0 || bottom >= height) return false;
        var glyphs =
                RawNumeralComponents.capture(
                        gray, width, height, left, top, right, bottom, 145, () -> {}, () -> {});
        int seed = core.y() * width + core.x();
        for (var body : glyphs.components()) {
            float widthG = body.right - body.left + 1, heightG = body.bottom - body.top + 1;
            if (body.left <= headX + gap * .85f
                    || body.left > core.x()
                    || body.right < core.x()
                    || body.top >= core.y()
                    || body.bottom <= core.y()
                    || widthG < gap * .65f
                    || widthG > gap * 1.45f
                    || heightG < gap * 1.25f
                    || heightG > gap * 1.9f
                    || body.size() < gap * gap * .43f) continue;
            boolean owns = false;
            for (int i = 0; i < body.size(); i++) owns |= body.pixel(i) == seed;
            if (!owns) continue;
            float end =
                    OctaveDashInk.dashEnd(
                            gray,
                            width,
                            height,
                            body.right - gap * .20f,
                            body.top,
                            body.bottom,
                            gap,
                            5);
            if (end > body.right + gap * 4) return true;
        }
        return false;
    }
}
