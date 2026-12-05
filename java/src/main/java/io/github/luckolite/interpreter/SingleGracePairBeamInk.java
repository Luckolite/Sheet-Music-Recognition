// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** A single continuous compact beam may cross a staff rule at its slashed end. */
final class SingleGracePairBeamInk {
    private static final int CORE = 148;

    private record Rail(float leftY, float rightY) {
        int at(int x, int left, int right) {
            return Math.round(leftY + (rightY - leftY) * (x - left) / (right - left));
        }
    }

    private SingleGracePairBeamInk() {}

    static boolean proves(byte[] source, byte[] prepared, int width, int height,
            float firstX, float firstY, float lastX, float lastY, float gap) {
        return proves(source, prepared, width, height, firstX, firstY, lastX, lastY, gap, false);
    }

    static boolean provesConnection(byte[] source, byte[] prepared, int width, int height,
            float firstX, float firstY, float lastX, float lastY, float gap) {
        return proves(source, prepared, width, height, firstX, firstY, lastX, lastY, gap, false)
                || proves(source, prepared, width, height, firstX, firstY, lastX, lastY, gap, true);
    }

    private static boolean proves(byte[] source, byte[] prepared, int width, int height,
            float firstX, float firstY, float lastX, float lastY, float gap, boolean overRule) {
        if (gap < 8 || gap > 30 || lastX - firstX < gap * 1.18f || lastX - firstX > gap * 2.8f
                || Math.abs(firstY - lastY) > gap * 1.2f) return false;
        var a = read(source, width, height, firstX, firstY, lastX, lastY, gap, overRule, 0);
        if (a == null) return false;
        // The source already proves the shaft. Permit one clipped pixel in its prepared copy.
        var b = read(prepared, width, height, firstX, firstY, lastX, lastY, gap, overRule, 1);
        return b != null && Math.abs(a.leftY() - b.leftY()) <= gap * .24f
                && Math.abs(a.rightY() - b.rightY()) <= gap * .24f;
    }

    private static Rail read(byte[] gray, int width, int height,
            float firstX, float firstY, float lastX, float lastY, float gap, boolean overRule,
            int leftTolerance) {
        int top = Math.round(Math.min(firstY, lastY) + gap * .25f);
        int bottom = Math.round(Math.max(firstY, lastY) + gap * 3.1f);
        if (firstX < gap || lastX + gap >= width || top < 1 || bottom + 1 >= height) return null;
        int left = shaft(gray, width, firstX, firstY, gap, overRule ? .74f : .98f, overRule ? 0 : leftTolerance);
        int right = shaft(gray, width, lastX, lastY, gap, .98f, 0);
        if (left < 0 || right - left < gap * 1.18f || right - left > gap * 2.8f) return null;
        int inner = Math.max(2, Math.round(gap * .16f));
        int count = right - left - 2 * inner + 1;
        boolean[] rules = new boolean[bottom - top + 1];
        for (int row = top; row <= bottom; row++)
            rules[row - top] = FlagRootStaffRule.matches(gray, width, height, row,
                    (left + right) / 2, gap, CORE);
        Rail best = null;
        int bestSupport = -1;
        for (int first = Math.round(firstY + gap * 1.55f); first <= firstY + gap * 2.15f; first++) {
            for (int last = Math.round(lastY + gap * 1.60f); last <= lastY + gap * (overRule ? 2.85f : 2.45f); last++) {
                if (Math.abs(first - last) > (right - left) * .44f) continue;
                var rail = new Rail(first, last);
                int support = 0, free = 0;
                for (int x = left + inner; x <= right - inner; x++) {
                    int y = rail.at(x, left, right);
                    if (!dark(gray, width, x, y - 1) || !dark(gray, width, x, y)
                            || !dark(gray, width, x, y + 1)) continue;
                    support++;
                    if (!rules[y - top]) free++;
                }
                if (support < count * .90f || !dark(gray, width, left, first)
                        || !dark(gray, width, right, last)) continue;
                if (overRule ? free > count * .50f || !thickerThanRule(gray, width, height, rail,
                        left, right, inner, gap) : free < count * .78f) continue;
                if (secondRail(gray, width, rail, left, right, inner, gap, rules, top)) return null;
                if (free > bestSupport) {
                    bestSupport = free;
                    best = rail;
                }
            }
        }
        return best;
    }

