// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class CrossedOctaveNaturalInkTest {
    private static final int WIDTH = 130, HEIGHT = 110, HEAD_X = 80, HEAD_Y = 65, GAP = 20;

    @Test
    public void exposedEndsAndTwoSlopedConnectorsKeepAFragmentedNatural() {
        byte[] prepared = glyph(true, true), original = glyph(true, true);
        assertTrue(proves(prepared, original));
    }

    @Test
    public void missingConnectorOrClosedCounterIsVetoed() {
        byte[] complete = glyph(true, true), missing = glyph(false, true);
        assertFalse(proves(complete, missing));
        assertFalse(proves(missing, complete));
        assertFalse(proves(complete, glyph(true, false)));
    }

    @Test
    public void aSharedOnePixelSpineCapShiftSurvivesRounding() {
        byte[] prepared = shiftedCap();
        assertTrue(proves(prepared, shiftedCap()));
        byte[] missingCap = shiftedCap();
        for (int y = 39; y <= 49; y++) missingCap[y * WIDTH + 52] = (byte) 244;
        assertFalse(proves(prepared, missingCap));
        assertFalse(proves(missingCap, prepared));
    }

    private static byte[] shiftedCap() {
        byte[] pixels = glyph(true, true);
        pixels[41 * WIDTH + 52] = 33;
        pixels[45 * WIDTH + 52] = (byte) 244;
        pixels[46 * WIDTH + 52] = (byte) 244;
        return pixels;
    }

    private static boolean proves(byte[] prepared, byte[] original) {
        byte[] labels = new byte[WIDTH * HEIGHT];
        for (int i = 0; i < labels.length; i++) if ((prepared[i] & 255) < 120) labels[i] = 3;
        return StackedNaturalColumn.naturalBesideCrossedOctave(
                labels, original, prepared, WIDTH, HEIGHT, HEAD_X, HEAD_Y, GAP);
    }

    private static byte[] glyph(boolean lowerConnector, boolean openCounter) {
        byte[] pixels = new byte[WIDTH * HEIGHT];
        Arrays.fill(pixels, (byte) 244);
        for (int y = 42; y <= 63; y++) pixels[y * WIDTH + 52] = 33;
        for (int y = 72; y <= 79; y++) pixels[y * WIDTH + 52] = 33;
        for (int y = 50; y <= 59; y++) pixels[y * WIDTH + 63] = 33;
        for (int y = 70; y <= 89; y++) pixels[y * WIDTH + 63] = 33;
        for (int dx = 0; dx <= 11; dx++) {
            int incline = Math.round(dx * .58f);
            pixels[(57 - incline) * WIDTH + 52 + dx] = 33;
            if (lowerConnector) pixels[(78 - incline) * WIDTH + 52 + dx] = 33;
            if (!openCounter)
                for (int y = 61 - incline; y <= 73 - incline; y++)
                    pixels[y * WIDTH + 52 + dx] = 33;
        }
        return pixels;
    }
}
