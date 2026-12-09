// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

final class ShadedLedgerRule {
    static boolean shaded(
            byte[] gray,
            int width,
            int height,
            int left,
            int top,
            int right,
            int bottom,
            float gap) {
        int[] values = new int[256];
        int count = 0, r = Math.max(3, Math.round(gap));
        for (int y = Math.max(0, top - r); y <= Math.min(height - 1, bottom + r); y += 3)
            for (int x = Math.max(0, left - r); x <= Math.min(width - 1, right + r); x += 3) {
                values[gray[y * width + x] & 255]++;
                count++;
            }
        int seen = 0;
        for (int i = 0; i < 256; i++) if ((seen += values[i]) >= count * .9f) return i < 185;
        return false;
    }

    /** A pale shared downstroke can connect a filled member below two short ledger rules. */
    static boolean joinedLowerSpace(byte[] prepared, byte[] original, int width, int height,
            float x, float y, int headEdge, float peerY, int peerEdge, float bottom, float gap) {
        if (prepared == null || original == null || (long) width * height != prepared.length
                || original.length != prepared.length || gap < 12 || gap > 26
                || !Float.isFinite(x + y + peerY + bottom + gap)
                || x < gap * 1.52f || x + gap * 1.52f >= width || bottom - gap * 1.1f < 0
                || y + gap * 1.5f >= height || Math.abs(headEdge - peerEdge) > .23f * gap
                || Math.abs((y - bottom) / gap - 2.5f) > .32f) return false;
        var a = lowerSpace(original, width, x, y, headEdge, peerY, peerEdge, bottom, gap);
        if (a == null) return false;
        var b = original == prepared ? a : lowerSpace(prepared, width, x, y, headEdge, peerY, peerEdge, bottom, gap);
        return b != null && Math.abs(a.first() - b.first()) <= .16f * gap
                && Math.abs(a.second() - b.second()) <= .16f * gap
                && Math.abs(a.axis() - b.axis()) <= .13f * gap;
    }

    /** A slashed miniature octave still needs two independently visible rules for its lower head. */
    static boolean compactLowerSpace(byte[] prepared, byte[] original, int width, int height,
            float x, float y, float bottom, float gap) {
        if (prepared == original || prepared == null || original == null
                || (long) width * height != prepared.length || original.length != prepared.length
                || gap < 8 || x < gap || x + gap >= width || bottom < 0 || y + gap >= height
                || Math.abs((y - bottom) / gap - 2.5f) > .30f) return false;
        int center = Math.round(x), head = Math.round(y);
        if ((prepared[head * width + center] & 255) > 155
                || (original[head * width + center] & 255) > 155) return false;
        int a = compactLedgerRow(prepared, width, center, bottom + gap, gap);
        int b = compactLedgerRow(prepared, width, center, bottom + 2 * gap, gap);
        int c = compactLedgerRow(original, width, center, bottom + gap, gap);
        int d = compactLedgerRow(original, width, center, bottom + 2 * gap, gap);
        return a >= 0 && b >= 0 && c >= 0 && d >= 0
                && Math.abs(a - c) <= .16f * gap && Math.abs(b - d) <= .16f * gap
                && Math.abs(b - a - gap) <= .18f * gap && Math.abs(d - c - gap) <= .18f * gap
                && y - b >= .43f * gap && y - b <= .80f * gap;
    }

    private static int compactLedgerRow(byte[] ink, int width, int center, float expected, float gap) {
        int reach = Math.max(2, Math.round(.27f * gap));
        int inner = Math.max(1, Math.round(.13f * gap)), outer = Math.round(.31f * gap);
        int distant = Math.round(.69f * gap);
        int best = -1, strength = 0;
        for (int y = Math.round(expected - .24f * gap); y <= Math.round(expected + .14f * gap); y++) {
            int left = 0, right = 0;
            for (int dx = inner; dx <= outer; dx++) {
                left += compactRuleContrast(ink, width, center - dx, y, reach);
                right += compactRuleContrast(ink, width, center + dx, y, reach);
            }
            if (compactRuleContrast(ink, width, center - distant, y, reach) >= 14
                    || compactRuleContrast(ink, width, center + distant, y, reach) >= 14) continue;
            int support = Math.min(left, right);
            if (support >= Math.ceil((outer - inner + 1) * 13f) && support > strength) {
                best = y;
                strength = support;
            }
        }
        return best;
    }

    private static int compactRuleContrast(byte[] ink, int width, int x, int y, int reach) {
        int at = y * width + x;
        int value = Math.min(ink[at] & 255, Math.min(ink[at - width] & 255, ink[at + width] & 255));
        int paper = Math.min(ink[at - reach * width] & 255, ink[at + reach * width] & 255);
        return Math.max(0, Math.min(42, paper - value));
    }

    record ChordHead(float y, int left, int right) {}

