// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Constructor;
import java.util.Arrays;
import org.junit.Test;

public final class ExpandedSecondUpperLedgerTest {
    private static final int WIDTH = 225;
    private static final int HEIGHT = 240;
    private static final int GAP = 16;

    @Test
    public void pairedBassKeepsTheSecondExpandedLedgerDistinctFromTheSpaceAboveIt() throws Exception {
        var componentType = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var component = componentType.getDeclaredConstructors()[0];
        component.setAccessible(true);
        var proof = OmrScoreInterpreter.class.getDeclaredMethod("expandedSecondUpperLedger",
                byte[].class, byte[].class, int.class, int.class, componentType, float.class, float.class);
        proof.setAccessible(true);
        byte[] staff = new byte[WIDTH * HEIGHT];
        Arrays.fill(staff, (byte) 255);
        for (int y = 118; y <= 182; y += GAP) fill(staff, 24, y, 190, y + 1);
        byte[] expanded = staff.clone();
        oval(expanded, 80, 81);
        fill(expanded, 63, 80, 97, 82);
        fill(expanded, 63, 99, 97, 101);
        var centered = head(component, 80, 81);
        assertTrue((boolean) proof.invoke(null, expanded, expanded.clone(), WIDTH, HEIGHT, centered,
                182f, (float) GAP));
        byte[] uneven = staff.clone();
        oval(uneven, 80, 83);
        fill(uneven, 63, 82, 97, 84);
        fill(uneven, 63, 98, 97, 100);
        assertTrue((boolean) proof.invoke(null, uneven, uneven.clone(), WIDTH, HEIGHT,
                head(component, 80, 83), 182f, (float) GAP));
        byte[] ordinary = staff.clone();
        oval(ordinary, 80, 86);
        fill(ordinary, 63, 85, 97, 87);
        fill(ordinary, 63, 101, 97, 103);
        assertFalse((boolean) proof.invoke(null, ordinary, ordinary.clone(), WIDTH, HEIGHT,
                head(component, 80, 86), 182f, (float) GAP));
        byte[] missing = expanded.clone();
        for (int y = 99; y <= 101; y++) Arrays.fill(missing, y * WIDTH + 63, y * WIDTH + 98, (byte) 255);
        assertFalse((boolean) proof.invoke(null, expanded, missing, WIDTH, HEIGHT, centered,
                182f, (float) GAP));
        byte[] space = staff.clone();
        oval(space, 80, 78);
        fill(space, 63, 85, 97, 87);
        fill(space, 63, 101, 97, 103);
        assertFalse((boolean) proof.invoke(null, space, space.clone(), WIDTH, HEIGHT,
                head(component, 80, 78), 182f, (float) GAP));
    }

    private static Object head(Constructor<?> c, int x, int y) throws Exception {
        return c.newInstance(270, x - 10, x + 10, y - 8, y + 8, (float) x, (float) y);
    }

    private static void oval(byte[] ink, int cx, int cy) {
        for (int dy = -8; dy <= 8; dy++)
            for (int dx = -11; dx <= 11; dx++)
                if (dx * dx / 121f + dy * dy / 64f <= 1) ink[(cy + dy) * WIDTH + cx + dx] = 0;
    }

    private static void fill(byte[] ink, int x0, int y0, int x1, int y1) {
        for (int y = y0; y <= y1; y++) Arrays.fill(ink, y * WIDTH + x0, y * WIDTH + x1 + 1, (byte) 0);
    }
}
