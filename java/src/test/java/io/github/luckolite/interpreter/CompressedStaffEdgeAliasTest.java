// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public final class CompressedStaffEdgeAliasTest {
    private static final int WIDTH = 320;
    private static final int HEIGHT = 340;

    private static void rails(byte[] gray, int top, int gap) {
        for (int line = 0; line < 5; line++)
            Arrays.fill(gray, (top + line * gap) * WIDTH + 20,
                    (top + line * gap) * WIDTH + WIDTH - 20, (byte) 55);
    }

    private static int count(boolean printAlias, int aliasTop) throws Exception {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        rails(gray, 54, 19);
        rails(gray, 220, 19);
        if (printAlias) rails(gray, aliasTop, 6);

        var type = Class.forName(OmrScoreInterpreter.class.getName() + "$Staff");
        var constructor = type.getDeclaredConstructor(float.class, float.class, float.class);
        constructor.setAccessible(true);
        var staffs = new ArrayList<>(List.of(
                constructor.newInstance(54, 130, 19),
                constructor.newInstance(aliasTop, aliasTop + 24, 6),
                constructor.newInstance(220, 296, 19)));
        var cleanup = OmrScoreInterpreter.class.getDeclaredMethod(
                "removeCompressedOverlappingStaffAliases", List.class, byte[].class,
                int.class, int.class);
        cleanup.setAccessible(true);
        cleanup.invoke(null, staffs, gray, WIDTH, HEIGHT);
        return staffs.size();
    }

    @Test
    public void discardsUnprintedOverlapAtOneOuterRule() throws Exception {
        assertEquals(2, count(false, 124));
    }

    @Test
    public void retainsIndependentlyPrintedSmallStaff() throws Exception {
        assertEquals(3, count(true, 124));
    }

    @Test
    public void discardsUnprintedOverlapShorterThanOneAliasGap() throws Exception {
        assertEquals(2, count(false, 125));
    }

    @Test
    public void retainsPrintedSmallStaffAtTheSameShallowOverlap() throws Exception {
        assertEquals(3, count(true, 125));
    }

    @Test
    public void retainsSeparateSmallStaffWithWeakInk() throws Exception {
        assertEquals(3, count(false, 131));
    }

    @Test
    public void rejectsUnprintedAliasesThatDominateTheGapMedian() throws Exception {
        assertEquals(2, countWithCompressedMajority(false));
        assertEquals(3, countWithCompressedMajority(true));
    }

    private static int countWithCompressedMajority(boolean printSmallStaff) throws Exception {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        rails(gray, 54, 19);
        float slope = .10f;
        for (int x = 20; x < WIDTH - 20; x++) {
            for (int line = 0; line < 5; line++) {
                int y = Math.round(220 + line * 19 + slope * (x - WIDTH * .5f));
                gray[y * WIDTH + x] = 55;
            }
        }
        if (printSmallStaff) rails(gray, 299, 6);

        var type = Class.forName(OmrScoreInterpreter.class.getName() + "$Staff");
        var constructor = type.getDeclaredConstructor(float.class, float.class, float.class);
        constructor.setAccessible(true);
        var curved = constructor.newInstance(220, 296, 19);
        var pitchSlope = type.getDeclaredField("pitchSlope");
        pitchSlope.setAccessible(true);
        pitchSlope.setFloat(curved, slope);
        var staffs = new ArrayList<>(List.of(
                constructor.newInstance(43, 67, 6),
                constructor.newInstance(54, 130, 19),
                constructor.newInstance(209, 233, 6),
                curved,
                constructor.newInstance(299, 323, 6)));
        var cleanup = OmrScoreInterpreter.class.getDeclaredMethod("removeCompressedOverlappingStaffAliases",
                List.class, byte[].class, int.class, int.class);
        cleanup.setAccessible(true);
        cleanup.invoke(null, staffs, gray, WIDTH, HEIGHT);
        return staffs.size();
    }
}
