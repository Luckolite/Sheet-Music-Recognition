// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class UpperLedgerBeamBarlineTest {
    private static final int WIDTH = 160, HEIGHT = 220, SHAFT = 80;

    @Test public void requiresTheAttachedHeadTwoBeamsAndAnInkCrossingAtTheBreak() throws Exception {
        byte[] labels = new byte[WIDTH * HEIGHT], gray = new byte[labels.length];
        Arrays.fill(gray, (byte) 255);
        for (int y = 38; y <= 143; y++) {
            if (y >= 68 && y <= 72) continue;
            rect(gray, SHAFT, SHAFT + 2, y, y, 0);
        }
        for (int y = 36; y <= 48; y++)
            for (int x = SHAFT; x <= SHAFT + 15; x++) {
                labels[y * WIDTH + x] = OmrMeasurePostProcessor.NOTEHEAD;
                gray[y * WIDTH + x] = 0;
            }
        rect(gray, 62, 100, 73, 74, 0);
        rect(gray, 52, 110, 143, 149, 0);
        rect(gray, 52, 110, 153, 159, 0);
        assertTrue(owns(labels, gray));

        byte[] singleBeam = gray.clone();
        rect(singleBeam, 52, 110, 153, 159, 255);
        assertFalse(owns(labels, singleBeam));
        byte[] noCrossing = gray.clone();
        rect(noCrossing, 62, SHAFT - 1, 73, 74, 255);
        rect(noCrossing, SHAFT + 3, 100, 73, 74, 255);
        assertFalse(owns(labels, noCrossing));
        Arrays.fill(labels, (byte) 0);
        assertFalse(owns(labels, gray));
    }

    @Test public void aLongerShaftGapNeedsVisibleInkAtBothEnds() throws Exception {
        byte[] labels = new byte[WIDTH * HEIGHT], gray = new byte[labels.length];
        Arrays.fill(gray, (byte) 255);
        rect(gray, SHAFT, SHAFT + 2, 38, 65, 0);
        rect(gray, SHAFT, SHAFT + 2, 77, 143, 0);
        rect(gray, SHAFT, SHAFT + 15, 36, 48, 0);
        rect(labels, SHAFT, SHAFT + 15, 36, 48, OmrMeasurePostProcessor.NOTEHEAD);
        rect(gray, 62, 100, 65, 65, 0);
        rect(gray, 62, 100, 77, 77, 0);
        rect(gray, 52, 110, 143, 149, 0);
        rect(gray, 52, 110, 153, 159, 0);
        assertTrue(owns(labels, gray));
        rect(gray, 62, SHAFT - 1, 65, 65, 255);
        rect(gray, SHAFT + 3, 100, 65, 65, 255);
        assertFalse(owns(labels, gray));
    }

    private static boolean owns(byte[] labels, byte[] gray) throws Exception {
        var proof = OmrMeasurePostProcessor.class.getDeclaredMethod("leaningLedgerBeamStem",
                byte[].class, byte[].class, int.class, int.class, int.class, float.class, float.class,
                boolean.class);
        proof.setAccessible(true);
        return (boolean) proof.invoke(null, labels, gray, WIDTH, HEIGHT, SHAFT, 90f, 16f, true);
    }

    private static void rect(byte[] raster, int left, int right, int top, int bottom, int tone) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(raster, y * WIDTH + left, y * WIDTH + right + 1, (byte) tone);
    }
}
