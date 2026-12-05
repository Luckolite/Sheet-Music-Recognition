// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.util.Arrays;
import org.junit.Test;

public final class ClosingLowerSpacePitchTest {
    private static final int WIDTH = 390, HEIGHT = 250, GAP = 17, X = 210, BOTTOM = 190;

    @Test
    public void resolvesBothLowerSpacesWithMatchingPrintedRules() throws Exception {
        for (int priorStep : new int[] {0, 2}) {
            int step = priorStep + 1;
            var phase = prove(page(step, 239, true), page(step, 198, true), step, priorStep);
            assertNotNull(phase);
            assertEquals(step, Math.round((phase[0] - noteY(step)) * 2 / phase[1]));
        }
    }

    @Test
    public void preservesALineHeadAndRequiresAnOriginalShaft() throws Exception {
        assertNull(prove(page(2, 239, true), page(2, 198, true), 2, 2));
        assertNull(prove(page(3, 239, true), page(3, 198, false), 3, 2));
    }

    private static int noteY(int step) {
        return BOTTOM - Math.round(step * GAP * .5f);
    }

    private static byte[] page(int step, int paper, boolean shaft) {
        byte[] image = new byte[WIDTH * HEIGHT];
        Arrays.fill(image, (byte) paper);
        for (int x = 42; x < 325; x++) {
            for (int line = 0; line < 5; line++) {
                int y = BOTTOM - line * GAP + Math.round((x - X) * .04f);
                image[y * WIDTH + x] = 25;
            }
        }
        int y = noteY(step);
        for (int dy = -8; dy <= 8; dy++) {
            for (int dx = -9; dx <= 9; dx++) {
                if (dx * dx * 64 + dy * dy * 81 <= 5184) image[(y + dy) * WIDTH + X + dx] = 22;
            }
        }
        if (shaft) {
            for (int row = y - 51; row <= y; row++) {
                Arrays.fill(image, row * WIDTH + X + 7, row * WIDTH + X + 10, (byte) 22);
            }
        }
        return image;
    }

    private static float[] prove(byte[] prepared, byte[] original, int writtenStep, int priorStep) throws Exception {
        var host = OmrScoreInterpreter.class;
        var component = Class.forName(host.getName() + "$Component");
        var create = component.getDeclaredConstructors()[0];
        create.setAccessible(true);
        int y = noteY(writtenStep);
        var oval = create.newInstance(220, X - 9, X + 9, y - 8, y + 8, (float) X, (float) y);
        var method = host.getDeclaredMethod("pairedClosingLowerSpacePhase", byte[].class, byte[].class,
                int.class, int.class, component, float.class, float.class, int.class);
        method.setAccessible(true);
        return (float[]) method.invoke(null, prepared, original, WIDTH, HEIGHT, oval, 325f, (float) GAP, priorStep);
    }
}
