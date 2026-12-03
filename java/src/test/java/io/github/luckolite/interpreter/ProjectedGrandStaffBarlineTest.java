// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class ProjectedGrandStaffBarlineTest {
    private static final int WIDTH = 160, HEIGHT = 310, BAR = 80;
    private static final float[] UPPER = {32, 50, 68, 86, 104};
    private static final float[] LOWER = {210, 228, 246, 264, 282};

    @Test public void acceptsFiniteCommonBarThroughBetweenStaffMarks() throws Exception {
        byte[] gray = page();
        draw(gray, 20, 22, 65, 91); // Slur ink at the old single cap sample.
        draw(gray, 144, 146, 50, 110);
        draw(gray, 157, 160, 50, 110); // Two hairpin branches between the staves.
        assertTrue(proves(gray));
    }

    @Test public void rejectsAStaffSpaceBranchOrExtendingStem() throws Exception {
        byte[] headOnBar = page();
        draw(headOnBar, 55, 62, BAR - 3, BAR + 14);
        assertFalse(proves(headOnBar));

        byte[] continuingStem = page();
        draw(continuingStem, 10, 31, BAR, BAR + 1);
        assertFalse(proves(continuingStem));

        byte[] missingContinuity = page();
        for (int y = 130; y < 138; y++)
            Arrays.fill(missingContinuity, y * WIDTH, (y + 1) * WIDTH, (byte) 255);
        assertFalse(proves(missingContinuity));
    }

    @Test public void acceptsTwoFiniteRulesJoinedByLighterInk() throws Exception {
        byte[] gray = pairedRules((byte) 112);
        draw(gray, 144, 147, 65, 103); // A slur crosses through both rules.
        assertFalse(proves(gray));
        assertTrue(provesDouble(gray));
    }

    @Test public void rejectsASolidShaftOrExtendingPair() throws Exception {
        assertFalse(provesDouble(pairedRules((byte) 40)));

        byte[] extending = pairedRules((byte) 112);
        draw(extending, 10, 31, BAR - 1, BAR + 1);
        assertFalse(provesDouble(extending));

        byte[] attached = pairedRules((byte) 112);
        draw(attached, 150, 157, BAR + 3, BAR + 14);
        assertFalse(provesDouble(attached));
    }

    private static boolean provesDouble(byte[] gray) throws Exception {
        Class<?> budget = Class.forName(OmrMeasurePostProcessor.class.getName() + "$GrandBarWork");
        var constructor = budget.getDeclaredConstructor();
        constructor.setAccessible(true);
        var proof = OmrMeasurePostProcessor.class.getDeclaredMethod(
                "finiteProjectedDoubleBar", byte[].class, int.class, int.class, int.class,
                float.class, float.class, float[].class, float[].class, budget);
        proof.setAccessible(true);
        return (boolean) proof.invoke(null, gray, WIDTH, HEIGHT, BAR, 18f, 0f, UPPER, LOWER,
                constructor.newInstance());
    }

    private static byte[] pairedRules(byte seam) {
        byte[] gray = page();
        for (int y = 32; y <= 282; y++) {
            int row = y * WIDTH;
            if (gray[row + 20] == 0) continue; // Keep horizontal staff crossings.
            Arrays.fill(gray, row + BAR - 4, row + BAR + 5, (byte) 40);
            Arrays.fill(gray, row + BAR - 1, row + BAR + 2, seam);
        }
        return gray;
    }

    private static boolean proves(byte[] gray) throws Exception {
        var proof = OmrMeasurePostProcessor.class.getDeclaredMethod(
                "finiteProjectedGrandBar", byte[].class, int.class, int.class, int.class,
                float.class, float[].class, float[].class);
        proof.setAccessible(true);
        return (boolean) proof.invoke(null, gray, WIDTH, HEIGHT, BAR, 18f, UPPER, LOWER);
    }

    private static byte[] page() {
        byte[] result = new byte[WIDTH * HEIGHT];
        Arrays.fill(result, (byte) 255);
        for (float[] staff : new float[][] {UPPER, LOWER})
            for (float rail : staff) draw(result, (int) rail, (int) rail, 20, 140);
        draw(result, 32, 282, BAR, BAR + 1);
        return result;
    }

    private static void draw(byte[] gray, int top, int bottom, int left, int right) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(gray, y * WIDTH + left, y * WIDTH + right + 1, (byte) 0);
    }
}
