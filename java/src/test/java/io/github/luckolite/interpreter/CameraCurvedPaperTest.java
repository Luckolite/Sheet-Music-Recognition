// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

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

    @Test public void enclosesInteriorExtremaOfInverseAnnotationBoxes() {
        var curve = CameraCurvedPaper.detect(sheet(.33, -.32, -.045, -.022), WIDTH, HEIGHT);
        assertNotNull(curve);
        assertBoxEnclosesWarp(curve, .27f, .11f, .72f, .14f);
        assertBoxEnclosesWarp(curve, .30f, .80f, .72f, .84f);
        assertBoxEnclosesWarp(curve, .18f, .29f, .30f, .33f);
    }

    private static void assertBoxEnclosesWarp(CameraCurvedPaper curve,
            float left, float top, float right, float bottom) {
        var input = new SheetInterpreter.Word("annotation", left, top, right, bottom);
        var box = curve.rectify(new SheetInterpreter.Annotations(
                List.of(), List.of(), List.of(), List.of(input),
                List.of())).words().get(0);
        double expectedTop = 1, expectedBottom = 0;
        for (int i = 0; i <= 400; i++) {
            double x = left + (right - left) * (i / 400.0);
            double offset = curve.source(x, 0).y();
            double scale = curve.source(x, 1).y() - offset;
            expectedTop = Math.min(expectedTop, (top - offset) / scale);
            expectedBottom = Math.max(expectedBottom, (bottom - offset) / scale);
        }
        assertEquals(left, box.left(), 0);
        assertEquals(right, box.right(), 0);
        assertEquals(expectedTop, box.top(), 1e-6);
        assertEquals(expectedBottom, box.bottom(), 1e-6);
    }

    private static byte[] sheet(double topBend, double bottomBend) {
        return sheet(topBend, bottomBend, 0, 0);
    }

    private static byte[] sheet(double topBend, double bottomBend, double topSlope, double bottomSlope) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 70);
        for (int y = 0; y < HEIGHT; y++)
            for (int x = 0; x < WIDTH; x++) {
                double phase = x / (double) WIDTH - .5;
                if (x >= .08 * WIDTH && x <= .9 * WIDTH
                        && y >= HEIGHT * (.05 + phase * (topSlope + phase * topBend))
                        && y <= HEIGHT * (.94 + phase * (bottomSlope + phase * bottomBend))) {
                    gray[y * WIDTH + x] = (byte) (x < WIDTH / 2 ? 146 : 235);
                }
            }
        return gray;
    }
}
