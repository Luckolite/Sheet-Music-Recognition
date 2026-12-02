// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.*;
import java.util.List;
import org.junit.Test;

public class DisplacedFilledThirdsTest {
    private static List<?> split(HollowSecondChordTest raster) throws Exception {
        var component = raster.component(115, 163, 81, 144);
        var staffConstructor = raster.staff().getClass().getDeclaredConstructor(float.class, float.class, float.class);
        staffConstructor.setAccessible(true);
        var staff = staffConstructor.newInstance(141f, 213f, 18f);
        var splitter = OmrScoreInterpreter.class.getDeclaredMethod(
                "splitDisplacedFilledThirds", byte[].class, byte[].class, int.class, int.class,
                component.getClass(), staff.getClass());
        splitter.setAccessible(true);
        return (List<?>) splitter.invoke(null, raster.labels, raster.gray,
                HollowSecondChordTest.W, HollowSecondChordTest.H, component, staff);
    }

    private static HollowSecondChordTest withLedgerInk() {
        var raster = new HollowSecondChordTest(true);
        for (int y : new int[] {99, 117, 141, 159})
            for (int x = y < 141 ? 129 : 80; x < (y < 141 ? 169 : 214); x++)
                raster.gray[y * HollowSecondChordTest.W + x] = 0;
        for (int y = 119; y <= 125; y++)
            raster.labels[y * HollowSecondChordTest.W + 139] = OmrMeasurePostProcessor.STEM_OR_REST;
        return raster;
    }

    @Test public void splitsFourTonesAboveTheStaffAroundOneDownstem() throws Exception {
        assertEquals(4, split(withLedgerInk()).size());
    }

    @Test public void declinesWhenTheCommonStemIsInterrupted() throws Exception {
        var raster = withLedgerInk();
        for (int y = 150; y <= 156; y++) raster.gray[y * HollowSecondChordTest.W + 139] = (byte) 255;
        assertTrue(split(raster).isEmpty());
    }

    @Test public void preservesAnOpenCounterInTheStack() throws Exception {
        var raster = withLedgerInk();
        for (int y = 104; y <= 112; y++)
            for (int x = 145; x <= 155; x++) raster.gray[y * HollowSecondChordTest.W + x] = (byte) 255;
        assertTrue(split(raster).isEmpty());
    }
}
