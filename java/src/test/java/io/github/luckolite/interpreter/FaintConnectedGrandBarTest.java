// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class FaintConnectedGrandBarTest {
    private static final int WIDTH = 700;
    private static final int HEIGHT = 376;
    private static final int UPPER = 50;
    private static final int LOWER = 240;
    private static final int GAP = 15;
    private static final int BAR = 360;

    @Test
    public void recognizesOneFiniteFaintSlantedRule() throws Exception {
        var page = new Page();
        page.betweenStaffRule(0, 1);
        assertTrue(page.provesRule());
    }

    @Test
    public void rejectsABrokenOrBroadBetweenStaffMark() throws Exception {
        var broken = new Page();
        broken.betweenStaffRule(9, 1);
        assertFalse(broken.provesRule());
        var broad = new Page();
        broad.betweenStaffRule(0, 13);
        assertFalse(broad.provesRule());
    }

    @Test
    public void rejectsAFaintRuleThatContinuesPastTheStaff() throws Exception {
        var page = new Page();
        page.betweenStaffRule(0, 1);
        for (int y = UPPER - 15; y < UPPER; y++)
            page.mark(Math.round(BAR - (y - 175) * .016f), y, 176);
        assertFalse(page.provesRule());
    }

    private static final class Page {
        private final byte[] gray = new byte[WIDTH * HEIGHT];

        Page() {
            Arrays.fill(gray, (byte) 255);
            for (int top : new int[] {UPPER, LOWER}) {
                for (int row = top; row <= top + 4 * GAP; row += GAP) {
                    for (int x = 40; x <= 660; x++) mark(x, row, 15);
                }
            }
        }

        void betweenStaffRule(int hole, int thickness) {
            int mid = (UPPER + LOWER + 4 * GAP) / 2;
            for (int y = UPPER; y <= LOWER + 4 * GAP; y++) {
                if (hole > 0 && y >= mid + 12 && y < mid + 12 + hole) continue;
                int x = Math.round(BAR - (y - mid) * .016f);
                for (int dx = -thickness / 2; dx <= thickness / 2; dx++)
                    mark(x + dx, y, 176);
            }
        }

        boolean provesRule() throws Exception {
            var proof = OmrMeasurePostProcessor.class.getDeclaredMethod(
                    "faintConnectedAxis", byte[].class, int.class, int.class, int.class,
                    int.class, int.class, int.class, int.class, int.class, float.class);
            proof.setAccessible(true);
            return (boolean) proof.invoke(null, gray, WIDTH, HEIGHT, BAR,
                    UPPER, UPPER + 4 * GAP, LOWER, LOWER + 4 * GAP, 5, (float) GAP);
        }

        private void mark(int x, int y, int tone) {
            int at = y * WIDTH + x;
            gray[at] = (byte) Math.min(gray[at] & 255, tone);
        }
    }
}
