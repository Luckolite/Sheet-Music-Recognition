// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RisingBassRailCapTest {
    private static final int W=235, H=165;

    @Test
    public void terminalMaskNeedsClosedRailInBothPlanes() throws Exception {
        Class<?> component=Class.forName(OmrScoreInterpreter.class.getName()+"$Component");
        Class<?> point=Class.forName(OmrScoreInterpreter.class.getName()+"$InclinedRailPoint");
        var makeHead=component.getDeclaredConstructors()[0];
        var makePoint=point.getDeclaredConstructors()[0];
        makeHead.setAccessible(true);
        makePoint.setAccessible(true);
        Object mask=makeHead.newInstance(153,144,160,86,94,152f,90f);
        Object axis=makePoint.newInstance(100,100f);
        var proof=OmrScoreInterpreter.class.getDeclaredMethod("inclinedTrailingCapOwnsMask",
                byte[].class,byte[].class,byte[].class,int.class,int.class,point,float.class,component,int.class,float.class);
        proof.setAccessible(true);
        byte[] labels=new byte[W*H];
        for(int y=86;y<=94;y++) Arrays.fill(labels,y*W+144,y*W+161,(byte)2);
        byte[] raw=rail(228,101,160), prepared=rail(246,72,160);
        assertTrue((boolean)proof.invoke(null,labels,prepared,raw,W,H,axis,-.20f,mask,160,20f));
        assertFalse((boolean)proof.invoke(null,labels,rail(246,72,183),raw,W,H,axis,-.20f,mask,160,20f));
        assertFalse((boolean)proof.invoke(null,labels,prepared,rail(228,101,151),W,H,axis,-.20f,mask,160,20f));
    }

    private static byte[] rail(int paper,int ink,int right) {
        byte[] result=new byte[W*H];
        Arrays.fill(result,(byte)paper);
        for(int x=65;x<=right;x++) {
            int mid=Math.round(100f-.20f*(x-100));
            for(int y=mid-8;y<=mid+8;y++) result[y*W+x]=(byte)ink;
        }
        return result;
    }
}
