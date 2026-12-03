// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;

/** Soft glyph masks relative to the local paper, shared by Android and native readers. */
final class GlyphInkContrast {
    private GlyphInkContrast() {}

    static float[] mask(float[] luminance) {
        int[] histogram = new int[256];
        for (float value : luminance) histogram[Math.max(0, Math.min(255, Math.round(value)))]++;
        float[] result = new float[luminance.length];
        writeMask(luminance, histogram, result);
        return result;
    }

    static final int ORNAMENT_WIDTH = 48, ORNAMENT_HEIGHT = 40;

    static float[] sampleOrnamentLuminance(
            byte[] gray, int width, int left, int top, int right, int bottom, int[] tones) {
        float[] values = new float[ORNAMENT_WIDTH * ORNAMENT_HEIGHT];
        int[] xStarts = new int[ORNAMENT_WIDTH], xEnds = new int[ORNAMENT_WIDTH];
        float[] xFractions = new float[ORNAMENT_WIDTH], leftWeights = new float[ORNAMENT_WIDTH];
        for (int x = 0; x < ORNAMENT_WIDTH; x++) {
            float sx = left + (x + .5f) * (right - left) / ORNAMENT_WIDTH - .5f;
            int x0 = Math.max(left, Math.min(right - 1, (int) Math.floor(sx)));
            xStarts[x] = x0;
            xEnds[x] = Math.min(right - 1, x0 + 1);
            float fraction = Math.max(0, Math.min(1, sx - x0));
            xFractions[x] = fraction;
            leftWeights[x] = 1 - fraction;
        }
        for (int y = 0; y < ORNAMENT_HEIGHT; y++) {
            float sy = top + (y + .5f) * (bottom - top) / ORNAMENT_HEIGHT - .5f;
            int y0 = Math.max(top, Math.min(bottom - 1, (int) Math.floor(sy)));
            int y1 = Math.min(bottom - 1, y0 + 1);
            float fy = Math.max(0, Math.min(1, sy - y0));
            float upperWeight = 1 - fy;
            int upperRow = y0 * width, lowerRow = y1 * width;
            int dest = y * ORNAMENT_WIDTH;
            for (int x = 0; x < ORNAMENT_WIDTH; x++) {
                int x0 = xStarts[x], x1 = xEnds[x];
                float fx = xFractions[x], leftWeight = leftWeights[x];
                float shade =
                        (gray[upperRow + x0] & 255) * leftWeight * upperWeight
                                + (gray[upperRow + x1] & 255) * fx * upperWeight
                                + (gray[lowerRow + x0] & 255) * leftWeight * fy
                                + (gray[lowerRow + x1] & 255) * fx * fy;
                values[dest + x] = shade;
                if (tones != null) tones[Math.max(0, Math.min(255, Math.round(shade)))]++;
            }
        }
        return values;
    }

    // The caller owns this buffer and counted its original luminances.
    static void maskInPlace(float[] luminance, int[] histogram) {
        writeMask(luminance, histogram, luminance);
    }

    private static void writeMask(float[] luminance, int[] histogram, float[] mask) {
        float inkThreshold = luminance.length * .10f;
        float paperThreshold = luminance.length * .85f;
        int paper = 255, ink = 255, sum = 0;
        boolean inkFound = false;
        for (int i = 0; i < histogram.length; i++) {
            sum += histogram[i];
            if (!inkFound && sum >= inkThreshold) {
                ink = i;
                inkFound = true;
            }
            if (sum >= paperThreshold) {
                paper = i;
                break;
            }
        }
        // A uniform patch or paper grain is not ink. Keep real faded printing
        // soft without amplifying tiny differences into black characters.
        float range = paper - ink;
        if (range < 32) {
            if (luminance == mask) Arrays.fill(mask, 0f);
            return;
        }
        for (int i = 0; i < mask.length; i++)
            mask[i] = Math.max(0, Math.min(1, (paper - luminance[i]) / range));
    }

}
