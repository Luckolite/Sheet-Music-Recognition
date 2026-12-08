// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

/** Generated quarter-rest and held-out stem/foot controls. */
public class RestLedUpperTripletContourTest {
    private static final int WIDTH = 160;
    private static final int HEIGHT = 130;
    private static final int GAP = 16;
    private static final int X = 72;
    private static final int Y = 95;

    @Test
    public void filledPaperAndFadedPaperResolveTheQuarterRestFoot() throws Exception {
        assertTrue(owns(quarterRest(250, 35)));
        assertTrue(owns(quarterRest(224, 130)));
    }

    @Test
    public void continuousStemCannotOwnTheQuarterRestColumn() throws Exception {
        byte[] ink = paper(243);
        for (int y = 56; y <= 96; y++) row(ink, y, X, X + 2, 45);
        for (int y = 88; y <= 95; y++) row(ink, y, X - 3, X + 13, 45);
        assertFalse(owns(ink));
    }

    @Test
    public void joinedOrErasedFootRetainsTheOriginalOwnership() throws Exception {
        byte[] joined = quarterRest(245, 47);
        row(joined, 94, X - 5, X + 13, 47);
        row(joined, 95, X - 5, X + 13, 47);
        assertFalse(owns(joined));

        byte[] erased = quarterRest(245, 47);
        row(erased, 94, X - 6, X + 15, 245);
        row(erased, 95, X - 6, X + 15, 245);
        assertFalse(owns(erased));
    }

    private static boolean owns(byte[] gray) throws Exception {
        var proof = RepeatedBeamedTriplets.class.getDeclaredMethod("openingQuarterRestContour",
                byte[].class, int.class, int.class, float.class, float.class, float.class);
        proof.setAccessible(true);
        return (boolean) proof.invoke(null, gray, WIDTH, HEIGHT, (float) X, (float) Y, (float) GAP);
    }

    private static byte[] quarterRest(int background, int shade) {
        byte[] ink = paper(background);
        for (int y = 56; y <= 63; y++) row(ink, y, X + 4 + (y - 56) / 3, X + 6 + (y - 56) / 2, shade);
        for (int y = 67; y <= 78; y++) {
            int inset = Math.abs(73 - y) / 3;
            row(ink, y, X - 2 + inset, X + 9 - inset, shade);
        }
        for (int y = 82; y <= 86; y++) row(ink, y, X + 6, X + 8, shade);
        for (int y = 87; y <= 93; y++) row(ink, y, X - Math.min(5, y - 85), X + 12, shade);
        for (int y = 94; y <= 95; y++) {
            row(ink, y, X - 5, X + 1, shade);
            row(ink, y, X + 6, X + 13, shade);
        }
        for (int y = 65; y <= 97; y += GAP) row(ink, y, 8, WIDTH - 9, shade);
        return ink;
    }

    private static byte[] paper(int shade) {
        byte[] ink = new byte[WIDTH * HEIGHT];
        Arrays.fill(ink, (byte) shade);
        return ink;
    }

    private static void row(byte[] ink, int y, int left, int right, int shade) {
        Arrays.fill(ink, y * WIDTH + left, y * WIDTH + right + 1, (byte) shade);
    }
}
