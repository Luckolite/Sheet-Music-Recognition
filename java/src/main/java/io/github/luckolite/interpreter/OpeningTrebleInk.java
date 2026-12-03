// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;

/** Recovers a complete G-clef body between a proved opening rule and paired meter. */
final class OpeningTrebleInk {
    private OpeningTrebleInk() {}

    static byte[] normalize(byte[] labels, byte[] gray, int width, int height, float opening,
            PairedOpeningFourInk.Bounds meter) {
        float gap = meter.gap(), first = meter.upper();
        int left = Math.round(opening + .38f * gap), right = Math.round(meter.left() - .29f * gap);
        int top = Math.round(first - 1.95f * gap), bottom = Math.round(first + 6.35f * gap);
        int w = right - left, h = bottom - top;
        if (left < 0 || right > width || top < 0 || bottom > height || w < gap * 2.65f || w > gap * 4.1f)
            return labels;

        boolean[] ink = clefInk(gray, width, left, top, w, h, first, gap, 155);
        boolean[] seen = new boolean[ink.length];
        int[] queue = new int[ink.length], body = new int[0];
        for (int i = 0; i < ink.length; i++) {
            if (!ink[i] || seen[i]) continue;
            int size = flood(ink, seen, queue, i, w, h, true);
            if (size > body.length) body = Arrays.copyOf(queue, size);
        }
        if (body.length < gap * gap * 4f || body.length > gap * gap * 9f) return labels;
        var box = bounds(body, body.length, w, h);
        if (box.touches(w, h) || box.width() < gap * 2.3f || box.width() > gap * 3.4f
                || box.height() < gap * 5.9f || box.height() > gap * 7.7f
                || top + box.top < first - gap * 1.75f || top + box.top > first - gap * .65f
                || top + box.bottom < first + gap * 4.6f || top + box.bottom > first + gap * 5.9f)
            return labels;

        boolean[] contour = new boolean[ink.length];
        for (int i : body) contour[i] = true;
        if (!pairedCounters(contour, seen, queue, w, h, top, first, gap)) return labels;

        byte[] result = labels.clone();
        for (int i : body) result[(top + i / w) * width + left + i % w] = OmrMeasurePostProcessor.CLEF_OR_KEY;
        return result;
    }

    static boolean[] clefInk(byte[] gray, int width, int left, int top, int w, int h,
            float first, float gap, int grayLimit) {
        boolean[] ink = new boolean[w * h];
        int support = Math.max(2, Math.round(gap * .10f));
        for (int y = 0; y < h; y++) {
            float phase = (top + y - first) / gap;
            int rule = Math.round(phase);
            boolean atRail = rule >= 0 && rule <= 4 && Math.abs(phase - rule) <= .165f;
            for (int x = 0; x < w; x++) {
                int at = (top + y) * width + left + x;
                ink[y * w + x] = (gray[at] & 255) < grayLimit
                        && (!atRail || y >= support && y + support < h
                                && ((gray[at - support * width] & 255) < grayLimit
                                        || (gray[at + support * width] & 255) < grayLimit));
            }
        }
        return ink;
    }

    private static boolean pairedCounters(boolean[] contour, boolean[] seen, int[] queue,
            int w, int h, int top, float first, float gap) {
        Arrays.fill(seen, false);
        Box crown = null, curl = null;
        for (int i = 0; i < contour.length; i++) {
            if (contour[i] || seen[i]) continue;
            int size = flood(contour, seen, queue, i, w, h, false);
            if (size < gap * gap * .25f || size > gap * gap * 2.8f) continue;
            var hole = bounds(queue, size, w, h);
            if (hole.touches(w, h)) continue;
            float phase = (top + hole.centerY() - first) / gap;
            if (phase >= -.55f && phase <= .65f && hole.width() >= gap * .4f && hole.width() <= gap * 1.05f
                    && hole.height() >= gap * .65f && hole.height() <= gap * 1.6f) {
                if (crown != null) return false;
                crown = hole;
            }
            if (phase >= 1.75f && phase <= 3.5f && size >= gap * gap * .65f
                    && hole.width() >= gap * .85f && hole.width() <= gap * 2f
                    && hole.height() >= gap * 1.2f && hole.height() <= gap * 3.1f) {
                if (curl != null) return false;
                curl = hole;
            }
        }
        return crown != null && curl != null && crown.centerX() - curl.centerX() >= gap * .40f;
    }

    static int flood(boolean[] mask, boolean[] seen, int[] queue, int seed, int w, int h, boolean ink) {
        seen[seed] = true;
        queue[0] = seed;
        int size = 1;
        for (int at = 0; at < size; at++) {
            int x = queue[at] % w, y = queue[at] / w;
            for (int ny = Math.max(0, y - 1); ny <= Math.min(h - 1, y + 1); ny++)
                for (int nx = Math.max(0, x - 1); nx <= Math.min(w - 1, x + 1); nx++) {
                    if (!ink && nx != x && ny != y) continue;
                    int next = ny * w + nx;
                    if (!seen[next] && mask[next] == ink) {
                        seen[next] = true;
                        queue[size++] = next;
                    }
                }
        }
        return size;
    }

    record Box(int left, int top, int right, int bottom) {
        int width() { return right - left + 1; }
        int height() { return bottom - top + 1; }
        float centerX() { return (left + right) * .5f; }
        float centerY() { return (top + bottom) * .5f; }
        boolean touches(int w, int h) { return left == 0 || top == 0 || right == w - 1 || bottom == h - 1; }
    }

    static Box bounds(int[] pixels, int size, int w, int h) {
        int left = w, right = -1, top = h, bottom = -1;
        for (int i = 0; i < size; i++) {
            int x = pixels[i] % w, y = pixels[i] / w;
            left = Math.min(left, x);
            right = Math.max(right, x);
            top = Math.min(top, y);
            bottom = Math.max(bottom, y);
        }
        return new Box(left, top, right, bottom);
    }
}
