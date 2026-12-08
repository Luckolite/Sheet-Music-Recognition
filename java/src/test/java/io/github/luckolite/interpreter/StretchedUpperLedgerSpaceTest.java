// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StretchedUpperLedgerSpaceTest {
    private static final int WIDTH = 240, HEIGHT = 260, GAP = 18, BOTTOM = 199;
    private static final int X = 110, Y = 94, LEDGER = 105;

    @Test public void shortFadedRightWingKeepsTheSpaceAboveTheFirstLedger() throws Exception {
        assertTrue(proves(draw(42), draw(114)));
    }

    @Test public void erasingTheLedgerInEitherPlaneRejectsThePitch() throws Exception {
        var original = draw(80);
        var erased = original.clone();
        for (int y = LEDGER - 2; y <= LEDGER + 2; y++) row(erased, y, X - 26, X + 22, 246);
        assertFalse(proves(original, erased));
        assertFalse(proves(erased, original));
    }

    @Test public void aPrintedSecondLedgerOrAnUnownedOvalCannotUseTheFirstSpace() throws Exception {
        var original = draw(56);
        var secondLedger = original.clone();
        for (int y = Y - 1; y <= Y + 1; y++) row(secondLedger, y, X - 20, X + 20, 70);
        var stemless = original.clone();
        for (int y = 37; y < Y - 8; y++) row(stemless, y, X + 7, X + 11, 246);
        assertFalse(proves(original, secondLedger));
        assertFalse(proves(original, stemless));
    }

    private static boolean proves(byte[] prepared, byte[] source) throws Exception {
        var owner = OmrScoreInterpreter.class;
        var component = Class.forName(owner.getName() + "$Component");
        var create = component.getDeclaredConstructor(int.class, int.class, int.class,
                int.class, int.class, float.class, float.class);
        create.setAccessible(true);
        var head = create.newInstance(310, X - 11, X + 11, Y - 11, Y + 11, (float) X, (float) Y);
        var method = owner.getDeclaredMethod("pairedStretchedUpperLedgerSpace", byte[].class, byte[].class,
                int.class, int.class, component, float.class, float.class);
        method.setAccessible(true);
        return (boolean) method.invoke(null, prepared, source, WIDTH, HEIGHT, head, (float) BOTTOM, (float) GAP);
    }

    private static byte[] draw(int shade) {
        var plane = new byte[WIDTH * HEIGHT];
        Arrays.fill(plane, (byte) 246);
        for (int y = BOTTOM - 4 * GAP; y <= BOTTOM; y += GAP)
            for (int dy = -1; dy <= 1; dy++) row(plane, y + dy, 22, WIDTH - 23, shade);
        for (int dy = -9; dy <= 9; dy++)
            for (int dx = -11; dx <= 11; dx++)
                if (dx * dx / 121f + (dy + .36f * dx) * (dy + .36f * dx) / 57f <= 1)
                    plane[(Y + dy) * WIDTH + X + dx] = (byte) shade;
        for (int y = 39; y <= Y; y++) row(plane, y, X + 7, X + 10, shade);
        for (int y = LEDGER - 1; y <= LEDGER + 1; y++) {
            row(plane, y, X - 18, X + 9, shade);
            row(plane, y, X + 10, X + 12, Math.min(165, shade + 30));
        }
        return plane;
    }

    private static void row(byte[] plane, int y, int left, int right, int shade) {
        Arrays.fill(plane, y * WIDTH + left, y * WIDTH + right + 1, (byte) shade);
    }
}
