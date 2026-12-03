// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;

/** Printed numeral shapes and their ownership inside a multi-rest count crop. */
final class MultiRestCountGlyphs {
    private MultiRestCountGlyphs() {}

    static MeasureNumberReconciler.NumberToken scanCount(
            byte[] gray,
            int width,
            int height,
            int regionHeight,
            int left,
            int right,
            int top,
            int bottom) {
        int localWidth = right - left + 1, localHeight = bottom - top + 1;
        boolean[] visited = new boolean[localWidth * localHeight];
        int[] stack = new int[visited.length];
        MeasureNumberReconciler.NumberToken best = null;
        float restCenterX = (left + right) * .5f;
        float bestDistance = Float.MAX_VALUE;
        for (int origin = 0; origin < visited.length; origin++) {
            int originX = origin % localWidth, originY = origin / localWidth;
            if (visited[origin] || (gray[(top + originY) * width + left + originX] & 0xff) > 165)
                continue;
            int stackSize = 0;
            stack[stackSize++] = origin;
            visited[origin] = true;
            int area = 0, minX = right, maxX = left, minY = bottom, maxY = top;
            while (stackSize > 0) {
                int current = stack[--stackSize];
                int localX = current % localWidth, localY = current / localWidth;
                int x = left + localX, y = top + localY;
                area++;
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int nextX = localX + dx, nextY = localY + dy;
                        if ((dx == 0 && dy == 0)
                                || nextX < 0
                                || nextX >= localWidth
                                || nextY < 0
                                || nextY >= localHeight) continue;
                        int next = nextY * localWidth + nextX;
                        if (!visited[next]
                                && (gray[(top + nextY) * width + left + nextX] & 0xff) <= 165) {
                            visited[next] = true;
                            stack[stackSize++] = next;
                        }
                    }
            }
            int value =
                    looksLikeSix(gray, width, regionHeight, minX, maxX, minY, maxY)
                            ? 6
                            : looksLikeSeven(
                                            gray, width, regionHeight, area, minX, maxX, minY, maxY)
                                    ? 7
                                    : looksLikeEight(
                                                    gray,
                                                    width,
                                                    regionHeight,
                                                    minX,
                                                    maxX,
                                                    minY,
                                                    maxY)
                                            ? 8
                                            : looksLikeFour(
                                                            gray,
                                                            width,
                                                            regionHeight,
                                                            area,
                                                            minX,
                                                            maxX,
                                                            minY,
                                                            maxY)
                                                    ? (looksLikeNine(
                                                                    gray,
                                                                    width,
                                                                    regionHeight,
                                                                    minX,
                                                                    maxX,
                                                                    minY,
                                                                    maxY)
                                                            ? 9
                                                            : 4)
                                                    : looksLikeNine(
                                                                    gray,
                                                                    width,
                                                                    regionHeight,
                                                                    minX,
                                                                    maxX,
                                                                    minY,
                                                                    maxY)
                                                            ? 9
                                                            : looksLikeThree(
                                                                            gray,
                                                                            width,
                                                                            regionHeight,
                                                                            area,
                                                                            minX,
                                                                            maxX,
                                                                            minY,
                                                                            maxY)
                                                                    ? 3
                                                                    : looksLikeTwo(
                                                                                    gray,
                                                                                    width,
                                                                                    regionHeight,
                                                                                    area,
                                                                                    minX,
                                                                                    maxX,
                                                                                    minY,
                                                                                    maxY)
                                                                            ? 2
                                                                            : 0;
            if (value == 0 || !isolatedCountGlyph(gray, width, height, minX, maxX, minY, maxY))
                continue;
            float distance = Math.abs((minX + maxX) * .5f - restCenterX);
            // A time-signature 4 can sit at the left edge of the opening measure. The count is
            // centered above the proven heavy rest bar, so evaluate every glyph and retain the
            // closest one rather than returning the first scan-order match.
            if (distance > localWidth * .36f || distance >= bestDistance) continue;
            bestDistance = distance;
            best =
                    new MeasureNumberReconciler.NumberToken(
                            value,
                            minX / (float) width,
                            minY / (float) height,
                            maxX / (float) width,
                            maxY / (float) height);
        }
        return best;
    }

    /** An eight has two enclosed white bowls stacked vertically; a notehead has only one. */
    private static boolean looksLikeEight(
            byte[] gray, int width, int regionHeight, int left, int right, int top, int bottom) {
        int w = right - left + 1, h = bottom - top + 1;
        if (h < regionHeight * .13f || h > regionHeight * .48f || w < h * .4f || w > h * .95f)
            return false;
        boolean[] visited = new boolean[w * h];
        int[] stack = new int[w * h];
        List<Float> centers = new ArrayList<>();
        for (int origin = 0; origin < visited.length; origin++) {
            if (visited[origin]
                    || (gray[(top + origin / w) * width + left + origin % w] & 255) <= 165)
                continue;
            int size = 0, area = 0, sumY = 0;
            boolean edge = false;
            stack[size++] = origin;
            visited[origin] = true;
            while (size > 0) {
                int current = stack[--size], x = current % w, y = current / w;
                area++;
                sumY += y;
                edge |= x == 0 || x == w - 1 || y == 0 || y == h - 1;
                int next = current - 1;
                if (!(next < 0
                        || next >= visited.length
                        || Math.abs(next % w - x) + Math.abs(next / w - y) != 1
                        || visited[next]
                        || (gray[(top + next / w) * width + left + next % w] & 255) <= 165)) {
                    visited[next] = true;
                    stack[size++] = next;
                }
                next = current + 1;
                if (!(next < 0
                        || next >= visited.length
                        || Math.abs(next % w - x) + Math.abs(next / w - y) != 1
                        || visited[next]
                        || (gray[(top + next / w) * width + left + next % w] & 255) <= 165)) {
                    visited[next] = true;
                    stack[size++] = next;
                }
                next = current - w;
                if (!(next < 0
                        || next >= visited.length
                        || Math.abs(next % w - x) + Math.abs(next / w - y) != 1
                        || visited[next]
                        || (gray[(top + next / w) * width + left + next % w] & 255) <= 165)) {
                    visited[next] = true;
                    stack[size++] = next;
                }
                next = current + w;
                if (!(next < 0
                        || next >= visited.length
                        || Math.abs(next % w - x) + Math.abs(next / w - y) != 1
                        || visited[next]
                        || (gray[(top + next / w) * width + left + next % w] & 255) <= 165)) {
                    visited[next] = true;
                    stack[size++] = next;
                }
            }
            if (!edge && area >= w * h * .035f) centers.add(sumY / (float) area / h);
        }
        return centers.size() == 2 && centers.get(0) < .45f && centers.get(1) > .55f;
    }

    /** Standalone single-digit recognition must not read a letter or one digit from adjacent text. */
    private static boolean isolatedCountGlyph(
            byte[] gray, int width, int height, int left, int right, int top, int bottom) {
        int h = bottom - top + 1, margin = Math.max(2, Math.round(h * .38f));
        for (int direction : new int[] {-1, 1}) {
            int ink = 0;
            for (int y = Math.max(0, top); y <= Math.min(height - 1, bottom); y++)
                for (int dx = 1; dx <= margin; dx++) {
                    int x = direction < 0 ? left - dx : right + dx;
                    if (x >= 0 && x < width && (gray[y * width + x] & 255) <= 165) ink++;
                }
            if (ink > Math.max(2, Math.round(h * h * .035f))) return false;
        }
        return true;
    }

    /** A nine has one upper bowl and a right-hand tail that curves back left below it. */
    private static boolean looksLikeNine(
            byte[] gray, int width, int regionHeight, int left, int right, int top, int bottom) {
        int w = right - left + 1, h = bottom - top + 1;
        if (h < regionHeight * .13f || h > regionHeight * .48f || w < h * .4f || w > h * .95f)
            return false;
        boolean[] seen = new boolean[w * h];
        int[] queue = new int[w * h];
        int holes = 0;
        float holeY = 0;
        for (int i = 0; i < seen.length; i++) {
            if (seen[i] || (gray[(top + i / w) * width + left + i % w] & 255) <= 165) continue;
            int read = 0, size = 1, area = 0, sumY = 0;
            boolean edge = false;
            queue[0] = i;
            seen[i] = true;
            while (read < size) {
                int at = queue[read++], x = at % w, y = at / w;
                area++;
                sumY += y;
                edge |= x == 0 || x == w - 1 || y == 0 || y == h - 1;
                int next = at - 1;
                if (!(next < 0
                        || next >= seen.length
                        || seen[next]
                        || Math.abs(next % w - x) + Math.abs(next / w - y) != 1
                        || (gray[(top + next / w) * width + left + next % w] & 255) <= 165)) {
                    seen[next] = true;
                    queue[size++] = next;
                }
                next = at + 1;
                if (!(next < 0
                        || next >= seen.length
                        || seen[next]
                        || Math.abs(next % w - x) + Math.abs(next / w - y) != 1
                        || (gray[(top + next / w) * width + left + next % w] & 255) <= 165)) {
                    seen[next] = true;
                    queue[size++] = next;
                }
                next = at - w;
                if (!(next < 0
                        || next >= seen.length
                        || seen[next]
                        || Math.abs(next % w - x) + Math.abs(next / w - y) != 1
                        || (gray[(top + next / w) * width + left + next % w] & 255) <= 165)) {
                    seen[next] = true;
                    queue[size++] = next;
                }
                next = at + w;
                if (!(next < 0
                        || next >= seen.length
                        || seen[next]
                        || Math.abs(next % w - x) + Math.abs(next / w - y) != 1
                        || (gray[(top + next / w) * width + left + next % w] & 255) <= 165)) {
                    seen[next] = true;
                    queue[size++] = next;
                }
            }
            if (!edge && area >= w * h * .035f) {
                holes++;
                holeY = sumY / (float) area / h;
            }
        }
        if (holes != 1 || holeY > .45f) return false;
        int spine = 0, bottomWidth = 0;
        for (int x = Math.round(w * .55f); x < w; x++) {
            int count = 0;
            for (int y = Math.round(h * .3f); y <= Math.round(h * .8f); y++)
                if ((gray[(top + y) * width + left + x] & 255) <= 165) count++;
            spine = Math.max(spine, count);
        }
        for (int y = Math.round(h * .78f); y < h; y++) {
            int first = w, last = -1;
            for (int x = 0; x < w; x++)
                if ((gray[(top + y) * width + left + x] & 255) <= 165) {
                    first = Math.min(first, x);
                    last = x;
                }
            if (first < w * .4f) bottomWidth = Math.max(bottomWidth, last - first + 1);
        }
        return spine >= h * .45f && bottomWidth >= w * .6f;
    }

    /** A six has one lower bowl and a left spine curving right at its upper terminal. */
    private static boolean looksLikeSix(
            byte[] gray, int width, int regionHeight, int left, int right, int top, int bottom) {
        int w = right - left + 1, h = bottom - top + 1;
        if (h < regionHeight * .13f || h > regionHeight * .48f || w < h * .4f || w > h * .95f)
            return false;
        if (singleBowlCenter(gray, width, left, right, top, bottom) < .55f
                && !closedTerminalSix(gray, width, left, right, top, bottom)) return false;
        int leftSpine = 0, terminalX = 0, terminalInk = 0;
        for (int x = 0; x <= Math.round(w * .45f); x++) {
            int ink = 0;
            for (int y = Math.round(h * .20f); y <= Math.round(h * .80f); y++)
                if ((gray[(top + y) * width + left + x] & 255) <= 165) ink++;
            leftSpine = Math.max(leftSpine, ink);
        }
        for (int y = 0; y < Math.max(1, Math.round(h * .20f)); y++)
            for (int x = 0; x < w; x++)
                if ((gray[(top + y) * width + left + x] & 255) <= 165) {
                    terminalX += x;
                    terminalInk++;
                }
        return leftSpine >= h * .45f
                && terminalInk > 0
                && terminalX / (float) terminalInk >= w * .50f;
    }

    /** A closed terminal may add a second pocket to a six, but never a second outer waist. */
    private static boolean closedTerminalSix(
            byte[] gray, int width, int left, int right, int top, int bottom) {
        int w = right - left + 1, h = bottom - top + 1;
        int[] starts = new int[h], ends = new int[h];
        int minimum = w;
        for (int y = 0; y < h; y++) {
            starts[y] = w;
            ends[y] = -1;
            for (int x = 0; x < w; x++)
                if ((gray[(top + y) * width + left + x] & 255) <= 165) {
                    starts[y] = Math.min(starts[y], x);
                    ends[y] = x;
                }
            if (ends[y] < 0) return false;
            minimum = Math.min(minimum, starts[y]);
        }
        // A letter B has a straight left edge reaching its top and bottom, not this curved body.
        if (starts[0] <= minimum || starts[h - 1] <= minimum) return false;
        int[] hull = new int[h];
        int length = 0;
        for (int y = 0; y < h; y++) {
            while (length >= 2) {
                int a = hull[length - 2], b = hull[length - 1];
                long cross =
                        (long) (b - a) * (starts[y] - starts[a])
                                - (long) (starts[b] - starts[a]) * (y - a);
                if (cross > 0) break;
                length--;
            }
            hull[length++] = y;
        }
        // Exact digital convexity on the entire unilateral contour rejects a waist or spur.
        for (int j = 1; j < length; j++) {
            int a = hull[j - 1], b = hull[j], denominator = b - a;
            for (int y = a; y <= b; y++) {
                long numerator = (long) starts[a] * (b - y) + (long) starts[b] * (y - a);
                if (starts[y] != (numerator + denominator - 1) / denominator) return false;
            }
        }
        boolean[] seen = new boolean[w * h];
        int[] queue = new int[w * h];
        List<int[]> pockets = new ArrayList<>();
        for (int origin = 0; origin < seen.length; origin++) {
            if (seen[origin] || (gray[(top + origin / w) * width + left + origin % w] & 255) <= 165)
                continue;
            int read = 0, size = 1, area = 0, sumY = 0, minY = h, maxY = -1;
            boolean edge = false;
            queue[0] = origin;
            seen[origin] = true;
            while (read < size) {
                int at = queue[read++], x = at % w, y = at / w;
                area++;
                sumY += y;
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
                edge |= x == 0 || x == w - 1 || y == 0 || y == h - 1;
                for (int next : new int[] {at - 1, at + 1, at - w, at + w})
                    if (next >= 0
                            && next < seen.length
                            && !seen[next]
                            && Math.abs(next % w - x) + Math.abs(next / w - y) == 1
                            && (gray[(top + next / w) * width + left + next % w] & 255) > 165) {
                        seen[next] = true;
                        queue[size++] = next;
                    }
            }
            if (!edge) {
                if (area < w * h * .035f || pockets.size() == 2) return false;
                pockets.add(new int[] {area, sumY, minY, maxY});
            }
        }
        if (pockets.size() != 2) return false;
        int[] upper = pockets.get(0), lower = pockets.get(1);
        if (upper[1] / (float) upper[0] >= h * .45f
                || lower[1] / (float) lower[0] <= h * .55f
                || upper[3] >= lower[2]) return false;
        int upperRow = upper[1] / upper[0], lowerRow = lower[1] / lower[0];
        int rightLimit = Math.min(ends[upperRow], ends[lowerRow]);
        boolean rightWaist = false, reachesSpine = false;
        for (int y = upper[3] + 1; y < lower[2]; y++) {
            rightWaist |= ends[y] < rightLimit;
            reachesSpine |= starts[y] == minimum;
        }
        return rightWaist && reachesSpine;
    }

    private static float singleBowlCenter(
            byte[] gray, int width, int left, int right, int top, int bottom) {
        int w = right - left + 1, h = bottom - top + 1;
        boolean[] seen = new boolean[w * h];
        int[] queue = new int[w * h];
        int holes = 0;
        float center = -1;
        for (int origin = 0; origin < seen.length; origin++) {
            if (seen[origin] || (gray[(top + origin / w) * width + left + origin % w] & 255) <= 165)
                continue;
            int read = 0, size = 1, area = 0, sumY = 0;
            boolean edge = false;
            queue[0] = origin;
            seen[origin] = true;
            while (read < size) {
                int at = queue[read++], x = at % w, y = at / w;
                area++;
                sumY += y;
                edge |= x == 0 || x == w - 1 || y == 0 || y == h - 1;
                for (int next : new int[] {at - 1, at + 1, at - w, at + w})
                    if (next >= 0
                            && next < seen.length
                            && !seen[next]
                            && Math.abs(next % w - x) + Math.abs(next / w - y) == 1
                            && (gray[(top + next / w) * width + left + next % w] & 255) > 165) {
                        seen[next] = true;
                        queue[size++] = next;
                    }
            }
            if (!edge && area >= w * h * .035f) {
                holes++;
                center = sumY / (float) area / h;
            }
        }
        return holes == 1 ? center : -1;
    }

    /** A seven has a broad top stroke and a narrow descending diagonal, not a lower bowl. */
    private static boolean looksLikeSeven(
            byte[] gray,
            int width,
            int regionHeight,
            int area,
            int left,
            int right,
            int top,
            int bottom) {
        int w = right - left + 1, h = bottom - top + 1;
        if (h < regionHeight * .13f
                || h > regionHeight * .48f
                || w < h * .35f
                || w > h * 1.10f
                || area < w * h * .12f
                || area > w * h * .70f) return false;
        int topSpan = 0, lowerSpan = 0, upperX = -1, lowerX = -1, rightSpine = 0;
        int[] columns = new int[w];
        int startOfTail = -1, endOfTail = -1, rightwardDrift = 0;
        boolean singleTail = true;
        for (int y = 0; y < h; y++) {
            int first = w, last = -1, ink = 0;
            for (int x = 0; x < w; x++)
                if ((gray[(top + y) * width + left + x] & 255) <= 165) {
                    first = Math.min(first, x);
                    last = Math.max(last, x);
                    columns[x]++;
                    ink++;
                }
            if (y >= h * .45f) {
                if (ink == 0 || ink != last - first + 1 || ink > w * .62f) singleTail = false;
                if (ink > 0) {
                    int center = first + last;
                    if (startOfTail < 0) startOfTail = center;
                    else rightwardDrift += Math.max(0, center - endOfTail);
                    endOfTail = center;
                }
            }
            if (last < first) continue;
            if (y < h * .20f) topSpan = Math.max(topSpan, last - first + 1);
            if (y > h * .65f) lowerSpan = Math.max(lowerSpan, last - first + 1);
            if (y >= h * .30f && y <= h * .45f) upperX = Math.max(upperX, first + last);
            if (y >= h * .75f) lowerX = Math.max(lowerX, first + last);
        }
        for (int x = Math.round(w * .55f); x < w; x++)
            rightSpine = Math.max(rightSpine, columns[x]);
        if (topSpan < w * .70f || lowerSpan > w * .65f) return false;
        if (upperX >= w && lowerX >= 0 && lowerX < upperX - w * .25f
                && (rightSpine < h * .67f
                        || (lowerSpan <= w * .44f && upperX - lowerX >= w * .43f))) return true;
        // A separate left serif can obscure the early diagonal. Use the lower stroke
        // only when it stays single and descends substantially from the right.
        return singleTail && startOfTail >= w * 1.30f && endOfTail < w * 1.10f
                && startOfTail - endOfTail >= w * .38f && rightwardDrift <= w * .16f
                && OctaveClefDigit.holes(gray, width, left, top, w, h) == 0;
    }

    private static boolean looksLikeFour(
            byte[] gray,
            int width,
            int regionHeight,
            int area,
            int minX,
            int maxX,
            int minY,
            int maxY) {
        int glyphWidth = maxX - minX + 1, glyphHeight = maxY - minY + 1;
        if (glyphHeight < regionHeight * .13f
                || glyphHeight > regionHeight * .48f
                || glyphWidth < regionHeight * .045f
                || glyphWidth > regionHeight * .28f
                || glyphWidth < glyphHeight * .30f
                || glyphWidth > glyphHeight * 1.10f) return false;
        float fill = area / (float) (glyphWidth * glyphHeight);
        if (fill < .14f || fill > .66f) return false;
        int[] rows = new int[glyphHeight];
        int[] columns = new int[glyphWidth];
        int upperLeft = 0, lowerLeft = 0;
        for (int y = minY; y <= maxY; y++)
            for (int x = minX; x <= maxX; x++) {
                if ((gray[y * width + x] & 0xff) > 165) continue;
                int localX = x - minX, localY = y - minY;
                rows[localY]++;
                columns[localX]++;
                if (localX < glyphWidth * .55f && localY < glyphHeight * .58f) upperLeft++;
                if (localX < glyphWidth * .45f && localY > glyphHeight * .72f) lowerLeft++;
            }
        int rightSpine = 0;
        for (int x = Math.max(0, Math.round(glyphWidth * .52f)); x < glyphWidth; x++)
            rightSpine = Math.max(rightSpine, columns[x]);
        int middleCrossbar = 0;
        for (int y = Math.max(0, Math.round(glyphHeight * .36f));
                y <= Math.min(glyphHeight - 1, Math.round(glyphHeight * .74f));
                y++) middleCrossbar = Math.max(middleCrossbar, rows[y]);
        int topBar = 0;
        for (int y = 0; y < Math.max(1, Math.round(glyphHeight * .28f)); y++)
            topBar = Math.max(topBar, rows[y]);
        return rightSpine >= glyphHeight * .58f
                && middleCrossbar >= glyphWidth * .50f
                && topBar < glyphWidth * .68f
                && upperLeft >= Math.max(2, Math.round(area * .10f))
                && lowerLeft <= Math.max(2, Math.round(area * .16f));
    }

    /** A three has two left-open bowls joined by a continuous right side. */
    private static boolean looksLikeThree(
            byte[] gray,
            int width,
            int regionHeight,
            int area,
            int left,
            int right,
            int top,
            int bottom) {
        int w = right - left + 1, h = bottom - top + 1;
        if (h < regionHeight * .13f
                || h > regionHeight * .48f
                || w < h * .35f
                || w > h * .95f
                || area < w * h * .16f
                || area > w * h * .80f) return false;
        int[] first = new int[h], last = new int[h], columns = new int[w];
        java.util.Arrays.fill(first, w);
        java.util.Arrays.fill(last, -1);
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++)
                if ((gray[(top + y) * width + left + x] & 255) <= 165) {
                    first[y] = Math.min(first[y], x);
                    last[y] = x;
                    columns[x]++;
                }
        int upperOpen = 0,
                lowerOpen = 0,
                topSpan = 0,
                middleSpan = 0,
                bottomSpan = 0,
                rightSpine = 0, upperCounters = 0, lowerCounters = 0, openWaist = 0;
        for (int y = 0; y < h; y++) {
            if (y >= h * .25f && y <= h * .45f && first[y] >= w * .45f && last[y] >= w * .75f)
                upperOpen++;
            if (y >= h * .55f && y <= h * .75f && first[y] >= w * .45f && last[y] >= w * .75f)
                lowerOpen++;
            if (first[y] <= .2f * w && last[y] >= .7f * w
                    && (gray[(top + y) * width + left + w / 2] & 255) > 175) {
                if (y >= .13f * h && y <= .40f * h) upperCounters++;
                if (y >= .58f * h && y <= .82f * h) lowerCounters++;
            }
            if (y >= .40f * h && y <= .61f * h && first[y] >= .24f * w
                    && last[y] >= .65f * w) openWaist++;
            int span = last[y] - first[y] + 1;
            if (y < h * .20f) topSpan = Math.max(topSpan, span);
            if (y >= h * .40f && y <= h * .60f) middleSpan = Math.max(middleSpan, span);
            if (y > h * .80f) bottomSpan = Math.max(bottomSpan, span);
        }
        for (int x = Math.round(w * .70f); x < w; x++)
            rightSpine = Math.max(rightSpine, columns[x]);
        if (topSpan < w * .7f || bottomSpan < w * .7f
                || middleSpan < w * .45f || rightSpine < h * .55f) return false;
        int openRows = Math.max(1, (int) (h * .06f));
        if (upperOpen >= openRows && lowerOpen >= openRows) return true;

        // Engraved ball terminals can almost close both bowls. A figure eight
        // would close its white counters, while this form opens at the waist.
        int terminalRows = Math.max(2, (int) (h * .08f));
        if (upperCounters < terminalRows || lowerCounters < terminalRows
                || openWaist < Math.max(2, (int) (h * .11f))
                || OctaveClefDigit.holes(gray, width, left, top, w, h) != 0) return false;
        var reading = JoinedDigitTemplates.inspect(gray, width, gray.length / width,
                new java.util.BitSet(), left, top, right, bottom, () -> {});
        return reading != null && reading.scores()[3] >= .70f;
    }

    private static boolean looksLikeTwo(
            byte[] gray,
            int width,
            int regionHeight,
            int area,
            int minX,
            int maxX,
            int minY,
            int maxY) {
        int glyphWidth = maxX - minX + 1, glyphHeight = maxY - minY + 1;
        if (glyphHeight < regionHeight * .13f
                || glyphHeight > regionHeight * .48f
                || glyphWidth < regionHeight * .045f
                || glyphWidth > regionHeight * .34f
                || glyphWidth < glyphHeight * .34f
                || glyphWidth > glyphHeight * 1.12f) return false;
        float fill = area / (float) (glyphWidth * glyphHeight);
        if (fill < .13f || fill > .66f) return false;
        int[] rows = new int[glyphHeight];
        int upperRight = 0, lowerLeft = 0, lowerDiagonal = 0;
        for (int y = minY; y <= maxY; y++)
            for (int x = minX; x <= maxX; x++) {
                if ((gray[y * width + x] & 0xff) > 165) continue;
                int localX = x - minX, localY = y - minY;
                rows[localY]++;
                if (localX >= glyphWidth * .52f && localY <= glyphHeight * .48f) upperRight++;
                if (localX <= glyphWidth * .48f && localY >= glyphHeight * .52f) lowerLeft++;
                if (localX <= glyphWidth * .42f
                        && localY >= glyphHeight * .52f
                        && localY <= glyphHeight * .82f) lowerDiagonal++;
            }
        int topStroke = 0, bottomStroke = 0, rightSpine = 0, leftSpine = 0;
        for (int y = 0; y <= Math.min(glyphHeight - 1, Math.round(glyphHeight * .30f)); y++)
            topStroke = Math.max(topStroke, rows[y]);
        for (int y = Math.max(0, Math.round(glyphHeight * .70f)); y < glyphHeight; y++)
            bottomStroke = Math.max(bottomStroke, rows[y]);
        for (int x = Math.max(0, Math.round(glyphWidth * .58f)); x < glyphWidth; x++) {
            int run = 0;
            for (int y = minY; y <= maxY; y++) {
                run = (gray[y * width + minX + x] & 255) <= 165 ? run + 1 : 0;
                rightSpine = Math.max(rightSpine, run);
            }
        }
        for (int x = 0; x < Math.round(glyphWidth * .42f); x++) {
            int run = 0;
            for (int y = minY; y <= maxY; y++) {
                run = (gray[y * width + minX + x] & 255) <= 165 ? run + 1 : 0;
                leftSpine = Math.max(leftSpine, run);
            }
        }
        // A two has separated left terminals, not the long left spine of a
        // mirrored digit. Serifs must not manufacture diagonal evidence.
        return topStroke >= glyphWidth * .46f
                && bottomStroke >= glyphWidth * .52f
                && rightSpine < glyphHeight * .90f
                && leftSpine < glyphHeight * .50f
                && upperRight >= Math.max(2, Math.round(area * .10f))
                && lowerLeft >= Math.max(2, Math.round(area * .10f))
                && lowerDiagonal >= Math.max(2, (int) (area * .06f));
    }
}
