// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class CameraPerspectiveSamplingTest {
    private static final int WIDTH = 64;
    private static final int HEIGHT = 32;

    @Test public void preservesGrayAndSemanticInkInsideClippedPixelEdges() {
        byte[] labels = filled(4), gray = filled(90), prepared = filled(150);
        var frame = frame(.25 / (WIDTH - 1), 2 * HEIGHT);
        var page = frame.rectify(labels, gray, prepared, WIDTH, HEIGHT);
        assertNotNull(page);

        // The half-pixel fringe on each side is still part of the source's edge pixel.
        for (int x : new int[] {0, WIDTH - 1}) {
            for (int y : new int[] {0, 2 * HEIGHT - 1}) {
                int i = y * WIDTH + x;
                assertEquals(4, page.labels()[i] & 255);
                assertEquals(90, page.gray()[i] & 255);
                assertEquals(150, page.corrected()[i] & 255);
            }
        }
        var outside = frame(.75 / (WIDTH - 1), 2 * HEIGHT)
                .rectify(labels, gray, prepared, WIDTH, HEIGHT);
        for (int x : new int[] {0, WIDTH - 1}) {
            assertEquals(0, outside.labels()[x] & 255);
            assertEquals(255, outside.gray()[x] & 255);
            assertEquals(255, outside.corrected()[x] & 255);
        }
    }

    @Test public void preservesAnIdentityFrame() {
        byte[] gray = new byte[WIDTH * HEIGHT], labels = new byte[gray.length];
        for (int i = 0; i < gray.length; i++) {
            gray[i] = (byte) (3 * i + i / WIDTH);
            labels[i] = (byte) (i % 6);
        }
        var page = frame(0, HEIGHT).rectify(labels, gray, gray, WIDTH, HEIGHT);
        assertArrayEquals(labels, page.labels());
        assertArrayEquals(gray, page.gray());
        assertSame(page.gray(), page.corrected());
    }

    private static byte[] filled(int value) {
        byte[] pixels = new byte[WIDTH * HEIGHT];
        Arrays.fill(pixels, (byte) value);
        return pixels;
    }

    private static CameraPerspective frame(double extension, int outputHeight) {
        var frame = CameraPerspective.fromRollCorners(new CameraPerspective.Point(-extension, 0),
                new CameraPerspective.Point(1 + extension, 0),
                new CameraPerspective.Point(1 + extension, 1),
                new CameraPerspective.Point(-extension, 1), outputHeight);
        assertNotNull(frame);
        return frame;
    }
}
