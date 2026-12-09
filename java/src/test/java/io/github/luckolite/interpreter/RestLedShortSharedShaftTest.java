// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.util.Arrays;
import org.junit.Test;

public class RestLedShortSharedShaftTest {
    private static final int W = 240, H = 260;
    private static final float GAP = 19f;
    private final byte[] ink = new byte[W * H];
    private final MeasureRegion bar = new MeasureRegion(.2f, .9f, .2f, .94f);

    private ScoreNoteEvent at(int x, int y, int step) {
        return new ScoreNoteEvent(0, (x / (float) W - bar.left()) / (bar.right() - bar.left()),
                step, 0, 2, y / (float) H, false, 0, 1, 2, 0).withStemDirection(-1);
    }

    private void oval(int x, int y) {
        for (int dy = -9; dy <= 9; dy++)
            for (int dx = -10; dx <= 10; dx++)
                if (dx * dx / 100f + dy * dy / 81f <= 1f) ink[(y + dy) * W + x + dx] = 0;
    }

    private Object recover(byte[] plane) throws ReflectiveOperationException {
        var find = RestLedEighthChords.class.getDeclaredMethod("lowerHeadOnShortSharedShaft",
                PairedTremoloInk.Stem.class, ScoreNoteEvent.class, ScoreNoteEvent.class,
                MeasureRegion.class, byte[].class, int.class, int.class, float.class);
        find.setAccessible(true);
        return find.invoke(null, new PairedTremoloInk.Stem(92, 132, 220),
                at(100, 132, 7), at(101, 179, 2), bar, plane, W, H, GAP);
    }

    @Test
    public void lowerHeadOwnsTheRailOnlyWhenBothShaftSectionsArePresent() throws Exception {
        Arrays.fill(ink, (byte) 255);
        oval(100, 132);
        oval(101, 179);
        for (int y = 136; y <= 220; y++)
            for (int x = 92; x <= 93; x++) ink[y * W + x] = 0;
        assertNotNull(recover(ink));

        var above = ink.clone();
        for (int y = 144; y <= 168; y++)
            Arrays.fill(above, y * W + 89, y * W + 96, (byte) 255);
        assertNull(recover(above));

        var below = ink.clone();
        for (int y = 191; y <= 211; y++)
            Arrays.fill(below, y * W + 89, y * W + 96, (byte) 255);
        assertNull(recover(below));
    }
}
