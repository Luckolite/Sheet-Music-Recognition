// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public final class ClosedShadedDyadRailTest {
    private static final int W=330, H=200, G=18;
    private static final int[][] ENDS={{50,110,1},{92,113,1},{134,116,1},{176,119,1},{218,122,1}};

    @Test
    public void sameRailCanBePrintedOnNeutralAndShadedPaper() {
        byte[] gray = page(246, false);
        byte[] source = page(202, false);
        assertTrue(proves(gray, source));

        for (int y=105; y<=134; y++)
            Arrays.fill(source, y*W+145, y*W+165, (byte) 202);
        assertFalse(proves(gray, source));
    }

    @Test
    public void terminalHookPreventsAnEighthNoteOverride() {
        assertFalse(proves(page(246, true), page(202, true)));
    }

    @Test
    public void localStaffRuleDoesNotBecomeAnInwardHook() throws Exception {
        byte[] gray = page(246, false);
        byte[] raw = page(202, false);
        for (int y = 90; y <= 94; y++) {
            Arrays.fill(gray, y * W + 20, y * W + 260, (byte) 50);
            Arrays.fill(raw, y * W + 20, y * W + 260, (byte) 50);
        }
        var hook = PrintedSingleBeamPath.class.getDeclaredMethod("secondaryHook",
                byte[].class, int.class, int.class, int[].class, int[].class, float.class, float.class);
        hook.setAccessible(true);
        for (int index = 1; index < ENDS.length; index++) {
            assertFalse((boolean) hook.invoke(null, gray, W, H, ENDS[index - 1], ENDS[index], (float) G, 20f));
            assertFalse((boolean) hook.invoke(null, raw, W, H, ENDS[index - 1], ENDS[index], (float) G, 20f));
        }
    }

    private static boolean proves(byte[] gray, byte[] raw) {
        return PrintedSingleBeamPath.closedShadedDyadRail(gray, raw, W, H, ENDS, G, 20);
    }

    private static byte[] page(int paper, boolean hook) {
        byte[] ink=new byte[W*H];
        Arrays.fill(ink, (byte) paper);
        for (int x=50; x<=218; x++) {
            int bottom=110+Math.round((x-50)/14f);
            for (int dy=0;dy<=6;dy++) ink[(bottom-dy)*W+x]=45;
            if (hook && x>=195) for (int dy=0;dy<=5;dy++) ink[(bottom-11-dy)*W+x]=45;
        }
        for (var shaft:ENDS)
            for (int y=33;y<=shaft[1];y++) ink[y*W+shaft[0]]=45;
        return ink;
    }
}
