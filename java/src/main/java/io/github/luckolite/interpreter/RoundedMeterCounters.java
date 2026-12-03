// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;

/** Repeated curved enclosed counters identify rounded stacked meter digits, not a double bar. */
final class RoundedMeterCounters {
    private record Pocket(float x, float y, int left, int right, boolean curved) {}

    static boolean matches(
            byte[] gray, int width, int height, int column, int top, int bottom, float gap) {
        if (gray == null || gray.length != (long) width * height || gap < 6) return false;
        int left = Math.max(0, Math.round(column - gap * 1.5f)),
                right = Math.min(width - 1, Math.round(column + gap * 1.5f));
        int first = Math.max(0, Math.round(top - gap * .2f)),
                last = Math.min(height - 1, Math.round(bottom + gap * .2f));
        int w = right - left + 1, h = last - first + 1;
        if (w < 5 || h < 10) return false;
        int stride = w + 2;
        int firstSeed = MeterCounterFlood.nextRoof(gray, width, left, first, w, h, 0);
        if (firstSeed < 0) return false;
        byte[] paper = MeterCounterFlood.paperMask(gray, width, left, first, w, h);
        var queue = new MeterCounterFlood(w, h);
        int[] rows = new int[h], leftEdges = new int[h], rightEdges = new int[h];
        var pockets = new ArrayList<Pocket>();
        for (int seed = firstSeed; seed >= 0;
                seed = MeterCounterFlood.nextRoof(gray, width, left, first, w, h, seed + 1)) {
            if (paper[seed] == 0) continue;
            queue.drain(paper, stride, seed);
            int write = queue.area;
            if (write < gap * gap * .06f || write > gap * gap * .65f) continue;
            int minX = w, maxX = -1, minY = h, maxY = -1;
            Arrays.fill(rows, 0);
            Arrays.fill(leftEdges, w);
            Arrays.fill(rightEdges, -1);
            for (int index = 0; index < queue.boundCount; index += 2) {
                int at = queue.runBounds[index], x = at % stride - 1, y = at / stride - 1;
                int length = queue.runBounds[index + 1] - at + 1, lastX = x + length - 1;
                rows[y] += length;
                leftEdges[y] = Math.min(leftEdges[y], x);
                rightEdges[y] = Math.max(rightEdges[y], lastX);
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, lastX);
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
            }
            int cw = maxX - minX + 1, ch = maxY - minY + 1;
            if (minX == 0
                    || maxX == w - 1
                    || minY == 0
                    || maxY == h - 1
                    || cw < gap * .2f
                    || cw > gap * 1.1f
                    || ch < gap * .25f
                    || ch > gap * .9f) continue;
            int peak = 0;
            for (int y = minY + 1; y < maxY; y++) peak = Math.max(peak, rows[y]);
            // A barline beside a wavy stroke encloses pockets with one straight edge.
            // A rounded digit needs independent curvature on both sides of its counter.
            int leftMin = w, leftMax = -1, rightMin = w, rightMax = -1;
            for (int y = minY; y <= maxY; y++) {
                leftMin = Math.min(leftMin, leftEdges[y]);
                leftMax = Math.max(leftMax, leftEdges[y]);
                rightMin = Math.min(rightMin, rightEdges[y]);
                rightMax = Math.max(rightMax, rightEdges[y]);
            }
            boolean curved =
                    peak - Math.min(rows[minY], rows[maxY]) >= Math.max(3, Math.round(gap * .18f))
                            && leftMax - leftMin >= Math.max(1, Math.round(gap * .08f))
                            && rightMax - rightMin >= Math.max(1, Math.round(gap * .08f));
            pockets.add(
                    new Pocket(
                            left + (minX + maxX) * .5f,
                            first + (minY + maxY) * .5f,
                            left + minX,
                            left + maxX,
                            curved));
        }
        if (pockets.size() < 3
                || pockets.size() > 5
                || pockets.stream().filter(Pocket::curved).count() < 3) return false;
        float minX = Float.MAX_VALUE, maxX = -1, minY = Float.MAX_VALUE, maxY = -1;
        for (var p : pockets) {
            minX = Math.min(minX, p.x());
            maxX = Math.max(maxX, p.x());
            minY = Math.min(minY, p.y());
            maxY = Math.max(maxY, p.y());
        }
        float middle = (top + bottom) * .5f;
        return maxX - minX <= gap * .5f
                && maxY - minY >= gap * 2
                && minY < middle - gap * .4f
                && maxY > middle + gap * .4f
                && Math.abs((minX + maxX) * .5f - column) <= gap * .85f;
    }

    /**
     * Independent optical support for a 6 above an 8 after measured staff-rule removal.
     * Both levels must retain the lower six bowl and the two vertically aligned eight bowls.
     */
    static boolean sixEightTopology(int[] pixels, int width, int height, float firstLine, float gap) {
        return sixEightTopology(pixels, width, height, firstLine, gap, false);
    }

    /** A closed engraved six crown requires a visible shoulder offset as well as its bowls. */
    static boolean engravedSixEightTopology(int[] pixels, int width, int height, float firstLine, float gap) {
        if (!sixEightTopology(pixels, width, height, firstLine, gap, true)) return false;
        float upper = crownOffset(pixels, width, height, firstLine, gap);
        float lower = crownOffset(pixels, width, height, firstLine + 2 * gap, gap);
        return upper >= gap * .10f && upper - Math.abs(lower) >= gap * .08f;
    }

    private static float crownOffset(int[] pixels, int width, int height, float top, float gap) {
        float crown = sixEightInkCenter(pixels, width, height, top, top + gap * .34f);
        float shoulder = sixEightInkCenter(pixels, width, height, top + gap * .41f, top + gap * .69f);
        return crown - shoulder;
    }

    private static boolean sixEightTopology(
            int[] pixels, int width, int height, float firstLine, float gap, boolean engraved) {
        if (gap < 8 || gap > 32 || width < gap || width > gap * 3.2f
                || height < gap * 3.8f || height > gap * 5.5f || pixels.length != width * height)
            return false;
        byte[] mask = new byte[pixels.length];
        for (int threshold : new int[] {175, 185}) {
            for (int i = 0; i < pixels.length; i++)
                mask[i] = (byte) ((pixels[i] & 255) >= threshold ? 255 : 0);
            if (!sixEightCounters(mask, width, height, firstLine, gap, engraved)) return false;
        }
        return true;
    }

    private static boolean sixEightCounters(
            byte[] mask, int width, int height, float firstLine, float gap, boolean engraved) {
        int stride = width + 2;
        int seed = MeterCounterFlood.nextRoof(mask, width, 0, 0, width, height, 0);
        if (seed < 0) return false;
        var paper = MeterCounterFlood.paperMask(mask, width, 0, 0, width, height);
        var flood = new MeterCounterFlood(width, height);
        int[] area = new int[engraved ? 4 : 3];
        float[] centerX = new float[area.length];
        for (; seed >= 0; seed = MeterCounterFlood.nextRoof(mask, width, 0, 0, width, height, seed + 1)) {
            if (paper[seed] == 0) continue;
            flood.drain(paper, stride, seed);
            if (flood.area < gap * gap * .045f || flood.area > gap * gap * .62f) continue;
            int left = width, right = -1, top = height, bottom = -1;
            for (int r = 0; r < flood.boundCount; r += 2) {
                int start = flood.runBounds[r], end = flood.runBounds[r + 1];
                left = Math.min(left, start % stride - 1);
                right = Math.max(right, end % stride - 1);
                top = Math.min(top, start / stride - 1);
                bottom = Math.max(bottom, start / stride - 1);
            }
            if (left <= 0 || right >= width - 1 || top <= 0 || bottom >= height - 1
                    || right - left + 1 < gap * .16f || right - left + 1 > gap * .92f
                    || bottom - top + 1 < gap * .16f || bottom - top + 1 > gap * .96f) continue;
            float y = ((top + bottom) * .5f - firstLine) / gap;
            int bowl = y >= .94f && y <= 1.65f ? 0
                    : y >= 1.98f && y <= 2.68f ? 1
                    : y >= 2.94f && y <= 3.73f ? 2
                    : engraved && y >= .26f && y <= .72f ? 3 : -1;
            if (bowl < 0 || area[bowl] != 0) return false;
            area[bowl] = flood.area;
            centerX[bowl] = (left + right) * .5f;
        }
        if (area[0] == 0 || area[1] == 0 || area[2] == 0) return false;
        if (engraved) {
            if (area[3] == 0 || area[0] < area[3] * 1.20f
                    || area[2] < area[1] * .8f || area[2] > area[1] * 2f) return false;
        } else if (area[2] < area[1] * 1.4f || area[2] < area[0] * 1.10f) return false;
        float left = centerX[0], right = left;
        for (float center : centerX) {
            left = Math.min(left, center);
            right = Math.max(right, center);
        }
        return right - left <= gap * .35f
                && Math.abs((left + right) * .5f - width * .5f) <= gap * .55f;
    }

    static float sixEightInkCenter(int[] pixels, int width, int height, float top, float bottom) {
        int rows = 0;
        float centers = 0;
        for (int y = Math.max(0, (int) Math.ceil(top)); y < Math.min(height, bottom); y++) {
            int count = 0, sum = 0;
            for (int x = 0; x < width; x++) {
                if ((pixels[y * width + x] & 255) >= 140) continue;
                count++;
                sum += x;
            }
            if (count < width * .12f || count > width * .80f) continue;
            centers += sum / (float) count;
            rows++;
        }
        return rows < 2 ? Float.NaN : centers / rows;
    }
}