    /** Follow both planes along the left shaft, excluding independently rooted upward shafts. */
    static boolean joinedUpperDownstem(byte[] prepared, byte[] original, int width, int height,
            java.util.List<ChordHead> heads, float gap) {
        if (prepared == null || original == null || (long) width * height != prepared.length
                || original.length != prepared.length || gap < 12 || gap > 26
                || !Float.isFinite(gap) || heads.size() != 3) return false;
        int radius = Math.round(.13f * gap);
        for (var head : heads) {
            if (!Float.isFinite(head.y()) || head.y() - 1.6f * gap < 0
                    || head.y() + .90f * gap >= height || head.left() < gap
                    || head.right() + gap >= width || head.right() <= head.left()) return false;
            for (int x = head.right() - radius; x <= head.right() + 1; x++) {
                float from = head.y() - 1.43f * gap, through = head.y() - .54f * gap;
                if (shaftBetween(original, width, x, from, through, gap, .76f)
                        || prepared != original && shaftBetween(prepared, width, x, from, through, gap, .76f))
                    return false;
            }
        }
        int axis = -1;
        for (int i = 1; i < heads.size(); i++) {
            var upper = heads.get(i - 1);
            var lower = heads.get(i);
            float span = lower.y() - upper.y();
            if (span < 1.42f * gap || span > 3.44f * gap) return false;
            axis = joinedShaftAxis(prepared, original, width, upper, lower,
                    upper.y() + .56f * gap, lower.y() - .52f * gap, gap, radius, axis, .63f);
            if (axis < 0) return false;
        }
        // The last upper head must continue toward the independently proved lower member.
        var last = heads.get(heads.size() - 1);
        return joinedShaftAxis(prepared, original, width, last, last,
                last.y() + .34f * gap, last.y() + .78f * gap, gap, radius, axis, .47f) >= 0;
    }

    /** A long, narrow tail follows the same shaft that connects the displaced head to the lower column. */
    static boolean bareStaggeredChordDownstem(byte[] prepared, byte[] original, int width, int height,
            int leftEdge, float displacedY, float lowerY, float bottomY, float gap) {
        if (prepared == null || original == null || prepared == original
                || (long) width * height != prepared.length || original.length != prepared.length
                || gap < 12 || gap > 26 || leftEdge < 2 * gap || leftEdge + 2 * gap >= width
                || displacedY < 0 || lowerY <= displacedY || bottomY < lowerY
                || bottomY + 3.2f * gap >= height) return false;
        int margin = Math.round(.16f * gap);
        for (int axis = leftEdge - margin; axis <= leftEdge + margin; axis++) {
            if (staggeredChordShaft(prepared, width, axis, displacedY, lowerY, bottomY, gap)
                    && staggeredChordShaft(original, width, axis, displacedY, lowerY, bottomY, gap))
                return true;
        }
        return false;
    }

    private static boolean staggeredChordShaft(byte[] ink, int width, int axis,
            float displacedY, float lowerY, float bottomY, float gap) {
        if (!shaftBetween(ink, width, axis, displacedY + .54f * gap, lowerY - .52f * gap, gap, .60f)
                || !shaftBetween(ink, width, axis, bottomY + .76f * gap, bottomY + 1.96f * gap, gap, .62f))
            return false;
        for (float offset : new float[] {0, .55f, 1.10f, 1.65f})
            if (!bareTail(ink, width, axis, bottomY + offset * gap, gap)) return false;
        return true;
    }

    private static int joinedShaftAxis(byte[] prepared, byte[] original, int width, ChordHead a, ChordHead b,
            float from, float through, float gap, int radius, int previous, float support) {
        int lo = Math.max(a.left(), b.left()) - radius;
        int hi = Math.min(a.left(), b.left()) + radius;
        if (previous >= 0) {
            lo = Math.max(lo, previous - radius);
            hi = Math.min(hi, previous + radius);
        }
        int middle = (a.left() + b.left()) / 2;
        int preferred = -1;
        for (int x = lo; x <= hi; x++) {
            if ((preferred < 0 || Math.abs(x - middle) < Math.abs(preferred - middle))
                    && shaftBetween(original, width, x, from, through, gap, support)
                    && (prepared == original || shaftBetween(prepared, width, x, from, through, gap, support)))
                preferred = x;
        }
        return preferred;
    }

    private record LowerSpace(int first, int second, int axis) {}

