// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.*;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CancellationException;
import org.junit.Test;

public final class MeterDigitReuseTest {
    private static final class CountingInference implements PortableOcr.Inference {
        int reads;
        boolean fail;

        @Override public float[][] detect(float[] pixels, int width, int height) throws IOException {
            reads++;
            if (fail) throw new IOException("retry");
            return new float[1][1];
        }

        @Override public float[][] recognize(float[] pixels, int width, int height) {
            throw new AssertionError("Blank detector output must have no text regions");
        }

        @Override public List<String> dictionary() {
            return List.of("");
        }
    }

    private final CountingInference inference = new CountingInference();
    private final PortableOcr reader = new PortableOcr(inference);
    private final PortableMusicalOcr.MeterDigitCache cache = new PortableMusicalOcr.MeterDigitCache();
    private final int[] raster = new int[64];

    public MeterDigitReuseTest() {
        Arrays.fill(raster, 0xffffffff);
        raster[3 * 8 + 4] = 0xff202020;
    }

    private String read(int scale, PortableMusicalOcr.MeterDigitCache scope) throws Exception {
        return PortableMusicalOcr.digits(reader, raster, 8, 8, 0, 8, scale, scope);
    }

    @Test public void matchesOnlyExactCropAndScaleWithinTheCurrentScan() throws Exception {
        assertEquals(read(3, null), read(3, cache));
        assertEquals("", read(3, cache));
        assertEquals(2, inference.reads);
        read(4, cache);
        raster[3 * 8 + 4] = 0xff101010;
        read(3, cache);
        read(3, new PortableMusicalOcr.MeterDigitCache());
        assertEquals(5, inference.reads);
    }

    @Test public void failedAndInterruptedReadsDoNotPopulateTheCache() throws Exception {
        inference.fail = true;
        assertThrows(IOException.class, () -> read(3, cache));
        inference.fail = false;
        Thread.currentThread().interrupt();
        try {
            assertThrows(CancellationException.class, () -> read(3, cache));
        } finally {
            Thread.interrupted();
        }
        read(3, cache);
        read(3, cache);
        assertEquals(2, inference.reads);
    }

    @Test public void retainsEightMostRecentCrops() throws Exception {
        for (int shade = 0; shade < 9; shade++) {
            raster[3 * 8 + 4] = 0xff000000 | shade;
            read(3, cache);
        }
        raster[3 * 8 + 4] = 0xff000008;
        read(3, cache);
        assertEquals(9, inference.reads);
        raster[3 * 8 + 4] = 0xff000000;
        read(3, cache);
        assertEquals(10, inference.reads);
    }
}
