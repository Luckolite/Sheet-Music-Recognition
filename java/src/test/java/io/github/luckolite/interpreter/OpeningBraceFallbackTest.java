// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public final class OpeningBraceFallbackTest {
    private static final int W = 190, H = 300, TOP = 50, BOTTOM = 250, GAP = 10;
    private static final int RULE = 120, BEFORE_FIRST_ATTACK = 155;

    @Test
    public void splitCuspBesideOpeningRuleCountsAsOneBrace() {
        byte[] gray = page();
        drawSplitBrace(gray);
        assertTrue(GrandStaffDynamics.hasBrace(gray, W, H, BEFORE_FIRST_ATTACK, TOP, BOTTOM, GAP));
    }

    @Test
    public void aThinOpeningRuleCanMoveToAnAdjacentRasterColumn() {
        byte[] gray = new byte[W * H];
        Arrays.fill(gray, (byte) 255);
        for (int y = TOP; y <= BOTTOM; y++) {
            int drift = y >= (TOP + BOTTOM) / 2 ? 1 : 0;
            gray[y * W + RULE + drift] = 0;
        }
        drawSplitBrace(gray);
        assertTrue(GrandStaffDynamics.hasBrace(gray, W, H, BEFORE_FIRST_ATTACK, TOP, BOTTOM, GAP));
    }

    private static void drawSplitBrace(byte[] gray) {
        float[] positions = {0, .2f, .36f, .5f, .63f, .80f, 1};
        int[] columns = {109, 94, 102, 86, 102, 94, 109};
        for (int y = TOP; y <= BOTTOM; y++) {
            if (y >= 151 && y < 156) continue;
            float f = (y - TOP) / (float) (BOTTOM - TOP);
            int segment = 0;
            while (segment + 1 < positions.length - 1 && f > positions[segment + 1]) segment++;
            float ratio = (f - positions[segment]) / (positions[segment + 1] - positions[segment]);
            int x = Math.round(columns[segment] + ratio * (columns[segment + 1] - columns[segment]));
            Arrays.fill(gray, y * W + x, y * W + x + 4, (byte) 0);
        }
    }

    @Test
    public void aBracketWithTwoHooksAndAnOpeningRuleIsNotACurlyBrace() {
        byte[] gray = page();
        for (int y = TOP; y <= BOTTOM; y++) gray[y * W + 96] = 0;
        for (int y : new int[] {TOP, BOTTOM})
            Arrays.fill(gray, y * W + 96, y * W + 117, (byte) 0);
        assertFalse(GrandStaffDynamics.hasBrace(gray, W, H, BEFORE_FIRST_ATTACK, TOP, BOTTOM, GAP));
    }

    @Test
    public void faintRailBesideFirstBarStillRequiresTheCurvedBrace() {
        byte[] gray = page();
        drawSplitBrace(gray);
        fadeInk(gray);
        assertTrue(GrandStaffDynamics.hasBrace(gray, W, H, RULE + 5, TOP, BOTTOM, GAP));

        gray = page();
        for (int y = TOP; y <= BOTTOM; y++) gray[y * W + 96] = 0;
        for (int x = 96; x < 115; x++) {
            gray[TOP * W + x] = 0;
            gray[BOTTOM * W + x] = 0;
        }
        fadeInk(gray);
        assertFalse(GrandStaffDynamics.hasBrace(gray, W, H, RULE + 5, TOP, BOTTOM, GAP));
    }

    private static void fadeInk(byte[] gray) {
        for (int i = 0; i < gray.length; i++)
            if (gray[i] == 0) gray[i] = (byte) 156;
    }

    private static byte[] page() {
        byte[] gray = new byte[W * H];
        Arrays.fill(gray, (byte) 255);
        for (int y = TOP; y <= BOTTOM; y++)
            Arrays.fill(gray, y * W + RULE, y * W + RULE + 3, (byte) 0);
        return gray;
    }
}