// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class GrandStaffPairedRailHeadTest {
    private static final int WIDTH = 200, HEIGHT = 235;
    private static final float GAP = 18;

    @Test
    public void theOwnedSecondRailRejectsOnlyItsMask() throws Exception {
        assertEquals(1, rejected(false, false));
    }

    @Test
    public void eitherASeparateStemOrMissingSourceRailPreservesTheReading() throws Exception {
        assertEquals(0, rejected(true, false));
        assertEquals(0, rejected(false, true));
    }

    @Test
    public void onlyARegisteredStaffRuleCanExplainTheClosedSeam() throws Exception {
        assertEquals(true, seam(112));
        assertEquals(false, seam(0));
        assertEquals(false, seam(116));
    }

    private static boolean seam(int crossingRow) throws Exception {
        byte[] ink = new byte[WIDTH * HEIGHT];
        Arrays.fill(ink, (byte) 255);
        int[] left = {55, 100, -1};
        float slope = .053f;
        for (int x = 60; x <= 130; x++) {
            int axis = Math.round(left[1] + slope * (x - left[0]));
            for (int depth = 0; depth <= 22; depth++) {
                if (depth >= 10 && depth < 14) continue;
                ink[(axis + depth) * WIDTH + x] = 0;
            }
            if (crossingRow > 0) {
                ink[crossingRow * WIDTH + x] = 0;
                ink[(crossingRow + 1) * WIDTH + x] = 0;
            }
        }
        var host = OmrScoreInterpreter.class;
        var band = Class.forName(host.getName() + "$BeamInkBand");
        var create = band.getDeclaredConstructor(int.class, int.class);
        create.setAccessible(true);
        var rails = List.of(create.newInstance(0, 9), create.newInstance(14, 22));
        var predicate = host.getDeclaredMethod("staffRuleBridgesRailSeam", byte[].class,
                byte[].class, int.class, int.class, int[].class, float.class, List.class,
                int.class, int.class, float.class, float.class, float[].class, float[].class);
        predicate.setAccessible(true);
        float[] staff = {184.5f, GAP};
        return (boolean) predicate.invoke(null, ink, ink, WIDTH, HEIGHT, left, slope, rails,
                60, 130, 30f, 160f, staff, staff);
    }


    private static int rejected(boolean independentStem, boolean brokenSourceRail) throws Exception {
        byte[] ink = new byte[WIDTH * HEIGHT], labels = new byte[ink.length];
        Arrays.fill(ink, (byte) 255);
        for (int x = 65; x <= 111; x++) {
            int top = Math.round(72 - (x - 65) * 14f / 46);
            for (int depth = 0; depth <= 33; depth++) {
                if (depth >= 14 && depth < 20) continue;
                int y = top + depth;
                ink[y * WIDTH + x] = 0;
                if (x >= 94 && x <= 107 && y >= 83 && y <= 92)
                    labels[y * WIDTH + x] = OmrMeasurePostProcessor.NOTEHEAD;
            }
        }
        shaft(ink, 65, 72, 162);
        shaft(ink, 111, 58, 149);
        head(ink, 55, 162);
        head(ink, 101, 149);
        if (independentStem) shaft(ink, 107, 30, 89);
        var source = ink.clone();
        if (brokenSourceRail) {
            for (int y = 78; y <= 108; y++)
                Arrays.fill(source, y * WIDTH + 74, y * WIDTH + 88, (byte) 255);
        }

        var host = OmrScoreInterpreter.class;
        var component = Class.forName(host.getName() + "$Component");
        var box = component.getDeclaredConstructor(int.class, int.class, int.class, int.class,
                int.class, float.class, float.class);
        box.setAccessible(true);
        var left = box.newInstance(333, 44, 66, 152, 172, 55f, 162f);
        var right = box.newInstance(333, 90, 112, 139, 159, 101f, 149f);
        var mask = box.newInstance(125, 94, 107, 83, 92, 100f, 87f);
        var staff = Class.forName(host.getName() + "$Staff");
        var create = staff.getDeclaredConstructor(float.class, float.class, float.class);
        create.setAccessible(true);
        var frame = create.newInstance(90f, 162f, GAP);
        var count = staff.getDeclaredField("count");
        count.setAccessible(true);
        count.setInt(frame, 2);
        var filter = host.getDeclaredMethod("thickGrandStaffRailHeads", byte[].class, byte[].class,
                byte[].class, int.class, int.class, List.class, List.class);
        filter.setAccessible(true);
        var removed = (List<?>) filter.invoke(null, labels, ink, source, WIDTH, HEIGHT,
                List.of(left, right, mask), List.of(frame));
        if (!removed.isEmpty()) assertEquals(List.of(mask), removed);
        return removed.size();
    }

    private static void shaft(byte[] ink, int x, int top, int bottom) {
        for (int y = top; y <= bottom; y++) {
            ink[y * WIDTH + x] = 0;
            ink[y * WIDTH + x - 1] = 0;
        }
    }

    private static void head(byte[] ink, int x, int y) {
        for (int dy = -10; dy <= 10; dy++) for (int dx = -11; dx <= 11; dx++) {
            if (dx * dx / 121f + dy * dy / 100f <= 1) ink[(y + dy) * WIDTH + x + dx] = 0;
        }
    }
}
