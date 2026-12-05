// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Separates descending grace flags from the oppositely sloping acciaccatura slash. */
final class SlashedGraceFlagInk {
    private SlashedGraceFlagInk() {}

    static int count(
            byte[] gray, int width, int height, float headX, float headY, int stemX, float gap) {
        if (gray == null
                || width <= 0
                || height <= 0
                || gray.length != (long) width * height
                || gap < 5
                || !Float.isFinite(gap)
                || !Float.isFinite(headX)
                || !Float.isFinite(headY)
                || stemX < 0
                || stemX >= width) return 0;
        int left = stemX + Math.max(2, Math.round(gap * .15f)),
                right = stemX + Math.max(5, Math.round(gap * .65f));
        int top = Math.max(1, Math.round(headY - gap * 2.8f)),
                bottom = Math.min(height - 2, Math.round(headY - gap * .45f));
        if (SlashedGraceFlagScan.REJECT_SHORT_SCAN) {
            if (left < 1 || right >= width - 1 || top >= bottom
                    || top + (right - left) * .75f > bottom) return 0;
        } else {
            if (left < 1 || right >= width - 1 || top >= bottom) return 0;
        }
        int threshold = BeamInkThreshold.at(gray, width, height, stemX, top, bottom, gap);
        int original = SlashedGraceFlagScan.scan(gray, width, height, left, right, top, bottom, threshold, gap, null);
        if (original == 0 || !hasOffRuleInk(gray, width, height, stemX, top, bottom, right, gap, threshold))
            return 0;
        if (original == 1) return 1;
        // A lower staff rule can complete a second apparent diagonal between the
        // stem and the returning tail of one flag. Only ignore rows independently
        // witnessed well outside BOTH sides of this miniature glyph.
        boolean[] rules = new boolean[height];
        boolean hasRule = false;
        int reach = Math.round(gap), span = Math.max(4, Math.round(gap * .5f));
        if (stemX - reach - span < 0 || stemX + reach + span >= width) return original;
        int ruleThreshold = Math.round(threshold * .8f);
        for (int y = Math.max(0, top - 1); y <= Math.min(height - 1, bottom + 1); y++) {
            int a = 0, b = 0;
            for (int dx = 0; dx < span; dx++) {
                if ((gray[y * width + stemX - reach - dx] & 255) < ruleThreshold) a++;
                if ((gray[y * width + stemX + reach + dx] & 255) < ruleThreshold) b++;
            }
            rules[y] = a >= span * .85f && b >= span * .85f;
            hasRule |= rules[y];
        }
        if (!hasRule) return original;
        int clean = SlashedGraceFlagScan.scan(gray, width, height, left, right, top, bottom, threshold, gap, rules);
        return clean == 1 ? 1 : original;
    }

    /** The left edge of a wide shaft can reveal where the slash crosses its flag. */
    static boolean pairedAtLeftShaftEdge(byte[] gray, byte[] source, int width, int height,
            float headX, float headY, int stemX, int stemTop, float gap) {
        if (gray == null || source == null || gray == source || gray.length != (long) width * height
                || source.length != gray.length || !Float.isFinite(gap) || gap < 10
                || !Float.isFinite(headY) || headY - stemTop > gap * 3.3f) return false;
        int x = stemX - 1, flank = Math.round(gap * .36f);
        int first = stemTop + Math.round(gap * .24f), last = Math.round(headY - gap * .46f);
        if (x - flank < 0 || x + 1 >= width || first < 0 || last >= height || last - first < gap * 1.4f)
            return false;
        return shaftEdge(gray, width, x, first, last, flank)
                && shaftEdge(source, width, x, first, last, flank)
                && count(gray, width, height, headX, headY, x, gap) == 1
                && count(source, width, height, headX, headY, x, gap) == 1;
    }

