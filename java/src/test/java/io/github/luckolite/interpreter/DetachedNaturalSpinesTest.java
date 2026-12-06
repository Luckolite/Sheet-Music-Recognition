// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class DetachedNaturalSpinesTest {
    private static final int W = 240, H = 180;

    @Test
    public void separatedOffsetSpinesAndBothConnectorsOwnTheNatural() throws Exception {
        Class<?> component = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        Class<?> accidental = Class.forName(OmrScoreInterpreter.class.getName() + "$AccidentalCandidate");
        var make = component.getDeclaredConstructors()[0];
        var candidate = accidental.getDeclaredConstructors()[0];
        make.setAccessible(true);
        candidate.setAccessible(true);
        var head = make.newInstance(350,130,150,89,111,140f,100f);
        var body = candidate.newInstance(make.newInstance(200,114,127,86,114,120.5f,100f),(byte)3);
        var top = candidate.newInstance(make.newInstance(39,117,119,69,82,118f,75.5f),(byte)3);
        var bottom = candidate.newInstance(make.newInstance(39,122,124,118,130,123f,124f),(byte)3);
        var glyphs = List.of(top,body,bottom);
        var proof = OmrScoreInterpreter.class.getDeclaredMethod("naturalWithDetachedSpines",
                byte[].class,byte[].class,int.class,int.class,component,List.class,List.class,float.class);
        proof.setAccessible(true);
        byte[] original = sign(228,105), prepared = sign(246,76);
        assertNotNull(proof.invoke(null,prepared,original,W,H,head,List.of(head),glyphs,20f));

        byte[] capGone = original.clone();
        block(capGone,116,120,67,84,228);
        assertNull(proof.invoke(null,prepared,capGone,W,H,head,List.of(head),glyphs,20f));

        byte[] noSecondBar = prepared.clone();
        block(noSecondBar,113,128,106,114,246);
        assertNull(proof.invoke(null,noSecondBar,original,W,H,head,List.of(head),glyphs,20f));
    }

    private static byte[] sign(int paper, int dark) {
        byte[] plane = new byte[W * H];
        Arrays.fill(plane,(byte)paper);
        block(plane,117,120,69,83,dark);
        block(plane,122,125,118,131,dark);
        block(plane,115,126,89,95,dark);
        block(plane,114,125,107,113,dark);
        block(plane,50,180,98,102,dark);
        return plane;
    }

    private static void block(byte[] plane,int a,int b,int top,int bottom,int value) {
        for(int y=top;y<bottom;y++) Arrays.fill(plane,y*W+a,y*W+b,(byte)value);
    }
}
