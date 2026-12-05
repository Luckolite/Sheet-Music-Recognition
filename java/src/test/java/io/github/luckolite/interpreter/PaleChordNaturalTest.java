// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class PaleChordNaturalTest {
    private static final int WIDTH = 194, HEIGHT = 185, Y = 91, X = 136, GAP = 21;

    @Test
    public void recoversThePaleRightSpineInAThreeHeadChord() throws Exception {
        assertTrue(proves(page(true, true), page(true, true), true));
    }

    @Test
    public void isolatedHeadCannotBorrowAChordCancellation() throws Exception {
        assertFalse(proves(page(true, true), page(true, true), false));
    }

    @Test
    public void paleSpineMustSurviveInTheOriginal() throws Exception {
        assertFalse(proves(page(true, true), page(true, false), true));
    }

    @Test
    public void singleFlatBowlCannotBorrowASecondCrossbar() throws Exception {
        var flat = page(false, true);
        assertFalse(proves(flat, flat.clone(), true));
    }

    private static byte[] page(boolean upperBar, boolean tail) {
        byte[] ink = new byte[WIDTH * HEIGHT];
        Arrays.fill(ink, (byte) 250);
        for (int y = Y - 26; y <= Y + 12; y++) ink[y * WIDTH + 102] = 72;
        if (tail)
            for (int y = Y + 11; y <= Y + 27; y++) ink[y * WIDTH + 109] = (byte) 214;
        if (upperBar) connector(ink, Y - 10);
        connector(ink, Y + 9);
        for (int center : new int[] {Y - GAP, Y, Y + GAP})
            for (int y = center - 9; y <= center + 9; y++)
                for (int x = X - 11; x <= X + 11; x++)
                    if ((x - X) * (x - X) * 81 + (y - center) * (y - center) * 121 <= 9801)
                        ink[y * WIDTH + x] = 48;
        return ink;
    }

    private static void connector(byte[] ink, int leftY) {
        for (int x = 102; x <= 109; x++) {
            int y = leftY - (x - 102) / 2;
            for (int row = y - 1; row <= y + 2; row++) ink[row * WIDTH + x] = 43;
        }
    }

    private static boolean proves(byte[] gray, byte[] original, boolean chord) throws Exception {
        var component = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var bounds = component.getDeclaredConstructor(
                int.class, int.class, int.class, int.class, int.class, float.class, float.class);
        bounds.setAccessible(true);
        Object glyph = bounds.newInstance(260, 100, 114, Y - 24, Y + 12, 105f, Y - 3f);
        Object head = bounds.newInstance(342, X - 11, X + 11, Y - 9, Y + 9, (float) X, (float) Y);
        Object upper = bounds.newInstance(342, X - 11, X + 11, Y - GAP - 9, Y - GAP + 9,
                (float) X, (float) (Y - GAP));
        Object lower = bounds.newInstance(342, X - 11, X + 11, Y + GAP - 9, Y + GAP + 9,
                (float) X, (float) (Y + GAP));
        var method = OmrScoreInterpreter.class.getDeclaredMethod("paleNaturalInUnbeamedChord",
                byte[].class, byte[].class, int.class, int.class, component, component, List.class, float.class);
        method.setAccessible(true);
        return (boolean) method.invoke(null, gray, original, WIDTH, HEIGHT, glyph, head,
                chord ? List.of(upper, head, lower) : List.of(head), (float) GAP);
    }
}
