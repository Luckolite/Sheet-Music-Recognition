// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class SplitBarsNaturalTest {
    private static final int W = 210, H = 170;

    @Test
    public void twoBarsNeedTheOffsetFootAndIndependentPaperWindow() throws Exception {
        Class<?> component=Class.forName(OmrScoreInterpreter.class.getName()+"$Component");
        Class<?> accidental=Class.forName(OmrScoreInterpreter.class.getName()+"$AccidentalCandidate");
        var make=component.getDeclaredConstructors()[0];
        var candidate=accidental.getDeclaredConstructors()[0];
        make.setAccessible(true);
        candidate.setAccessible(true);
        Object head=make.newInstance(356,130,151,90,110,140f,100f);
        var upper=candidate.newInstance(make.newInstance(128,114,126,81,100,119f,92f),(byte)3);
        var lower=candidate.newInstance(make.newInstance(86,113,124,103,113,118.5f,108f),(byte)3);
        var foot=candidate.newInstance(make.newInstance(38,120,123,117,129,121.5f,123f),(byte)3);
        var glyphs=List.of(upper,lower,foot);
        var proof=OmrScoreInterpreter.class.getDeclaredMethod("naturalWithSplitBars",
                byte[].class,byte[].class,int.class,int.class,component,List.class,List.class,float.class);
        proof.setAccessible(true);
        byte[] raw=engraving(226,100), prepared=engraving(246,72);
        assertNotNull(proof.invoke(null,prepared,raw,W,H,head,List.of(head),glyphs,20f));

        byte[] erased=raw.clone();
        fill(erased,119,124,116,132,226);
        assertNull(proof.invoke(null,prepared,erased,W,H,head,List.of(head),glyphs,20f));

        byte[] fused=prepared.clone();
        fill(fused,115,124,100,104,72);
        assertNull(proof.invoke(null,fused,raw,W,H,head,List.of(head),glyphs,20f));
    }

    private static byte[] engraving(int paper,int ink) {
        byte[] result=new byte[W*H];
        Arrays.fill(result,(byte)paper);
        fill(result,115,117,81,90,ink);
        fill(result,115,126,89,96,ink);
        fill(result,114,125,106,112,ink);
        fill(result,120,123,117,130,ink);
        fill(result,45,175,97,100,ink);
        return result;
    }

    private static void fill(byte[] plane,int a,int b,int top,int bottom,int value) {
        for(int y=top;y<bottom;y++) Arrays.fill(plane,y*W+a,y*W+b,(byte)value);
    }
}
