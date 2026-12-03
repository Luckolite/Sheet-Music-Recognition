// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import org.junit.Test;
import static org.junit.Assert.*;

/** Original procedural C/cut shapes, no score or font fixture. */
public class CommonTimeHeaderGlyphTest {
    private static int read(HeaderSymbolNormalizationTest.Page p) {
        return CommonTimeHeaderGlyph.read(p.gray, p.w, p.h, 110, 142, 80, 16, 0);
    }

    @Test
    public void completeCommonAndCutSignsStayDistinct() {
        assertEquals(4, read(new HeaderSymbolNormalizationTest.Page(false, true)));
        assertEquals(2, read(new HeaderSymbolNormalizationTest.Page(true, true)));
    }

    @Test
    public void incompleteArcRemainsUnproved() {
        var p = new HeaderSymbolNormalizationTest.Page(false, true);
        for (int y = 115; y <= 144; y++)
            for (int x = 110; x <= 142; x++) p.gray[y * p.w + x] = (byte) 255;
        assertEquals(0, read(p));
    }

    @Test
    public void closedOvalAndNoteheadRemainUnproved() {
        var p = new HeaderSymbolNormalizationTest.Page(false, true);
        for (int y = 101; y <= 123; y++) for (int x = 137; x <= 142; x++) p.gray[y * p.w + x] = 0;
        assertEquals(0, read(p));
        p.eraseSign();
        p.note(126, 112, 16, 12, false);
        assertEquals(0, read(p));
    }

    @Test
    public void pairedCropRequiresCommonTimeInBothRasters() throws Exception {
        var host = OmrScoreInterpreter.class;
        var staff = Class.forName(host.getName() + "$Staff");
        var mark = Class.forName(host.getName() + "$OpeningCommonTime");
        var frame = staff.getDeclaredConstructor(float.class, float.class, float.class);
        frame.setAccessible(true);
        var witness = mark.getDeclaredConstructor(staff, int.class, int.class);
        witness.setAccessible(true);
        var read = host.getDeclaredMethod("openingCommonTimeAlongside", byte[].class, byte[].class,
                int.class, int.class, staff, mark);
        read.setAccessible(true);
        var upper = frame.newInstance(80f, 144f, 16f);
        var lower = frame.newInstance(175f, 239f, 16f);
        var earlier = witness.newInstance(lower, 110, 143);
        var page = new HeaderSymbolNormalizationTest.Page(false, true);
        assertNotNull(read.invoke(null, page.gray, page.gray, page.w, page.h, upper, earlier));

        var source = new HeaderSymbolNormalizationTest.Page(false, true);
        source.eraseSign();
        source.note(126, 112, 10, 7, true);
        assertNull(read.invoke(null, page.gray, source.gray, page.w, page.h, upper, earlier));
        assertNull(read.invoke(null, source.gray, source.gray, page.w, page.h, upper, earlier));
    }


    @Test
    public void invalidFramesAbstain() {
        assertEquals(
                0, CommonTimeHeaderGlyph.read(new byte[16], 4, 4, 0, 3, Integer.MAX_VALUE, 16, 0));
        assertEquals(0, CommonTimeHeaderGlyph.read(null, 4, 4, 0, 3, 0, 16, 0));
        assertEquals(0, CommonTimeHeaderGlyph.read(new byte[16], 4, 4, 0, 3, 0, Float.NaN, 0));
    }
}
