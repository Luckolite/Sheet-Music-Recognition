// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import org.junit.Test;

public class RegionalStaffTailTest {
    private static final int WIDTH = 440, HEIGHT = 185;
    private static final int SHORT = 205, PRIOR = 365, END = 384;
    private static final float GAP = 16;

    @Test
    public void followsFiveRulesUpToThePrintedClosingBar() {
        byte[] gray = page();
        bar(gray, END);
        assertEquals(END, recover(gray));
    }

    @Test
    public void refusesABarlessTailOrAnAdditionalInteriorBar() {
        byte[] gray = page();
        assertEquals(SHORT, recover(gray));
        bar(gray, END);
        bar(gray, 274);
        assertEquals(SHORT, recover(gray));
    }

    private static int recover(byte[] gray) {
        return RegionalStaffTail.closingBar(gray, WIDTH, HEIGHT, SHORT, PRIOR, 117, GAP);
    }

    private static byte[] page() {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 244);
        for (int x = 25; x <= END; x++)
            for (int line = 0; line < 5; line++) {
                int y = lower(x) - line * (int) GAP;
                gray[y * WIDTH + x] = 97;
                gray[(y + 1) * WIDTH + x] = (byte) 153;
            }
        return gray;
    }

    private static void bar(byte[] gray, int x) {
        int bottom = lower(x);
        for (int y = bottom - 4 * (int) GAP; y <= bottom; y++) {
            gray[y * WIDTH + x - 1] = 105;
            gray[y * WIDTH + x] = 51;
            gray[y * WIDTH + x + 1] = 111;
        }
    }

    private static int lower(int x) {
        return 119 - Math.max(0, x - 80) / 27;
    }
}
