// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class OpposedFirstLedgerSpaceTest {
    private static final int W = 250, H = 230, X = 141, BOTTOM = 130, GAP = 17;

    @Test
    public void opposedStemAboveFirstLedgerKeepsLowerNoteInTheSpace() throws Exception {
        byte[] gray = page(true, false, true);
        byte[] raw = gray.clone();
        assertTrue(proves(gray, raw));
        assertFalse(proves(gray, page(false, false, true)));
        assertFalse(proves(gray, page(true, false, false)));
    }

    @Test
    public void centeredSecondLedgerPreservesTheActuallyLowerPitch() throws Exception {
        byte[] secondLedger = page(true, true, true);
        assertFalse(proves(secondLedger, secondLedger.clone()));
    }

    private static boolean proves(byte[] gray, byte[] raw) throws Exception {
        var owner = OmrScoreInterpreter.class;
        var c = Class.forName(owner.getName() + "$Component");
        var ctor = c.getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        var low = ctor.newInstance(250, X - 9, X + 9, 152, 169, (float) X, 161f);
        var high = ctor.newInstance(250, X - 9, X + 8, 131, 149, (float) X, 140f);
        var proof = owner.getDeclaredMethod("opposedFirstLedgerSpace",
                byte[].class, byte[].class, int.class, int.class, c, List.class, float.class, float.class);
        proof.setAccessible(true);
        return (boolean) proof.invoke(null, gray, raw, W, H, low,
                List.of(low, high), (float) BOTTOM, (float) GAP);
    }

    private static byte[] page(boolean ledger, boolean second, boolean upstem) {
        byte[] data = new byte[W * H];
        Arrays.fill(data, (byte) 245);
        for (int row = BOTTOM; row >= BOTTOM - 4 * GAP; row -= GAP) line(data, 24, 225, row);
        for (int cy : new int[] {140, 161})
            for (int y = cy - 9; y <= cy + 9; y++)
                for (int x = X - 10; x <= X + 10; x++)
                    if (Math.hypot((x - X) / 9.7, (y - cy) / 9.0) < 1)
                        data[y * W + x] = 30;
        if (upstem)
            for (int y = 91; y <= 140; y++)
                Arrays.fill(data, y * W + X + 7, y * W + X + 10, (byte) 30);
        if (ledger) line(data, X - 16, X + 16, 149);
        if (second) line(data, X - 16, X + 16, 161);
        return data;
    }

    private static void line(byte[] data, int first, int last, int row) {
        for (int y = row - 1; y <= row + 1; y++)
            Arrays.fill(data, y * W + first, y * W + last + 1, (byte) 30);
    }
}
