// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class FaintGrandStaffBraceTest {
    private static final int WIDTH = 420, HEIGHT = 390, TOP = 52, BOTTOM = 340;
    private static final List<PlayingTechniqueDetector.Staff> STAFFS = List.of(
            new PlayingTechniqueDetector.Staff(TOP, TOP + 64, 16, 0, 2),
            new PlayingTechniqueDetector.Staff(BOTTOM - 64, BOTTOM, 16, 1, 2));
    private static final List<MeasureRegion> BARS = List.of(new MeasureRegion(.55f, .96f, .1f, .92f));

    @Test
    public void onlyPairedEvidenceCanShareAFaintlyJoinedGrandStaff() {
        byte[] prepared = drawing(170, true, true);
        byte[] original = drawing(184, true, true);
        assertTrue(GrandStaffDynamics.bracedPairs(STAFFS, BARS, prepared, WIDTH, HEIGHT).isEmpty());
        assertEquals(1, GrandStaffDynamics.bracedPairs(STAFFS, BARS, prepared, WIDTH, HEIGHT, original).size());
    }

    @Test
    public void theOpeningRuleAndCurvedShouldersMustBePresentInBothPlanes() {
        byte[] intact = drawing(170, true, true);
        for (byte[] cut : List.of(drawing(184, false, true), drawing(184, true, false))) {
            assertTrue(GrandStaffDynamics.bracedPairs(STAFFS, BARS, intact, WIDTH, HEIGHT, cut).isEmpty());
            assertTrue(GrandStaffDynamics.bracedPairs(STAFFS, BARS, cut, WIDTH, HEIGHT, intact).isEmpty());
        }
    }

    private static byte[] drawing(int ink, boolean curved, boolean joined) {
        byte[] out = new byte[WIDTH * HEIGHT];
        Arrays.fill(out, (byte) 250);
        for (int y = TOP; y <= BOTTOM; y++) {
            double t = (y - TOP) / (double) (BOTTOM - TOP);
            double shoulder = t < .34 ? t / .34 : t < .5 ? (.5 - t) / .16
                    : t < .64 ? (t - .5) / .14 : (1 - t) / .36;
            int x = 104 + (curved ? (int) Math.round(16 * shoulder) : 0);
            for (int i = 0; i < 2; i++) out[y * WIDTH + x + i] = (byte) ink;
            if (joined) for (int i = 0; i < 2; i++) out[y * WIDTH + 136 + i] = (byte) 135;
        }
        return out;
    }
}
