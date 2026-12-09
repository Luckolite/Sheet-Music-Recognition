// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class SharedLongChordBeamTest {
    private static final int WIDTH = 240, HEIGHT = 265;
    private static final float GAP = 19f;
    private final byte[] gray = new byte[WIDTH * HEIGHT];
    private final byte[] labels = new byte[gray.length];

    private void mark(int x, int y, int label) {
        gray[y * WIDTH + x] = 0;
        labels[y * WIDTH + x] = (byte) label;
    }

    private void head(int x, int y) {
        for (int dy = -9; dy <= 9; dy++)
            for (int dx = -10; dx <= 10; dx++)
                if (dx * dx / 100f + dy * dy / 81f <= 1f) mark(x + dx, y + dy, 2);
    }

    private void stem(int x, int first, int last) {
        for (int y = first; y <= last; y++)
            for (int dx = 0; dx <= 1; dx++) mark(x + dx, y, 1);
    }

    private boolean accepts(byte[] prepared, byte[] original) throws ReflectiveOperationException {
        var comp = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var box = comp.getDeclaredConstructor(int.class, int.class, int.class,
                int.class, int.class, float.class, float.class);
        var owns = OmrScoreInterpreter.class.getDeclaredMethod("sharedLongChordBeam",
                byte[].class, byte[].class, byte[].class, int.class, int.class, comp, float.class,
                List.class, MeasureRegion.class);
        box.setAccessible(true);
        owns.setAccessible(true);
        var upper = box.newInstance(280, 90, 110, 123, 141, 100f, 132f);
        var lower = box.newInstance(280, 91, 111, 170, 188, 101f, 179f);
        var next = box.newInstance(280, 138, 158, 151, 169, 148f, 160f);
        return (boolean) owns.invoke(null, labels, prepared, original, WIDTH, HEIGHT, upper,
                GAP, List.of(upper, lower, next), new MeasureRegion(.2f, .90f, .1f, .95f));
    }

    @Test
    public void acceptsOnlyASharedShaftThatReachesTheSingleRailInBothPlanes() throws Exception {
        Arrays.fill(gray, (byte) 255);
        head(100, 132);
        head(101, 179);
        head(148, 160);
        stem(92, 136, 219);
        stem(140, 164, 219);
        for (int x = 92; x <= 141; x++)
            for (int y = 212; y <= 219; y++) mark(x, y, 5);
        assertTrue(accepts(gray, gray.clone()));

        var breakStem = gray.clone();
        for (int y = 146; y <= 163; y++)
            Arrays.fill(breakStem, y * WIDTH + 88, y * WIDTH + 99, (byte) 255);
        assertFalse(accepts(gray, breakStem));
        assertFalse(accepts(breakStem, gray));

        var breakRail = gray.clone();
        for (int y = 212; y <= 219; y++)
            Arrays.fill(breakRail, y * WIDTH + 109, y * WIDTH + 125, (byte) 255);
        assertFalse(accepts(gray, breakRail));
        assertFalse(accepts(breakRail, gray));
    }
}
