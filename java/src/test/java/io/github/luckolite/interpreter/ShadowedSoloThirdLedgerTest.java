// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class ShadowedSoloThirdLedgerTest {
    private static final int W = 400, H = 340, GAP = 16, X = 187, BOTTOM = 296, Y = BOTTOM - 7 * GAP;
    private final byte[] labels = new byte[W * H];

    @Test public void confirmsTheThirdLedgerOnTheShadowedSoloStaff() throws Exception {
        assertTrue(proved(page(230, 3), page(140, 3), 3));
    }

    @Test public void requiresEveryOriginalLedgerAndThePreparedShaft() throws Exception {
        byte[] gray = page(230, 3), raw = page(140, 3);
        for (int x = X - 16; x <= X + 16; x++)
            if (Math.abs(x - X) >= 11) raw[(Y + GAP) * W + x] = (byte) 140;
        assertFalse(proved(gray, raw, 3));

        raw = page(140, 3);
        for (int y = Y + 3 * GAP + 2; y < Y + 4 * GAP - 2; y++)
            Arrays.fill(gray, y * W + X - 14, y * W + X - 5, (byte) 230);
        assertFalse(proved(gray, raw, 3));
    }

    @Test public void leavesOtherSoloLedgerPhasesOutOfThisAdmission() throws Exception {
        assertFalse(proved(page(230, 4), page(140, 4), 4));
    }

    private byte[] page(int paper, int ledgers) {
        byte[] ink = new byte[W * H];
        Arrays.fill(ink, (byte) paper);
        for (int j = 0; j < 5; j++)
            Arrays.fill(ink, (BOTTOM - j * GAP) * W + 24, (BOTTOM - j * GAP + 1) * W - 24, (byte) 33);
        for (int j = 5; j <= 4 + ledgers; j++) {
            int row = (BOTTOM - j * GAP) * W;
            Arrays.fill(ink, row + X - 16, row + X + 17, (byte) 29);
        }
        int center = BOTTOM - (4 + ledgers) * GAP;
        for (int y = center; y <= BOTTOM - GAP; y++) {
            int start = y * W + X - 10;
            Arrays.fill(ink, start, start + 2, (byte) 25);
            Arrays.fill(labels, start, start + 2, OmrMeasurePostProcessor.STEM_OR_REST);
        }
        for (int dy = -8; dy <= 8; dy++)
            for (int dx = -10; dx <= 10; dx++)
                if (dx * dx * 64 + dy * dy * 100 <= 6400)
                    ink[(center + dy) * W + X + dx] = 25;
        return ink;
    }

    private boolean proved(byte[] gray, byte[] raw, int ledgers) throws Exception {
        Class<?> interpreter = OmrScoreInterpreter.class;
        var staff = Class.forName(interpreter.getName() + "$Staff");
        var component = Class.forName(interpreter.getName() + "$Component");
        var staffConstructor = staff.getDeclaredConstructor(float.class, float.class, float.class);
        staffConstructor.setAccessible(true);
        var owner = staffConstructor.newInstance((float) (BOTTOM - 4 * GAP), (float) BOTTOM, (float) GAP);
        var headConstructor = component.getDeclaredConstructor(int.class, int.class, int.class,
                int.class, int.class, float.class, float.class);
        headConstructor.setAccessible(true);
        int center = BOTTOM - (4 + ledgers) * GAP;
        var head = headConstructor.newInstance(249, X - 10, X + 10, center - 8, center + 8,
                (float) X, (float) center);
        var method = interpreter.getDeclaredMethod("fixedPhaseUpperLedgerShaft", byte[].class,
                byte[].class, byte[].class, int.class, int.class, component, staff, staff);
        method.setAccessible(true);
        return (boolean) method.invoke(null, labels, gray, raw, W, H, head, owner, owner);
    }
}
