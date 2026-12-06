// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class TallNaturalLowerColumnTest {
    private static final int WIDTH=280, HEIGHT=220;

    @Test
    public void tallNaturalNeedsBothIndependentWingsAndTheLowerHead() throws Exception {
        Class<?> component=Class.forName(OmrScoreInterpreter.class.getName()+"$Component");
        Class<?> accidental=Class.forName(OmrScoreInterpreter.class.getName()+"$AccidentalCandidate");
        var make=component.getDeclaredConstructors()[0];
        var mark=accidental.getDeclaredConstructors()[0];
        make.setAccessible(true);
        mark.setAccessible(true);
        var method=OmrScoreInterpreter.class.getDeclaredMethod("tallNaturalForLowerColumnHead",
                byte[].class,byte[].class,int.class,int.class,component,List.class,List.class,float.class,float.class);
        method.setAccessible(true);
        var lower=make.newInstance(280,189,209,109,126,199f,117f);
        var upper=make.newInstance(280,189,209,90,107,199f,99f);
        var natural=make.newInstance(350,166,178,84,147,172f,116f);
        var candidates=List.of(mark.newInstance(natural,(byte)3));
        var heads=List.of(lower,upper);
        var gray=natural();
        var source=gray.clone();
        assertSame(natural,method.invoke(null,gray,source,WIDTH,HEIGHT,lower,heads,candidates,18f,130f));
        assertNull(method.invoke(null,gray,source,WIDTH,HEIGHT,upper,heads,candidates,18f,130f));
        assertNull(method.invoke(null,gray,source,WIDTH,HEIGHT,lower,List.of(lower),candidates,18f,130f));
        for (int y=83;y<=101;y++) Arrays.fill(source,y*WIDTH+164,y*WIDTH+172,(byte)255);
        assertNull(method.invoke(null,gray,source,WIDTH,HEIGHT,lower,heads,candidates,18f,130f));
    }

    private static byte[] natural() {
        byte[] pixels=new byte[WIDTH*HEIGHT];
        Arrays.fill(pixels,(byte)255);
        for (int y=88;y<=136;y++)
            for(int x=166;x<=168;x++) pixels[y*WIDTH+x]=30;
        for (int y=101;y<=147;y++)
            for(int x=175;x<=176;x++) pixels[y*WIDTH+x]=30;
        for(int x=166;x<=176;x++)
            for(int y: new int[]{104,106,123,125}) {
                int row=y-(x-166)/3;
                pixels[row*WIDTH+x]=30;
                pixels[(row+1)*WIDTH+x]=30;
            }
        for(int x=163;x<=165;x++) pixels[105*WIDTH+x]=(byte)160;
        return pixels;
    }
}
