// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

/** Original geometric enclosed counters, independent of any source score. */
public class RoundedMeterCountersTest {
    static final int W = 200, H = 200;

    private byte[] page(boolean rounded, int count) {
        byte[] g = new byte[W * H];
        Arrays.fill(g, (byte) 255);
        for (int i = 0; i < count; i++) {
            int cy = 86 + i * 16;
            for (int y = cy - 7; y <= cy + 7; y++)
                for (int x = 90; x <= 110; x++) {
                    boolean outer =
                            rounded
                                    ? Math.pow((x - 100) / 10.0, 2) + Math.pow((y - cy) / 7.0, 2)
                                            <= 1
                                    : true;
                    boolean inner =
                            rounded
                                    ? Math.pow((x - 100) / 6.0, 2) + Math.pow((y - cy) / 5.0, 2) < 1
                                    : Math.abs(x - 100) <= 4 && Math.abs(y - cy) <= 3;
                    if (outer && !inner) g[y * W + x] = 0;
                }
        }
        return g;
    }

    @Test
    public void roundedStackRejectsEitherOuterStroke() {
        var g = page(true, 4);
        assertTrue(RoundedMeterCounters.matches(g, W, H, 94, 80, 144, 16));
        assertTrue(RoundedMeterCounters.matches(g, W, H, 106, 80, 144, 16));
    }

    @Test
    public void rectangularDoubleBarSpacesRemainBars() {
        assertFalse(RoundedMeterCounters.matches(page(false, 4), W, H, 94, 80, 144, 16));
    }

    @Test
    public void singleRoundedHeadDoesNotRejectBar() {
        assertFalse(RoundedMeterCounters.matches(page(true, 1), W, H, 94, 80, 144, 16));
    }

    @Test
    public void distantColumnDoesNotBelongToDigits() {
        assertFalse(RoundedMeterCounters.matches(page(true, 4), W, H, 77, 80, 144, 16));
    }

    @Test
    public void sourcePixelsPreserved() {
        var g = page(true, 4);
        var before = g.clone();
        RoundedMeterCounters.matches(g, W, H, 94, 80, 144, 16);
        assertArrayEquals(before, g);
    }
    @Test
    public void engravedSixCrownDiffersFromAlignedEight() {
        assertTrue(engravedSixEight(.6f, 0));
        assertFalse(engravedSixEight(0, 0));
        assertFalse(engravedSixEight(.6f, .6f));
    }

    private static boolean engravedSixEight(float crownSlope, float denominatorSlope) {
        int width = 40, height = 90, first = 5, gap = 20;
        int[] pixels = new int[width * height];
        Arrays.fill(pixels, 0xffffffff);
        drawRing(pixels, width, 15, 9, 4, crownSlope);
        drawRing(pixels, width, 32, 10, 6, 0);
        drawRing(pixels, width, 54, 9, 5, denominatorSlope);
        drawRing(pixels, width, 72, 10, 5, 0);
        return RoundedMeterCounters.engravedSixEightTopology(pixels, width, height, first, gap);
    }

    private static void drawRing(int[] pixels, int width, int centerY, int radiusY, int holeRadiusY,
            float slope) {
        for (int dy = -radiusY; dy <= radiusY; dy++)
            for (int x = 0; x < width; x++) {
                float dx = x - width * .5f + dy * slope;
                float outer = dx * dx / 144f + dy * dy / (float) (radiusY * radiusY);
                float inner = dx * dx / 25f + dy * dy / (float) (holeRadiusY * holeRadiusY);
                if (outer <= 1 && inner >= 1) pixels[(centerY + dy) * width + x] = 0xff000000;
            }
    }

}
