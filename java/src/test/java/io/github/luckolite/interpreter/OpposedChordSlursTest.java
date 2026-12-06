// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class OpposedChordSlursTest {
    private static final int W = 250, H = 200;
    private static final float GAP = 18;

    @Test
    public void bothArmsDiscriminateReturningSlurFromStraightInk() throws Exception {
        var a = new PrintedSlurOwners.Head(1, 80, 70, 0, 2, 0, 0, 77);
        var b = new PrintedSlurOwners.Head(2, 151, 81, 0, 2, 0, 10080, 75);
        var trace = OpposedChordSlurs.class.getDeclaredMethod("trace", byte[].class, int.class, int.class,
                PrintedSlurOwners.Head.class, PrintedSlurOwners.Head.class, float.class, boolean.class);
        trace.setAccessible(true);
        for (boolean above : new boolean[] {true, false}) {
            byte[] arc = ribbon(above, true);
            assertNotNull(trace.invoke(null, arc, W, H, a, b, GAP, above));
            assertNull(trace.invoke(null, ribbon(above, false), W, H, a, b, GAP, above));
            for (int cut : above ? new int[] {100, 138} : new int[] {85, 119}) {
                byte[] missing = arc.clone();
                for (int y = 0; y < H; y++)
                    Arrays.fill(missing, y * W + cut, y * W + cut + 6, (byte) 244);
                assertNull(trace.invoke(null, missing, W, H, a, b, GAP, above));
            }
        }
    }

    private static byte[] ribbon(boolean above, boolean returning) {
        byte[] plane = new byte[W * H];
        Arrays.fill(plane, (byte) 244);
        int first = above ? 91 : 76, last = above ? 153 : 134;
        int y0 = above ? 55 : 90, y1 = above ? 62 : 96;
        for (int x = first; x <= last; x++) {
            float phase = (x - first) / (float) (last - first);
            float reach = returning ? 11 * 4 * phase * (1 - phase) : 0;
            int center = Math.round(y0 + (y1 - y0) * phase + (above ? -reach : reach));
            for (int y = center - 2; y <= center + 2; y++) plane[y * W + x] = 80;
        }
        return plane;
    }
}
