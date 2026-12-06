// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class TripleGraceRailProfileTest {
    private static final int SIZE = 96, COLUMN = 48;

    @Test
    public void threeThinCoresWithPalerSeamsQualify() throws Exception {
        assertTrue(qualifies(raster(-1, false)));
    }

    @Test
    public void missingMiddleCoreOrUniformInkCannotQualify() throws Exception {
        assertFalse(qualifies(raster(1, false)));
        assertFalse(qualifies(raster(-1, true)));
    }

    private static boolean qualifies(byte[] image) throws Exception {
        var proof = OmrScoreInterpreter.class.getDeclaredMethod("tripleGraceRailColumn",
                byte[].class, int.class, int.class, int.class, float.class, float.class, int.class);
        proof.setAccessible(true);
        return (boolean) proof.invoke(null, image, SIZE, SIZE, COLUMN, 20f, 21f, 3);
    }

    private static byte[] raster(int missing, boolean merge) {
        byte[] image = new byte[SIZE * SIZE];
        Arrays.fill(image, (byte) 211);
        if (merge) {
            for (int y = 21; y <= 42; y++) image[y * SIZE + COLUMN] = 119;
        } else {
            for (int rail = 0; rail < 3; rail++) {
                if (rail == missing) continue;
                int y = 23 + 8 * rail;
                image[(y - 1) * SIZE + COLUMN] = (byte) 151;
                image[y * SIZE + COLUMN] = 121;
                image[(y + 1) * SIZE + COLUMN] = (byte) 146;
            }
        }
        return image;
    }
}
