// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public final class InclinedOttavaDotOwnershipTest {
    private static final int WIDTH = 280, HEIGHT = 120;
    private static final int X = 122, Y = 36;

    @Test
    public void identifiesADotWithinTheInclinedOttavaContinuation() throws Exception {
        assertTrue(belongsToOttava(6));
    }

    @Test
    public void leavesAnIsolatedDotAndAShortClusterAvailableToTheReader() throws Exception {
        assertFalse(belongsToOttava(1));
        assertFalse(belongsToOttava(4));
    }

    private static boolean belongsToOttava(int dots) throws Exception {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 241);
        for (int dot = 0; dot < dots; dot++) {
            int x = X + 10 * dot;
            int y = Y - Math.round(1.55f * dot);
            for (int row = y - 2; row <= y + 2; row++) {
                int radius = Math.abs(row - y) == 2 ? 1 : 2;
                Arrays.fill(gray, row * WIDTH + x - radius, row * WIDTH + x + radius + 1, (byte) 24);
            }
        }
        var glyph = new NoteArticulationDetector.Glyph(X - 2, Y - 2, X + 2, Y + 2, 21, new int[0]);
        var check = NoteArticulationDetector.class.getDeclaredMethod("inclinedOctaveDottedRun",
                byte[].class, int.class, int.class, NoteArticulationDetector.Glyph.class, float.class);
        check.setAccessible(true);
        return (boolean) check.invoke(null, gray, WIDTH, HEIGHT, glyph, 18.75f);
    }
}
