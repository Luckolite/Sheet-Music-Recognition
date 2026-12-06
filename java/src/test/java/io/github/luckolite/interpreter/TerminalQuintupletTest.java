// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public final class TerminalQuintupletTest {
    private static final int W = 320, H = 200;
    private static final float[] X = {100, 128, 156, 184, 212}, Y = {141, 141, 141, 141, 141};
    private static final float GAP = 22;
    private final byte[] labels = new byte[W * H], ready = new byte[W * H], raw = new byte[W * H];

    public TerminalQuintupletTest() {
        Arrays.fill(ready, (byte) 250);
        Arrays.fill(raw, (byte) 236);
        for (int x = 109; x <= 221; x++) box(x, 74, x, 86, OmrMeasurePostProcessor.SYMBOL);
        for (int x = 0; x < W; x++) box(x, 52, x, 53, OmrMeasurePostProcessor.STAFF);
        for (float light : X) {
            int x = Math.round(light) + 9;
            box(x, 87, x + 1, 141, OmrMeasurePostProcessor.STEM_OR_REST);
        }
        box(162, 44, 169, 47, OmrMeasurePostProcessor.SYMBOL);
        box(167, 53, 172, 61, OmrMeasurePostProcessor.SYMBOL);
        box(159, 59, 163, 62, OmrMeasurePostProcessor.SYMBOL);
        box(162, 62, 168, 65, OmrMeasurePostProcessor.SYMBOL);
        float center = 165, half = 50;
        for (int x = 115; x <= 215; x++) {
            float t = (x - center) / half;
            int y = Math.round(52 - (1.19f - .77f * t * t) * GAP);
            box(x, y - 1, x, y + 1, OmrMeasurePostProcessor.SYMBOL);
        }
    }

    @Test public void readsCompleteBracketAndSingleBeam() {
        assertTrue(proves(ready, raw));
    }

    @Test public void requiresTheInkOnBothPlanes() {
        byte[] numberMissing = raw.clone(), railOpen = ready.clone();
        for (int y = 42; y <= 66; y++) Arrays.fill(numberMissing, y * W + 158, y * W + 173, (byte) 236);
        for (int y = 73; y <= 87; y++) Arrays.fill(railOpen, y * W + 144, y * W + 174, (byte) 250);
        assertFalse(proves(ready, numberMissing));
        assertFalse(proves(railOpen, raw));
    }

    private boolean proves(byte[] prepared, byte[] original) {
        return TerminalQuintuplet.closed(labels, prepared, original, W, H, X, Y, GAP, 229);
    }

    private void box(int l, int t, int r, int b, byte label) {
        for (int y = t; y <= b; y++) for (int x = l; x <= r; x++) {
            int p = y * W + x;
            labels[p] = label;
            ready[p] = 25;
            raw[p] = 55;
        }
    }
}
