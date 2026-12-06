// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class RaisedFirstLedgerTest {
    private static final int W=200, H=190;

    @Test
    public void wideFirstLedgerNeedsBothWingsAndNoIntermediateRule() throws Exception {
        byte[] raw=engraving(), prepared=raw.clone();
        Class<?> type=Class.forName(OmrScoreInterpreter.class.getName()+"$Component");
        var ctor=type.getDeclaredConstructors()[0]; ctor.setAccessible(true);
        var head=ctor.newInstance(306,90,110,42,60,100f,51f);
        var method=OmrScoreInterpreter.class.getDeclaredMethod("pairedRaisedFirstUpperLedger",
                byte[].class,byte[].class,int.class,int.class,type,float.class,float.class);
        method.setAccessible(true);
        assertTrue((boolean)method.invoke(null,prepared,raw,W,H,head,152f,18f));
        for(int y=47;y<=53;y++) Arrays.fill(raw,y*W+81,y*W+90,(byte)252);
        assertFalse((boolean)method.invoke(null,prepared,raw,W,H,head,152f,18f));
        raw=engraving();
        for(int y=65;y<=66;y++) Arrays.fill(raw,y*W+82,y*W+119,(byte)50);
        assertFalse((boolean)method.invoke(null,prepared,raw,W,H,head,152f,18f));
    }

    private static byte[] engraving() {
        byte[] pixels=new byte[W*H];
        Arrays.fill(pixels,(byte)242);
        for(int y=80;y<=152;y+=18)
            for(int row=y;row<=y+1;row++) Arrays.fill(pixels,row*W+10,row*W+189,(byte)76);
        for(int x=81;x<=118;x++){
            int y=50+(x-81)/14;
            pixels[y*W+x]=(byte)59;
            pixels[(y+1)*W+x]=(byte)59;
        }
        for(int y=42;y<=60;y++)
            for(int x=90;x<=110;x++)
                if(Math.pow((x-100)/10.,2)+Math.pow((y-51)/9.,2)<=1) pixels[y*W+x]=(byte)30;
        return pixels;
    }
}
