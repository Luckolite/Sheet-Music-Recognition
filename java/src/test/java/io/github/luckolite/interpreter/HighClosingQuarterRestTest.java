// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class HighClosingQuarterRestTest {
    private static final int WIDTH = 125, HEIGHT = 175, LEFT = 48, RIGHT = 66, TOP = 39, BOTTOM = 84;
    private static final float[] STAFF = {143f, 18f};

    @Test public void shortHookRaisedAboveTheStaffHasOwnedInk() throws Exception {
        var labels = new byte[WIDTH * HEIGHT];
        var prepared = draw(labels, 38);
        var original = draw(labels, 130);
        assertTrue(proves(labels, prepared));
        assertTrue(proves(labels, original));
    }

    @Test public void erasingEitherLobeOrLosingItsRestLabelsVetoesOwnership() throws Exception {
        var labels = new byte[WIDTH * HEIGHT];
        var original = draw(labels, 65);
        var footErased = original.clone();
        for (int y = 76; y <= 83; y++) fill(footErased, y, 45, 69, (byte) 244);
        var topErased = original.clone();
        for (int y = 39; y <= 49; y++) fill(topErased, y, 45, 69, (byte) 244);
        assertFalse(proves(labels, footErased));
        assertFalse(proves(labels, topErased));
        assertFalse(proves(new byte[labels.length], original));
    }

    @Test public void aStraightStemCannotSupplyTheRest() throws Exception {
        var labels = new byte[WIDTH * HEIGHT];
        var ink = new byte[labels.length];
        Arrays.fill(ink, (byte) 245);
        for (int y = TOP; y <= BOTTOM; y++) {
            fill(ink, y, 55, 58, (byte) 70);
            fill(labels, y, 55, 58, OmrMeasurePostProcessor.STEM_OR_REST);
        }
        assertFalse(proves(labels, ink));
    }

    private static boolean proves(byte[] labels, byte[] ink) throws Exception {
        var method = SixteenthRestDetector.class.getDeclaredMethod("highQuarterRestContour",
                byte[].class, byte[].class, int.class, int.class, int.class, int.class, int.class, float[].class);
        method.setAccessible(true);
        return (boolean) method.invoke(null, labels, ink, WIDTH, LEFT, RIGHT, TOP, BOTTOM, STAFF);
    }

    private static byte[] draw(byte[] labels, int shade) {
        var out = new byte[labels.length];
        Arrays.fill(out, (byte) 244);
        for (int y = TOP; y <= BOTTOM; y++) {
            int first, last;
            if (y < 49) { first = 54 + (y - TOP) / 3; last = first + 3; }
            else if (y <= 61) { first = 52 - Math.max(0, y - 55) / 3; last = 64; }
            else if (y <= 75) { first = 56 + Math.max(0, 67 - y) / 2; last = first + 3; }
            else { first = 49 + (y - 76) / 3; last = 56; }
            fill(out, y, first, last, (byte) shade);
            fill(labels, y, first, last, OmrMeasurePostProcessor.STEM_OR_REST);
        }
        return out;
    }

    private static void fill(byte[] plane, int y, int left, int right, byte value) {
        Arrays.fill(plane, y * WIDTH + left, y * WIDTH + right + 1, value);
    }
}
