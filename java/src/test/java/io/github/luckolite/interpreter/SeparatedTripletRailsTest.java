// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class SeparatedTripletRailsTest {
    private static final int WIDTH = 240, HEIGHT = 190, GAP = 16;

    @Test
    public void staffRuleDoesNotBridgeTwoPrintedBeams() {
        float[] a = {55, 80, 105}, b = {145, 170, 195};
        float[] y = {60, 60, 60};
        byte[] pixels = blank();
        beam(pixels, a);
        beam(pixels, b);
        block(pixels, 30, 110, 205, 111);
        var left = rail(pixels, a, y);
        var right = rail(pixels, b, y);
        assertNotNull(left);
        assertNotNull(right);
        assertNull(rail(pixels, new float[] {80, 105, 145}, y));
        assertTrue(SeparatedTripletRails.separated(pixels, WIDTH, HEIGHT, left, right, GAP));
        block(pixels, 95, 109, 137, 114);
        assertFalse(SeparatedTripletRails.separated(pixels, WIDTH, HEIGHT, left, right, GAP));
    }

    @Test
    public void mixedGroupRequiresThePartialSecondaryRail() {
        float[] xs = {55, 80, 105, 130};
        byte[] pixels = blank();
        beam(pixels, xs);
        var rail = rail(pixels, xs, new float[] {60, 60, 60, 60});
        assertNotNull(rail);
        assertFalse(SeparatedTripletRails.leadingSecondary(pixels, WIDTH, HEIGHT, rail, xs, GAP, -1));
        block(pixels, 46, 94, 71, 99);
        assertTrue(SeparatedTripletRails.leadingSecondary(pixels, WIDTH, HEIGHT, rail, xs, GAP, -1));
        block(pixels, 72, 94, 96, 99);
        assertFalse(SeparatedTripletRails.leadingSecondary(pixels, WIDTH, HEIGHT, rail, xs, GAP, -1));
    }

    private static byte[] blank() {
        byte[] result = new byte[WIDTH * HEIGHT];
        Arrays.fill(result, (byte) 255);
        return result;
    }

    private static void beam(byte[] image, float[] xs) {
        for (float x : xs) block(image, (int) x - 9, 61, (int) x - 8, 114);
        block(image, (int) xs[0] - 9, 109, (int) xs[xs.length - 1] - 8, 114);
    }

    private static void block(byte[] image, int left, int top, int right, int bottom) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(image, y * WIDTH + left, y * WIDTH + right + 1, (byte) 0);
    }

    private static SeparatedTripletRails.Rail rail(byte[] image, float[] xs, float[] ys) {
        return SeparatedTripletRails.read(image, WIDTH, HEIGHT, xs, ys, GAP, -1);
    }
}
