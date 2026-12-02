// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class SplitBassClefTest {
    private static final int WIDTH = 200, HEIGHT = 210;
    private final byte[] labels = new byte[WIDTH * HEIGHT];
    private final byte[] raster = new byte[WIDTH * HEIGHT];

    private void dot(int x, int y, int radius, byte label) {
        for (int dy = -radius; dy <= radius; dy++)
            for (int dx = -radius; dx <= radius; dx++)
                if (dx * dx + dy * dy <= radius * radius) {
                    int pixel = (y + dy) * WIDTH + x + dx;
                    raster[pixel] = 0;
                    labels[pixel] = label;
                }
    }

    private void stroke(int x, int y, int endX, int endY, byte label) {
        int steps = Math.max(Math.abs(endX - x), Math.abs(endY - y));
        for (int i = 0; i <= steps; i++)
            dot(x + (endX - x) * i / steps, y + (endY - y) * i / steps, 2, label);
    }

    private void shape(boolean secondDot, boolean curved) {
        Arrays.fill(raster, (byte) 255);
        for (int i = 0; i < 5; i++)
            for (int x = 10; x < WIDTH - 10; x++) {
                int row = (80 + 20 * i) * WIDTH;
                labels[row + x] = 4;
                raster[row + x] = 0;
            }
        stroke(63, 85, 70, 81, (byte) 3);
        stroke(70, 81, 79, 85, (byte) 3);
        stroke(79, 85, 83, 95, (byte) 3);
        stroke(83, 95, 79, 117, (byte) 3);
        dot(64, 98, 7, (byte) 5);
        if (curved) {
            stroke(79, 117, 73, 126, (byte) 5);
            stroke(73, 126, 62, 133, (byte) 5);
        } else stroke(79, 117, 79, 134, (byte) 5);
        dot(93, 90, 4, (byte) 3);
        if (secondDot) dot(93, 110, 4, (byte) 3);
    }

    private boolean splitProof() throws Exception {
        String owner = OmrScoreInterpreter.class.getName();
        Class<?> component = Class.forName(owner + "$Component");
        Class<?> staff = Class.forName(owner + "$Staff");
        var glyphFactory = component.getDeclaredConstructors()[0];
        var staffFactory = staff.getDeclaredConstructors()[0];
        glyphFactory.setAccessible(true);
        staffFactory.setAccessible(true);
        var glyph = glyphFactory.newInstance(220, 61, 97, 79, 119, 77f, 98f);
        var frame = staffFactory.newInstance(80f, 160f, 20f);
        var proof = OmrScoreInterpreter.class.getDeclaredMethod("splitBassClef", component,
                byte[].class, byte[].class, int.class, int.class, staff);
        proof.setAccessible(true);
        return (boolean) proof.invoke(null, glyph, labels, raster, WIDTH, HEIGHT, frame);
    }

    @Test
    public void findsTheDotPairAndUnclassifiedTailWithinTheMergedBounds() throws Exception {
        shape(true, true);
        assertTrue(splitProof());
    }

    @Test
    public void aStraightTailAndTwoDotTerminalsCannotSetTheClef() throws Exception {
        shape(true, false);
        assertFalse(splitProof());
    }

    @Test
    public void aTailAndOneDotCannotSetTheClef() throws Exception {
        shape(false, true);
        assertFalse(splitProof());
    }

    @Test
    public void dotWindowsCannotUseTheRightEdgeOfAContinuousBowl() throws Exception {
        shape(true, true);
        stroke(81, 90, 93, 90, (byte) 5);
        stroke(80, 110, 93, 110, (byte) 5);
        assertFalse(splitProof());
    }
}
