// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;

/** Owns a fragmented opening F-clef and the joined rule immediately to its left. */
final class OpeningBassInk {
    private OpeningBassInk() {}

    private record Piece(OpeningTrebleInk.Box box, int[] pixels) {}

    static byte[] normalize(byte[] labels, byte[] gray, int width, int height, float opening,
            PairedOpeningFourInk.Bounds meter) {
        float gap = meter.gap(), first = meter.lower();
        int left = Math.round(opening + gap * .38f), right = Math.round(meter.left() - gap * .29f);
        int top = Math.round(first - gap * .36f), bottom = Math.round(first + gap * 4.5f);
        int w = right - left, h = bottom - top;
        if (left < 0 || right > width || top < 0 || bottom > height || w < gap * 2.7f || w > gap * 4.1f)
            return labels;
        boolean[] ink = OpeningTrebleInk.clefInk(gray, width, left, top, w, h, first, gap, 135);
        var pieces = new ArrayList<Piece>();
        int[] queue = new int[ink.length];
        boolean[] seen = new boolean[ink.length];
        Piece curl = null;
        for (int i = 0; i < ink.length; i++) {
            if (!ink[i] || seen[i]) continue;
            int size = OpeningTrebleInk.flood(ink, seen, queue, i, w, h, true);
            if (size < gap * gap * .07f) continue;
            var box = OpeningTrebleInk.bounds(queue, size, w, h);
            if (box.touches(w, h)) continue;
            if (size >= gap * gap * 1.35f && size <= gap * gap * 3.2f
                    && box.width() >= gap * 1.65f && box.width() <= gap * 2.65f
                    && box.height() >= gap * 2.8f && box.height() <= gap * 3.8f
                    && Math.abs(top + box.top() - first) <= gap * .36f && box.left() <= gap * .55f) {
                if (curl != null) return labels;
                curl = new Piece(box, Arrays.copyOf(queue, size));
            } else pieces.add(new Piece(box, Arrays.copyOf(queue, size)));
        }
        if (curl == null || !bendsLeft(curl, w, top, first, gap)) return labels;

        Piece bulb = null, upperDot = null, lowerDot = null;
        for (var piece : pieces) {
            var box = piece.box();
            float y = (top + box.centerY() - first) / gap;
            float area = piece.pixels().length / (gap * gap);
            if (area >= .4f && area <= 1.05f && box.width() >= gap * .65f && box.width() <= gap * 1.25f
                    && box.height() >= gap * .7f && box.height() <= gap * 1.5f
                    && box.centerX() <= curl.box().centerX() - gap * .40f && y >= .55f && y <= 1.34f) {
                if (bulb != null) return labels;
                bulb = piece;
            }
            if (area > .29f || box.width() < gap * .23f || box.width() > gap * .68f
                    || box.height() < gap * .23f || box.height() > gap * .68f
                    || box.left() < curl.box().right() || box.right() > curl.box().right() + gap * .85f) continue;
            if (y >= .35f && y <= .78f) {
                if (upperDot != null) return labels;
                upperDot = piece;
            } else if (y >= 1.30f && y <= 1.78f) {
                if (lowerDot != null) return labels;
                lowerDot = piece;
            }
        }
        if (bulb == null || upperDot == null || lowerDot == null
                || Math.abs(upperDot.box().centerX() - lowerDot.box().centerX()) > gap * .16f) return labels;

        byte[] result = labels.clone();
        for (var piece : new Piece[] {curl, bulb, upperDot, lowerDot})
            for (int i : piece.pixels()) result[(top + i / w) * width + left + i % w] = OmrMeasurePostProcessor.CLEF_OR_KEY;
        clearOpeningRule(result, gray, width, height, opening, meter);
        return result;
    }

