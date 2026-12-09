// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class OpeningBassOctaveQuarterTest {
    private static final int W = 240, H = 235;
    private static final float GAP = 19f;
    private final byte[] gray = new byte[W * H];
    private final byte[] labels = new byte[gray.length];

    private void ink(int x, int y, int label) {
        gray[y * W + x] = 0;
        labels[y * W + x] = (byte) label;
    }

    private void head(int x, int y) {
        for (int dy = -9; dy <= 9; dy++)
            for (int dx = -10; dx <= 10; dx++)
                if (dx * dx / 100f + dy * dy / 81f <= 1f) ink(x + dx, y + dy, 2);
    }

    private boolean accepts(byte[] prepared, byte[] raw) throws ReflectiveOperationException {
        var comp = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var makeHead = comp.getDeclaredConstructor(
                int.class, int.class, int.class, int.class, int.class, float.class, float.class);
        var read = OmrScoreInterpreter.class.getDeclaredMethod("openingBassOctaveQuarter",
                byte[].class, byte[].class, byte[].class, int.class, int.class, comp, float.class,
                List.class, MeasureRegion.class);
        makeHead.setAccessible(true);
        read.setAccessible(true);
        var hi = makeHead.newInstance(290, 90, 110, 106, 124, 100f, 115f);
        var lo = makeHead.newInstance(290, 91, 111, 172, 190, 101f, 181f);
        return (boolean) read.invoke(null, labels, prepared, raw, W, H, lo, GAP, List.of(hi, lo),
                new MeasureRegion(77f / W, .95f, .05f, .95f));
    }

    @Test
    public void requiresTwoConnectedHeadsAndAConfirmedBareTip() throws Exception {
        Arrays.fill(gray, (byte) 255);
        head(100, 115);
        head(101, 181);
        for (int y = 70; y <= 178; y++)
            for (int x = 108; x <= 109; x++) ink(x, y, 1);
        assertTrue(accepts(gray, gray.clone()));

        byte[] brokenShaft = gray.clone();
        for (int y = 135; y <= 154; y++)
            Arrays.fill(brokenShaft, y * W + 105, y * W + 113, (byte) 255);
        assertFalse(accepts(gray, brokenShaft));
        assertFalse(accepts(brokenShaft, gray));

        byte[] obscuredTip = gray.clone();
        for (int y = 65; y <= 68; y++)
            Arrays.fill(obscuredTip, y * W + 102, y * W + 105, (byte) 0);
        assertFalse(accepts(gray, obscuredTip));
        assertFalse(accepts(obscuredTip, gray));
    }
}
