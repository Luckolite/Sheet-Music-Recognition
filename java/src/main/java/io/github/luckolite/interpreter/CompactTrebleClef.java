// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Confirms a compact printed G clef whose upper tip barely clears the staff. */
final class CompactTrebleClef {
    private CompactTrebleClef() {}

    static boolean matches(byte[] labels, byte[] gray, int width, int height,
            int left, int top, int right, int bottom, float staffBottom, float gap) {
        return matches(labels, gray, width, height, left, top, right, bottom, staffBottom, gap, false);
    }

    static boolean matchesReturnCue(byte[] labels, byte[] gray, int width, int height,
            int left, int top, int right, int bottom, float staffBottom, float gap) {
        return matches(labels, gray, width, height, left, top, right, bottom, staffBottom, gap, true);
    }

    private static boolean matches(byte[] labels, byte[] gray, int width, int height,
            int left, int top, int right, int bottom, float staffBottom, float gap,
            boolean returnCue) {
        int w = right - left + 1, h = bottom - top + 1;
        if (gap < 8 || gap > 32 || gray == null || labels == null
                || left < 0 || right >= width || top < 0 || bottom >= height
                || w < gap * 1.5f || w > gap * (returnCue ? 2.55f : 2.35f) || h < gap * 4.75f || h > gap * 5.6f
                || top < staffBottom - gap * 4.4f || top > staffBottom - gap * 3.8f
                || bottom < staffBottom + gap * .6f || bottom > staffBottom + gap * (returnCue ? 1.5f : 1.2f))
            return false;
        float[] a = PrintedDirectionStaff.printedRules(gray, width, height, left - gap, staffBottom, gap);
        float[] b = PrintedDirectionStaff.printedRules(gray, width, height, right + gap, staffBottom, gap);
        if (returnCue) {
            if (!completeCrownAndBarline(labels, gray, width, height, left, top, right, staffBottom, gap))
                return false;
            if (b == null) b = PrintedDirectionStaff.printedRules(
                    gray, width, height, right + gap * 2.2f, staffBottom, gap);
        }
        if (a == null || b == null || Math.abs(a[0] - b[0]) > gap * .2f
                || Math.abs(a[1] - b[1]) > gap * .07f || Math.abs(a[0] - staffBottom) > gap * .35f)
            return false;
        boolean[] seen = new boolean[w * h];
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                int at = (top + y) * width + left + x;
                if (labels[at] == OmrMeasurePostProcessor.NOTEHEAD && (gray[at] & 255) < 175)
                    return false;
                seen[y * w + x] = labels[at] == OmrMeasurePostProcessor.CLEF_OR_KEY && (gray[at] & 255) < 175;
            }
        int eyes = clefCounterEyes(seen, w, h, top, staffBottom, gap, false);
        return eyes == 7 || returnCue && eyes == 5;
    }

    private static boolean completeCrownAndBarline(byte[] labels, byte[] gray, int width, int height,
            int left, int top, int right, float staffBottom, float gap) {
        int capTop = Math.max(0, Math.round(top - gap * .75f));
        int capLeft = Math.round((left + right) * .5f - gap * .26f);
        int capRight = Math.round((left + right) * .5f + gap * .55f);
        int dark = 0, filledRows = 0;
        for (int y = capTop; y < top; y++) {
            int row = 0;
            for (int x = capLeft; x <= capRight; x++) {
                int at = y * width + x;
                if (labels[at] == OmrMeasurePostProcessor.SYMBOL && (gray[at] & 255) < 175) row++;
            }
            dark += row;
            if (row >= gap * .15f) filledRows++;
        }
        if (dark < gap * gap * .085f || filledRows < gap * .32f) return false;
        int fromY = Math.max(0, Math.round(staffBottom - 3.8f * gap));
        int throughY = Math.min(height - 1, Math.round(staffBottom - .2f * gap));
        int fromX = Math.round(right + gap * .28f);
        int throughX = Math.min(width - 1, Math.round(right + gap * 1.15f));
        for (int x = fromX; x <= throughX; x++) {
            int ink = 0;
            for (int y = fromY; y <= throughY; y++)
                if ((gray[y * width + x] & 255) < 165) ink++;
            if (ink >= (throughY - fromY + 1) * .88f) return true;
        }
        return false;
    }

    /** Some written clef changes sit inside the top rule and have a short lower curl. */
    static boolean matchesReduced(byte[] labels, byte[] gray, int width, int height,
            int left, int top, int right, int bottom, float staffBottom, float gap) {
        int w = right - left + 1, h = bottom - top + 1;
        if (gray == null || labels == null || gap < 12 || gap > 28
                || left < 0 || right >= width || top < 0 || bottom >= height
                || w < gap * 1.55f || w > gap * 2.25f || h < gap * 4.45f || h > gap * 5.3f
                || top < staffBottom - gap * 4.15f || top > staffBottom - gap * 3.35f
                || bottom < staffBottom + gap * .65f || bottom > staffBottom + gap * 1.4f) return false;
        var a = reducedClefRules(gray, width, height, left, -1, staffBottom, gap);
        var b = reducedClefRules(gray, width, height, right, 1, staffBottom, gap);
        if (a == null || b == null || Math.abs(a[0] - b[0]) > gap * .22f
                || Math.abs(a[1] - b[1]) > gap * .08f) return false;
        boolean[] seen = new boolean[w * h];
        int mask = 0, tail = 0;
        float mid = (w - 1) * .5f;
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                int at = (top + y) * width + left + x;
                if ((gray[at] & 255) >= 175) continue;
                byte label = labels[at];
                // In a tight change the next head can reach the extreme right of the bottom curl.
                if (label == OmrMeasurePostProcessor.NOTEHEAD
                        && (w - 1 - x > gap * .25f || top + y < staffBottom - gap * .20f)) return false;
                if (label == OmrMeasurePostProcessor.CLEF_OR_KEY) {
                    mask++;
                    if (x < mid && top + y > staffBottom + gap * .42f) tail++;
                }
                seen[y * w + x] = label == OmrMeasurePostProcessor.CLEF_OR_KEY
                        || label == OmrMeasurePostProcessor.SYMBOL;
            }
        if (mask < gap * gap * 2f || tail < gap * gap * .10f) return false;
        return clefCounterEyes(seen, w, h, top, staffBottom, gap, true) == 7;
    }

    /** A printed rule can close the left eye while the clef mask leaves it open. */
    static boolean matchesRuleClosedReduced(byte[] labels, byte[] gray, int width, int height,
            int left, int top, int right, int bottom, float staffBottom, float gap) {
        int w = right - left + 1, h = bottom - top + 1;
        if (gap < 12 || gap > 28 || left < 0 || right >= width || top < 0 || bottom >= height
                || w < gap * 1.65f || w > gap * 2.15f || h < gap * 4.9f || h > gap * 5.65f
                || Math.abs(top - (staffBottom - gap * 4)) > gap * .32f
                || bottom - staffBottom < gap || bottom - staffBottom > gap * 1.45f) return false;
        var before = reducedClefRules(gray, width, height, left, -1, staffBottom, gap);
        var after = reducedClefRules(gray, width, height, right, 1, staffBottom, gap);
        if (before == null || after == null || Math.abs(before[0] - after[0]) > gap * .22f
                || Math.abs(before[1] - after[1]) > gap * .08f) return false;
        float localBottom = (before[0] + after[0]) * .5f;
        float localGap = (before[1] + after[1]) * .5f;
        for (int threshold : new int[] {175, 190}) {
            boolean[] clefInk = new boolean[w * h], paperInk = new boolean[w * h];
            int mask = 0;
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int at = (top + y) * width + left + x;
                    if ((gray[at] & 255) >= threshold) continue;
                    byte label = labels[at];
                    if (label == OmrMeasurePostProcessor.NOTEHEAD) return false;
                    boolean isClef = label == OmrMeasurePostProcessor.CLEF_OR_KEY;
                    if (isClef) mask++;
                    clefInk[y * w + x] = isClef || label == OmrMeasurePostProcessor.SYMBOL;
                    paperInk[y * w + x] = true;
                }
            }
            if (mask >= localGap * localGap * 2.4f
                    && (clefCounterEyes(clefInk, w, h, top, localBottom, localGap, true) & 5) == 5
                    && (clefCounterEyes(paperInk, w, h, top, localBottom, localGap, true) & 2) != 0)
                return true;
        }
        return false;
    }

    static boolean matchesFragmentedReturn(byte[] labels, byte[] gray, int width, int height,
            int left, int bodyTop, int right, int bottom, int capTop, int capRight,
            float staffBottom, float gap) {
        if (labels == null || gray == null || gray.length != (long) width * height
                || labels.length != gray.length || gap < 12 || gap > 28
                || left <= 0 || capTop < 0 || capRight >= width || bottom >= height) return false;
        var a = PrintedDirectionStaff.printedRules(gray, width, height, left - .8f * gap, staffBottom, gap);
        var b = PrintedDirectionStaff.printedRules(gray, width, height, right + .35f * gap, staffBottom, gap);
        if (a == null || b == null || Math.abs(a[0] - b[0]) > gap * .18f
                || Math.abs(a[1] - b[1]) > gap * .08f || Math.abs(a[0] - staffBottom) > gap * .38f)
            return false;
        float localBottom = (a[0] + b[0]) * .5f;
        float localGap = (a[1] + b[1]) * .5f;
        int top = Math.round(localBottom - localGap * 4.32f);
        int seam = Math.round((left + right) * .5f + localGap * .40f);
        int w = right - left + 1, h = bottom - top + 1;
        if (top <= capTop || bodyTop < top || bottom - localBottom < .75f * localGap
                || bottom - localBottom > 1.45f * localGap
                || w < localGap * 1.65f || w > localGap * 2.4f
                || h < localGap * 4.75f || h > localGap * 5.75f) return false;

        // Verify the upright outside the crown on rows above the clef, before leaving it out of the mask.
        boolean shaft = false;
        for (int x = seam + 1; x <= capRight && !shaft; x++) {
            int dark = 0;
            for (int y = capTop; y < top; y++) {
                int at = y * width + x;
                if (labels[at] == OmrMeasurePostProcessor.CLEF_OR_KEY && (gray[at] & 255) < 175) dark++;
            }
            shaft = dark >= localGap * .8f && dark >= (top - capTop) * .78f;
        }
        if (!shaft) return false;
        boolean[] seen = new boolean[w * h];
        int body = 0, tail = 0;
        for (int y = top; y <= bottom; y++)
            for (int x = left; x <= right; x++) {
                if (y < bodyTop && x > seam) continue;
                int at = y * width + x;
                if ((gray[at] & 255) >= 175) continue;
                byte label = labels[at];
                if (label == OmrMeasurePostProcessor.NOTEHEAD || label == OmrMeasurePostProcessor.STEM_OR_REST)
                    return false;
                if (label == OmrMeasurePostProcessor.CLEF_OR_KEY) {
                    body++;
                    if (y > localBottom + localGap * .42f && x < (left + right) * .5f) tail++;
                }
                seen[(y - top) * w + x - left] = label == OmrMeasurePostProcessor.CLEF_OR_KEY
                        || label == OmrMeasurePostProcessor.SYMBOL;
            }
        return body >= localGap * localGap * 2.35f && tail >= localGap * localGap * .10f
                && clefCounterEyes(seen, w, h, top, localBottom, localGap, true, true) == 3;
    }

    private static int clefCounterEyes(boolean[] seen, int w, int h, int top, float staffBottom,
            float gap, boolean reduced) {
        return clefCounterEyes(seen, w, h, top, staffBottom, gap, reduced, false);
    }

    private static int clefCounterEyes(boolean[] seen, int w, int h, int top, float staffBottom,
            float gap, boolean reduced, boolean fragmented) {
        int[] queue = new int[seen.length];
        int eyes = 0;
        float mid = (w - 1) * .5f;
        for (int origin = 0; origin < seen.length; origin++) {
            if (seen[origin]) continue;
            seen[origin] = true;
            queue[0] = origin;
            int count = 1, sumX = 0, sumY = 0, minY = h, maxY = -1;
            int minX = w, maxX = -1;
            boolean open = false;
            for (int i = 0; i < count; i++) {
                int at = queue[i], x = at % w, y = at / w;
                sumX += x;
                sumY += y;
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
                open |= x == 0 || x == w - 1 || y == 0 || y == h - 1;
                if (x > 0) count = visit(seen, queue, count, at - 1);
                if (x + 1 < w) count = visit(seen, queue, count, at + 1);
                if (y > 0) count = visit(seen, queue, count, at - w);
                if (y + 1 < h) count = visit(seen, queue, count, at + w);
            }
            if (open || count < gap * gap * (reduced ? .12f : .16f)
                    || maxY - minY < gap * (reduced ? .44f : .55f)) continue;
            float cx = sumX / (float) count, cy = top + sumY / (float) count;
            if (fragmented) {
                float aboveBottom = staffBottom - cy;
                if (cx > mid && aboveBottom >= gap * 2.8f && aboveBottom <= gap * 3.55f
                        && maxY - minY >= gap * .65f && count >= gap * gap * .17f) eyes |= 1;
                if (Math.abs(cx - mid) <= gap * .37f && aboveBottom >= gap * .55f
                        && aboveBottom <= gap * 1.28f && maxY - minY >= gap * 1.45f
                        && maxX - minX >= gap * .85f && count >= gap * gap * .85f) eyes |= 2;
            } else if (reduced) {
                if (cx > mid && cy - top >= gap * .45f && cy - top <= gap * 1.22f) eyes |= 1;
                float aboveBottom = staffBottom - cy;
                if (aboveBottom < gap * .34f || aboveBottom > gap * 1.22f) continue;
                if (cx < mid - gap * .08f) eyes |= 2;
                if (cx > mid + gap * .15f) eyes |= 4;
            } else {
                if (cx > mid && cy > staffBottom - gap * 3.7f && cy < staffBottom - gap * 2.8f)
                    eyes |= 1;
                if (cy < staffBottom - gap * .45f && cy > staffBottom - gap * 1.35f) {
                    if (cx < mid - gap * .12f && maxY - minY > gap * 1.25f) eyes |= 2;
                    if (cx > mid + gap * .15f) eyes |= 4;
                }
            }
        }
        return eyes;
    }

    private static float[] reducedClefRules(byte[] gray, int width, int height, int edge, int direction,
            float staffBottom, float gap) {
        // A close repeat or next stem can cover one of the two rail sample columns.
        for (float offset : new float[] {1, 2.4f}) {
            var rules = PrintedDirectionStaff.printedRules(
                    gray, width, height, edge + direction * offset * gap, staffBottom, gap);
            if (rules != null && Math.abs(rules[0] - staffBottom) <= gap * .35f
                    && Math.abs(rules[1] - gap) <= gap * .12f) return rules;
        }
        return null;
    }


    private static int visit(boolean[] seen, int[] queue, int count, int at) {
        if (seen[at]) return count;
        seen[at] = true;
        queue[count] = at;
        return count + 1;
    }
}
