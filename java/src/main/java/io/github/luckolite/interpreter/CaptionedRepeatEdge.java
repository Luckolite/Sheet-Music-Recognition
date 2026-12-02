// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Local ink proof for a repeat edge when handwritten dots touch the staff rules. */
final class CaptionedRepeatEdge {
    record Witness(float x, int staffCenter) {}

    private record Rail(int first, int last) {
        int width() { return last - first + 1; }
    }

    private CaptionedRepeatEdge() {}

    static Witness find(byte[] gray, int width, int height, float anchor, float nominalCenter,
            float gap, boolean closing) {
        if (gray == null || width <= 0 || height <= 0 || gray.length != (long) width * height
                || !Float.isFinite(anchor) || !Float.isFinite(nominalCenter) || !Float.isFinite(gap)
                || gap < 5 || gap > Math.min(width, height) / 15f
                || nominalCenter < gap * 5 || nominalCenter >= height - gap * 5)
            return null;
        int begin = Math.round(anchor - gap * (closing ? 2.8f : 1.1f));
        int end = Math.round(anchor + gap * (closing ? 1.8f : 5.1f));
        int musicLeft = Math.round(anchor + gap * (closing ? -8f : 5.7f));
        int musicRight = Math.round(anchor + gap * (closing ? -4f : 9.5f));
        if (begin < gap * 3 || end >= width - gap * 3 || musicLeft < 0 || musicRight > width)
            return null;
        int center = staffCenter(gray, width, nominalCenter, gap, musicLeft, musicRight);
        if (center < 0) return null;
        var rails = uprightInk(gray, width, center, gap, begin, end);
        float result = Float.NaN;
        for (int i = 1; i < rails.size(); i++) {
            Rail left = rails.get(i - 1), right = rails.get(i);
            Rail outer = closing ? right : left, inner = closing ? left : right;
            int innerWidth = inner.width(), outerWidth = outer.width(), space = right.first - left.last - 1;
            if (innerWidth < 2 || innerWidth > gap * .62f || outerWidth < Math.max(innerWidth * 1.35f, gap * .4f)
                    || outerWidth > gap * 1.3f || space < 2 || space > gap * .95f
                    || !pairedDots(gray, width, center, gap, closing ? inner.first : inner.last, closing ? -1 : 1))
                continue;
            if (Float.isFinite(result)) return null;
            result = (left.last + right.first) * .5f / width;
        }
        return Float.isFinite(result) ? new Witness(result, center) : null;
    }

    private static int staffCenter(byte[] gray, int width, float nominalCenter, float gap, int left, int right) {
        int first = Math.round(nominalCenter - gap * 3.7f), last = Math.round(nominalCenter + gap * 3.7f);
        int[] horizontalSupport = new int[last - first + 1];
        int neighbor = Math.round(gap * .30f) * width;
        for (int y = first; y <= last; y++) {
            for (int x = left; x < right; x++) {
                int pixel = y * width + x;
                if ((gray[pixel] & 255) + 12 < Math.min(gray[pixel - neighbor] & 255, gray[pixel + neighbor] & 255))
                    horizontalSupport[y - first]++;
            }
        }
        int bestCenter = -1, bestRails = 2, bestSupport = 0;
        float[] spacings = {.91f * gap, gap, 1.09f * gap};
        for (int center = Math.round(nominalCenter - gap * 1.55f);
                center <= Math.round(nominalCenter + gap * 1.55f); center++) {
            for (float spacing : spacings) {
                int realRails = 0, support = 0;
                for (int line = -2; line <= 2; line++) {
                    float ideal = center + line * spacing;
                    int best = 0;
                    for (int y = Math.max(first, Math.round(ideal - gap * .15f));
                            y <= Math.min(last, Math.round(ideal + gap * .15f)); y++)
                        best = Math.max(best, horizontalSupport[y - first]);
                    if (best > (right - left) * .56f) realRails++;
                    support += best;
                }
                if (realRails >= 3 && (realRails > bestRails || realRails == bestRails
                        && (support > bestSupport || support == bestSupport
                                && Math.abs(center - nominalCenter) < Math.abs(bestCenter - nominalCenter)))) {
                    bestRails = realRails;
                    bestCenter = center;
                    bestSupport = support;
                }
            }
        }
        return bestCenter;
    }

    private static List<Rail> uprightInk(byte[] gray, int width, int center, float gap, int begin, int end) {
        int top = Math.round(center - gap * 1.35f), bottom = Math.round(center + gap * 1.35f);
        int[] offsets = scaled(gap, -2.2f,-1.9f,-1.6f,1.6f,1.9f,2.2f);
        int[] paper = new int[offsets.length];
        var rails = new ArrayList<Rail>();
        int start = -1;
        for (int x = begin; x <= end + 1; x++) {
            int darkRows = 0;
            if (x <= end) for (int y = top; y <= bottom; y++) {
                int pixel = y * width + x;
                int tone = gray[pixel] & 255;
                if (tone < 158 && localMedian(gray, pixel, offsets, paper) - tone > 25) darkRows++;
            }
            if (darkRows >= (bottom - top + 1) * .67f) {
                if (start < 0) start = x;
            } else if (start >= 0) {
                rails.add(new Rail(start, x - 1));
                start = -1;
            }
        }
        return rails;
    }

    private static boolean pairedDots(byte[] gray, int width, int center, float gap, int inner, int side) {
        int[] left = scaled(gap, -.55f,-.45f,-.4f), right = scaled(gap,.4f,.45f,.55f);
        int[] dot = {-2,-1,0,1,2}, paperSamples = new int[3], dotSamples = new int[5];
        int top = Math.round(center - 1.6f * gap), bottom = Math.round(center + 1.6f * gap);
        for (int distance = Math.round(gap * .40f); distance <= Math.round(gap * 1.35f); distance++) {
            int x = inner + side * distance;
            int start = -1;
            double peak = 0;
            var spots = new ArrayList<Float>();
            for (int y = top; y <= bottom + 1; y++) {
                int pixel = y * width + x;
                double contrast = y > bottom ? 0 : Math.min(localMedian(gray,pixel,left,paperSamples),
                        localMedian(gray,pixel,right,paperSamples)) - localMedian(gray,pixel,dot,dotSamples);
                if (contrast >= 25) {
                    if (start < 0) start = y;
                    peak = Math.max(peak, contrast);
                } else if (start >= 0) {
                    if (y - start >= gap * .13f && y - start <= gap * .8f && peak >= 55) {
                        float middle = (start + y - 1) * .5f;
                        for (float upper : spots) {
                            float spacing = middle - upper;
                            if (spacing >= gap * .62f && spacing <= gap * 1.32f
                                    && Math.abs((middle + upper) * .5f - center) <= gap * .8f) return true;
                        }
                        spots.add(middle);
                    }
                    start = -1;
                    peak = 0;
                }
            }
        }
        return false;
    }

    private static int[] scaled(float gap, float... distances) {
        int[] result = new int[distances.length];
        for (int i = 0; i < distances.length; i++) result[i] = Math.round(gap * distances[i]);
        return result;
    }

    private static double localMedian(byte[] gray, int pixel, int[] offsets, int[] samples) {
        for (int i = 0; i < offsets.length; i++) samples[i] = gray[pixel + offsets[i]] & 255;
        Arrays.sort(samples);
        return (samples[samples.length / 2] + samples[(samples.length - 1) / 2]) * .5;
    }
}
