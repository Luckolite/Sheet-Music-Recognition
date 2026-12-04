// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.List;
import org.junit.Test;

public class InterruptedPrintedStaffEndTest {
    private static final int CUT = ShadedPrintedStaffEndTest.CUT;
    private static final int END = 337;
    private static final int W = ShadedPrintedStaffEndTest.W;

    @Test
    public void interruptedRulesAndShortBackgroundFleckKeepThePrintedClosingBar() {
        var score = interruptedEnding(false);
        assertEquals(Integer.valueOf(CUT), score.cut(List.of(20, CUT, END)));
    }

    @Test
    public void interruptedRulesWithContinuousRailsBeyondTheBarKeepTheStaff() {
        var score = interruptedEnding(true);
        assertNull(score.cut(List.of(20, CUT, END)));
    }

    private static ShadedPrintedStaffEndTest.Drawing interruptedEnding(boolean continuing) {
        var score = new ShadedPrintedStaffEndTest.Drawing(continuing, 5, 0);
        for (int rule = 0; rule < 5; rule++) {
            int base = (70 + 16 * rule) * W;
            for (int x : new int[] {CUT - 48, CUT - 32, CUT - 16}) {
                score.g[base + x] = (byte) 130;
            }
            for (int x = CUT + 26; x <= CUT + 28; x++) {
                score.g[base + x] = 25;
            }
        }
        return score;
    }
}
