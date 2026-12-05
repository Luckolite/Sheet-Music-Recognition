// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class PrintedThirdLedgerPitchTest {
    private static final int WIDTH = 352, HEIGHT = 330, X = 169, BOTTOM = 273, GAP = 16;

    @Test
    public void recognizesThePrintedThirdLedgerOnBothPlanes() throws Exception {
        assertTrue(proves(page(3, 0, 32), page(3, 0, 88), 3, BOTTOM));
    }

    @Test
    public void requiresTheCompleteLedgerChainInTheOriginalRaster() throws Exception {
        assertFalse(proves(page(3, 0, 32), page(3, 2, 88), 3, BOTTOM));
    }

    @Test
    public void preservesTheFourthAndFifthLedgerNotes() throws Exception {
        assertFalse(proves(page(4, 0, 32), page(4, 0, 88), 4, BOTTOM - GAP));
        assertFalse(proves(page(5, 0, 32), page(5, 0, 88), 5, BOTTOM - 2 * GAP));
    }

    private static byte[] page(int ledgers, int missing, int ink) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 244);
        for (int i = 0; i < 5; i++) line(gray, BOTTOM - i * GAP, 24, WIDTH - 25, ink);
        for (int i = 1; i <= ledgers; i++) {
            if (i != missing) line(gray, BOTTOM - (4 + i) * GAP, X - 18, X + 18, ink);
        }
        int center = BOTTOM - (4 + ledgers) * GAP;
        for (int y = center - 7; y <= center + 7; y++) {
            int halfWidth = Math.abs(y - center) >= 6 ? 6 : 10;
            line(gray, y, X - halfWidth, X + halfWidth, ink);
        }
        return gray;
    }

    private static void line(byte[] gray, int y, int left, int right, int ink) {
        Arrays.fill(gray, y * WIDTH + left, y * WIDTH + right + 1, (byte) ink);
    }

    private static boolean proves(byte[] gray, byte[] original, int ledgers, float expectedBottom)
            throws Exception {
        Class<?> head = Class.forName("io.github.luckolite.interpreter.OmrScoreInterpreter$Component");
        var constructor = head.getDeclaredConstructor(int.class, int.class, int.class,
                int.class, int.class, float.class, float.class);
        constructor.setAccessible(true);
        int y = BOTTOM - (4 + ledgers) * GAP;
        Object component = constructor.newInstance(270, X - 10, X + 10, y - 7, y + 7,
                (float) X, (float) y);
        var method = OmrScoreInterpreter.class.getDeclaredMethod("thirdLedgerOnPrintedStaff",
                byte[].class, byte[].class, int.class, int.class, head, float.class, float.class);
        method.setAccessible(true);
        return (boolean) method.invoke(null, gray, original, WIDTH, HEIGHT, component,
                expectedBottom, (float) GAP);
    }
}
