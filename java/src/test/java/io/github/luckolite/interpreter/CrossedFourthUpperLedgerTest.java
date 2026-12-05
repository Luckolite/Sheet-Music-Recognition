// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class CrossedFourthUpperLedgerTest {
    private static final int WIDTH = 280, HEIGHT = 220, X = 138, Y = 51, BOTTOM = 186;
    private static final float GAP = 16.5f;

    @Test
    public void readsTheVisibleWingBesideTheFullDownstem() throws Exception {
        byte[] source = page(0);
        assertTrue(provesLine(page(0), source));
    }

    @Test
    public void requiresTheOuterWingEveryInnerRuleAndTheShaftInBothPlanes() throws Exception {
        byte[] complete = page(0);
        for (int omitted = 1; omitted <= 5; omitted++) {
            byte[] incomplete = page(omitted);
            assertFalse("missing original witness " + omitted, provesLine(complete, incomplete));
            assertFalse("missing prepared witness " + omitted, provesLine(incomplete, complete));
        }
    }

    @Test
    public void spaceOverThreeLedgersRejectsOnlyStrokesOwnedByThoseLedgers() throws Exception {
        byte[] prepared = thirdSpacePage();
        float[] rows = thirdLedgerSpace(prepared, prepared.clone());
        assertNotNull(rows);
        var ownership = OmrScoreInterpreter.class.getDeclaredMethod("crossedLedgerAtStroke",
                float[].class, float.class, float.class, int.class);
        ownership.setAccessible(true);
        assertTrue((boolean) ownership.invoke(null, rows, 87f, GAP, 1));
        assertTrue((boolean) ownership.invoke(null, rows, 104f, GAP, 1));
        assertFalse((boolean) ownership.invoke(null, rows, 96f, GAP, 1));
        assertFalse((boolean) ownership.invoke(null, rows, 87f, GAP, -1));
    }

    @Test
    public void outerWingOrMissingRulePreservesTheNominalPitch() throws Exception {
        byte[] prepared = thirdSpacePage(), original = prepared.clone(), missing = prepared.clone();
        byte[] broad = prepared.clone();
        line(broad, X + 10, X + 65, 104);
        line(original, X - 17, X + 16, 56);
        Arrays.fill(missing, 87 * WIDTH + X - 6, 87 * WIDTH + X + 14, (byte) 241);
        assertNull(thirdLedgerSpace(prepared, original));
        assertNull(thirdLedgerSpace(prepared, missing));
        assertNull(thirdLedgerSpace(missing, prepared));
        assertNull(thirdLedgerSpace(prepared, broad));
    }

    private static byte[] thirdSpacePage() {
        byte[] page = new byte[WIDTH * HEIGHT];
        Arrays.fill(page, (byte) 241);
        for (int i = 0; i < 5; i++) line(page, 20, 260, Math.round(BOTTOM - i * GAP));
        for (int row : new int[] {67, 87}) line(page, X - 15, X + 12, row);
        line(page, X - 90, X + 10, 104);
        for (int y = 49; y <= 63; y++) {
            int radius = Math.round(10 * (float) Math.sqrt(1 - (y - 56) * (y - 56) / 64f));
            line(page, X - radius, X + radius + 1, y);
        }
        for (int y = 57; y <= 161; y++) line(page, X - 10, X - 7, y);
        return page;
    }

    private static float[] thirdLedgerSpace(byte[] prepared, byte[] original) throws Exception {
        var type = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var constructor = type.getDeclaredConstructor(int.class, int.class, int.class, int.class,
                int.class, float.class, float.class);
        constructor.setAccessible(true);
        var head = constructor.newInstance(237, X - 10, X + 10, 49, 63, (float) X, 56f);
        var method = OmrScoreInterpreter.class.getDeclaredMethod("crossedThirdUpperLedgerSpace",
                byte[].class, byte[].class, int.class, int.class, type, float.class, float.class,
                boolean.class);
        method.setAccessible(true);
        return (float[]) method.invoke(
                null, prepared, original, WIDTH, HEIGHT, head, (float) BOTTOM, GAP, false);
    }

    private static byte[] page(int omitted) {
        byte[] page = new byte[WIDTH * HEIGHT];
        Arrays.fill(page, (byte) 241);
        for (int i = 0; i < 5; i++) {
            int row = Math.round(BOTTOM - i * GAP);
            line(page, 20, 260, row);
        }
        for (int i = 1; i < 4; i++) {
            if (omitted != i) line(page, X - 15, X + 12, Math.round(BOTTOM - (4 + i) * GAP));
        }
        for (int y = Y - 7; y <= Y + 7; y++) {
            int radius = Math.round(10 * (float) Math.sqrt(1 - (y - Y) * (y - Y) / 64f));
            line(page, X - radius, X + radius + 1, y);
        }
        if (omitted != 4) line(page, X - 15, X + 15, Y);
        if (omitted != 5) {
            for (int y = Y + 1; y <= 161; y++) line(page, X - 10, X - 7, y);
        }
        for (int y = Y - 5; y < Y + 4; y++) line(page, X - 19, X - 8, y);
        return page;
    }

    private static void line(byte[] page, int left, int right, int row) {
        Arrays.fill(page, row * WIDTH + left, row * WIDTH + right, (byte) 25);
    }

    private static boolean provesLine(byte[] prepared, byte[] original) throws Exception {
        var type = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var constructor = type.getDeclaredConstructor(int.class, int.class, int.class, int.class,
                int.class, float.class, float.class);
        constructor.setAccessible(true);
        var head = constructor.newInstance(237, X - 10, X + 10, Y - 7, Y + 7, (float) X, (float) Y);
        var method = OmrScoreInterpreter.class.getDeclaredMethod("crossedFourthUpperLedger",
                byte[].class, byte[].class, int.class, int.class, type, float.class, float.class);
        method.setAccessible(true);
        return (boolean) method.invoke(null, prepared, original, WIDTH, HEIGHT, head, (float) BOTTOM, GAP);
    }
}
