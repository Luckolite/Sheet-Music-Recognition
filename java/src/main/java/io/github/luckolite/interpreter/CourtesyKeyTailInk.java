// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Physical proof used only after independent key recognition in an empty system tail. */
final class CourtesyKeyTailInk {
    static boolean matches(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            int left,
            int right,
            int top,
            float gap) {
        return matches(labels, gray, width, height, left, right, top, gap, width, false, false);
    }

    static boolean matchesBeforeRepeat(
            byte[] labels, byte[] gray, int width, int height,
            int left, int right, int top, float gap) {
        return matches(labels, gray, width, height, left, right, top, gap, right + 1, false, false);
    }

    /** A terminal double rule followed only by key ink may carry a wider accidental chain. */
    static boolean matchesTerminal(
            byte[] labels, byte[] gray, int width, int height,
            int left, int right, int top, float gap) {
        return matches(labels, gray, width, height, left, right, top, gap, width, true, false);
    }

    static boolean matchesSourceOwned(
            byte[] labels, byte[] gray, int width, int height, int left, int right, int top, float gap) {
        return matches(labels, gray, width, height, left, right, top, gap, width, false, true);
    }

    private static boolean matches(
            byte[] labels, byte[] gray, int width, int height,
            int left, int right, int top, float gap, int limit, boolean terminal, boolean sourceOwned) {
        if (labels == null
                || gray == null
                || labels.length != (long) width * height
                || gray.length != labels.length
                || !Float.isFinite(gap)
                || gap < 6
                || left < 0
                || right >= width
                || right - left < gap
                || right - left > (terminal ? 8 : 6) * gap) return false;
        int bottom = Math.round(top + 4 * gap),
                hi = Math.max(0, Math.round(top - 2 * gap)),
                lo = Math.min(height - 1, Math.round(bottom + 2 * gap));
        if (top < 0 || bottom >= height) return false;
        int count = 0, first = -1, last = -1, lastEnd = -1;
        boolean in = false;
        for (int x = Math.max(0, Math.round(left - 1.3f * gap));
                x <= Math.min(width - 1, Math.round(left + .3f * gap));
                x++) {
            int hits = 0;
            for (int y = top; y <= bottom; y++) if ((gray[y * width + x] & 255) < 165) hits++;
            boolean bar = hits >= (bottom - top + 1) * .94f;
            if (bar && !in) {
                count++;
                if (first < 0) first = x;
                last = x;
            }
            if (bar) lastEnd = x;
            in = bar;
        }
        if (count != 2 || last - first < gap * .2f || last - first > gap * 1.3f) return false;
        // Reuse the finished rule counter for the optional symbol-area proof.
        if (CourtesyKeyInkPolicy.LIMITS_SYMBOL_AREA) count = 0;
        int key = 0, unowned = 0;
        int start = Math.max(left, Math.round(lastEnd + gap * .25f));
        for (int y = hi; y <= lo; y++)
            for (int x = start; x < limit; x++) {
                byte label = labels[y * width + x];
                int tone = gray[y * width + x] & 255;
                // Keep faint head evidence and exclude symbol labels on unprinted paper.
                if (label == 2 && (!sourceOwned || tone < 230)) return false;
                if (CourtesyKeyInkPolicy.LIMITS_SYMBOL_AREA) {
                    if (!sourceOwned || tone < 180) {
                        if (label == 3) key++;
                        if (label == 5) count++;
                    }
                } else if (label == 3 && (!sourceOwned || tone < 180)) {
                    key++;
                }
                if (tone >= 180) continue;
                boolean owned = false;
                for (int yy = Math.max(0, y - 1); yy <= Math.min(height - 1, y + 1) && !owned; yy++)
                    for (int xx = Math.max(0, x - 1); xx <= Math.min(width - 1, x + 1); xx++) {
                        byte q = labels[yy * width + xx];
                        if (q == 3 || q == 4 || q == 5) {
                            owned = true;
                            break;
                        }
                    }
                if (!owned && ++unowned > gap * gap * .15f) return false;
            }
        // An accidental can be split between the key and generic symbol labels.
        // Prove ownership for each physical component before admitting the preview.
        return key >= gap * gap * .5f
                && (!CourtesyKeyInkPolicy.LIMITS_SYMBOL_AREA || count < gap * gap)
                && accidentalComponents(labels, gray, width, start, limit, hi, lo, top, gap);
    }

    /** Once staff lines are masked, each substantial ink fragment needs accidental ownership. */
    private static boolean accidentalComponents(
            byte[] labels, byte[] gray, int width, int left, int limit, int hi, int lo, int top, float gap) {
        int columns = limit - left, rows = lo - hi + 1;
        boolean[] ink = new boolean[columns * rows], seen = new boolean[columns * rows];
        int[] queue = new int[ink.length];
        if (CourtesyKeyInkPolicy.STRIPS_LABELLED_RULE_EDGES) {
            for (int y = hi; y <= lo; y++) {
                float row = (y - top) / gap;
                int rule = Math.round(row);
                boolean staffBand = rule >= 0 && rule <= 4;
                float distance = Math.abs(y - (top + rule * gap));
                if (staffBand && distance <= Math.max(1, Math.round(gap * .14f))) continue;
                int coreOffset = y < top + rule * gap ? width : -width;
                for (int x = left; x < limit; ) {
                    if ((gray[y * width + x] & 255) >= 180) {
                        x++;
                        continue;
                    }
                    int first = x++;
                    while (x < limit && (gray[y * width + x] & 255) < 180) x++;
                    // A continuous outer pixel row can sit just beyond the staff
                    // mask. Its adjacent, labelled core proves the same rule.
                    if (staffBand && distance <= gap * .30f && x - first >= gap * 2
                            && staffCore(labels, gray, y * width + coreOffset, first, x)) continue;
                    java.util.Arrays.fill(ink, (y - hi) * columns + first - left, (y - hi) * columns + x - left, true);
                }
            }
        } else {
            for (int y = hi; y <= lo; y++) {
                boolean line = false;
                for (int i = 0; i < 5; i++)
                    if (Math.abs(y - (top + i * gap)) <= Math.max(1, Math.round(gap * .14f)))
                        line = true;
                if (line) continue;
                for (int x = left; x < limit; x++)
                    ink[(y - hi) * columns + x - left] = (gray[y * width + x] & 255) < 180;
            }
        }
        for (int seed = 0; seed < ink.length; seed++) {
            if (!ink[seed] || seen[seed]) continue;
            int count = 1, take = 0, key = 0;
            queue[0] = seed;
            seen[seed] = true;
            while (take < count) {
                int at = queue[take++], x = at % columns, y = at / columns;
                if (labels[(y + hi) * width + x + left] == 3) key++;
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int xx = x + dx, yy = y + dy;
                        if (xx < 0 || xx >= columns || yy < 0 || yy >= rows) continue;
                        int next = yy * columns + xx;
                        if (ink[next] && !seen[next]) {
                            seen[next] = true;
                            queue[count++] = next;
                        }
                    }
            }
            if (count >= Math.max(4, gap * gap * .03f) && key < count * .2f) return false;
        }
        return true;
    }
    private static boolean staffCore(
            byte[] labels, byte[] gray, int row, int start, int end) {
        if (row < 0 || row + end > gray.length) return false;
        int supported = 0;
        for (int x = start; x < end; x++)
            if (labels[row + x] == OmrMeasurePostProcessor.STAFF && (gray[row + x] & 255) < 180)
                supported++;
        return supported >= (end - start) * .6f;
    }
}
