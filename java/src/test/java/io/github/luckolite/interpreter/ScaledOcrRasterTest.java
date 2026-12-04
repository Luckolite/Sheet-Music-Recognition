// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;

public final class ScaledOcrRasterTest {
    @Test
    public void expansionPreservesUnreadSamplesAndAlphaAcrossRows() {
        int[] source = {0x10203040, 0x50607080, 0x90a0b0c0, 0xdef00123, 0x456789ab, 0xcdef2424};
        for (int scale : new int[] {1, 2, 3, 4, 7}) {
            int[] expanded = PortableOcr.scaleArgb(source, 3, 2, scale);
            assertNotSame(source, expanded);
            assertScales(source, expanded, 3, 2, scale);
        }
        assertArrayEquals(new int[] {
            0x10203040, 0x50607080, 0x90a0b0c0, 0xdef00123, 0x456789ab, 0xcdef2424
        }, source);
    }

    @Test
    public void oneColumnGrayUsesUnsignedTonesAndOpaqueAlpha() {
        byte[] source = {0, (byte) 128, (byte) 255};
        int[] expected = {0xff000000, 0xff808080, 0xffffffff};
        for (int scale : new int[] {1, 2, 5, 17})
            assertScales(expected, PortableOcr.scaleOpaqueGray(source, 1, 3, scale), 1, 3, scale);
        assertArrayEquals(new byte[] {0, (byte) 128, (byte) 255}, source);
    }

    private static void assertScales(int[] source, int[] result, int width, int height, int scale) {
        int expandedWidth = width * scale;
        assertEquals(expandedWidth * height * scale, result.length);
        for (int y = 0; y < height * scale; y++)
            for (int x = 0; x < expandedWidth; x++)
                assertEquals(source[(y / scale) * width + x / scale], result[y * expandedWidth + x]);
    }
}
