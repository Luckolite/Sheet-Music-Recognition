// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class ClippedOpeningChordTest {
    private static final int W = 420, H = 218, GAP = 18, TOP = 80, BOTTOM = 152;
    private static final int HEAD_X = 190, EDGE = 202, STEM_X = 200;

    @Test
    public void includesBothClippedHeadsWhenTheirSharedShaftIsPrinted() throws Exception {
        byte[] gray = new byte[W * H], labels = new byte[W * H];
        draw(gray, labels);
        int start = proves(gray, labels);
        assertTrue("playable chord body should begin left of its center: " + start,
                start >= HEAD_X - 12 && start < HEAD_X - 4);
    }

    @Test
    public void rejectsHeaderLikeMasksWithoutThePrintedShaft() throws Exception {
        byte[] gray = new byte[W * H], labels = new byte[W * H];
        draw(gray, labels);
        for (int y = 86; y < 97; y++)
            Arrays.fill(gray, y * W + STEM_X - 2, y * W + STEM_X + 3, (byte) 242);
        for (int y = 119; y < 134; y++)
            Arrays.fill(gray, y * W + STEM_X - 2, y * W + STEM_X + 3, (byte) 242);
        assertEquals(-1, proves(gray, labels));
    }

    @Test
    public void rejectsASingleBodyBeforeTheDetectedStaffEdge() throws Exception {
        byte[] gray = new byte[W * H], labels = new byte[W * H];
        draw(gray, labels);
        for (int y = 134; y < 153; y++)
            Arrays.fill(labels, y * W + HEAD_X - 11, y * W + STEM_X, (byte) 0);
        assertEquals(-1, proves(gray, labels));
    }

    private static void draw(byte[] gray, byte[] labels) {
        Arrays.fill(gray, (byte) 242);
        for (int y = TOP; y <= BOTTOM; y += GAP)
            Arrays.fill(gray, y * W + 32, y * W + 400, (byte) 34);
        for (int y = 71; y <= 143; y++) {
            gray[y * W + STEM_X - 1] = 24;
            gray[y * W + STEM_X] = 24;
            labels[y * W + STEM_X - 1] = OmrMeasurePostProcessor.STEM_OR_REST;
            labels[y * W + STEM_X] = OmrMeasurePostProcessor.STEM_OR_REST;
        }
        for (int center : new int[] {107, 143})
            for (int dy = -9; dy <= 9; dy++)
                for (int dx = -11; dx <= 11; dx++)
                    if (dx * dx * 81 + dy * dy * 121 <= 9801) {
                        int at = (center + dy) * W + HEAD_X + dx;
                        gray[at] = 24;
                        labels[at] = OmrMeasurePostProcessor.NOTEHEAD;
                    }
    }

    private static int proves(byte[] gray, byte[] labels) throws Exception {
        Class<?> host = OmrMeasurePostProcessor.class;
        var staff = Class.forName(host.getName() + "$StaffRun");
        var constructor = staff.getDeclaredConstructor(int.class, int.class, float.class,
                int.class, int.class, List.class, float.class);
        constructor.setAccessible(true);
        var run = constructor.newInstance(TOP, BOTTOM, (float) GAP, EDGE, 377, List.of(EDGE, 377), 0f);
        var method = host.getDeclaredMethod("clippedOpeningChord", byte[].class, byte[].class,
                int.class, int.class, staff, int.class, int.class);
        method.setAccessible(true);
        return (int) method.invoke(null, labels, gray, W, H, run, EDGE, 252);
    }
}