    /** Some small printed heads leave a white gap below the slashed shaft. */
    static boolean detachedUpstemPrefix(byte[] prepared, byte[] original, int width, int height,
            float headX, float headY, int headRight, float gap) {
        if (original == null || original == prepared || original.length != prepared.length || gap < 10)
            return false;
        int first = Math.round(headY - gap * 2.35f), last = Math.round(headY - gap * 1.65f);
        int flank = Math.max(3, Math.round(gap * .35f));
        if (first < 0 || last >= height || headRight - flank < 0 || headRight + 2 >= width)
            return false;
        return shaftEdge(prepared, width, headRight, first, last, flank)
                && shaftEdge(original, width, headRight, first, last, flank)
                && count(prepared, width, height, headX, headY, headRight - 1, gap) == 1
                && count(original, width, height, headX, headY, headRight - 1, gap) == 1;
    }

    private static boolean shaftEdge(byte[] ink, int width, int x, int first, int last, int flank) {
        int hits = 0;
        for (int y = first; y <= last; y++) {
            int at = y * width + x;
            int stroke = ink[at] & 255;
            if (stroke < 195 && Math.min(stroke, ink[at + 1] & 255) + 18 <= (ink[at - flank] & 255))
                hits++;
        }
        return hits >= (last - first + 1) * .78f;
    }

    /** The candidate dot must lie on the descending flag rooted at the compact shaft. */
    static boolean ownsDot(byte[] prepared, byte[] original, int width, int height,
            float headX, float headY, int axis, float dotX, float dotY, float gap) {
        if (prepared == null || original == null || prepared.length != (long) width * height
                || original.length != prepared.length) return false;
        return flagMeetsDot(original, width, height, headX, headY, axis, dotX, dotY, gap)
                && (prepared == original || flagMeetsDot(prepared, width, height,
                        headX, headY, axis, dotX, dotY, gap));
    }

    private static boolean flagMeetsDot(byte[] ink, int width, int height,
            float headX, float headY, int axis, float dotX, float dotY, float gap) {
        int end = Math.round(dotX), center = Math.round(dotY);
        int dx = end - axis;
        if (dx < .23f * gap || dx > .65f * gap || headY - dotY < .7f * gap
                || headY - dotY > 1.7f * gap || axis < 2 || end + 1 >= width
                || center - 1.75f * gap < 1 || center + 2 >= height
                || count(ink, width, height, headX, headY, axis, gap) != 1) return false;
        for (float slope = .75f; slope <= 1.50f; slope += .15f) {
            int root = center - Math.round(slope * dx);
            int hits = 0;
            for (int x = axis; x <= end; x++) {
                int y = root + Math.round(slope * (x - axis));
                int pixel = y * width + x;
                if ((ink[pixel - width] & 255) < 178 || (ink[pixel] & 255) < 178
                        || (ink[pixel + width] & 255) < 178) hits++;
            }
            if (hits < (dx + 1) * .91f) continue;
            int shaft = 0, farShaft = 0, reach = Math.round(.55f * gap);
            for (int step = 1; step <= reach; step++) {
                int pixel = (root - step) * width + axis;
                if ((ink[pixel - 2] & 255) >= 185 && (ink[pixel - 1] & 255) >= 185
                        && (ink[pixel] & 255) >= 185 && (ink[pixel + 1] & 255) >= 185) continue;
                if (step <= .23f * gap) shaft++;
                if (step >= .30f * gap) farShaft++;
            }
            if (shaft >= .11f * gap && farShaft >= .09f * gap) return true;
        }
        return false;
    }

    private static boolean hasOffRuleInk(byte[] gray, int width, int height, int stemX,
            int top, int bottom, int right, float gap, int threshold) {
        // A rectified staff rule can have a thick antialiased edge. If every
        // pixel beyond the shaft also belongs to rules proved on both flanks,
        // the two apparent diagonals carry no independent flag or slash ink.
        int left = stemX + Math.max(3, Math.round(gap * .40f));
        for (int y = Math.max(0, top - 1); y <= Math.min(height - 1, bottom + 1); y++) {
            for (int x = left; x <= right; x++) {
                if ((gray[y * width + x] & 255) >= threshold) continue;
                if (!FlagRootStaffRule.matches(gray, width, height, y, stemX, gap, threshold))
                    return true;
                break;
            }
        }
        return false;
    }
}
