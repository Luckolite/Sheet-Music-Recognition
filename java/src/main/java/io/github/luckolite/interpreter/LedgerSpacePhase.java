// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** A skewed oval may sit toward a nonexistent outer ledger, while two inner rules prove a space. */
final class LedgerSpacePhase {
    private LedgerSpacePhase() {}

    static int resolve(
            float position, float headY, float gap, float outer, float inner, float second) {
        int original = Math.round(position);
        if (!Float.isFinite(position)
                || !Float.isFinite(headY)
                || !Float.isFinite(gap)
                || gap < 8
                || Float.isFinite(outer)
                || !Float.isFinite(inner)
                || !Float.isFinite(second)
                || original % 2 != 0
                || original > -2 && original < 10) return original;
        int inward = original < 0 ? 1 : -1;
        float toward = (position - original) * inward;
        if (toward < .2f || toward > .5f || Math.abs(Math.abs(inner - second) - gap) > gap * .12f)
            return original;
        if ((inner - second) * inward <= 0) return original;
        float distance = (headY - inner) * inward / gap;
        if (distance < .55f || distance > .95f) return original;
        return original + inward;
    }

    /** Three short rules above the top staff rule establish the space before a fourth ledger. */
    static boolean provesSpaceAboveThreeLedgers(byte[] gray, int width, int height,
            float x, float headY, float topRuleY, float gap) {
        if (gray == null || width < 1 || height < 1 || gray.length != (long) width * height
                || !Float.isFinite(x + headY + topRuleY + gap)) return false;
        int center = Math.round(x), radius = Math.round(1.4f * gap);
        if (!(gap >= 12 && gap <= 24) || center - radius < 0 || center + radius >= width
                || headY < gap || topRuleY + gap >= height
                || !FlagRootStaffRule.matches(gray, width, height, Math.round(topRuleY), center, gap, 180)
                || !FilledSparseBeamHead.completeInterior(gray, width, height, x, headY, gap)) return false;
        float previous = topRuleY;
        for (int i = 1; i <= 3; i++) {
            int ledger = shortLedger(gray, width, height, center, radius, topRuleY - i * gap, gap);
            float spacing = previous - ledger;
            if (ledger < 0 || spacing < .72f * gap || spacing > 1.28f * gap) return false;
            previous = ledger;
        }
        float above = previous - headY;
        return above >= .41f * gap && above <= .83f * gap
                && shortLedger(gray, width, height, center, radius, headY, gap) < 0
                && shortLedger(gray, width, height, center, radius, previous - gap, gap) < 0;
    }

    private static int shortLedger(byte[] ink, int width, int height, int x, int radius, float y, float gap) {
        int tolerance = Math.round(.29f * gap), center = Math.round(y), run = 0;
        for (int row = Math.max(0, center - tolerance); row <= Math.min(height - 1, center + tolerance); row++) {
            int offset = row * width;
            int left = x, right = x;
            while (left > x - radius && (ink[offset + left - 1] & 255) < 155) left--;
            while (right < x + radius && (ink[offset + right + 1] & 255) < 155) right++;
            boolean bilateral = (ink[offset + x] & 255) < 155 && left > x - radius && right < x + radius
                    && x - left >= .76f * gap && right - x >= .37f * gap
                    && right - left + 1 >= 1.36f * gap;
            run = bilateral ? run + 1 : 0;
            if (run == 2) return row;
        }
        return -1;
    }
}
