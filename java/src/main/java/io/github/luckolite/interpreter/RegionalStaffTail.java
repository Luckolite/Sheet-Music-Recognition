// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Confirms a surviving closing rule where a regional staff fit stops early. */
final class RegionalStaffTail {
    private RegionalStaffTail() {}

    static int closingBar(byte[] gray, int width, int height, int shortened, int priorRight,
            float bottom, float gap) {
        int step = Math.max(3, Math.round(gap * .5f));
        int start = shortened - 3 * step;
        int limit = Math.min(width - 1, priorRight + 4 * step);
        int last = start, hits = 0;
        if (gray == null || gray.length != (long) width * height || start < step
                || limit + step >= width || gap < 8 || gap > 32) return shortened;

        float[] anchor = PrintedDirectionStaff.printedRules(gray, width, height, start, bottom, gap);
        if (anchor == null)
            anchor = PrintedDirectionStaff.printedRules(gray, width, height, start, bottom - gap * .4f, gap);
        if (anchor == null)
            anchor = PrintedDirectionStaff.printedRules(gray, width, height, start, bottom + gap * .4f, gap);
        if (anchor == null || Math.abs(anchor[0] - bottom) > gap * .8f
                || Math.abs(anchor[1] - gap) > gap * .11f) return shortened;
        bottom = anchor[0];
        float spacing = anchor[1];
        for (int x = start + step; x + step < limit; x += step) {
            float[] frame = PrintedDirectionStaff.printedRules(gray, width, height, x, bottom, spacing);
            if (frame == null || Math.abs(frame[0] - bottom) > gap * .3f
                    || Math.abs(frame[1] - gap) > gap * .11f) {
                if (x - last > 2 * step && x < priorRight - 4 * step) return shortened;
                if (x - last > 5 * step) break;
                continue;
            }
            if (x >= shortened + step && closesEarlier(gray, width, height, x, step, frame))
                return shortened;
            bottom = frame[0];
            spacing = frame[1];
            last = x;
            hits++;
        }
        if (hits < 10 || last - shortened < (priorRight - shortened) * .74f) return shortened;

        int left = Math.max(priorRight - step, last);
        int right = Math.min(limit, last + 6 * step);
        int top = Math.round(bottom - 4 * spacing), floor = Math.round(bottom);
        if (top < step || floor + step >= height || right + step >= width) return shortened;
        int best = shortened, darkest = 151;
        for (int x = left; x <= right; x++) {
            int level = spaceMean(gray, width, x, top, floor, bottom, spacing);
            if (level >= darkest
                    || !OmrMeasurePostProcessor.verticalRuleAt(gray, width, x, top, floor, spacing)
                    || rules(gray, width, height, x - step, bottom, spacing) < 4
                    || rules(gray, width, height, x + step, bottom, spacing) > 1) continue;
            darkest = level;
            best = x;
        }
        return best;
    }

    private static boolean closesEarlier(byte[] gray, int width, int height, int x, int step, float[] frame) {
        float bottom = frame[0], gap = frame[1];
        int top = Math.round(bottom - 4 * gap), floor = Math.round(bottom);
        if (top < 0 || floor >= height) return true;
        for (int at = x - step; at < x; at++)
            if (spaceMean(gray, width, at, top, floor, bottom, gap) < 130
                    && OmrMeasurePostProcessor.verticalRuleAt(gray, width, at, top, floor, gap))
                return true;
        return false;
    }

    private static int spaceMean(byte[] gray, int width, int x, int top, int floor, float bottom, float gap) {
        int sum = 0, count = 0;
        for (int y = top; y <= floor; y++) {
            float phase = (bottom - y) / gap;
            if (Math.abs(phase - Math.round(phase)) < .22f) continue;
            sum += gray[y * width + x] & 255;
            count++;
        }
        return count == 0 ? 255 : sum / count;
    }

    private static int rules(byte[] gray, int width, int height, int x, float bottom, float gap) {
        int flank = Math.round(gap * .32f), radius = Math.round(gap * .18f), found = 0;
        for (int line = 0; line < 5; line++) {
            int center = Math.round(bottom - line * gap);
            for (int y = Math.max(flank, center - radius);
                    y <= Math.min(height - flank - 1, center + radius); y++) {
                int at = y * width + x;
                int ink = gray[at] & 255;
                if (ink <= 185 && (gray[at - flank * width] & 255) >= ink + 20
                        && (gray[at + flank * width] & 255) >= ink + 20) {
                    found++;
                    break;
                }
            }
        }
        return found;
    }
}
