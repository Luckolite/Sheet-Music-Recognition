// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class LedgerJoinedNaturalTest {
    private static final int WIDTH = 140, HEIGHT = 120;
    private final byte[] labels = new byte[WIDTH * HEIGHT];
    private final byte[] gray = new byte[WIDTH * HEIGHT];

    private void ink(int x0, int y0, int x1, int y1, int label) {
        for (int y = y0; y <= y1; y++)
            for (int x = x0; x <= x1; x++) {
                gray[y * WIDTH + x] = 0;
                labels[y * WIDTH + x] = (byte) label;
            }
    }

    private Object candidate(boolean sharp, boolean joined) throws Exception {
        Arrays.fill(gray, (byte) 255);
        ink(55, 44, 56, sharp ? 85 : 73, 3);
        ink(63, sharp ? 44 : 57, 64, 85, 3);
        ink(sharp ? 53 : 56, 57, sharp ? 66 : 63, 60, 3);
        ink(sharp ? 53 : 56, 70, sharp ? 66 : 63, 73, 3);
        if (joined) ink(65, 64, 72, 66, 5);
        ink(70, 59, 83, 71, 2);
        var component = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var constructor = component.getDeclaredConstructors()[0];
        constructor.setAccessible(true);
        var accidental = Class.forName(OmrScoreInterpreter.class.getName() + "$AccidentalCandidate");
        var ctor = accidental.getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        var glyph = constructor.newInstance(161, 54, 65, 52, 84, 59.5f, 66.5f);
        return ctor.newInstance(glyph, (byte) 3);
    }

    private boolean proves(Object glyph, byte[] source) throws Exception {
        var component = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var ctor = component.getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        var note = ctor.newInstance(144, 70, 83, 59, 71, 76f, 65f);
        var method = OmrScoreInterpreter.class.getDeclaredMethod("naturalJoinedToUpperLedger",
                byte[].class, byte[].class, byte[].class, int.class, int.class, List.class,
                component, float.class);
        method.setAccessible(true);
        return method.invoke(null, labels, gray, source, WIDTH, HEIGHT, List.of(glyph), note, 20f) != null;
    }

    @Test
    public void acceptsACompleteNaturalJoinedToTheLedgerWing() throws Exception {
        var glyph = candidate(false, true);
        assertTrue(proves(glyph, gray.clone()));
    }

    @Test
    public void keepsASharpOnTheSameLedgerWing() throws Exception {
        var glyph = candidate(true, true);
        assertFalse(proves(glyph, gray.clone()));
    }

    @Test
    public void requiresThePrintedLedgerConnection() throws Exception {
        var glyph = candidate(false, false);
        assertFalse(proves(glyph, gray.clone()));
    }

    @Test
    public void preservesASeparateHeadInsideTheAccidentalCrop() throws Exception {
        var glyph = candidate(false, true);
        labels[67 * WIDTH + 59] = 2;
        assertFalse(proves(glyph, gray.clone()));
    }

    @Test
    public void requiresBothSpinesInTheOriginalRaster() throws Exception {
        var glyph = candidate(false, true);
        byte[] source = gray.clone();
        for (int y = 42; y < 57; y++)
            for (int x = 54; x <= 57; x++) source[y * WIDTH + x] = (byte) 255;
        assertFalse(proves(glyph, source));
    }
}
