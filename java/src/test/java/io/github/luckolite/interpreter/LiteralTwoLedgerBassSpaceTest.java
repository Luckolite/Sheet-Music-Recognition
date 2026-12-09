// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class LiteralTwoLedgerBassSpaceTest {
    private static final int WIDTH = 240, HEIGHT = 260, X = 110, Y = 99;
    private static final int TOP = 144, GAP = 17, BOTTOM = TOP + 4 * GAP;

    private static void draw(byte[] ink, int left, int right, int top, int bottom, int tone) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(ink, y * WIDTH + left, y * WIDTH + right + 1, (byte) tone);
    }

    private static byte[] engraving(int dark, int paper) {
        var ink = new byte[WIDTH * HEIGHT];
        Arrays.fill(ink, (byte) paper);
        for (int dy = -8; dy <= 8; dy++) {
            int radius = (int) Math.floor(10 * Math.sqrt(1 - dy * dy / 81.0));
            draw(ink, X - radius, X + radius, Y + dy, Y + dy, dark);
        }
        draw(ink, X - 8, X - 6, Y + 1, TOP + 4 * GAP, dark);
        for (int i = 1; i <= 2; i++)
            draw(ink, X - 14, X + 14, TOP - i * GAP, TOP - i * GAP + 1, dark);
        for (int i = 0; i < 5; i++)
            draw(ink, X - 92, X + 92, TOP + i * GAP, TOP + i * GAP, dark);
        return ink;
    }

    private static boolean ownsSpace(byte[] prepared, byte[] original) throws ReflectiveOperationException {
        var omr = OmrScoreInterpreter.class;
        var component = Class.forName(omr.getName() + "$Component");
        var constructor = component.getDeclaredConstructor(
                int.class, int.class, int.class, int.class, int.class, float.class, float.class);
        constructor.setAccessible(true);
        var head = constructor.newInstance(267, X - 10, X + 10, Y - 8, Y + 8, (float) X, (float) Y);
        var proof = omr.getDeclaredMethod("literalTwoLedgerBassSpace", byte[].class, byte[].class,
                int.class, int.class, component, float.class, float.class);
        proof.setAccessible(true);
        return (boolean) proof.invoke(null, prepared, original, WIDTH, HEIGHT,
                head, (float) BOTTOM, (float) GAP);
    }

    @Test
    public void fillsTheSpaceAboveTwoLedgersEvenWhenTheNominalPhaseIsTooHigh() throws Exception {
        assertTrue(ownsSpace(engraving(26, 242), engraving(55, 202)));
    }

    @Test
    public void vetoesAnOccupiedThirdLedgerOrAMissingShortRuleInEitherPlane() throws Exception {
        var prepared = engraving(26, 242);
        var original = engraving(55, 202);
        var onThirdLedger = original.clone();
        draw(onThirdLedger, X - 14, X + 14, Y, Y + 1, 55);
        var noInnerLedger = original.clone();
        draw(noInnerLedger, X - 16, X + 16, TOP - GAP, TOP - GAP + 1, 202);
        for (var negative : new byte[][] {onThirdLedger, noInnerLedger}) {
            assertFalse(ownsSpace(prepared, negative));
            assertFalse(ownsSpace(negative, prepared));
        }
    }
}
