// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public final class RawStaffPageMemoTest {
    private static final int WIDTH = 260, HEIGHT = 170;
    private static final int[] ROWS = {41, 49, 57, 65, 73};

    @Test
    public void cachedRowsRemainOwnedByTheDecoder() {
        var gray = raster();
        var labels = new byte[gray.length];
        try (var scope = RegionalStaffSeeds.memoizePage()) {
            RegionalStaffSeeds.bindPreparedRasters(labels, gray, WIDTH, HEIGHT);
            assertEquals(1, RawStaffLineDetector.detect(gray, WIDTH, HEIGHT).size());
            assertNull(scope.rawStaffLines);
            var first = RawStaffLineDetector.detectPrepared(gray, WIDTH, HEIGHT);
            var snapshot = scope.rawStaffLines;
            assertNotNull(snapshot);
            assertEquals(1, first.size());
            assertArrayEquals(ROWS, first.get(0).rows());
            first.get(0).rows()[0] = 0;
            var next = RawStaffLineDetector.detectPrepared(gray, WIDTH, HEIGHT);
            assertArrayEquals(ROWS, next.get(0).rows());
            assertSame(snapshot, scope.rawStaffLines);
            next.get(0).rows()[1] = 0;
            RegionalStaffSeeds.bindPreparedRasters(labels.clone(), gray, WIDTH, HEIGHT);
            assertArrayEquals(ROWS, RawStaffLineDetector.detectPrepared(gray, WIDTH, HEIGHT).get(0).rows());
        }
    }

    @Test
    public void onlyTheBoundPageCanReuseResults() {
        var gray = raster();
        var labels = new byte[gray.length];
        var blank = new byte[gray.length];
        Arrays.fill(blank, (byte)255);
        try (var outer = RegionalStaffSeeds.memoizePage()) {
            RegionalStaffSeeds.bindPreparedRasters(labels, gray, WIDTH, HEIGHT);
            assertEquals(1, RawStaffLineDetector.detectPrepared(gray, WIDTH, HEIGHT).size());
            assertTrue(RawStaffLineDetector.detectPrepared(blank, WIDTH, HEIGHT).isEmpty());
            try (var inner = RegionalStaffSeeds.memoizePage()) {
                RegionalStaffSeeds.bindPreparedRasters(labels, blank, WIDTH, HEIGHT);
                assertTrue(RawStaffLineDetector.detectPrepared(blank, WIDTH, HEIGHT).isEmpty());
                assertTrue(RawStaffLineDetector.detectPrepared(blank, WIDTH, HEIGHT).isEmpty());
                assertEquals(1, RawStaffLineDetector.detectPrepared(gray, WIDTH, HEIGHT).size());
            }
            assertEquals(1, RawStaffLineDetector.detectPrepared(gray, WIDTH, HEIGHT).size());
            RegionalStaffSeeds.bindPreparedRasters(labels, blank, WIDTH, HEIGHT);
            Arrays.fill(gray, (byte)255);
            RegionalStaffSeeds.bindPreparedRasters(labels, gray, WIDTH, HEIGHT);
            assertTrue(RawStaffLineDetector.detectPrepared(gray, WIDTH, HEIGHT).isEmpty());
        }
    }

    private static byte[] raster() {
        var gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte)255);
        for (int row : ROWS)
            Arrays.fill(gray, row * WIDTH + 18, row * WIDTH + WIDTH - 26, (byte)33);
        return gray;
    }
}
