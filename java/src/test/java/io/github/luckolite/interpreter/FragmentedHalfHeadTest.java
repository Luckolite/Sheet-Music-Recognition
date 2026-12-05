// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;

public class FragmentedHalfHeadTest {
    private static final int WIDTH = 320, HEIGHT = 365, X = 190, Y = 316;

    @Test
    public void originalPocketAndPaleStemOwnTheTwoMaskRims() throws Exception {
        assertEquals(1, recovered(true, true, false));
        assertEquals(0, recovered(false, true, false));
        assertEquals(0, recovered(true, false, false));
    }

    @Test
    public void recentersUnevenSpaceRimsOnTheirOriginalOpenHead() throws Exception {
        assertEquals(1, recovered(true, true, true));
        assertEquals(0, recovered(false, true, true));
        assertEquals(0, recovered(true, false, true));
    }

    private static int recovered(boolean pocket, boolean stem, boolean offset) throws Exception {
        int gap = offset ? 31 : 24, bottom = offset ? Y - 12 : Y;
        byte[] labels = new byte[WIDTH * HEIGHT];
        byte[] original = draw(pocket, stem, gap, bottom, offset);
        byte[] prepared = offset ? draw(true, true, gap, bottom, true) : original;

        Class<?> staff = Class.forName(OmrScoreInterpreter.class.getName() + "$Staff");
        var staffCtor = staff.getDeclaredConstructor(float.class, float.class, float.class);
        staffCtor.setAccessible(true);
        var index = staff.getDeclaredField("index");
        var count = staff.getDeclaredField("count");
        index.setAccessible(true);
        count.setAccessible(true);
        Object upper = staffCtor.newInstance(48f, 144f, 24f);
        Object lower = staffCtor.newInstance((float) (bottom - 4 * gap), (float) bottom, (float) gap);
        index.setInt(lower, 1);
        count.setInt(upper, 2);
        count.setInt(lower, 2);

        Class<?> component = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var comp = component.getDeclaredConstructors()[0];
        comp.setAccessible(true);
        var parts = new ArrayList<>(offset ? List.of(
                comp.newInstance(29, X - 14, X - 6, Y - 3, Y + 1, X - 10f, Y - 1f),
                comp.newInstance(343, X - 8, X + 21, Y - 8, Y + 16, X + 6f, Y + 5f)) : List.of(
                comp.newInstance(130, 175, 194, 305, 315, 185f, 310f),
                comp.newInstance(140, 181, 203, 316, 327, 191f, 322f)));
        List<Object> recovered = new ArrayList<>();
        Map<Object, Integer> shafts = new IdentityHashMap<>();
        var method = OmrScoreInterpreter.class.getDeclaredMethod("recoverHalfHeadFragments",
                byte[].class, byte[].class, byte[].class, int.class, int.class,
                List.class, List.class, List.class, List.class, Map.class);
        method.setAccessible(true);
        method.invoke(null, labels, prepared, original, WIDTH, HEIGHT, List.of(upper, lower),
                List.of(new MeasureRegion(.12f, .88f, .10f, .90f)), parts, recovered, shafts);
        assertEquals(recovered.isEmpty() ? 2 : 1, parts.size());
        assertEquals(recovered.size(), shafts.size());
        if (offset && !recovered.isEmpty()) {
            var centerY = component.getDeclaredMethod("centerY");
            centerY.setAccessible(true);
            assertEquals((float) Y, (float) centerY.invoke(recovered.get(0)), 0f);
        }
        return recovered.size();
    }

    private static byte[] draw(boolean pocket, boolean stem, int gap, int bottom, boolean offset) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 250);
        for (int y = Y - 14; y <= Y + 14; y++) {
            for (int x = X - 18; x <= X + 18; x++) {
                double u = .89 * (x - X) - .46 * (y - Y);
                double v = .46 * (x - X) + .89 * (y - Y);
                if (u * u / (offset ? 350 : 225) + v * v / (offset ? 94 : 81) <= 1
                        && (!pocket || u * u / (offset ? 141 : 100) + v * v / (offset ? 26 : 20) >= 1))
                    gray[y * WIDTH + x] = 75;
            }
        }
        for (int y = bottom - 4 * gap; y <= bottom; y += gap)
            Arrays.fill(gray, y * WIDTH + 42, y * WIDTH + 278, (byte) 130);
        if (stem) for (int y = Y - (offset ? 108 : 73); y <= Y; y++)
            Arrays.fill(gray, y * WIDTH + X + (offset ? 16 : 12),
                    y * WIDTH + X + (offset ? 19 : 15), (byte) 180);
        return gray;
    }
}
