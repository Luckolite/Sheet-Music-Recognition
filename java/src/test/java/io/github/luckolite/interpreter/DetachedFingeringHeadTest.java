// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

/** Original staff, note, and detached finger-numeral geometry. */
public class DetachedFingeringHeadTest {
    static final int W = 250, H = 230, G = 16;
    final byte[] gray = new byte[W * H];

    public DetachedFingeringHeadTest() {
        Arrays.fill(gray, (byte) 255);
        for (int y = 80; y <= 144; y += 16) for (int x = 15; x < 235; x++) gray[y * W + x] = 0;
        for (int y = 104; y <= 120; y++)
            for (int x = 90; x <= 110; x++)
                if (Math.pow((x - 100) / 10d, 2) + Math.pow((y - 112) / 8d, 2) <= 1)
                    gray[y * W + x] = 0;
        for (int y = 60; y <= 112; y++) gray[y * W + 110] = 0;
        for (int y = 155; y <= 165; y++)
            for (int x = 94; x <= 106; x++)
                if (Math.pow((x - 100) / 6d, 2) + Math.pow((y - 160) / 5d, 2) <= 1)
                    gray[y * W + x] = 0;
    }

    int rejected(boolean upper, boolean lowerStem, int fingerX) throws Exception {
        if (lowerStem) for (int y = 112; y <= 160; y++) gray[y * W + 110] = 0;
        var component = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var cc = component.getDeclaredConstructors()[0];
        cc.setAccessible(true);
        var note = cc.newInstance(300, 90, 110, 104, 120, 100f, 112f);
        var numeral = cc.newInstance(80, fingerX - 6, fingerX + 6, 155, 165, (float) fingerX, 160f);
        var staff = Class.forName(OmrScoreInterpreter.class.getName() + "$Staff");
        var sc = staff.getDeclaredConstructors()[0];
        sc.setAccessible(true);
        var line = sc.newInstance(80f, 144f, 16f);
        var method =
                OmrScoreInterpreter.class.getDeclaredMethod(
                        "detachedFingeringHeads",
                        byte[].class,
                        int.class,
                        int.class,
                        List.class,
                        List.class);
        method.setAccessible(true);
        return ((List<?>)
                        method.invoke(
                                null,
                                gray,
                                W,
                                H,
                                upper ? List.of(note, numeral) : List.of(numeral),
                                List.of(line)))
                .size();
    }

    @Test
    public void detachedFingerNumeralBeneathStemmedNoteIsRejected() throws Exception {
        assertEquals(1, rejected(true, false, 100));
    }

    @Test
    public void numeralWithoutOwnerIsPreserved() throws Exception {
        assertEquals(0, rejected(false, false, 100));
    }

    @Test
    public void independentlyStemmedLowNoteIsPreserved() throws Exception {
        assertEquals(0, rejected(true, true, 100));
    }

    @Test
    public void offsetLowNoteIsPreserved() throws Exception {
        assertEquals(0, rejected(true, false, 119));
    }

    private List<?> tallFingering(boolean bowl, boolean ledger, boolean originalAgrees) throws Exception {
        byte[] raster = new byte[W * H];
        Arrays.fill(raster, (byte) 255);
        for (int y = 80; y <= 144; y += 16)
            for (int x = 15; x < 235; x++) raster[y * W + x] = 0;
        fillOval(raster, 112, 98, 11, 8);
        for (int y = 98; y <= 151; y++) raster[y * W + 102] = 0;
        fillOval(raster, 110, 169, 7, 5);
        if (bowl) {
            fillOval(raster, 118, 186, 15, 22);
            for (int y = 176; y <= 183; y++)
                Arrays.fill(raster, y * W + 100, y * W + 119, (byte) 255);
            for (int y = 174; y <= 198; y++)
                for (int x = 112; x <= 124; x++)
                    if (Math.pow((x - 118) / 7d, 2) + Math.pow((y - 186) / 12d, 2) <= 1)
                        raster[y * W + x] = (byte) 255;
        }
        if (ledger) for (int x = 95; x <= 127; x++) raster[160 * W + x] = 0;
        byte[] original = raster.clone();
        if (!originalAgrees)
            Arrays.fill(original, 180 * W, 210 * W, (byte) 255);
        var shape = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var component = shape.getDeclaredConstructors()[0];
        component.setAccessible(true);
        var note = component.newInstance(330, 101, 123, 90, 106, 112f, 98f);
        var alias = component.newInstance(100, 103, 117, 164, 174, 110f, 169f);
        var staff = Class.forName(OmrScoreInterpreter.class.getName() + "$Staff");
        var staffCtor = staff.getDeclaredConstructors()[0];
        staffCtor.setAccessible(true);
        var line = staffCtor.newInstance(80f, 144f, 16f);
        var detect = OmrScoreInterpreter.class.getDeclaredMethod("detachedTallFingeringHeads",
                byte[].class, byte[].class, int.class, int.class, List.class, List.class);
        detect.setAccessible(true);
        return (List<?>) detect.invoke(null, raster, original, W, H, List.of(note, alias), List.of(line));
    }

    private static void fillOval(byte[] raster, int x, int y, int rx, int ry) {
        for (int row = y - ry; row <= y + ry; row++)
            for (int col = x - rx; col <= x + rx; col++)
                if (Math.pow((col - x) / (double) rx, 2) + Math.pow((row - y) / (double) ry, 2) <= 1)
                    raster[row * W + col] = 0;
    }

    @Test public void tallHandwrittenBowlOwnsItsTopLobe() throws Exception {
        assertEquals(1, tallFingering(true, false, true).size());
        assertTrue(tallFingering(false, false, true).isEmpty());
        assertTrue(tallFingering(true, true, true).isEmpty());
        assertTrue(tallFingering(true, false, false).isEmpty());
    }
}
