// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class WideBassRailTest {
    @Test
    public void thickSingleRailKeepsItsPhaseWithoutMergingASecondRail() throws Exception {
        var reader = OmrScoreInterpreter.class.getDeclaredMethod("singleBassRailAt",
                byte[].class, int.class, int.class, int.class, int.class, float.class, float.class);
        reader.setAccessible(true);
        byte[] ink = new byte[12 * 76];
        Arrays.fill(ink, (byte) 249);
        Arrays.fill(ink, 21 * 12, 43 * 12, (byte) 90);
        assertEquals(31.5, (float) reader.invoke(null, ink, 12, 5, 5, 68, 20.75f, 1.13f), 0);
        assertTrue(Float.isNaN((float) reader.invoke(null, ink, 12, 5, 5, 68, 20.75f, 1.04f)));

        Arrays.fill(ink, 53 * 12, 61 * 12, (byte) 90);
        assertTrue(Float.isNaN((float) reader.invoke(null, ink, 12, 5, 5, 68, 20.75f, 1.13f)));
    }
}
