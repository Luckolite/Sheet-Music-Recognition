// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class OpeningWordInkTest {
    @Test
    public void acceptsExactlyThreeQuartersInkAndRejectsOneMoreDarkPixel() {
        for (int width : new int[] {8, 47, 48, 64}) {
            var word = new PlayingTechniqueDetector.Word("Violin", 0, 0, 1, 1);
            byte[] gray = new byte[width * 4];
            Arrays.fill(gray, (byte) 165);
            Arrays.fill(gray, 0, width * 3, (byte) 164);
            assertTrue(OpeningPartTempo.printedWord(word, gray, width, 4));
            gray[width * 3] = (byte) 164;
            assertFalse(OpeningPartTempo.printedWord(word, gray, width, 4));
        }
    }

    @Test
    public void unalignedPackedRowsPreserveFirstAndLastDarkPixels() {
        int width = 65, height = 9;
        var word = new PlayingTechniqueDetector.Word("Viola",
                3f / width, 1f / height, 50f / width, 7f / height);
        byte[] gray = new byte[width * height];
        Arrays.fill(gray, (byte) 165);
        for (int y = 2; y <= 5; y++) {
            gray[y * width + 4] = (byte) 164;
            gray[y * width + 49] = 30;
        }
        assertTrue(OpeningPartTempo.printedWord(word, gray, width, height));
        for (int y = 2; y <= 5; y++) {
            gray[y * width + 49] = (byte) 165;
            gray[y * width + 9] = 30;
        }
        assertFalse(OpeningPartTempo.printedWord(word, gray, width, height));
    }
}
