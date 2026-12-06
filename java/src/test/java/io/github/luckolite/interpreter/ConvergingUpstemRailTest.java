// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class ConvergingUpstemRailTest {
    private static final int W=200, H=190, LEFT=68, RIGHT=111;

    @Test
    public void twoVisibleRailsCanMergeAtTheOwnedClosedTip() {
        byte[] ink=raster();
        assertEquals(RIGHT, proof(ink));
        byte[] missingStem=ink.clone();
        for (int y=106;y<=132;y++) Arrays.fill(missingStem,y*W+RIGHT-2,y*W+RIGHT+3,(byte)235);
        assertEquals(-1,proof(missingStem));
        byte[] missingRail=ink.clone();
        for (int x=LEFT+7;x<RIGHT-11;x++)
            for(int y=outer(x)+10;y<outer(x)+21;y++) missingRail[y*W+x]=(byte)235;
        assertEquals(-1,proof(missingRail));
    }

    private static byte[] raster() {
        byte[] ink=new byte[W*H];
        Arrays.fill(ink,(byte)235);
        for(int x=LEFT;x<=RIGHT;x++){
            int outer=outer(x),inner=outer+14;
            for(int y=outer-5;y<=outer+5;y++) ink[y*W+x]=62;
            for(int y=inner-5;y<=inner+5;y++) ink[y*W+x]=62;
            if(x>=RIGHT-5)
                for(int y=outer;y<=inner;y++) ink[y*W+x]=62;
        }
        for(int x:new int[]{LEFT,RIGHT})
            for(int y=outer(x)+15;y<=145;y++) ink[y*W+x]=(byte)194;
        return ink;
    }

    private static int outer(int x){ return 75+Math.round((x-LEFT)*.16f); }

    private static int proof(byte[] pixels){
        return StemOwnedBeamTip.convergingUpstemShaft(pixels,W,H,LEFT,145,RIGHT,145,18);
    }
}
