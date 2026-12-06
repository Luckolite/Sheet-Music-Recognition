// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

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

    private static byte[] beam(int paper,int ink) {
        byte[] plane=new byte[W*H];
        Arrays.fill(plane,(byte)paper);
        for(int y=102;y<118;y++) Arrays.fill(plane,y*W+85,y*W+222,(byte)ink);
        return plane;
    }
}
