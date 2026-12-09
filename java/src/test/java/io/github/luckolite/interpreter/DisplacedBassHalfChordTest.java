/* Copyright 2026 Luckolite
 * SPDX-License-Identifier: Apache-2.0 */
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class DisplacedBassHalfChordTest {
    private static final int WIDTH = 260, HEIGHT = 280, GAP = 19;
    private static final int MOVING = 124, HELD = 145, TOP = 150, LOWER = 173;

    @Test
    public void bothPhysicalPositionsBelongToTheirOwnVoices() throws Exception {
        assertTrue(proved(draw(246, 27, true), draw(255, 13, true)));
    }

    @Test
    public void eitherMissingLowerShaftKeepsTheLogicalUnisonPosition() throws Exception {
        assertFalse(proved(draw(246, 27, false), draw(255, 13, true)));
        assertFalse(proved(draw(246, 27, true), draw(255, 13, false)));
    }

    private static boolean proved(byte[] raw, byte[] gray) throws Exception {
        var component = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var body = component.getDeclaredConstructor(int.class, int.class, int.class,
                int.class, int.class, float.class, float.class);
        body.setAccessible(true);
        var moving = body.newInstance(299, 114, 134, 142, 158, (float) MOVING, (float) TOP);
        var held = body.newInstance(177, 136, 155, 142, 158, (float) HELD, (float) TOP);
        var lower = body.newInstance(190, 136, 155, 164, 182, (float) HELD, (float) LOWER);
        var call = OmrScoreInterpreter.class.getDeclaredMethod("ownsDisplacedBassHalfChord",
                byte[].class, byte[].class, byte[].class, int.class, int.class,
                List.class, List.class, float.class);
        call.setAccessible(true);
        return (Boolean) call.invoke(null, new byte[WIDTH * HEIGHT], gray, raw, WIDTH, HEIGHT,
                List.of(moving, held), List.of(lower), (float) GAP);
    }

    private static byte[] draw(int paper, int ink, boolean shaft) {
        byte[] image = new byte[WIDTH * HEIGHT];
        Arrays.fill(image, (byte) paper);
        for (int y = TOP; y <= TOP + 4 * GAP; y += GAP)
            rectangle(image, 58, y, 214, y + 2, ink);
        body(image, MOVING, TOP, ink, false);
        body(image, HELD, TOP, ink, true);
        body(image, HELD, LOWER - 3, ink, true);
        rectangle(image, 132, 104, 134, TOP, ink);
        rectangle(image, 135, TOP, 137, shaft ? 218 : 178, ink);
        return image;
    }

    private static void body(byte[] image, int x, int y, int ink, boolean open) {
        for (int dy = -13; dy <= 13; dy++) {
            for (int dx = -13; dx <= 13; dx++) {
                double across = (dy + .70 * dx) / 1.364;
                double along = dx - .52 * across;
                if (ellipse(along, across, 11.7, 8.1)
                        && (!open || !ellipse(along, across, 10.3, 3.8)))
                    image[(y + dy) * WIDTH + x + dx] = (byte) ink;
            }
        }
    }

    private static boolean ellipse(double x, double y, double rx, double ry) {
        return x * x / (rx * rx) + y * y / (ry * ry) <= 1;
    }

    private static void rectangle(byte[] image, int left, int top, int right, int bottom, int ink) {
        for (int y = top; y < bottom; y++)
            Arrays.fill(image, y * WIDTH + left, y * WIDTH + right, (byte) ink);
    }
}
