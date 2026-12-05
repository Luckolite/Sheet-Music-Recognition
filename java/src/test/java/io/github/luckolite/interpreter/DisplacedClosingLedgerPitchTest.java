// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public final class DisplacedClosingLedgerPitchTest {
    private static final int W = 400, H = 250, GAP = 16, X = 224, BOTTOM = 190;

    @Test
    public void recoversAnUpperSpaceAndLineFromThePrintedPhase() throws Exception {
        for (int step : new int[] {11, 12}) {
            byte[] prepared = page(step, 235);
            var phase = prove(prepared, page(step, 175), step);
            assertNotNull(phase);
            assertEquals(step, Math.round((phase[0] - noteY(step)) * 2 / phase[1]));
        }
    }

    @Test
    public void requiresThePossibleLedgerToExistInTheOriginal() throws Exception {
        byte[] raw = page(11, 175);
        Arrays.fill(raw, (BOTTOM - GAP * 5) * W + X + 11,
                (BOTTOM - GAP * 5) * W + X + 20, (byte) 175);
        assertNull(prove(page(11, 235), raw, 11));
    }

    @Test
    public void recoversTheSpaceAboveTwoLedgersWithSmallStaffPhaseDrift() throws Exception {
        int step = 13;
        float trackedBottom = BOTTOM - GAP * .4f;
        byte[] prepared = page(step, 235);
        byte[] original = page(step, 175);
        var phase = prove(prepared, original, step, trackedBottom);
        assertNotNull(phase);
        assertEquals(step, Math.round((phase[0] - noteY(step)) * 2 / phase[1]));

        int innerRow = (BOTTOM - 5 * GAP) * W;
        Arrays.fill(original, innerRow + X - 16, innerRow + X - 10, (byte) 175);
        Arrays.fill(original, innerRow + X - 8, innerRow + X + 17, (byte) 175);
        assertNull(prove(prepared, original, step, trackedBottom));
        assertNull(prove(page(12, 235), page(12, 175), 12, BOTTOM));
    }

    private static int noteY(int step) {
        return BOTTOM - step * GAP / 2;
    }

    private static byte[] page(int step, int paper) {
        byte[] gray = new byte[W * H];
        Arrays.fill(gray, (byte) paper);
        for (int line = 0; line < 5; line++) {
            int row = (BOTTOM - line * GAP) * W;
            Arrays.fill(gray, row + 80, row + 340, (byte) 31);
        }
        for (int line = 5; line <= step / 2; line++) {
            int row = (BOTTOM - line * GAP) * W;
            Arrays.fill(gray, row + X - (step == 11 ? 9 : 16), row + X + 17, (byte) 27);
        }
        int center = noteY(step);
        for (int y = center; y <= 171; y++)
            Arrays.fill(gray, y * W + X - 10, y * W + X - 8, (byte) 25);
        for (int dy = -8; dy <= 8; dy++)
            for (int dx = -10; dx <= 10; dx++)
                if (dx * dx * 64 + dy * dy * 100 <= 6400)
                    gray[(center + dy) * W + X + dx] = 26;
        return gray;
    }

    private static float[] prove(byte[] gray, byte[] original, int step) throws Exception {
        return prove(gray, original, step, 160f);
    }

    private static float[] prove(byte[] gray, byte[] original, int step, float trackedBottom) throws Exception {
        Class<?> host = OmrScoreInterpreter.class;
        var headClass = Class.forName(host.getName() + "$Component");
        var ctor = headClass.getDeclaredConstructor(int.class, int.class, int.class,
                int.class, int.class, float.class, float.class);
        ctor.setAccessible(true);
        int y = noteY(step);
        var head = ctor.newInstance(250, X - 10, X + 10, y - 8, y + 8, (float) X, (float) y);
        var method = host.getDeclaredMethod("displacedClosingLedgerPhase", byte[].class,
                byte[].class, int.class, int.class, headClass, float.class, float[].class);
        method.setAccessible(true);
        return (float[]) method.invoke(null, gray, original, W, H, head, 320f, new float[] {trackedBottom, GAP});
    }
}
