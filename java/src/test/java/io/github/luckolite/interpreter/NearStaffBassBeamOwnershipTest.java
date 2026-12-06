// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NearStaffBassBeamOwnershipTest {
    private static final int W = 340, H = 250;

    @Test
    public void distantThirdDyadMustOwnTheSameUnbrokenBeam() throws Exception {
        byte[] labels = new byte[W * H];
        byte[] original = plane(225, 106), prepared = plane(247, 75);
        for (int x : new int[] {47, 157, 243}) {
            ellipse(labels, x, 92, 2);
            ellipse(labels, x, 132, 2);
        }
        box(labels, 42, 60, 195, 205, 2);
        var components = OmrScoreInterpreter.class.getDeclaredMethod("findComponents",
                byte[].class, int.class, int.class, byte.class);
        components.setAccessible(true);
        var heads = (List<?>) components.invoke(null, labels, W, H, (byte) 2);
        Object probe = heads.get(heads.size() - 1);
        var ownership = OmrScoreInterpreter.class.getDeclaredMethod("railHasBassDyadOwners",
                byte[].class, byte[].class, byte[].class, int.class, int.class,
                probe.getClass(), List.class, float.class, boolean.class);
        ownership.setAccessible(true);
        assertTrue((boolean) ownership.invoke(null, labels, prepared, original, W, H, probe, heads, 20f, true));

        byte[] gap = original.clone();
        box(gap, 94, 114, 190, 207, 225);
        assertFalse((boolean) ownership.invoke(null, labels, prepared, gap, W, H, probe, heads, 20f, true));

        byte[] brokenPost = prepared.clone();
        box(brokenPost, 230, 239, 152, 187, 247);
        assertFalse((boolean) ownership.invoke(null, labels, brokenPost, original, W, H, probe, heads, 20f, true));
    }

    private static byte[] plane(int background, int ink) {
        byte[] p = new byte[W * H];
        Arrays.fill(p, (byte) background);
        box(p, 36, 238, 190, 207, ink);
        for (int x : new int[] {47, 157, 243}) {
            box(p, x - 10, x - 7, 92, 204, ink);
            ellipse(p, x, 92, ink);
            ellipse(p, x, 132, ink);
        }
        return p;
    }

    private static void ellipse(byte[] p, int cx, int cy, int val) {
        for (int y = -11; y <= 11; y++)
            for (int x = -11; x <= 11; x++) {
                double u = (x + .23 * y) / 10.5;
                double v = y / 11.5;
                if (u * u + v * v <= 1) p[(cy + y) * W + cx + x] = (byte) val;
            }
    }

    private static void box(byte[] plane, int x0, int x1, int y0, int y1, int value) {
        for (int row = y0; row < y1; row++)
            Arrays.fill(plane, row * W + x0, row * W + x1, (byte) value);
    }
}
