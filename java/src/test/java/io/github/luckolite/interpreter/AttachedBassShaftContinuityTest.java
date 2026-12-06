// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AttachedBassShaftContinuityTest {
    private static final int WIDTH = 200, HEIGHT = 160;

    @Test
    public void clippedEdgeColumnsCanBelongToAnAttachedShaft() throws Exception {
        var continuity = OmrScoreInterpreter.class.getDeclaredMethod("continuousBassBeamStrip",
                byte[].class,byte[].class,int.class,int.class,int.class,int.class,int.class,float.class,boolean.class);
        continuity.setAccessible(true);
        byte[] original=engraving(228,100), prepared=engraving(246,66);
        assertFalse((boolean)continuity.invoke(null,prepared,original,WIDTH,HEIGHT,80,128,98,20f,false));
        assertTrue((boolean)continuity.invoke(null,prepared,original,WIDTH,HEIGHT,80,128,98,20f,true));

        byte[] disconnected=original.clone();
        fill(disconnected,102,111,90,108,228);
        assertFalse((boolean)continuity.invoke(null,prepared,disconnected,WIDTH,HEIGHT,80,128,98,20f,true));
    }

    private static byte[] engraving(int paper,int ink) {
        byte[] plane=new byte[WIDTH*HEIGHT];
        Arrays.fill(plane,(byte)paper);
        fill(plane,79,130,90,107,ink);
        fill(plane,81,85,67,101,ink);
        return plane;
    }

    private static void fill(byte[] ink,int left,int right,int top,int bottom,int value) {
        for(int y=top;y<bottom;y++) Arrays.fill(ink,y*WIDTH+left,y*WIDTH+right,(byte)value);
    }
}
