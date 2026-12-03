// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class InlineSharpCopyCoreTest {
    @Test public void matchingCoresStayMatchedDespiteDifferentOuterBarInk() {
        var a = new float[28 * 17];
        var b = new float[a.length];
        for (int row = 0; row < 28; row++) {
            a[row * 17] = 200;
            b[row * 17 + 16] = 200;
            for (int column : new int[]{6, 10}) {
                a[row * 17 + column] = 1;
                b[row * 17 + column] = 1;
            }
        }
        assertEquals(1, OmrScoreInterpreter.sharpCoreSimilarity(a, b), 0);
    }

    @Test public void aSharedOuterStrokeCannotCorroborateDifferentCores() {
        var a = new float[28 * 17];
        var b = new float[a.length];
        for (int row = 0; row < 28; row++) {
            a[row * 17] = 200;
            b[row * 17] = 200;
            a[row * 17 + 6] = 1;
            b[row * 17 + 9] = 1;
        }
        assertEquals(0, OmrScoreInterpreter.sharpCoreSimilarity(a, b), 0);
        assertTrue(OmrScoreInterpreter.sharpCoreSimilarity(a, new float[a.length]) < .86);
    }
}
