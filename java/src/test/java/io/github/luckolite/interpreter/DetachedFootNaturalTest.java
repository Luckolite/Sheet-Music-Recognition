// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DetachedFootNaturalTest {
    private static final int W = 240, H = 180, LEFT = 66, RIGHT = 77, Y = 100;
    private static final float GAP = 20;

    @Test
    public void openNaturalNeedsBothConnectorsAndItsOffsetFoot() {
        byte[] labels = new byte[W * H];
        byte[] raw = plane(228, 91, false, labels);
        byte[] gray = plane(248, 48, false, labels);
        assertTrue(matches(labels, raw, gray));
        byte[] noFoot = raw.clone();
        for (int y = 124; y < 133; y++)
            Arrays.fill(noFoot, y * W + RIGHT - 2, y * W + RIGHT + 3, (byte) 228);
        assertFalse(matches(labels, noFoot, gray));
        byte[] noBridge = gray.clone();
        for (int y = 101; y <= 115; y++)
            Arrays.fill(noBridge, y * W + LEFT + 2, y * W + RIGHT - 1, (byte) 248);
        assertFalse(matches(labels, raw, noBridge));

        byte[] sharp = new byte[W * H];
        assertFalse(matches(sharp, plane(228, 91, true, sharp), plane(248, 48, true, sharp)));
    }

    private static boolean matches(byte[] labels, byte[] raw, byte[] gray) {
        return StackedNaturalColumn.naturalWithDetachedFoot(labels, raw, gray,
                W, H, LEFT - 1, RIGHT + 1, Y, GAP);
    }

    private static byte[] plane(int paper, int ink, boolean sharp, byte[] labels) {
        byte[] data = new byte[W * H];
        Arrays.fill(data, (byte) paper);
        for (int y = sharp ? 73 : 72; y <= (sharp ? 132 : 115); y++) {
            data[y * W + LEFT] = (byte) ink;
            labels[y * W + LEFT] = OmrMeasurePostProcessor.CLEF_OR_KEY;
        }
        for (int y = sharp ? 73 : 87; y <= 132; y++) {
            if (!sharp && y >= 114 && y < 124) continue;
            data[y * W + RIGHT] = (byte) ink;
            labels[y * W + RIGHT] = OmrMeasurePostProcessor.CLEF_OR_KEY;
        }
        for (int row : new int[] {93, 112}) {
            for (int x = LEFT - (sharp ? 4 : 0); x <= RIGHT + (sharp ? 4 : 0); x++) {
                int y = row + Math.round((x - LEFT) * -.58f);
                for (int d = -1; d <= 1; d++) {
                    data[(y + d) * W + x] = (byte) ink;
                    labels[(y + d) * W + x] = OmrMeasurePostProcessor.CLEF_OR_KEY;
                }
            }
        }
        return data;
    }
}
