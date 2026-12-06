// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ClippedLowerNaturalStemTest {
    private static final int W = 240, H = 170;

    @Test
    public void pairedOffsetStemExtendsBelowTheFlatShapedMask() throws Exception {
        Class<?> type = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var ctor = type.getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        Object head = ctor.newInstance(350,135,155,89,111,145f,100f);
        Object mask = ctor.newInstance(220,117,130,72,113,123f,97f);
        var proof = OmrScoreInterpreter.class.getDeclaredMethod("naturalWithClippedLowerStem",
                byte[].class,byte[].class,int.class,int.class,type,type,List.class,float.class);
        proof.setAccessible(true);
        byte[] raw = sign(225,100), prepared = sign(246,65);
        assertTrue((boolean)proof.invoke(null,prepared,raw,W,H,mask,head,List.of(head),20f));

        byte[] lostTail = raw.clone();
        block(lostTail,126,130,113,122,225);
        assertFalse((boolean)proof.invoke(null,prepared,lostTail,W,H,mask,head,List.of(head),20f));

        byte[] lostBar = prepared.clone();
        block(lostBar,116,131,104,112,246);
        assertFalse((boolean)proof.invoke(null,lostBar,raw,W,H,mask,head,List.of(head),20f));
    }

    private static byte[] sign(int paper, int dark) {
        byte[] ink = new byte[W*H];
        Arrays.fill(ink,(byte)paper);
        block(ink,120,122,72,85,dark);
        block(ink,127,129,113,120,dark);
        block(ink,120,129,88,95,dark);
        block(ink,118,129,104,112,dark);
        block(ink,35,215,97,101,dark);
        return ink;
    }

    private static void block(byte[] plane,int a,int b,int top,int bottom,int value) {
        for(int y=top;y<bottom;y++) Arrays.fill(plane,y*W+a,y*W+b,(byte)value);
    }
}
