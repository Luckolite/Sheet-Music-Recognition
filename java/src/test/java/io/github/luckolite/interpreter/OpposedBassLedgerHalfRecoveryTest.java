/* Copyright 2026 Luckolite
 * SPDX-License-Identifier: Apache-2.0 */
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;

public final class OpposedBassLedgerHalfRecoveryTest {
    private static final int WIDTH = 280, HEIGHT = 306, GAP = 19;
    private static final int FILLED_X = 124, HELD_X = 144, UPPER_Y = 151, LOWER_Y = 174;

    @Test
    public void bothPlanesRecoverTheDisplacedHollowThird() throws Exception {
        assertEquals(1, recovered(draw(246, 26), draw(255, 14)));
    }

    @Test
    public void eitherMissingOvalPreventsRecovery() throws Exception {
        byte[] raw = draw(246, 26), gray = draw(255, 14);
        assertEquals(0, recovered(draw(246, 26, false), gray));
        assertEquals(0, recovered(raw, draw(255, 14, false)));
    }

    private static int recovered(byte[] raw, byte[] gray) throws Exception {
        byte[] labels = new byte[WIDTH * HEIGHT];
        for (int y = 180; y <= 256; y += GAP)
            rectangle(labels, 58, y - 1, 234, y + 2, OmrMeasurePostProcessor.STAFF);
        rectangle(labels, FILLED_X - 10, UPPER_Y - 7, FILLED_X + 10, UPPER_Y + 8,
                OmrMeasurePostProcessor.NOTEHEAD);
        rectangle(labels, HELD_X - 9, LOWER_Y - 7, HELD_X + 9, LOWER_Y + 8,
                OmrMeasurePostProcessor.NOTEHEAD);
        var staff = new OmrScoreInterpreter.Staff(180, 256, GAP);
        staff.count = 2;
        staff.index = 1;
        var component = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var constructor = component.getDeclaredConstructor(int.class, int.class, int.class,
                int.class, int.class, float.class, float.class);
        constructor.setAccessible(true);
        var quarter = constructor.newInstance(300, 114, 134, 143, 159, (float) FILLED_X, (float) UPPER_Y);
        var half = constructor.newInstance(190, 135, 153, 166, 182, (float) HELD_X, (float) LOWER_Y);
        var recovery = OmrScoreInterpreter.class.getDeclaredMethod("recoverOpposedBassLedgerHalf",
                byte[].class, byte[].class, byte[].class, int.class, int.class,
                List.class, List.class, List.class, List.class, Map.class);
        recovery.setAccessible(true);
        var heads = new ArrayList<>(List.of(quarter, half));
        var added = new ArrayList<>();
        var shafts = new IdentityHashMap<>();
        recovery.invoke(null, labels, gray, raw, WIDTH, HEIGHT, List.of(staff),
                List.of(new MeasureRegion(.20f, .84f, .24f, .91f)), heads, added, shafts);
        assertEquals(2 + added.size(), heads.size());
        for (var member : added) assertEquals(-1, shafts.get(member));
        return added.size();
    }

    private static byte[] draw(int paper, int ink) {
        return draw(paper, ink, true);
    }

    private static byte[] draw(int paper, int ink, boolean upper) {
        byte[] image = new byte[WIDTH * HEIGHT];
        Arrays.fill(image, (byte) paper);
        for (int y = 180; y <= 256; y += GAP)
            rectangle(image, 58, y - 1, 234, y + 2, ink);
        body(image, FILLED_X, UPPER_Y, ink, false);
        if (upper) body(image, HELD_X, UPPER_Y, ink, true);
        body(image, HELD_X, LOWER_Y, ink, true);
        rectangle(image, 110, 160, 165, 163, ink);
        rectangle(image, 132, 102, 134, 152, ink);
        rectangle(image, 135, 160, 137, 220, ink);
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