    /** The upper outline of a split bass clef still connects to its filled bulb. */
    static boolean linkedBulb(byte[] labels, byte[] gray, int width, int height,
            OpeningTrebleInk.Box head, int shoulderRight, float gap, int darkness) {
        int left = head.left() - Math.round(gap * .20f);
        int top = head.top() - Math.round(gap * 1.22f);
        int right = Math.min(shoulderRight, head.right() + Math.round(gap * 1.15f));
        int bottom = head.bottom();
        if (left < 0 || top < 0 || right >= width || bottom >= height) return false;
        int w = right - left + 1, h = bottom - top + 1;
        if (w < 1 || h < 1) return false;
        boolean[] ink = new boolean[w * h], seen = new boolean[ink.length];
        int[] queue = new int[ink.length];
        for (int y = top; y <= bottom; y++)
            for (int x = left; x <= right; x++) {
                int at = y * width + x;
                boolean inHead = y >= head.top() && x >= head.left() && x <= head.right();
                ink[(y - top) * w + x - left] = (gray[at] & 255) < darkness
                        && (inHead || labels[at] == OmrMeasurePostProcessor.CLEF_OR_KEY);
            }
        for (int y = head.top(); y <= bottom; y++)
            for (int x = head.left(); x <= head.right() && x <= right; x++) {
                int at = (y - top) * w + x - left;
                if (!ink[at] || seen[at]) continue;
                int size = OpeningTrebleInk.flood(ink, seen, queue, at, w, h, true);
                int shoulder = 0, rise = 0;
                for (int i = 0; i < size; i++) {
                    int dy = head.top() - (top + queue[i] / w);
                    if (dy <= 0) continue;
                    shoulder++;
                    rise = Math.max(rise, dy);
                }
                if (shoulder >= gap * gap * .10f && rise >= gap * .22f) return true;
            }
        return false;
    }

    private static boolean bendsLeft(Piece curl, int w, int top, float first, float gap) {
        int middle = 0, tail = 0, middleX = 0, tailX = 0;
        for (int i : curl.pixels()) {
            float y = (top + i / w - first) / gap;
            if (y >= .8f && y <= 1.95f) {
                middle++;
                middleX += i % w;
            } else if (y >= 2.9f) {
                tail++;
                tailX += i % w;
            }
        }
        return middle >= gap * gap * .30f && tail >= gap * gap * .11f
                && (float) middleX / middle - (float) tailX / tail >= gap * .70f;
    }

    private static void clearOpeningRule(byte[] labels, byte[] gray, int width, int height,
            float opening, PairedOpeningFourInk.Bounds meter) {
        float gap = meter.gap();
        int top = Math.max(0, Math.round(meter.upper())), end = Math.min(height - 1,
                Math.round(meter.lower() + 4 * gap));
        int left = Math.max(0, Math.round(opening - gap * .5f));
        int right = Math.min(width - 1, Math.round(opening + gap * .5f));
        int rule = -1, strength = 0;
        for (int x = left; x <= right; x++) {
            int dark = 0;
            for (int y = top; y <= end; y++) if ((gray[y * width + x] & 255) < 155) dark++;
            if (dark > strength && OmrMeasurePostProcessor.verticalRuleAt(gray, width, x, top, end, gap)) {
                rule = x;
                strength = dark;
            }
        }
        if (rule < 0) return;
        int windowTop = Math.max(0, Math.round(meter.lower() - gap * .3f));
        int windowBottom = Math.min(height - 1, Math.round(meter.lower() + 4.3f * gap));
        int windowLeft = Math.max(0, Math.round(rule - gap * .9f));
        int windowRight = Math.min(width - 1, Math.round(rule + gap * .9f));
        int w = windowRight - windowLeft + 1, h = windowBottom - windowTop + 1;
        boolean[] heads = new boolean[w * h], seen = new boolean[heads.length];
        int[] queue = new int[heads.length];
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++)
                heads[y * w + x] = labels[(windowTop + y) * width + windowLeft + x] == OmrMeasurePostProcessor.NOTEHEAD;
        for (int i = 0; i < heads.length; i++) {
            if (!heads[i] || seen[i]) continue;
            int count = OpeningTrebleInk.flood(heads, seen, queue, i, w, h, true);
            var body = OpeningTrebleInk.bounds(queue, count, w, h);
            if (body.touches(w, h) || body.width() > gap || body.height() > gap * 1.7f
                    || Math.abs(windowLeft + body.centerX() - rule) > gap * .45f) continue;
            int onRule = 0, independentInk = 0;
            for (int j = 0; j < count; j++) {
                int x = windowLeft + queue[j] % w, y = windowTop + queue[j] / w;
                if ((gray[y * width + x] & 255) >= 155) continue;
                if (Math.abs(x - rule) <= gap * .23f) onRule++;
                else {
                    float phase = (y - meter.lower()) / gap;
                    if (Math.abs(phase - Math.round(phase)) > .16f) independentInk++;
                }
            }
            // Clear the semantic halo only when its source ink belongs to the proved rule.
            if (onRule >= gap * gap * .055f && independentInk * 10 <= onRule)
                for (int j = 0; j < count; j++)
                    labels[(windowTop + queue[j] / w) * width + windowLeft + queue[j] % w] = 0;
        }
    }
}
