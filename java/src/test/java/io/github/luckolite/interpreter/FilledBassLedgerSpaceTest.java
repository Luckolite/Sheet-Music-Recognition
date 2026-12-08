// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class FilledBassLedgerSpaceTest {
    private static final int W = 240, H = 260, X = 111, Y = 113;
    private static final int STAFF_TOP = 144, GAP = 17, LEDGER = 125;

    private static void draw(byte[] plane, int left, int right, int top, int bottom, int tone) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(plane, y * W + left, y * W + right + 1, (byte) tone);
    }

    private static byte[] engraving(int ink, int paper) {
        var plane = new byte[W * H];
        Arrays.fill(plane, (byte) paper);
        for (int dy = -8; dy <= 8; dy++) {
            int radius = (int) Math.floor(10 * Math.sqrt(1 - dy * dy / 81.0));
            draw(plane, X - radius, X + radius, Y + dy, Y + dy, ink);
        }
        draw(plane, X - 9, X - 7, Y + 1, 225, ink);
        draw(plane, X - 14, X + 14, LEDGER, LEDGER + 1, ink);
        for (int i = 0; i < 5; i++)
            draw(plane, X - 94, X + 94, STAFF_TOP + i * GAP, STAFF_TOP + i * GAP, ink);
        return plane;
    }

    private static boolean ownsSpace(byte[] prepared, byte[] original) throws ReflectiveOperationException {
        var implementation = OmrScoreInterpreter.class;
        var component = Class.forName(implementation.getName() + "$Component");
        var constructor = component.getDeclaredConstructor(
                int.class, int.class, int.class, int.class, int.class, float.class, float.class);
        constructor.setAccessible(true);
        var head = constructor.newInstance(266, X - 10, X + 10, Y - 8, Y + 8, (float) X, (float) Y);
        var proof = implementation.getDeclaredMethod("pairedFilledBassLedgerSpace",
                byte[].class, byte[].class, int.class, int.class, component, float.class, float.class);
        proof.setAccessible(true);
        return (boolean) proof.invoke(null, prepared, original, W, H, head,
                (float) (STAFF_TOP + 4 * GAP), (float) GAP);
    }

    @Test
    public void originalLedgerLocatesTheRemainingPreparedWing() throws Exception {
        var original = engraving(54, 199);
        var prepared = engraving(26, 240);
        draw(prepared, X + 9, X + 15, LEDGER, LEDGER + 1, 240);
        assertTrue(ownsSpace(prepared, original));
        assertFalse(ownsSpace(original, prepared));
    }

    @Test
    public void missingShaftOrAdditionalOuterLedgerRejectsTheSpace() throws Exception {
        var original = engraving(54, 199);
        var prepared = engraving(26, 240);
        var detached = original.clone();
        draw(detached, X - 9, X - 7, 154, 179, 199);
        assertFalse(ownsSpace(prepared, detached));
        var secondLedger = original.clone();
        draw(secondLedger, X - 14, X + 14, Y, Y + 1, 54);
        assertFalse(ownsSpace(prepared, secondLedger));
    }
}
