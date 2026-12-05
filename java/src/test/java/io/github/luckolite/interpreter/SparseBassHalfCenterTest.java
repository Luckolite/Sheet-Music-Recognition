// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class SparseBassHalfCenterTest {
    private static final int WIDTH = 360, HEIGHT = 420, GAP = 31, X = 188, BOTTOM = 350, Y = 304;

    @Test
    public void centersALabeledShaftOvalOnTheOriginalBassSpace() throws Exception {
        Object head = find(true, true, true);
        assertNotNull(head);
        var x = head.getClass().getDeclaredMethod("centerX");
        var y = head.getClass().getDeclaredMethod("centerY");
        x.setAccessible(true);
        y.setAccessible(true);
        assertEquals((float) X, (float) x.invoke(head), 1f);
        assertEquals((float) Y, (float) y.invoke(head), 1f);
    }

    @Test
    public void requiresBothAnOriginalPocketAndStemWithIndependentSemanticSupport() throws Exception {
        assertNull(find(false, true, true));
        assertNull(find(true, false, true));
        assertNull(find(true, true, false));
    }

    private static Object find(boolean originalPocket, boolean originalStem, boolean semantic) throws Exception {
        byte[] labels = new byte[WIDTH * HEIGHT];
        if (semantic) for (int y = Y + 2; y <= Y + 9; y++)
            Arrays.fill(labels, y * WIDTH + X + 2, y * WIDTH + X + 14, OmrMeasurePostProcessor.NOTEHEAD);
        byte[] raw = draw(originalPocket, originalStem), analysis = draw(true, true);
        Class<?> staff = Class.forName(OmrScoreInterpreter.class.getName() + "$Staff");
        var ctor = staff.getDeclaredConstructor(float.class, float.class, float.class);
        ctor.setAccessible(true);
        Object lower = ctor.newInstance((float) (BOTTOM - 4 * GAP), (float) (BOTTOM + 3), (float) GAP);
        var method = OmrScoreInterpreter.class.getDeclaredMethod("recenteredBassHalf",
                byte[].class, byte[].class, byte[].class, int.class, int.class, staff, List.class, List.class,
                SymbolStemHeadRecovery.Head.class);
        method.setAccessible(true);
        var seed = new SymbolStemHeadRecovery.Head(X - 18, Y - 21, X + 26, Y + 11, 735, X + 4, Y - 5);
        return method.invoke(null, labels, analysis, raw, WIDTH, HEIGHT, lower, List.of(lower),
                List.of(new MeasureRegion(.1f, .92f, .1f, .95f)), seed);
    }

    private static byte[] draw(boolean pocket, boolean stem) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 250);
        for (int row = BOTTOM - 4 * GAP; row <= BOTTOM; row += GAP)
            Arrays.fill(gray, row * WIDTH + 40, row * WIDTH + 320, (byte) 155);
        if (stem)
            for (int row = Y - 108; row <= Y; row++)
                Arrays.fill(gray, row * WIDTH + X + 15, row * WIDTH + X + 18, (byte) 120);
        for (int row = Y - 14; row <= Y + 14; row++) {
            for (int x = X - 18; x <= X + 18; x++) {
                double u = .89 * (x - X) - .46 * (row - Y);
                double v = .46 * (x - X) + .89 * (row - Y);
                if (u * u / 350 + v * v / 94 <= 1 && (!pocket || u * u / 141 + v * v / 26 >= 1))
                    gray[row * WIDTH + x] = 75;
            }
        }
        return gray;
    }
}
