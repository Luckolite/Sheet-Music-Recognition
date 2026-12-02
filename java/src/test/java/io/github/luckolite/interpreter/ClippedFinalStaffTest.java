// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class ClippedFinalStaffTest {
    private static final int WIDTH = 512, HEIGHT = 270;
    private static final int LEFT = 24, RIGHT = 488, GAP = 12, BOTTOM = 268;

    @Test
    public void followsThePhysicalFifthRailOutOfTheImage() throws Exception {
        assertTrue(crosses(drawn(.05f, false), .05f));
        assertFalse(crosses(drawn(0, false), 0));
        assertFalse(crosses(drawn(0, true), 0));
    }

    private static byte[] drawn(float slope, boolean eraseBottom) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        for (int x = LEFT; x <= RIGHT; x++) {
            for (int line = 0; line < 5; line++) {
                if (line == 4 && eraseBottom && x >= WIDTH / 2) continue;
                int y = Math.round(BOTTOM - (4 - line) * GAP + slope * (x - WIDTH * .5f));
                if (y >= 0 && y < HEIGHT) gray[y * WIDTH + x] = 0;
            }
        }
        return gray;
    }

    private static boolean crosses(byte[] gray, float slope) throws Exception {
        var owner = OmrMeasurePostProcessor.class;
        var type = Class.forName(owner.getName() + "$StaffRun");
        var ctor = type.getDeclaredConstructor(int.class, int.class, float.class,
                int.class, int.class, List.class, float.class);
        ctor.setAccessible(true);
        var staff = ctor.newInstance(BOTTOM - 4 * GAP, BOTTOM, (float) GAP,
                LEFT, RIGHT, List.of(LEFT, RIGHT), slope);
        var proof = owner.getDeclaredMethod("bottomRailCrossesPage",
                byte[].class, int.class, int.class, type);
        proof.setAccessible(true);
        return (boolean) proof.invoke(null, gray, WIDTH, HEIGHT, staff);
    }
}
