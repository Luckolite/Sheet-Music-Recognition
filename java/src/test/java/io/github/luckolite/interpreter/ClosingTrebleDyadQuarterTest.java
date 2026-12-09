// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ClosingTrebleDyadQuarterTest {
    private static final int W = 450, H = 280;
    private static final float GAP = 20;

    @Test
    public void finiteSharedStemNeedsBothPlanesAndRejectsRailsAndHooks() throws Exception {
        var type = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var ctor = type.getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        var owns = OmrScoreInterpreter.class.getDeclaredMethod("bareTerminalDyadShaft",
                byte[].class, byte[].class, byte[].class, int.class, int.class, type, type, float.class);
        owns.setAccessible(true);
        var upper = ctor.newInstance(320, 190, 210, 70, 90, 200f, 80f);
        var lower = ctor.newInstance(320, 190, 210, 114, 134, 200f, 124f);
        byte[] labels = new byte[W * H], prepared = plane(244, 51), raw = plane(229, 102);
        assertTrue((boolean) owns.invoke(null, labels, prepared, raw, W, H, upper, lower, GAP));

        byte[] cut = raw.clone();
        for (int y = 145; y < 181; y++) Arrays.fill(cut, y * W + 185, y * W + 196, (byte) 229);
        assertFalse((boolean) owns.invoke(null, labels, prepared, cut, W, H, upper, lower, GAP));

        byte[] rail = raw.clone(), hook = prepared.clone();
        for (int y = 173; y < 177; y++) Arrays.fill(rail, y * W + 190, y * W + 240, (byte) 102);
        for (int y = 181; y < 185; y++) Arrays.fill(hook, y * W + 165, y * W + 192, (byte) 51);
        assertFalse((boolean) owns.invoke(null, labels, prepared, rail, W, H, upper, lower, GAP));
        assertFalse((boolean) owns.invoke(null, labels, hook, raw, W, H, upper, lower, GAP));
    }

    private static byte[] plane(int paper, int ink) {
        byte[] image = new byte[W * H];
        Arrays.fill(image, (byte) paper);
        for (int y = 98; y <= 198; y += 20) {
            Arrays.fill(image, y * W + 50, y * W + 405, (byte) ink);
            Arrays.fill(image, (y + 1) * W + 50, (y + 1) * W + 405, (byte) ink);
        }
        for (int y = 81; y <= 188; y++)
            Arrays.fill(image, y * W + 189, y * W + 192, (byte) ink);
        return image;
    }
}
