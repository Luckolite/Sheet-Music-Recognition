// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class DetachedBassQuarterTipTest {
    private static final int W = 240, H = 235;
    private static final float GAP = 19f;
    private final byte[] gray = new byte[W * H];
    private final byte[] labels = new byte[gray.length];

    private void ink(int x, int y, int label) {
        gray[y * W + x] = 0;
        labels[y * W + x] = (byte) label;
    }

    private boolean accepts(byte[] prepared, byte[] raw) throws ReflectiveOperationException {
        var headType = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var makeHead = headType.getDeclaredConstructor(
                int.class, int.class, int.class, int.class, int.class, float.class, float.class);
        var read = OmrScoreInterpreter.class.getDeclaredMethod("bassQuarterBelowDetachedBeam",
                byte[].class, byte[].class, byte[].class, int.class, int.class, headType, float.class);
        makeHead.setAccessible(true);
        read.setAccessible(true);
        Object head = makeHead.newInstance(290, 110, 130, 151, 169, 120f, 160f);
        return (boolean) read.invoke(null, labels, prepared, raw, W, H, head, GAP);
    }

    @Test
    public void requiresABareShaftAndPaperBetweenItAndTheOtherRailInBothPlanes() throws Exception {
        Arrays.fill(gray, (byte) 255);
        for (int dy = -9; dy <= 9; dy++)
            for (int dx = -10; dx <= 10; dx++)
                if (dx * dx / 100f + dy * dy / 81f <= 1f) ink(120 + dx, 160 + dy, 2);
        for (int y = 123; y <= 157; y++)
            for (int x = 128; x <= 129; x++) ink(x, y, 1);
        for (int y = 111; y <= 120; y++)
            for (int x = 88; x <= 174; x++) ink(x, y, 5);
        for (int x = 105; x <= 135; x++) ink(x, 179, 4);
        assertTrue(accepts(gray, gray.clone()));

        byte[] joined = gray.clone();
        for (int y = 121; y <= 122; y++) joined[y * W + 128] = 0;
        assertFalse(accepts(gray, joined));
        assertFalse(accepts(joined, gray));

        byte[] flagged = gray.clone();
        for (int y = 127; y <= 131; y++)
            Arrays.fill(flagged, y * W + 130, y * W + 139, (byte)0);
        assertFalse(accepts(gray, flagged));
        assertFalse(accepts(flagged, gray));
    }
}
