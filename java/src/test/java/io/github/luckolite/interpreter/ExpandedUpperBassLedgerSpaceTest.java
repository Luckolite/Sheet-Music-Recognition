// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public final class ExpandedUpperBassLedgerSpaceTest {
    private static final int W = 220, H = 340, X = 110, Y = 192;
    private static final float BOTTOM = 302, GAP = 16;

    @Test
    public void matchingExpandedLedgersProveTheSpace() throws Exception {
        byte[] original = score();
        assertTrue(space(original, original.clone()));
    }

    @Test
    public void missingRuleAndMisregisteredRuleCannotProvePitch() throws Exception {
        byte[] original = score(), changed = score();
        rule(changed, 204, 17, (byte) 255);
        assertFalse(space(original, changed));
        rule(changed, 200, 17, (byte) 0);
        assertFalse(space(changed, original));
    }

    @Test
    public void preservesARealLedgerThroughTheHeadOrAStaffRule() throws Exception {
        byte[] original = score(), centered = score(), staff = score();
        rule(centered, Y, 17, (byte) 0);
        assertFalse(space(original, centered));
        rule(staff, 222, 66, (byte) 0);
        assertFalse(space(staff, original));
    }

    private static boolean space(byte[] original, byte[] prepared) throws Exception {
        var headType = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var ctor = headType.getDeclaredConstructor(int.class, int.class, int.class, int.class, int.class,
                float.class, float.class);
        ctor.setAccessible(true);
        var head = ctor.newInstance(205, X - 10, X + 10, Y - 8, Y + 8, (float) X, (float) Y);
        var helper = OmrScoreInterpreter.class.getDeclaredMethod("expandedUpperBassLedgerSpace",
                byte[].class, byte[].class, int.class, int.class, headType, float.class, float.class);
        helper.setAccessible(true);
        return (boolean) helper.invoke(null, prepared, original, W, H, head, BOTTOM, GAP);
    }

    private static byte[] score() {
        byte[] ink = new byte[W * H];
        Arrays.fill(ink, (byte) 255);
        for (int y = 238; y <= BOTTOM; y += (int) GAP) rule(ink, y, 80, (byte) 0);
        rule(ink, 222, 16, (byte) 0);
        rule(ink, 204, 16, (byte) 0);
        for (int dy = -8; dy <= 8; dy++)
            for (int dx = -10; dx <= 10; dx++)
                if (dx * dx / 100.0 + (dy + .24 * dx) * (dy + .24 * dx) / 50.0 <= 1)
                    ink[(Y + dy) * W + X + dx] = 0;
        for (int y = Y; y < 300; y++) ink[y * W + X - 9] = 0;
        return ink;
    }

    private static void rule(byte[] image, int y, int radius, byte value) {
        for (int dy = -1; dy <= 1; dy++)
            Arrays.fill(image, (y + dy) * W + X - radius, (y + dy) * W + X + radius + 1, value);
    }
}
