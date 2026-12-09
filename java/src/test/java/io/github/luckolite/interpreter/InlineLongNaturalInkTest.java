/*
 * Copyright 2026 Luckolite
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public final class InlineLongNaturalInkTest {
    private static final int WIDTH = 130, HEIGHT = 190, Y = 100;

    @Test
    public void provesBothOffsetSpinesAcrossSeparateRules() {
        byte[] gray = natural(), source = gray.clone();
        assertTrue(proved(gray, source));
        var interrupted = source.clone();
        for (int row = 116; row <= 126; row++)
            Arrays.fill(interrupted, row * WIDTH + 56, row * WIDTH + 61, (byte) 255);
        assertFalse(proved(gray, interrupted));
        assertFalse(proved(interrupted, source));
    }

    @Test
    public void uprightSharpAndFlatBowlKeepTheirOwnAccidentals() {
        var sharp = natural();
        stem(sharp, 59, 70, 85);
        stem(sharp, 50, 116, 129);
        assertFalse(proved(sharp, sharp.clone()));

        var flat = natural();
        for (int row = 81; row <= 94; row++)
            Arrays.fill(flat, row * WIDTH + 53, row * WIDTH + 62, (byte) 255);
        stem(flat, 50, 116, 125);
        assertFalse(proved(flat, flat.clone()));
    }

    @Test
    public void aStaffRuleCanCrossTheCounterWithoutOwningTheNatural() {
        byte[] gray = natural();
        for (int row = Y - 1; row <= Y + 2; row++)
            Arrays.fill(gray, row * WIDTH + 20, row * WIDTH + 105, (byte) 12);
        assertTrue(throughRule(gray, gray.clone()));

        byte[] removedRule = natural();
        assertFalse(throughRule(gray, removedRule));
        byte[] filledCounter = gray.clone();
        for (int row = Y - 6; row <= Y + 6; row++)
            Arrays.fill(filledCounter, row * WIDTH + 51, row * WIDTH + 60, (byte) 12);
        assertFalse(throughRule(gray, filledCounter));

        byte[] sharp = gray.clone();
        stem(sharp, 59, 70, 85);
        stem(sharp, 50, 116, 129);
        assertFalse(throughRule(sharp, sharp.clone()));
    }

    private static boolean throughRule(byte[] gray, byte[] source) {
        return OmrScoreInterpreter.provesLongNaturalInk(gray, source, WIDTH, HEIGHT,
                48, 61, 69, 130, Y, 20, true);
    }

    private static boolean proved(byte[] gray, byte[] source) {
        return OmrScoreInterpreter.provesLongNaturalInk(gray, source, WIDTH, HEIGHT,
                48, 61, 69, 130, Y, 20);
    }

    private static byte[] natural() {
        byte[] ink = new byte[WIDTH * HEIGHT];
        Arrays.fill(ink, (byte) 255);
        stem(ink, 50, 69, 114);
        stem(ink, 59, 85, 130);
        for (int x = 49; x <= 60; x++) {
            int slant = (x - 49) / 3;
            for (int i = 0; i < 4; i++) {
                ink[(89 + i - slant) * WIDTH + x] = 10;
                ink[(107 + i - slant) * WIDTH + x] = 10;
            }
        }
        for (int y : new int[] {95, 115})
            Arrays.fill(ink, y * WIDTH + 20, y * WIDTH + 105, (byte) 12);
        return ink;
    }

    private static void stem(byte[] ink, int x, int top, int bottom) {
        for (int row = top; row <= bottom; row++)
            Arrays.fill(ink, row * WIDTH + x - 1, row * WIDTH + x + 2, (byte) 10);
    }
}
