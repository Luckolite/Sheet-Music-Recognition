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
        assertEquals(1, recovered(true, true));
        assertEquals(0, recovered(false, true));
        assertEquals(0, recovered(true, false));
    }

    private static int recovered(boolean pocket, boolean stem) throws Exception {
        byte[] labels = new byte[WIDTH * HEIGHT], original = new byte[labels.length];
        Arrays.fill(original, (byte) 250);
        for (int y = Y - 12; y <= Y + 12; y++) for (int x = X - 17; x <= X + 17; x++) {
            double u = .89 * (x - X) - .46 * (y - Y);
            double v = .46 * (x - X) + .89 * (y - Y);
            if (u * u / 225 + v * v / 81 <= 1 && (!pocket || u * u / 100 + v * v / 20 >= 1))
                original[y * WIDTH + x] = 75;
        }
        for (int y = 220; y <= 316; y += 24)
            Arrays.fill(original, y * WIDTH + 42, y * WIDTH + 278, (byte) 130);
        if (stem) for (int y = 243; y <= Y; y++)
            Arrays.fill(original, y * WIDTH + 202, y * WIDTH + 205, (byte) 180);

        Class<?> staff = Class.forName(OmrScoreInterpreter.class.getName() + "$Staff");
        var staffCtor = staff.getDeclaredConstructor(float.class, float.class, float.class);
        staffCtor.setAccessible(true);
        var index = staff.getDeclaredField("index");
        var count = staff.getDeclaredField("count");
        index.setAccessible(true);
        count.setAccessible(true);
        Object upper = staffCtor.newInstance(48f, 144f, 24f);
        Object lower = staffCtor.newInstance(220f, 316f, 24f);
        index.setInt(lower, 1);
        count.setInt(upper, 2);
        count.setInt(lower, 2);

        Class<?> component = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var comp = component.getDeclaredConstructors()[0];
        comp.setAccessible(true);
        var parts = new ArrayList<>(List.of(
                comp.newInstance(130, 175, 194, 305, 315, 185f, 310f),
                comp.newInstance(140, 181, 203, 316, 327, 191f, 322f)));
        List<Object> recovered = new ArrayList<>();
        Map<Object, Integer> shafts = new IdentityHashMap<>();
        var method = OmrScoreInterpreter.class.getDeclaredMethod("recoverHalfHeadFragments",
                byte[].class, byte[].class, byte[].class, int.class, int.class,
                List.class, List.class, List.class, List.class, Map.class);
        method.setAccessible(true);
        method.invoke(null, labels, original, original, WIDTH, HEIGHT, List.of(upper, lower),
                List.of(new MeasureRegion(.12f, .88f, .10f, .90f)), parts, recovered, shafts);
        assertEquals(recovered.isEmpty() ? 2 : 1, parts.size());
        assertEquals(recovered.size(), shafts.size());
        return recovered.size();
    }
}
