// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class NarrowStaffNaturalTest {
    private static final int W = 180, H = 160, X = 100, Y = 99, GAP = 17;

    @Test
    public void twoPrintedBarsWithStaggeredSpinesProveTheNatural() throws Exception {
        assertTrue(provesNatural(natural(), natural(), false));
    }

    @Test
    public void staffRuleDoesNotSupplyAMissingCrossbar() throws Exception {
        var broken = natural();
        for (int y = 87; y <= 95; y++)
            for (int x = X + 3; x < X + 8; x++) broken[y * W + x] = paper(y);
        assertFalse(provesNatural(natural(), broken, false));
    }

    @Test
    public void flatBowlAndStaffRuleDoNotProveANatural() throws Exception {
        var flat = paper();
        spine(flat, X + 1, 76, 109);
        for (int y = 96; y <= 110; y++) {
            int right = 7 - Math.abs(y - 102) / 2;
            flat[y * W + X + right] = 60;
        }
        bar(flat, 109);
        assertFalse(provesNatural(flat, flat, false));
    }

    @Test
    public void sharpSpineExtendingAboveTheFirstBarPreventsNaturalRecovery() throws Exception {
        var sharp = natural();
        spine(sharp, X + 9, 75, 121);
        assertFalse(provesNatural(sharp, sharp, false));
    }

    @Test
    public void overlappingHeadPreventsOwnership() throws Exception {
        assertFalse(provesNatural(natural(), natural(), true));
    }

    @Test
    public void paleSplitNaturalNeedsBothPrintedSpinesAndCrossbars() throws Exception {
        var prepared = paper();
        spine(prepared, X + 1, 76, 106);
        spine(prepared, X + 9, 90, 123);
        bar(prepared, 92);
        bar(prepared, 108);
        var original = prepared.clone();
        // The raw frame has a dark scan background and visibly weaker ink.
        for (int i = 0; i < original.length; i++)
            original[i] = (byte) (65 + .52f * (original[i] & 255));
        assertTrue(provesNatural("splitPaleNatural", prepared, original, false));

        var missingTail = original.clone();
        for (int y = 111; y <= 124; y++) missingTail[y * W + X + 9] = (byte) 191;
        assertFalse(provesNatural("splitPaleNatural", prepared, missingTail, false));

        var sharp = prepared.clone();
        spine(sharp, X + 9, 74, 123);
        assertFalse(provesNatural("splitPaleNatural", sharp, sharp, false));
        assertFalse(provesNatural("splitPaleNatural", prepared, original, true));
    }

    private static byte[] natural() {
        var ink = paper();
        spine(ink, X + 1, 76, 110);
        spine(ink, X + 9, 87, 121);
        bar(ink, 93);
        bar(ink, 110);
        return ink;
    }

    private static byte[] paper() {
        var ink = new byte[W * H];
        for (int y = 0; y < H; y++) Arrays.fill(ink, y * W, (y + 1) * W, paper(y));
        return ink;
    }

    private static byte paper(int y) {
        return (byte) (y == 90 || y == 107 ? 134 : 244);
    }

    private static void spine(byte[] ink, int x, int top, int bottom) {
        for (int y = top; y <= bottom; y++) ink[y * W + x] = 60;
    }

    private static void bar(byte[] ink, int leftY) {
        for (int x = X + 1; x <= X + 9; x++) {
            int y = leftY - (x - X) / 2;
            spine(ink, x, y - 1, y + 1);
        }
    }

    private static boolean provesNatural(byte[] gray, byte[] raw, boolean ambiguous) throws Exception {
        return provesNatural("narrowNaturalInStaffSpace", gray, raw, ambiguous);
    }

    private static boolean provesNatural(String method, byte[] gray, byte[] raw, boolean ambiguous)
            throws Exception {
        Class<?> component = Arrays.stream(OmrScoreInterpreter.class.getDeclaredClasses())
                .filter(type -> type.getSimpleName().equals("Component")).findFirst().orElseThrow();
        var bounds = component.getDeclaredConstructor(
                int.class, int.class, int.class, int.class, int.class, float.class, float.class);
        bounds.setAccessible(true);
        var seed = bounds.newInstance(115, X, X + 10, 76, 99, X + 4f, 88f);
        var target = bounds.newInstance(160, X + 13, X + 29, 91, 107, X + 21f, (float) Y);
        var neighbor = bounds.newInstance(160, X - 2, X + 10, 91, 107, X + 4f, (float) Y);
        var proof = OmrScoreInterpreter.class.getDeclaredMethod(method,
                byte[].class, byte[].class, int.class, int.class, component, component, List.class, float.class);
        proof.setAccessible(true);
        return (boolean) proof.invoke(null, gray, raw, W, H, seed, target,
                ambiguous ? List.of(target, neighbor) : List.of(target), (float) GAP);
    }
}
