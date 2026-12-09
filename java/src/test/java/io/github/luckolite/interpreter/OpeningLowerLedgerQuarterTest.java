// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class OpeningLowerLedgerQuarterTest {
    private static final int WIDTH = 200, HEIGHT = 237;

    @Test
    public void centeredTwoLedgerHeadSharesABareQuarterShaft() throws Exception {
        assertTrue(proves(raster(true, false), raster(true, false)));
    }

    @Test
    public void eitherMissingLedgerOrAFlagBlocksTheQuarterProof() throws Exception {
        assertFalse(proves(raster(true, false), raster(false, false)));
        assertFalse(proves(raster(false, false), raster(true, false)));
        assertFalse(proves(raster(true, true), raster(true, false)));
    }

    private record Raster(byte[] ink, byte[] labels) {}

    private static Raster raster(boolean ledger, boolean flag) {
        byte[] labels = new byte[WIDTH * HEIGHT], ink = new byte[labels.length];
        Arrays.fill(ink, (byte) 246);
        for (int y = 77; y <= 153; y += 19) {
            Arrays.fill(labels, y * WIDTH + 20, y * WIDTH + 175, OmrMeasurePostProcessor.STAFF);
            Arrays.fill(ink, y * WIDTH + 20, y * WIDTH + 175, (byte) 30);
        }
        for (int y : new int[] {124, 191})
            for (int dy = -9; dy <= 9; dy++)
                for (int dx = -10; dx <= 10; dx++)
                    if (dx * dx / 100.0 + dy * dy / 81.0 <= 1) {
                        ink[(y + dy) * WIDTH + 90 + dx] = 27;
                        labels[(y + dy) * WIDTH + 90 + dx] = OmrMeasurePostProcessor.NOTEHEAD;
                    }
        for (int y = 70; y <= 191; y++)
            Arrays.fill(ink, y * WIDTH + 98, y * WIDTH + 101, (byte) 28);
        for (int y : new int[] {172, 191})
            if (y != 172 || ledger) Arrays.fill(ink, y * WIDTH + 76, y * WIDTH + 104, (byte) 29);
        if (flag) Arrays.fill(ink, 73 * WIDTH + 98, 73 * WIDTH + 115, (byte) 29);
        return new Raster(ink, labels);
    }

    private static boolean proves(Raster prepared, Raster source) throws Exception {
        var staff = new OmrScoreInterpreter.Staff(77, 153, 19);
        staff.index = 1;
        staff.count = 2;
        Class<?> component = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var head = component.getDeclaredConstructor(int.class, int.class, int.class, int.class, int.class,
                float.class, float.class);
        head.setAccessible(true);
        Object low = head.newInstance(285, 80, 100, 182, 200, 90f, 191f);
        Object high = head.newInstance(285, 80, 100, 115, 133, 90f, 124f);
        var proof = OmrScoreInterpreter.class.getDeclaredMethod("openingCenteredLowerLedgerQuarter", byte[].class,
                byte[].class, byte[].class, int.class, int.class, component, OmrScoreInterpreter.Staff.class,
                List.class, List.class);
        proof.setAccessible(true);
        return (Boolean) proof.invoke(null, prepared.labels(), prepared.ink(), source.ink(), WIDTH, HEIGHT, low, staff,
                List.of(new MeasureRegion(.27f, .90f, .18f, .96f)), List.of(high, low));
    }
}
