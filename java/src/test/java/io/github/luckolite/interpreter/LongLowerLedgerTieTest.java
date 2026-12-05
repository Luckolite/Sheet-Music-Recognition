// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public final class LongLowerLedgerTieTest {
    private static final int WIDTH = 330, HEIGHT = 340, LEFT = 74, RIGHT = 247;
    private static final int TOP = 143, BOTTOM = 207, Y = 269;
    private static final float GAP = 16;

    @Test
    public void threeShortLedgersBothPlanesKeepTheLowerSpace() throws Exception {
        var original = raster();
        assertTrue(ledgers(original, original.clone()));
        var missing = original.clone();
        draw(missing, LEFT - 18, 256, LEFT + 18, 259, 255);
        assertFalse(ledgers(original, missing));
        var centered = original.clone();
        draw(centered, LEFT - 16, Y - 1, LEFT + 16, Y + 1, 45);
        assertFalse(ledgers(centered, original));
    }

    @Test
    public void longReturningArcMustSurviveBothRasters() throws Exception {
        var original = raster();
        assertTrue(tie(original, original.clone()));
        var broken = original.clone();
        draw(broken, 135, Y + 14, 184, Y + 36, 255);
        assertFalse(tie(original, broken));
        assertFalse(tie(broken, original));
    }

    @Test
    public void upperCompanionNeedsACenteredLedgerInBothRasters() throws Exception {
        var image = upperRaster();
        assertTrue(upperLedger(image, image.clone()));
        var missing = image.clone();
        draw(missing, LEFT - 16, 225, LEFT - 10, 229, 255);
        draw(missing, LEFT + 11, 225, LEFT + 16, 229, 255);
        assertFalse(upperLedger(image, missing));
        assertFalse(upperLedger(missing, image));
    }

    @Test
    public void upperTieCannotBorrowTheIndependentlyPrintedLowerArc() throws Exception {
        var image = upperRaster();
        assertTrue(upperArc(image, image.clone()));
        var broken = image.clone();
        draw(broken, 134, 192, 187, 203, 255);
        assertFalse(upperArc(image, broken));
        assertFalse(upperArc(broken, image));
        assertTrue(tie(image, broken));
    }

    private static boolean upperLedger(byte[] prepared, byte[] raw) throws Exception {
        var a = head(LEFT, 227);
        var helper = OmrScoreInterpreter.class.getDeclaredMethod("pairedCenteredFirstLedger",
                byte[].class, byte[].class, int.class, int.class, a.getClass(), float.class, float.class);
        helper.setAccessible(true);
        return (boolean) helper.invoke(null, prepared, raw, WIDTH, HEIGHT, a, (float) BOTTOM, GAP);
    }

    private static boolean upperArc(byte[] prepared, byte[] raw) throws Exception {
        var a = head(LEFT, 227);
        var helper = OmrScoreInterpreter.class.getDeclaredMethod("returningUpperLedgerArc",
                byte[].class, byte[].class, int.class, int.class, a.getClass(), a.getClass(),
                float.class, float.class, float.class);
        helper.setAccessible(true);
        return (boolean) helper.invoke(null, prepared, raw, WIDTH, HEIGHT, a, head(RIGHT, 227),
                (float) BOTTOM, (float) BOTTOM, GAP);
    }

    private static byte[] upperRaster() {
        var image = raster();
        for (int x : new int[] {LEFT, RIGHT}) {
            draw(image, x - 16, 226, x + 16, 228, 45);
            for (int dy = -8; dy <= 8; dy++)
                for (int dx = -10; dx <= 10; dx++)
                    if (dx * dx / 100f + (dy + .2f * dx) * (dy + .2f * dx) / 49 <= 1)
                        image[(227 + dy) * WIDTH + x + dx] = 45;
        }
        for (int x = LEFT + 9; x <= RIGHT - 8; x++) {
            float t = (x - LEFT) / (float) (RIGHT - LEFT);
            int y = Math.round(227 - GAP * (.48f + .24f * t + 5.6f * t * (1 - t)));
            draw(image, x, y - 1, x, y + 1, 75);
        }
        return image;
    }

    private static Object head(int x) throws Exception {
        return head(x, Y);
    }

    private static Object head(int x, int y) throws Exception {
        var type = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var ctor = type.getDeclaredConstructor(int.class, int.class, int.class, int.class,
                int.class, float.class, float.class);
        ctor.setAccessible(true);
        return ctor.newInstance(240, x - 10, x + 10, y - 8, y + 8, (float) x, (float) y);
    }

    private static boolean ledgers(byte[] prepared, byte[] original) throws Exception {
        var a = head(LEFT);
        var method = OmrScoreInterpreter.class.getDeclaredMethod("tripleLowerLedgerSpace",
                byte[].class, byte[].class, int.class, int.class, a.getClass(), float.class, float.class);
        method.setAccessible(true);
        return (boolean) method.invoke(null, prepared, original, WIDTH, HEIGHT, a, (float) BOTTOM, GAP);
    }

    private static boolean tie(byte[] prepared, byte[] original) throws Exception {
        var a = head(LEFT);
        var method = OmrScoreInterpreter.class.getDeclaredMethod("longReturningLowerTie",
                byte[].class, byte[].class, int.class, int.class, a.getClass(), a.getClass(), float.class);
        method.setAccessible(true);
        return (boolean) method.invoke(null, prepared, original, WIDTH, HEIGHT, a, head(RIGHT), GAP);
    }

    private static byte[] raster() {
        var image = new byte[WIDTH * HEIGHT];
        Arrays.fill(image, (byte) 255);
        for (int y = TOP; y <= BOTTOM; y += (int) GAP)
            draw(image, 5, y - 1, WIDTH - 6, y + 1, 45);
        for (int x : new int[] {LEFT, RIGHT}) {
            for (int y : new int[] {224, 240, 257}) draw(image, x - 16, y - 1, x + 16, y + 1, 45);
            for (int dy = -8; dy <= 8; dy++)
                for (int dx = -10; dx <= 10; dx++)
                    if (dx * dx / 100f + (dy + .2f * dx) * (dy + .2f * dx) / 49 <= 1)
                        image[(Y + dy) * WIDTH + x + dx] = 45;
        }
        for (int x = LEFT + 12; x <= RIGHT - 9; x++) {
            float t = (x - LEFT) / (float) (RIGHT - LEFT);
            int y = Math.round(Y + GAP * (.3f + .42f * t + 4.88f * t * (1 - t)));
            draw(image, x, y - 1, x, y + 1, 75);
        }
        return image;
    }

    private static void draw(byte[] image, int x0, int y0, int x1, int y1, int ink) {
        for (int y = y0; y <= y1; y++)
            Arrays.fill(image, y * WIDTH + x0, y * WIDTH + x1 + 1, (byte) ink);
    }
}
