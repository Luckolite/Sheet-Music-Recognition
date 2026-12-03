// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class CameraStaffRollTest {
    private static final int WIDTH = 880;
    private static final int HEIGHT = 700;
    private static final int[] STAFF_TOPS = {-112, 36};

    private record Image(byte[] labels, byte[] gray) {}

    @Test public void recoversBothRollDirectionsWithoutPaperEdges() {
        for (double slope : new double[] {-.202, .202}) {
            Image image = page(slope);
            var frame = CameraStaffRoll.detect(image.labels, image.gray, WIDTH, HEIGHT);
            assertNotNull(frame);
            var corrected = frame.rectify(image.labels, image.gray, image.gray, WIDTH, HEIGHT);
            assertNotNull(corrected);
            assertEquals(0, OmrMeasurePostProcessor.estimateStaffSlope(
                    corrected.labels(), corrected.width(), corrected.height()), .003f);
            var from = frame.source(.2, .4);
            var to = frame.source(.8, .4);
            double dx = (to.x() - from.x()) * WIDTH, dy = (to.y() - from.y()) * HEIGHT;
            assertEquals(slope, dy / dx, .002);
            var restored = frame.analysis(from.x(), from.y());
            assertEquals(.2, restored.x(), .00001);
            assertEquals(.4, restored.y(), .00001);
        }
    }

    @Test public void declinesHorizontalStavesAndUnprintedSemanticLines() {
        var upright = page(0);
        assertNull(CameraStaffRoll.detect(upright.labels, upright.gray, WIDTH, HEIGHT));
        var rolled = page(.202);
        Arrays.fill(rolled.gray, (byte) 255);
        assertNull(CameraStaffRoll.detect(rolled.labels, rolled.gray, WIDTH, HEIGHT));
    }

    private static Image page(double slope) {
        byte[] labels = new byte[WIDTH * HEIGHT], gray = new byte[labels.length];
        Arrays.fill(gray, (byte) 255);
        double cosine = 1 / Math.sqrt(1 + slope * slope), sine = slope * cosine;
        for (int y = 0; y < HEIGHT; y++) {
            double dy = y + .5 - HEIGHT * .5;
            for (int x = 0; x < WIDTH; x++) {
                double dx = x + .5 - WIDTH * .5;
                double u = cosine * dx + sine * dy, v = cosine * dy - sine * dx;
                if (Math.abs(u) > 360) continue;
                for (int top : STAFF_TOPS)
                    for (int staffLine = 0; staffLine < 5; staffLine++)
                        if (Math.abs(v - (top + 17 * staffLine)) <= 1) {
                            labels[y * WIDTH + x] = OmrMeasurePostProcessor.STAFF;
                            gray[y * WIDTH + x] = 0;
                        }
            }
        }
        return new Image(labels, gray);
    }
}
