// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class AdjacentStaffRestOwnershipTest {
    private static final int W = 600, H = 430;
    private final byte[] labels = new byte[W * H];
    private final byte[] gray = new byte[W * H];
    private final MeasureRegion rest = new MeasureRegion(420f / W, 510f / W, 112f / H, 240f / H);
    private final MeasureRegion neighbor = new MeasureRegion(60f / W, 409f / W, 270f / H, 385f / H);
    private final MeasureNumberReconciler.NumberToken two =
            new MeasureNumberReconciler.NumberToken(2, 459f / W, 120f / H, 471f / W, 135f / H);

    private void rectangle(int left, int right, int top, int bottom, int label) {
        for (int y = top; y <= bottom; y++)
            for (int x = left; x <= right; x++) {
                labels[y * W + x] = (byte) label;
                gray[y * W + x] = 0;
            }
    }

    private void staff(int top) {
        for (int i = 0; i < 5; i++)
            rectangle(70, 532, top + 16 * i, top + 16 * i + 1, 4);
    }

    private void notehead(int x, int y) {
        for (int dy = -6; dy <= 6; dy++)
            for (int dx = -11; dx <= 11; dx++)
                if (Math.pow(dx / 11., 2) + Math.pow(dy / 6., 2) <= 1)
                    rectangle(x + dx, x + dx, y + dy, y + dy, 2);
    }

    private List<MeasureNumberReconciler.NumberToken> detect(boolean caps, int localHeadY) {
        Arrays.fill(gray, (byte) 255);
        staff(142);
        staff(300);
        rectangle(437, 493, 170, 177, 5);
        if (caps) {
            rectangle(437, 439, 158, 190, 5);
            rectangle(491, 493, 158, 190, 5);
        }
        rectangle(459, 471, 120, 122, 5);
        rectangle(469, 471, 121, 127, 5);
        rectangle(459, 471, 133, 135, 5);
        rectangle(459, 461, 127, 133, 5);
        notehead(489, 284);
        rectangle(474, 506, 284, 284, 4);
        rectangle(481, 482, 284, 333, 1);
        if (localHeadY > 0) {
            notehead(470, localHeadY);
            rectangle(455, 485, 222, 222, 4);
            if (localHeadY > 238) rectangle(455, 485, 238, 238, 4);
        }
        return MultiMeasureRestDetector.detect(labels, gray, W, H, List.of(rest, neighbor), List.of(two));
    }

    @Test
    public void restoresCountWhenTheNextSystemExtendsPastItsMeasureRegion() {
        assertEquals(List.of(two), detect(true, 0));
    }

    @Test
    public void retainsTheVetoForAnOrdinaryBeamOrANoteInTheRestStaff() {
        assertEquals(List.of(), detect(false, 0));
        assertEquals(List.of(), detect(true, 222));
        assertEquals(List.of(), detect(true, 246));
    }
}
