// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class LeaningLedgerBarlineTest {
    private static final int WIDTH = 160, HEIGHT = 220, COLUMN = 80, TOP = 90;
    private static final float GAP = 16;

    @Test public void provesOnlyAnAttachedLedgerHeadAndBeam() throws Exception {
        byte[] gray = new byte[WIDTH * HEIGHT], labels = new byte[gray.length];
        Arrays.fill(gray, (byte) 255);
        for (int y = 38; y <= 163; y++) {
            int x = Math.round(COLUMN - .04f * (y - 122));
            for (int dx = 0; dx <= 2; dx++) dark(gray, y, x + dx);
        }
        for (int y = 35; y <= 48; y++)
            for (int x = 84; x <= 98; x++) {
                dark(gray, y, x);
                labels[y * WIDTH + x] = OmrMeasurePostProcessor.NOTEHEAD;
            }
        for (int y = 161; y <= 167; y++)
            for (int x = 58; x <= 102; x++) dark(gray, y, x);
        assertTrue(owned(labels, gray));

        byte[] interrupted = gray.clone();
        for (int y = 115; y <= 121; y++)
            Arrays.fill(interrupted, y * WIDTH, (y + 1) * WIDTH, (byte) 255);
        assertFalse(owned(labels, interrupted));

        byte[] noBeam = gray.clone();
        for (int y = 159; y <= 168; y++)
            Arrays.fill(noBeam, y * WIDTH, (y + 1) * WIDTH, (byte) 255);
        assertFalse(owned(labels, noBeam));
        Arrays.fill(labels, (byte) 0);
        assertFalse(owned(labels, gray));
    }

    private static boolean owned(byte[] labels, byte[] gray) throws Exception {
        var proof = OmrMeasurePostProcessor.class.getDeclaredMethod("leaningLedgerBeamStem",
                byte[].class, byte[].class, int.class, int.class, int.class, float.class, float.class);
        proof.setAccessible(true);
        return (boolean) proof.invoke(null, labels, gray, WIDTH, HEIGHT, COLUMN, (float) TOP, GAP);
    }

    private static void dark(byte[] gray, int y, int x) {
        gray[y * WIDTH + x] = 0;
    }
}
