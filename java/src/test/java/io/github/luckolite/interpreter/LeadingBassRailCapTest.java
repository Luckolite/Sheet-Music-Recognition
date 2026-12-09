// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class LeadingBassRailCapTest {
    private static final int W = 260, H = 180;

    @Test
    public void closedLeadingEdgeWithoutAnotherShaftOwnsCompactMask() throws Exception {
        Class<?> type=Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var ctor=type.getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        var head=ctor.newInstance(98,87,101,104,113,93f,109f);
        var cap=OmrScoreInterpreter.class.getDeclaredMethod("leadingBassRailCap",
                byte[].class,byte[].class,int.class,int.class,type,float.class);
        cap.setAccessible(true);
        byte[] original=beam(229,101), prepared=beam(247,66);
        assertEquals(85,cap.invoke(null,prepared,original,W,H,head,20f));

        byte[] open=original.clone();
        for(int y=102;y<118;y++) Arrays.fill(open,y*W+72,y*W+86,(byte)101);
        assertEquals(-1,cap.invoke(null,prepared,open,W,H,head,20f));

        for(int y=120;y<147;y++) {
            Arrays.fill(original,y*W+92,y*W+95,(byte)101);
            Arrays.fill(prepared,y*W+92,y*W+95,(byte)66);
        }
        assertEquals(-1,cap.invoke(null,prepared,original,W,H,head,20f));
    }

    @Test
    public void compactRailNeedsThreeDyadsAndTwoContinuousInkPlanes() throws Exception {
        Class<?> type = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var ctor = type.getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        var owns = OmrScoreInterpreter.class.getDeclaredMethod("railHasBassDyadOwners",
                byte[].class, byte[].class, byte[].class, int.class, int.class, type, List.class, float.class,
                boolean.class);
        owns.setAccessible(true);

        byte[] labels = new byte[W * H], prepared = new byte[W * H], original = new byte[W * H];
        Arrays.fill(prepared, (byte) 245);
        Arrays.fill(original, (byte) 225);
        for (int y = 102; y < 118; y++) {
            Arrays.fill(prepared, y * W + 85, y * W + 174, (byte) 42);
            Arrays.fill(original, y * W + 85, y * W + 174, (byte) 83);
        }
        for (int y = 104; y < 115; y++)
            Arrays.fill(labels, y * W + 85, y * W + 105, (byte) OmrMeasurePostProcessor.NOTEHEAD);
        var cap = ctor.newInstance(220, 85, 104, 104, 114, 94.5f, 109f);
        var heads = new java.util.ArrayList<>();
        for (int x : new int[] {94, 136, 178}) {
            for (int y : new int[] {29, 64}) {
                drawHead(prepared, x, y, 42);
                drawHead(original, x, y, 83);
                heads.add(ctor.newInstance(238, x - 9, x + 9, y - 8, y + 8, (float) x, (float) y));
            }
            for (int y = 30; y < 100; y++) {
                if (x == 94 && y >= 82 && y < 92) continue;
                Arrays.fill(prepared, y * W + x - 9, y * W + x - 6, (byte) 42);
                Arrays.fill(original, y * W + x - 9, y * W + x - 6, (byte) 83);
            }
        }
        assertTrue((boolean) owns.invoke(null, labels, prepared, original, W, H, cap, heads, 20f, false));

        byte[] broken = original.clone();
        for (int y = 102; y < 118; y++) Arrays.fill(broken, y * W + 109, y * W + 121, (byte) 225);
        assertFalse((boolean) owns.invoke(null, labels, prepared, broken, W, H, cap, heads, 20f, false));
        heads.remove(2);
        assertFalse((boolean) owns.invoke(null, labels, prepared, original, W, H, cap, heads, 20f, false));
    }

    private static void drawHead(byte[] plane, int x, int y, int ink) {
        for (int dy = -8; dy <= 8; dy++) {
            for (int dx = -9; dx <= 9; dx++)
                if (dx * dx / 81f + dy * dy / 64f <= 1) plane[(y + dy) * W + x + dx] = (byte) ink;
        }
    }

    private static byte[] beam(int paper,int ink) {
        byte[] plane=new byte[W*H];
        Arrays.fill(plane,(byte)paper);
        for(int y=102;y<118;y++) Arrays.fill(plane,y*W+85,y*W+222,(byte)ink);
        return plane;
    }
}
