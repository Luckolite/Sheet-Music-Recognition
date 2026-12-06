// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** A tiny semantic island at one end of a complete beam owned by two real stems. */
final class StemOwnedBeamTip {
    private StemOwnedBeamTip() {}

    /** Two separated rails may close into one dark cap at the terminal upstem. */
    static int convergingUpstemShaft(byte[] ink, int width, int height,
            int a, float ay, int b, float by, float gap) {
        return convergingUpstemShaft(ink, width, height, a, ay, b, by, gap, 136);
    }

    /** The prepared plane can darken an otherwise visible slit between the two rails. */
    static boolean pairedConvergingUpstemShaft(byte[] prepared, byte[] original,
            int width, int height, int a, float ay, int b, float by, float gap) {
        int originalShaft = convergingUpstemShaft(original, width, height, a, ay, b, by, gap);
        if (originalShaft < 0) return false;
        int preparedShaft = convergingUpstemShaft(prepared, width, height, a, ay, b, by, gap);
        if (preparedShaft < 0) {
            preparedShaft = convergingUpstemShaft(prepared, width, height, a, ay, b, by, gap, 64);
        }
        return preparedShaft >= 0 && Math.abs(originalShaft - preparedShaft) <= gap * .18f;
    }

    private static int convergingUpstemShaft(byte[] ink, int width, int height,
            int a, float ay, int b, float by, float gap, int railThreshold) {
        int first = a + Math.round(gap * .29f), last = b - Math.round(gap * .76f);
        int top = Math.round(Math.min(ay, by) - gap * 4.68f);
        int bottom = Math.round(Math.max(ay, by) - gap * 2.24f);
        if (first < 0 || last >= width || top < 0 || bottom >= height
                || last - first < gap * .8f || last - first > gap * 3) return -1;
        float[] rails = new float[4];
        int[] landmarks = new int[2];
        int witnessed = 0;
        int shortest = Math.round(gap * .42f), longest = Math.round(gap * .98f);
        for (int x = first; x <= last; x++) {
            int upper = -1, upperEnd = -1, lower = -1, lowerEnd = -1;
            for (int y = top; y <= bottom;) {
                if ((ink[y * width + x] & 255) > railThreshold) {
                    y++;
                    continue;
                }
                int start = y++;
                while (y <= bottom && (ink[y * width + x] & 255) <= railThreshold) y++;
                if (y - start < shortest || y - start > longest) continue;
                if (upper < 0) { upper = start; upperEnd = y - 1; }
                else if (lower < 0) { lower = start; lowerEnd = y - 1; }
                else return -1;
            }
            if (lower < 0 || lower - upperEnd < 3 || lower - upperEnd > gap * .50f) continue;
            float outer = (upper + upperEnd) * .5f, inner = (lower + lowerEnd) * .5f;
            if (witnessed == 0) {
                landmarks[0] = x;
                rails[0] = outer;
                rails[1] = inner;
            } else if (Math.abs(outer - rails[2]) > (x - landmarks[1]) * .40f + 1
                    || Math.abs(inner - rails[3]) > (x - landmarks[1]) * .40f + 1) return -1;
            landmarks[1] = x;
            rails[2] = outer;
            rails[3] = inner;
            witnessed++;
        }
        if (witnessed < (last - first + 1) * .38f
                || landmarks[0] > first + gap * .35f || landmarks[1] < last - gap * .48f) return -1;
        int span = landmarks[1] - landmarks[0];
        float outerSlope = (rails[2] - rails[0]) / span, innerSlope = (rails[3] - rails[1]) / span;
        if (Math.abs(outerSlope) > .36f || Math.abs(innerSlope) > .36f
                || Math.abs(outerSlope - innerSlope) > .11f) return -1;
        int aInner = Math.round(rails[1] + innerSlope * (a - landmarks[0]));
        int bInner = Math.round(rails[1] + innerSlope * (b - landmarks[0]));
        int leftShaft = narrowUpstem(ink, width, height, a, ay, aInner, gap);
        int rightShaft = narrowUpstem(ink, width, height, b, by, bInner, gap);
        if (leftShaft < 0 || rightShaft < 0 || rightShaft + gap * .62f >= width) return -1;
        int darkColumns = 0;
        for (int x = leftShaft + 1; x < rightShaft; x++) {
            int outer = Math.round(rails[0] + outerSlope * (x - landmarks[0]));
            int inner = Math.round(rails[1] + innerSlope * (x - landmarks[0]));
            if ((ink[outer * width + x] & 255) < 166 && (ink[inner * width + x] & 255) < 166)
                darkColumns++;
        }
        if (darkColumns < (rightShaft - leftShaft - 1) * .9f) return -1;
        int outer = Math.round(rails[0] + outerSlope * (rightShaft - 2 - landmarks[0]));
        int inner = Math.round(rails[1] + innerSlope * (rightShaft - 2 - landmarks[0]));
        int merged = 0;
        for (int y = outer; y <= inner; y++)
            if ((ink[y * width + rightShaft - 2] & 255) < 175) merged++;
        if (merged < (inner - outer + 1) * .87f) return -1;
        int clear = 0, from = rightShaft + Math.round(gap * .30f), to = rightShaft + Math.round(gap * .60f);
        for (int x = from; x <= to; x++)
            if ((ink[outer * width + x] & 255) >= 185 && (ink[inner * width + x] & 255) >= 185) clear++;
        return clear >= (to - from + 1) * .82f ? rightShaft : -1;
    }