    private static int shaft(byte[] gray, int width, float x, float y, float gap, float minimumCoverage, int tolerance) {
        int top = Math.round(y + gap * .30f), bottom = Math.round(y + gap * 1.70f);
        int best = -1, strongest = 0;
        for (int col = Math.round(x - gap * .66f); col <= Math.round(x - gap * .23f); col++) {
            int hits = 0, strength = 0;
            for (int row = top; row <= bottom; row++) {
                int value = gray[row * width + col] & 255;
                if (value < CORE) {
                    hits++;
                    strength += CORE - value;
                }
            }
            if (hits + tolerance >= gap * minimumCoverage && strength > strongest) {
                strongest = strength;
                best = col;
            }
        }
        return best;
    }

    /** The beam adds ink through the span of a narrow staff rule that continues outside the pair. */
    private static boolean thickerThanRule(byte[] gray, int width, int height, Rail rail,
            int left, int right, int inner, float gap) {
        int from = Math.round(gap * .55f), to = Math.round(gap * 1.15f);
        int radius = Math.max(2, Math.round(gap * .17f));
        if (left < to || right + to >= width) return false;
        int first = outsideRuleDepth(gray, width, height, left, Math.round(rail.leftY()), -1,
                from, to, radius);
        int last = outsideRuleDepth(gray, width, height, right, Math.round(rail.rightY()), 1,
                from, to, radius);
        if (first < 1 || last < 1 || Math.abs(first - last) > 2
                || Math.max(first, last) > Math.ceil(gap * .20f)) return false;
        int minimum = Math.max(first, last) + Math.max(2, Math.round(gap * .11f));
        int thick = 0;
        for (int x = left + inner; x <= right - inner; x++) {
            int depth = inkDepth(gray, width, height, x, rail.at(x, left, right));
            if (depth >= minimum) thick++;
        }
        return thick >= (right - left - 2 * inner + 1) * .80f;
    }

    private static int outsideRuleDepth(byte[] gray, int width, int height, int x, int y,
            int direction, int from, int to, int radius) {
        int[] depths = new int[to - from + 1];
        for (int distance = from; distance <= to; distance++) {
            int depth = 0;
            for (int row = y - radius; row <= y + radius; row++)
                depth = Math.max(depth, inkDepth(gray, width, height, x + distance * direction, row));
            depths[distance - from] = depth;
        }
        java.util.Arrays.sort(depths);
        return depths[depths.length / 2];
    }

    private static int inkDepth(byte[] gray, int width, int height, int x, int y) {
        if (y < 0 || y >= height || !dark(gray, width, x, y)) return 0;
        int top = y, bottom = y;
        while (top > 0 && top > y - 8 && dark(gray, width, x, top - 1)) top--;
        while (bottom + 1 < height && bottom < y + 8 && dark(gray, width, x, bottom + 1)) bottom++;
        return bottom - top + 1;
    }

    /** A secondary rail or endpoint stub needs a separate thick core past a paper seam. */
    private static boolean secondRail(byte[] gray, int width, Rail rail, int left, int right,
            int inset, float gap, boolean[] rules, int top) {
        int minimum = Math.max(3, Math.round(gap * .19f));
        int span = Math.max(5, Math.round(gap * .29f));
        for (int offset = Math.round(gap * .32f); offset <= Math.round(gap * 1.16f); offset++) {
            int consecutive = 0;
            for (int x = left + inset; x <= right - inset; x++) {
                int main = rail.at(x, left, right), y = main - offset;
                boolean core = y - minimum + 1 >= top, seam = false;
                for (int d = 0; d < minimum && core; d++)
                    core = dark(gray, width, x, y - d) && !rules[y - d - top];
                if (core)
                    for (int row = y + 1; row <= main - 2; row++)
                        if (!dark(gray, width, x, row) && !rules[row - top]) {
                            seam = true;
                            break;
                        }
                consecutive = core && seam ? consecutive + 1 : 0;
                if (consecutive >= span) return true;
            }
        }
        return false;
    }

    private static boolean dark(byte[] gray, int width, int x, int y) {
        return (gray[y * width + x] & 255) < CORE;
    }
}
