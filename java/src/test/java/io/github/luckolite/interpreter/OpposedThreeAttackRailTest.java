// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class OpposedThreeAttackRailTest {
    private static final int WIDTH = 200, HEIGHT = 220;
    private static final CrossStaffBeamDetector.Head LOWER = new CrossStaffBeamDetector.Head(50, 180, 19);
    private static final CrossStaffBeamDetector.Head MIDDLE = new CrossStaffBeamDetector.Head(100, 72, 19);
    private static final CrossStaffBeamDetector.Head LAST = new CrossStaffBeamDetector.Head(145, 55, 19);

    private static int beamY(int x) {
        return 125 - Math.round((x - 60) * 22 / 75f);
    }

    private static byte[] image(boolean rail, boolean joinedMiddle) {
        var gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        for (int x = 60; x <= 135; x++)
            for (int dy = rail ? -3 : 0; dy <= (rail ? 3 : 0); dy++)
                gray[(beamY(x) + dy) * WIDTH + x] = 0;
        shaft(gray, 60, beamY(60), 180);
        shaft(gray, 90, 72, joinedMiddle ? beamY(90) : 88);
        shaft(gray, 135, 55, beamY(135));
        return gray;
    }

    private static void shaft(byte[] gray, int x, int start, int end) {
        for (int y = start; y <= end; y++) gray[y * WIDTH + x] = 0;
    }

    private static boolean proves(byte[] gray) {
        return CrossStaffBeamDetector.opposedThreeAttackRail(gray, WIDTH, HEIGHT, LOWER, MIDDLE, LAST);
    }

    @Test public void joinsThreeIndependentShaftsAcrossStaves() {
        assertTrue(proves(image(true, true)));
    }

    @Test public void thickBeamCannotClaimTheDisconnectedMiddleShaft() {
        assertFalse(proves(image(true, false)));
    }

    @Test public void thinRuleIsNotAConnectingBeam() {
        assertFalse(proves(image(false, true)));
    }
}