    private static int narrowUpstem(
            byte[] ink, int width, int height, int edge, float headY, int inner, float gap) {
        int first = inner + Math.round(gap * .34f), last = Math.round(headY - gap * .82f);
        int flank = Math.round(gap * .29f), reach = Math.round(gap * .24f);
        if (first < 0 || last >= height || last - first < gap * 1.12f
                || edge - reach - flank < 0 || edge + reach + flank >= width) return -1;
        int best = -1, bestScore = 0;
        for (int x = edge - reach; x <= edge + reach; x++) {
            int count = 0, run = 0, longest = 0, weight = 0;
            for (int y = first; y <= last; y++) {
                int pos = y * width + x;
                int shade = ink[pos] & 255;
                int contrast = Math.min(ink[pos - flank] & 255, ink[pos + flank] & 255) - shade;
                if (contrast >= 10 && shade <= 242) {
                    count++;
                    weight += contrast;
                    longest = Math.max(longest, ++run);
                } else run = 0;
            }
            if (count >= (last - first + 1) * .71f && longest >= gap * .59f && weight > bestScore) {
                bestScore = weight;
                best = x;
            }
        }
        return best;
    }

    static boolean pairedCorner(
            byte[] gray,
            int w,
            int h,
            int[] a,
            int[] b,
            float cx,
            float cy,
            int boxWidth,
            int boxHeight,
            int area,
            float gap) {
        return pairedCorner(gray, w, h, a, b, cx, cy, boxWidth, boxHeight, area, gap, false);
    }

    static boolean pairedCorner(
            byte[] gray,
            int w,
            int h,
            int[] a,
            int[] b,
            float cx,
            float cy,
            int boxWidth,
            int boxHeight,
            int area,
            float gap,
            boolean completeNearStrip) {
        if (gray == null
                || a == null
                || b == null
                || gap < 8
                || a[2] != b[2]
                || !((boxWidth <= gap * .65f && boxHeight <= gap * 1.1f && area <= gap * gap * .36f)
                        || (boxWidth <= gap * .85f
                                && boxHeight <= gap * .85f
                                && area <= gap * gap * .5f))) return false;
        return ownedPair(gray, w, h, a, b, cx, cy, gap, 1.1f, completeNearStrip);
    }

