// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.*;

public final class CameraCurvedPaperTest {
    private static final int WIDTH = 640;
    private static final int HEIGHT = 864;

    @Test public void needsUpperAndLowerCurvatureAndSupportedSides() {
        assertNotNull(CameraCurvedPaper.detect(sheet(.33, -.32), WIDTH, HEIGHT));
        assertNull(CameraCurvedPaper.detect(sheet(.33, 0), WIDTH, HEIGHT));
        assertNull(CameraCurvedPaper.detect(sheet(.33, .25), WIDTH, HEIGHT));
        assertNull(CameraCurvedPaper.detect(sheet(.015, -.015), WIDTH, HEIGHT));
    }

    @Test public void cleansTheSurroundAndCoversTheProjectedCurveExtrema() {
        byte[] gray = sheet(.33, -.32), original = gray.clone();
        var curve = CameraCurvedPaper.detect(gray, WIDTH, HEIGHT);
        assertNotNull(curve);
        byte[] labels = new byte[gray.length];
        labels[HEIGHT / 2 * WIDTH + WIDTH / 2] = 2;
        labels[HEIGHT / 2 * WIDTH + 8] = 2;
        var clean = curve.rectify(labels, gray, gray, WIDTH, HEIGHT);
        assertSame(clean.gray(), clean.corrected());
        assertArrayEquals(original, gray);
        assertEquals(HEIGHT, clean.height());
        assertEquals(2, clean.labels()[HEIGHT / 2 * WIDTH + WIDTH / 2]);
        assertEquals(0, clean.labels()[HEIGHT / 2 * WIDTH + 8]);
        assertEquals(255, clean.gray()[HEIGHT / 2 * WIDTH + 8] & 255);

        var sourceRegion = curve.sourceRegion(new MeasureRegion(.16f, .82f, .23f, .42f));
        for (int i = 0; i <= 30; i++) {
            double x = .16 + .66 * i / 30;
            assertTrue(curve.source(x, 1).y() - curve.source(x, 0).y() > .55);
            assertTrue(sourceRegion.top() - 1e-6 <= curve.source(x, .23).y());
            assertTrue(sourceRegion.bottom() + 1e-6 >= curve.source(x, .42).y());
        }
    }

    private static byte[] sheet(double topBend, double bottomBend) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 70);
        for (int y = 0; y < HEIGHT; y++)
            for (int x = 0; x < WIDTH; x++) {
                double phase = x / (double) WIDTH - .5;
                if (x >= .08 * WIDTH && x <= .9 * WIDTH
                        && y >= HEIGHT * (.05 + phase * phase * topBend)
                        && y <= HEIGHT * (.94 + phase * phase * bottomBend)) {
                    gray[y * WIDTH + x] = (byte) (x < WIDTH / 2 ? 146 : 235);
                }
            }
        return gray;
    }
}
