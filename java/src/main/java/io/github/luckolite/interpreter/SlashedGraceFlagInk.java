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