    static boolean mergedCorner(
            byte[] gray,
            int w,
            int h,
            int[] a,
            int[] b,
            float cx,
            float cy,
            int boxWidth,
            int boxHeight,
            int area,
            float gap) {
        if (gray == null
                || a == null
                || b == null
                || gap < 8
                || a[2] != b[2]
                || !((boxWidth <= gap * 2.05f
                                && boxHeight >= gap * 1.05f
                                && boxHeight <= gap * 1.6f
                                && area <= gap * gap * 1.8f)
                        || (boxWidth <= gap * .65f
                                && boxHeight <= gap * 1.1f
                                && area <= gap * gap * .36f))) return false;
        int[] left = a[0] < b[0] ? a : b, right = a[0] < b[0] ? b : a;
        int span = right[0] - left[0];
        float shaftSlope = (right[1] - left[1]) / (float) span;
        if (span < gap * 2.5f
                || span > gap * 6
                || Math.abs(shaftSlope) > .6f
                || Math.min(Math.abs(cx - left[0]), Math.abs(cx - right[0])) > gap * .55f
                || Math.abs(cy - (left[1] + shaftSlope * (cx - left[0]))) > gap * 1.7f)
            return false;
        int local =
                BeamInkThreshold.at(
                        gray,
                        w,
                        h,
                        Math.round(cx),
                        Math.round(cy - gap * 2),
                        Math.round(cy + gap * 2),
                        gap);
        int margin = Math.max(3, Math.round(gap * .3f)), radius = Math.round(gap * 2);
        for (int angle = -4; angle <= 4; angle++) {
            if (boxHeight < gap * 1.05f && angle != 0) continue;
            float slope = shaftSlope + angle * .05f;
            if (Math.abs(slope) > .6f) continue;
            for (int threshold : new int[] {Math.min(165, local + 15), local, 70})
                for (int shift = -Math.round(gap * .4f); shift <= Math.round(gap * .4f); shift++) {
                    int total = 0, valid = 0, near = 0, nearValid = 0;

                    java.util.ArrayList<Float> tops = new java.util.ArrayList<>(),
                            bottoms = new java.util.ArrayList<>();
                    java.util.ArrayList<Integer> columns = new java.util.ArrayList<>();
                    for (int x = left[0] + margin; x <= right[0] - margin; x++) {
                        int y = Math.round(cy + shift + slope * (x - cx));
                        if (x < 0 || x >= w || y - radius < 0 || y + radius >= h) return false;
                        total++;
                        boolean okay = false;
                        if ((gray[y * w + x] & 255) < threshold) {
                            int top = y, bottom = y;
                            while (top > y - radius && (gray[(top - 1) * w + x] & 255) < threshold)
                                top--;
                            while (bottom < y + radius
                                    && (gray[(bottom + 1) * w + x] & 255) < threshold) bottom++;
                            int size = bottom - top + 1;
                            okay =
                                    size >= gap * .85f
                                            && size <= gap * 1.8f
                                            && Math.abs((top + bottom) * .5f - y) <= gap * .45f;
                            if (okay) {
                                tops.add(top - slope * (x - cx));
                                bottoms.add(bottom - slope * (x - cx));
                                columns.add(x);
                            }
                        }
                        if (okay) valid++;
                        if (Math.abs(x - cx) <= gap * .85f) {
                            near++;
                            if (okay) nearValid++;
                        }
                    }
                    if (total < gap * 2
                            || valid < total * .9f
                            || near < 3
                            || nearValid < Math.max(3, near - Math.max(1, Math.round(gap * .18f))))
                        continue;
                    java.util.ArrayList<Float> tt = new java.util.ArrayList<>(tops),
                            bb = new java.util.ArrayList<>(bottoms);
                    tt.sort(Float::compare);
                    bb.sort(Float::compare);
                    float mt = tt.get(tt.size() / 2), mb = bb.get(bb.size() / 2);
                    int aligned = 0, nearAligned = 0;
                    for (int i = 0; i < tops.size(); i++)
                        if (Math.abs(tops.get(i) - mt) <= gap * .18f
                                && Math.abs(bottoms.get(i) - mb) <= gap * .18f) {
                            aligned++;
                            if (Math.abs(columns.get(i) - cx) <= gap * .85f) nearAligned++;
                        }
                    if (aligned >= valid * .8f
                            && nearAligned
                                    >= (boxHeight < gap * 1.05f
                                            ? nearValid
                                            : Math.max(
                                                    3,
                                                    nearValid
                                                            - Math.max(1, Math.round(gap * .18f)))))
                        return true;
                }
        }
        return false;
    }

