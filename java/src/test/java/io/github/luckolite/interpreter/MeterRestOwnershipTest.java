// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class MeterRestOwnershipTest {
    private static final int WIDTH = 120;
    private static final int HEIGHT = 200;
    private static final int MIDDLE = 96;
    private static final MeterChangeDetector.Crop CROP =
            new MeterChangeDetector.Crop(50, 62, 71, 130, 64, 16);
    private static final List<MeasureRegion> MEASURES =
            List.of(new MeasureRegion(.1f, .9f, .27f, .72f));

    @Test
    public void tallLiteralRestOwnsInkAcrossBothOcrSlots() {
        byte[] source = source();
        var rest = new ScoreRestEvent(0, .5f, MIDDLE / (float) HEIGHT, .255f, 0, 1, 2.0 / 3);
        assertTrue(owned(source, CROP, rest));

        var adjacent = new MeterChangeDetector.Crop(42, 62, 59, 130, 64, 16);
        assertFalse(owned(source, adjacent, rest));
    }

    @Test
    public void staffLineCannotJoinSeparatePrintedDigits() {
        byte[] source = source();
        for (int y : new int[] {94, 95, 97, 98})
            Arrays.fill(source, y * WIDTH + 50, y * WIDTH + 71, (byte) 248);
        var rest = new ScoreRestEvent(0, .5f, MIDDLE / (float) HEIGHT, .255f, 0, 1, 1);
        assertFalse(owned(source, CROP, rest));
    }

    private static byte[] source() {
        byte[] result = new byte[WIDTH * HEIGHT];
        Arrays.fill(result, (byte) 248);
        for (int y = 72; y <= 120; y++) {
            int x = 60 + (y - MIDDLE) / 3;
            Arrays.fill(result, y * WIDTH + x - 1, y * WIDTH + x + 2, (byte) 24);
        }
        Arrays.fill(result, MIDDLE * WIDTH + 12, MIDDLE * WIDTH + 108, (byte) 60);
        return result;
    }

    private static boolean owned(byte[] gray, MeterChangeDetector.Crop crop, ScoreRestEvent rest) {
        return MeterCandidateSourcePolicy.ownedByRest(crop, 0, MEASURES, List.of(rest), gray, WIDTH, HEIGHT);
    }
}
