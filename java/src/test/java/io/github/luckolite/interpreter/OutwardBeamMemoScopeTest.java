// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class OutwardBeamMemoScopeTest {
    private static final int WIDTH = 110, HEIGHT = 100;

    @Test
    public void nestedAndReboundRastersKeepOnlyTheirOwnBeamEvidence() {
        byte[] beams = raster(true), noBeams = raster(false);
        assertTrue(separate(beams));
        assertFalse(separate(noBeams));
        try (var outer = BeamInkConnectivity.memoizeConnections()) {
            BeamInkConnectivity.bindPreparedRaster(beams);
            assertTrue(separate(beams));
            assertTrue(separate(beams));
            assertFalse(separate(noBeams));
            try (var inner = BeamInkConnectivity.memoizeConnections()) {
                BeamInkConnectivity.bindPreparedRaster(noBeams);
                assertFalse(separate(noBeams));
            }
            assertTrue(separate(beams));
            BeamInkConnectivity.bindPreparedRaster(noBeams);
            assertFalse(separate(noBeams));

            // The previously selected raster may change after being detached.
            System.arraycopy(noBeams, 0, beams, 0, beams.length);
            BeamInkConnectivity.bindPreparedRaster(beams);
            assertFalse(separate(beams));
        }
        assertFalse(separate(beams));
    }

    private static boolean separate(byte[] gray) {
        return SeparateBeamGroups.between(gray, WIDTH, HEIGHT, 35, 55, 66, 55, 10);
    }

    private static byte[] raster(boolean drawBeams) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        for (int y = 25; y <= 55; y++) {
            gray[y * WIDTH + 35] = 12;
            gray[y * WIDTH + 66] = 12;
        }
        if (drawBeams)
            for (int y = 24; y <= 26; y++) {
                Arrays.fill(gray, y * WIDTH + 19, y * WIDTH + 36, (byte) 12);
                Arrays.fill(gray, y * WIDTH + 66, y * WIDTH + 83, (byte) 12);
            }
        return gray;
    }
}
