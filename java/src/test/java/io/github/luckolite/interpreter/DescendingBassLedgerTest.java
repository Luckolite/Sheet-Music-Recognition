// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DescendingBassLedgerTest {
    private static final int WIDTH = 280, HEIGHT = 295, GAP = 17, BOTTOM = 212;
    private static final int[] XS = {98, 129, 160};
    private static final int[] YS = {93, 110, 127};
    private static final int BEAM_X = 89;

    private static void ink(byte[] raster, int left, int right, int top, int bottom, int tone) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(raster, y * WIDTH + left, y * WIDTH + right + 1, (byte) tone);
    }

    private static int tip(int x) {
        return 246 - Math.round((x - BEAM_X) * .24f);
    }

    private static byte[] engraving(int dark, int paper) {
        var raster = new byte[WIDTH * HEIGHT];
        Arrays.fill(raster, (byte) paper);
        for (int i = 0; i < XS.length; i++) {
            int x = XS[i], y = YS[i];
            for (int dy = -8; dy <= 8; dy++) {
                int radius = (int) Math.floor(10 * Math.sqrt(1 - dy * dy / 81.0));
                ink(raster, x - radius, x + radius, y + dy, y + dy, dark);
            }
            ink(raster, x - 9, x - 7, y + 1, tip(x - 9), dark);
        }
        ink(raster, XS[0] - 14, XS[0] + 14, YS[0] - 1, YS[0] + 1, dark);
        ink(raster, XS[0] - 14, XS[1] + 14, YS[1] - 1, YS[1] + 1, dark);
        ink(raster, XS[1] - 14, XS[2] + 14, YS[2] - 1, YS[2] + 1, dark);
        for (int x = BEAM_X; x <= XS[2] - 7; x++)
            for (int rail = 0; rail < 3; rail++) {
                int bottom = tip(x) - rail * 11;
                ink(raster, x, x, bottom - 6, bottom, dark);
            }
        return raster;
    }

    private static boolean ownsMiddle(byte[] prepared, byte[] original) throws ReflectiveOperationException {
        var omr = OmrScoreInterpreter.class;
        var component = Class.forName(omr.getName() + "$Component");
        var constructor = component.getDeclaredConstructor(
                int.class, int.class, int.class, int.class, int.class, float.class, float.class);
        constructor.setAccessible(true);
        var a = constructor.newInstance(268, XS[0] - 10, XS[0] + 10, YS[0] - 8, YS[0] + 8,
                (float) XS[0], (float) YS[0]);
        var b = constructor.newInstance(268, XS[1] - 10, XS[1] + 10, YS[1] - 8, YS[1] + 8,
                (float) XS[1], (float) YS[1]);
        var c = constructor.newInstance(268, XS[2] - 10, XS[2] + 10, YS[2] - 8, YS[2] + 8,
                (float) XS[2], (float) YS[2]);
        var proof = omr.getDeclaredMethod("descendingBassLedgerInk", byte[].class, byte[].class,
                int.class, int.class, component, List.class, float.class, float.class);
        proof.setAccessible(true);
        return (boolean) proof.invoke(null, prepared, original, WIDTH, HEIGHT, b,
                List.of(a, b, c), (float) BOTTOM, (float) GAP);
    }

    @Test
    public void aSharedLedgerStillOwnsASeparatelyStemmedMiddleAttack() throws Exception {
        assertTrue(ownsMiddle(engraving(27, 240), engraving(55, 201)));
    }

    @Test
    public void bothPlanesMustProveTheFirstLedgerAndBothTripleRailBridges() throws Exception {
        var original = engraving(55, 201);
        var prepared = engraving(27, 240);
        var noLedger = original.clone();
        ink(noLedger, XS[1] - 14, XS[1] - 10, YS[2] - 1, YS[2] + 1, 201);
        ink(noLedger, XS[1] + 8, XS[1] + 16, YS[2] - 1, YS[2] + 1, 201);
        assertFalse(ownsMiddle(prepared, noLedger));
        var noBridge = prepared.clone();
        ink(noBridge, XS[1] - 3, XS[2] - 13, 207, 249, 240);
        assertFalse(ownsMiddle(noBridge, original));
    }
}