    private static boolean ownedPair(
            byte[] gray,
            int w,
            int h,
            int[] a,
            int[] b,
            float cx,
            float cy,
            float gap,
            float maximumOffset,
            boolean completeNearStrip) {
        int[] left = a[0] < b[0] ? a : b, right = a[0] < b[0] ? b : a;
        float dx = right[0] - left[0];
        if (dx < gap * 1.2f
                || dx > gap * 16
                || Math.min(Math.abs(cx - left[0]), Math.abs(cx - right[0])) > gap * .5f)
            return false;
        float slope = (right[1] - left[1]) / dx;
        if (Math.abs(slope) > .85f
                || Math.abs(cy - (left[1] + slope * (cx - left[0]))) > gap * maximumOffset)
            return false;
        int margin = Math.max(3, Math.round(gap * .3f));
        int local =
                BeamInkThreshold.at(
                        gray,
                        w,
                        h,
                        Math.round(cx),
                        Math.round(cy - gap * 2),
                        Math.round(cy + gap * 2),
                        gap);
        int[] thresholds =
                local < 185 - 32 ? new int[] {local + 15, local, 70} : new int[] {165, 70};
        for (int threshold : thresholds) {
            int valid = 0, total = 0, near = 0, nearValid = 0;
            for (int x = left[0] + margin; x <= right[0] - margin; x++) {
                int end = Math.round(left[1] + slope * (x - left[0]));
                int top = Math.round(end - gap * (a[2] < 0 ? .3f : 1.8f));
                int bottom = Math.round(end + gap * (a[2] < 0 ? 1.8f : .3f));
                if (x < 0 || x >= w || top < 0 || bottom >= h) return false;
                int bands = 0, start = -1;
                for (int y = top; y <= bottom + 1; y++) {
                    boolean ink = y <= bottom && (gray[y * w + x] & 255) < threshold;
                    if (ink && start < 0) start = y;
                    if (!ink && start >= 0) {
                        int span = y - start;
                        if (span >= gap * .2f && span <= gap * .8f) bands++;
                        start = -1;
                    }
                }
                total++;
                if (bands == 2) valid++;
                if (Math.abs(x - cx) <= gap * .85f) {
                    near++;
                    if (bands == 2) nearValid++;
                }
            }
            if (total >= gap * .65f
                    && valid >= total * .9f
                    && near >= 3
                    && nearValid
                            >= (completeNearStrip
                                    ? near
                                    : Math.max(3, near - Math.max(1, Math.round(gap * .18f)))))
                return true;
        }
        return false;
    }

    static boolean matches(
            byte[] gray,
            int w,
            int h,
            int[] a,
            int[] b,
            float cx,
            float cy,
            int boxWidth,
            int boxHeight,
            int area,
            float gap) {
        return singleBeam(gray, w, h, a, b, cx, cy, boxWidth, boxHeight, area, gap, .85f, -1);
    }

    static boolean wideSingleBeam(
            byte[] gray,
            int w,
            int h,
            int[] a,
            int[] b,
            float cx,
            float cy,
            int boxWidth,
            int boxHeight,
            int area,
            float gap) {
        return singleBeam(gray, w, h, a, b, cx, cy, boxWidth, boxHeight, area, gap, 1.2f, -1)
                || singleBeam(gray, w, h, a, b, cx, cy, boxWidth, boxHeight, area, gap, 1.2f, 70);
    }

    static boolean terminalWideSingleBeam(byte[] gray, int w, int h, int[] a, int[] b, float gap) {
        return singleBeam(gray, w, h, a, b, a[0], a[1], 1, 1, 1, gap, 1.2f, -1, 7.8f)
                || singleBeam(gray, w, h, a, b, a[0], a[1], 1, 1, 1, gap, 1.2f, 70, 7.8f);
    }

    private static boolean singleBeam(
            byte[] gray,
            int w,
            int h,
            int[] a,
            int[] b,
            float cx,
            float cy,
            int boxWidth,
            int boxHeight,
            int area,
            float gap,
            float maximumWidth,
            int inkLimit) {
        return singleBeam(gray, w, h, a, b, cx, cy, boxWidth, boxHeight, area, gap, maximumWidth, inkLimit, 6);
    }