    private static LowerSpace lowerSpace(byte[] ink, int width, float x, float y, int headEdge,
            float peerY, int peerEdge, float bottom, float gap) {
        int center = Math.round(x);
        int a = ledgerRow(ink, width, center, bottom + gap, gap);
        int b = ledgerRow(ink, width, center, bottom + 2 * gap, gap);
        if (a < 0 || b < 0 || b - a < .80f * gap || b - a > 1.18f * gap
                || y - b < .38f * gap || y - b > .85f * gap
                || ledgerRow(ink, width, center, y, gap) >= 0) return null;

        int fuzz = Math.round(.15f * gap);
        for (int axis = Math.max(headEdge, peerEdge) - fuzz; axis <= Math.min(headEdge, peerEdge) + fuzz; axis++) {
            if (x - axis < .31f * gap || x - axis > .64f * gap) continue;
            if (shaftBetween(ink, width, axis, peerY + .34f * gap, bottom - .19f * gap, gap, .57f)
                    && shaftBetween(ink, width, axis, bottom + .22f * gap, a - .20f * gap, gap, .71f)
                    && shaftBetween(ink, width, axis, a + .22f * gap, b - .20f * gap, gap, .71f)
                    && shaftBetween(ink, width, axis, y + .60f * gap, y + 1.04f * gap, gap, .60f)
                    && bareTail(ink, width, axis, y, gap))
                return new LowerSpace(a, b, axis);
        }
        return null;
    }

    private static boolean bareTail(byte[] ink, int width, int axis, float headY, float gap) {
        int span = Math.round(.81f * gap);
        int first = Math.round(headY + .62f * gap), last = Math.round(headY + 1.24f * gap);
        for (int side = -1; side <= 1; side += 2) {
            for (int y = first; y <= last; y++) {
                for (int tilt = -1; tilt <= 1; tilt++) {
                    int dark = 0;
                    for (int dx = 1; dx <= span; dx++) {
                        int row = y + Math.round(tilt * .18f * dx);
                        int pixel = row * width + axis + side * dx;
                        if (Math.min(ink[pixel] & 255, ink[pixel + width] & 255) <= 180) dark++;
                    }
                    if (dark >= span * .83f) return false;
                }
            }
        }
        return true;
    }

    private static int ledgerRow(byte[] ink, int width, int x, float expected, float gap) {
        int best = -1, bestStrength = 0, reach = Math.round(.27f * gap);
        int inner = Math.round(.27f * gap), outer = Math.round(.56f * gap);
        for (int y = Math.round(expected - .22f * gap); y <= Math.round(expected + .22f * gap); y++) {
            int left = 0, right = 0, distant = 0;
            for (int offset = inner; offset <= outer; offset++) {
                if (ruleContrast(ink, width, x - offset, y, reach)) left++;
                if (ruleContrast(ink, width, x + offset, y, reach)) right++;
            }
            for (int offset = Math.round(.94f * gap); offset <= Math.round(1.19f * gap); offset++) {
                if (ruleContrast(ink, width, x - offset, y, reach)) distant++;
                if (ruleContrast(ink, width, x + offset, y, reach)) distant++;
            }
            int strength = Math.min(left, right);
            int support = strength * 2 + left + right;
            if (strength >= (outer - inner + 1) * .74f && distant <= Math.round(.20f * gap)
                    && (support > bestStrength || support == bestStrength
                        && Math.abs(y - expected) < Math.abs(best - expected))) {
                best = y;
                bestStrength = support;
            }
        }
        return best;
    }

    private static boolean ruleContrast(byte[] ink, int width, int x, int y, int reach) {
        int at = y * width + x;
        int value = Math.min(ink[at] & 255,
                Math.min(ink[at - width] & 255, ink[at + width] & 255));
        int shoulder = Math.max(ink[at - reach * width] & 255, ink[at + reach * width] & 255);
        return value <= 186 && value + 28 <= shoulder;
    }

    private static boolean shaftBetween(byte[] ink, int width, int axis, float from, float through,
            float gap, float required) {
        int start = Math.round(from), end = Math.round(through);
        if (end - start < .21f * gap) return false;
        int flank = Math.round(.27f * gap), beyond = Math.round(.36f * gap);
        int rows = 0;
        for (int y = start; y <= end; y++) {
            int offset = y * width + axis;
            int shaft = Math.min(ink[offset] & 255,
                    Math.min(ink[offset - 1] & 255, ink[offset + 1] & 255));
            int left = ((ink[offset - flank] & 255) + (ink[offset - beyond] & 255)) / 2;
            int right = ((ink[offset + flank] & 255) + (ink[offset + beyond] & 255)) / 2;
            if (shaft + 9 <= Math.min(left, right)) rows++;
        }
        return rows >= (end - start + 1) * required;
    }

    static boolean thin(byte[] gray, int width, int height, int x, int y, float gap) {
        int probe = Math.max(2, Math.round(gap * .32f));
        if (y - probe < 0 || y + probe >= height) return false;
        int ink = 255;
        for (int yy = Math.max(0, y - 1); yy <= Math.min(height - 1, y + 1); yy++)
            ink = Math.min(ink, gray[yy * width + x] & 255);
        return (gray[(y - probe) * width + x] & 255) >= ink + 8
                && (gray[(y + probe) * width + x] & 255) >= ink + 8;
    }
}
