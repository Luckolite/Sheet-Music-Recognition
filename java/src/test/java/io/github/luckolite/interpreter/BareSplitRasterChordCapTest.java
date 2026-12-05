// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class BareSplitRasterChordCapTest {
    private static final int WIDTH = 340, HEIGHT = 260, X = 165, TOP = 55, GAP = 31, TIP = 41;

    @Test
    public void keepsTheFilledDyadQuarterWhenOnlyStaffRulesCrossItsShaft() throws Exception {
        assertTrue(bare(false, false, true));
        assertFalse(bare(true, false, true));
        assertFalse(bare(false, true, true));
        assertFalse(bare(false, false, false));
    }

    private static boolean bare(boolean sourceWing, boolean analysisWing, boolean hasMate) throws Exception {
        Class<?> staff = Class.forName(OmrScoreInterpreter.class.getName() + "$Staff");
        var staffCtor = staff.getDeclaredConstructor(float.class, float.class, float.class);
        staffCtor.setAccessible(true);
        Object upper = staffCtor.newInstance((float) TOP, (float) (TOP + 4 * GAP), (float) GAP);
        Class<?> component = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var headCtor = component.getDeclaredConstructors()[0];
        headCtor.setAccessible(true);
        int upperY = TOP + 3 * GAP, lowerY = upperY + GAP;
        Object head = headCtor.newInstance(570, X - 18, X + 19, upperY - 13, upperY + 13, (float) X, (float) upperY);
        Object mate = headCtor.newInstance(570, X - 18, X + 19, lowerY - 13, lowerY + 13, (float) X, (float) lowerY);
        var method = OmrScoreInterpreter.class.getDeclaredMethod("bareSplitRasterChordCap",
                byte[].class, byte[].class, int.class, int.class, component, staff, List.class);
        method.setAccessible(true);
        return (boolean) method.invoke(null, draw(analysisWing), draw(sourceWing),
                WIDTH, HEIGHT, head, upper, hasMate ? List.of(head, mate) : List.of(head));
    }

    private static byte[] draw(boolean wing) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 250);
        for (int line = 0; line < 5; line++) {
            int y = TOP + line * GAP;
            for (int i = y - 2; i <= y + 2; i++)
                Arrays.fill(gray, i * WIDTH + 20, i * WIDTH + WIDTH - 20, (byte) 160);
        }
        for (int y = TIP; y <= TOP + 4 * GAP; y++)
            Arrays.fill(gray, y * WIDTH + X + 16, y * WIDTH + X + 19, (byte) 105);
        if (wing)
            for (int y = TIP + 1; y <= TIP + 5; y++)
                Arrays.fill(gray, y * WIDTH + X + 16, y * WIDTH + X + 44, (byte) 80);
        for (int yMid : new int[] {TOP + 3 * GAP, TOP + 4 * GAP}) {
            for (int y = yMid - 13; y <= yMid + 13; y++) for (int x = X - 18; x <= X + 18; x++) {
                double u = .89 * (x - X) - .46 * (y - yMid);
                double v = .46 * (x - X) + .89 * (y - yMid);
                if (u * u / 350 + v * v / 95 <= 1) gray[y * WIDTH + x] = 75;
            }
        }
        return gray;
    }
}
