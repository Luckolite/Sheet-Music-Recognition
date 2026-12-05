// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class ThinUpperLedgerNaturalTest {
    private static final int WIDTH = 190, HEIGHT = 166, Y = 83;
    private static final float GAP = 18.6f, BOTTOM = Y + 6 * GAP;

    @Test
    public void slurTouchingSinglePixelSpinePreservesNatural() throws Exception {
        var gray = page(false, true);
        assertTrue(proves(gray, gray.clone(), false, 12));
    }

    @Test
    public void twoBarsOnFullHeightSharpSpinesDoNotProveNatural() throws Exception {
        var sharp = page(true, true);
        assertFalse(proves(sharp, sharp.clone(), false, 12));
    }

    @Test
    public void missingOriginalConnectorDoesNotProveNatural() throws Exception {
        assertFalse(proves(page(false, true), page(false, false), false, 12));
    }

    @Test
    public void competingHeadAndUnconfirmedLedgerPhasePreventRecovery() throws Exception {
        var gray = page(false, true);
        assertFalse(proves(gray, gray.clone(), true, 12));
        assertFalse(proves(gray, gray.clone(), false, 14));
    }

    private static byte[] page(boolean sharp, boolean lowerBar) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 244);
        for (int y = 52; y <= (sharp ? 108 : 95); y++) gray[y * WIDTH + 102] = 62;
        for (int y = sharp ? 54 : 68; y <= 111; y++) {
            gray[y * WIDTH + 111] = 54;
            gray[y * WIDTH + 112] = 70;
        }
        for (int x = 92; x < 127; x++) {
            int slurY = 61 - Math.round((x - 102) * .18f);
            gray[slurY * WIDTH + x] = 112;
        }
        connector(gray, 73);
        if (lowerBar) connector(gray, 94);
        return gray;
    }

    private static void connector(byte[] gray, int end) {
        for (int x = 102; x <= 112; x++) {
            int y = end - Math.round((x - 102) * .35f);
            for (int k = y - 1; k <= y + 2; k++) gray[k * WIDTH + x] = 42;
        }
    }

    private static boolean proves(
            byte[] gray, byte[] original, boolean ambiguous, int step) throws Exception {
        var component = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var bounds = component.getDeclaredConstructor(
                int.class, int.class, int.class, int.class, int.class, float.class, float.class);
        bounds.setAccessible(true);
        var seed = bounds.newInstance(330, 100, 113, 65, 111, 106.5f, 86f);
        var head = bounds.newInstance(330, 126, 146, 74, 92, 136f, (float) Y);
        var other = bounds.newInstance(300, 125, 145, 75, 93, 135f, Y + 1f);
        var proof = OmrScoreInterpreter.class.getDeclaredMethod("thinNaturalAtUpperLedger",
                byte[].class, byte[].class, int.class, int.class, component, component, List.class,
                float.class, float.class, int.class);
        proof.setAccessible(true);
        return (boolean) proof.invoke(null, gray, original, WIDTH, HEIGHT, seed, head,
                ambiguous ? List.of(head, other) : List.of(head), GAP, BOTTOM, step);
    }
}