    private static boolean singleBeam(byte[] gray, int w, int h, int[] a, int[] b,
            float cx, float cy, int boxWidth, int boxHeight, int area, float gap,
            float maximumWidth, int inkLimit, float maximumSpan) {
        if (gray == null
                || gap < 8
                || a == null
                || b == null
                || a[2] != b[2]
                || boxWidth > gap * maximumWidth
                || boxHeight > gap * .85f
                || area > gap * gap * (maximumWidth > 1 ? .6f : .5f)) return false;
        int[] left = a[0] < b[0] ? a : b, right = a[0] < b[0] ? b : a;
        float dx = right[0] - left[0], slope = (right[1] - left[1]) / dx;
        if (dx < gap * 2
                || dx > gap * maximumSpan
                || Math.abs(slope) > .6f
                || Math.min(Math.abs(cx - left[0]), Math.abs(cx - right[0]))
                        > gap * (maximumWidth > 1 ? .65f : .5f)) return false;
        int threshold =
                BeamInkThreshold.at(
                        gray,
                        w,
                        h,
                        Math.round(cx),
                        Math.round(cy - gap * 2),
                        Math.round(cy + gap * 2),
                        gap);
        int outerThreshold = threshold;
        if (inkLimit > 0) threshold = Math.min(threshold, inkLimit);
        int margin = Math.max(3, Math.round(gap * .22f)), radius = Math.round(gap);
        for (int shift = -Math.round(gap * .5f); shift <= Math.round(gap * .5f); shift++) {
            if (Math.abs(left[1] + slope * (cx - left[0]) + shift - cy) > gap * .22f) continue;
            int total = 0, valid = 0, near = 0, nearValid = 0;
            int[] spans = new int[Math.max(1, right[0] - left[0] + 1)];
            int[] outerSpans = new int[spans.length];
            int spanCount = 0, nearMaximum = 0, outerCount = 0;
            for (int x = left[0] + margin; x <= right[0] - margin; x++) {
                int y = Math.round(left[1] + slope * (x - left[0]) + shift);
                if (x < 0 || x >= w || y - radius < 0 || y + radius >= h) return false;
                total++;
                if (inkLimit > 0) {
                    int top = y, bottom = y;
                    if ((gray[y * w + x] & 255) >= outerThreshold) outerSpans[outerCount++] = 0;
                    else {
                        while (top > y - radius && (gray[(top - 1) * w + x] & 255) < outerThreshold)
                            top--;
                        while (bottom < y + radius
                                && (gray[(bottom + 1) * w + x] & 255) < outerThreshold) bottom++;
                        outerSpans[outerCount++] = bottom - top + 1;
                    }
                }
                boolean okay = false;
                if ((gray[y * w + x] & 255) < threshold) {
                    int top = y, bottom = y;
                    while (top > y - radius && (gray[(top - 1) * w + x] & 255) < threshold) top--;
                    while (bottom < y + radius && (gray[(bottom + 1) * w + x] & 255) < threshold)
                        bottom++;
                    int span = bottom - top + 1;
                    okay = span >= gap * .25f && span <= gap * .9f;
                    spans[spanCount++] = span;
                    if (Math.abs(x - cx) <= gap * .85f) nearMaximum = Math.max(nearMaximum, span);
                }
                if (okay) valid++;
                if (Math.abs(x - cx) <= gap * .85f) {
                    near++;
                    if (okay) nearValid++;
                }
            }
            if (total >= gap * 1.5f
                    && valid >= total * .9f
                    && near >= 4
                    && nearValid >= near * .9f) {
                if (inkLimit > 0 && !narrowOuterContact(outerSpans, outerCount, gap)) continue;
                java.util.Arrays.sort(spans, 0, spanCount);
                if (spanCount > 0
                        && nearMaximum
                                <= spans[spanCount / 2] + Math.max(1, Math.round(gap * .12f)))
                    return true;
            }
        }
        return false;
    }

    // A thin staff rule may touch the beam for a few columns. A notehead produces
    // a broader outer contour, even when its interior is lighter than the beam.
    private static boolean narrowOuterContact(int[] spans, int count, float gap) {
        if (count == 0) return false;
        int[] sorted = java.util.Arrays.copyOf(spans, count);
        java.util.Arrays.sort(sorted);
        int limit = sorted[count / 2] + Math.max(1, Math.round(gap * .12f));
        int total = 0, run = 0, longest = 0;
        for (int i = 0; i < count; i++) {
            if (spans[i] > limit) {
                total++;
                run++;
                longest = Math.max(longest, run);
            } else run = 0;
        }
        return total <= Math.max(1, Math.round(gap * .3f))
                && longest <= Math.max(1, Math.round(gap * .25f));
    }

}
