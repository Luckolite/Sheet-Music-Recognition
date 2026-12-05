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

public class RuledHalfDyadTest {
    private static final int WIDTH = 350, HEIGHT = 670, X = 205, Y = 275, GAP = 31;

    @Test
    public void replacesCrownAndMergedMaskWithTwoStemOwnedHollowHeads() throws Exception {
        assertEquals(List.of((float) Y, (float) (Y + GAP)), recover(true, true, false));
    }

    @Test
    public void demandsTwoOriginalPocketsAndCommonStem() throws Exception {
        assertEquals(List.of(), recover(false, true, false));
        assertEquals(List.of(), recover(true, false, false));
    }

    @Test
    public void restoresBothHollowHeadsWhenTheUpperCrownIsMissingFromTheMask() throws Exception {
        assertEquals(List.of((float) Y, (float) (Y + GAP)), recover(true, true, true));
        assertEquals(List.of(), recover(false, true, true));
        assertEquals(List.of(), recover(true, false, true));
    }

    private static List<Float> recover(boolean pocket, boolean stem, boolean missingCrown) throws Exception {
        byte[] labels = new byte[WIDTH * HEIGHT];
        byte[] analysis = new byte[labels.length], raw = new byte[labels.length];
        draw(analysis, true, true);
        draw(raw, pocket, stem);

        Class<?> staff = Class.forName(OmrScoreInterpreter.class.getName() + "$Staff");
        var staffCtor = staff.getDeclaredConstructor(float.class, float.class, float.class);
        staffCtor.setAccessible(true);
        Object upper = staffCtor.newInstance(Y - 4f * GAP, Y + 2f, (float) GAP);
        Object lower = staffCtor.newInstance(470f, 594f, (float) GAP);
        var count = staff.getDeclaredField("count");
        var index = staff.getDeclaredField("index");
        count.setAccessible(true);
        index.setAccessible(true);
        count.setInt(upper, 2);
        count.setInt(lower, 2);
        index.setInt(lower, 1);

        Class<?> component = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var ctor = component.getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        Object top = missingCrown
                ? ctor.newInstance(380, X - 16, X + 11, Y + 1, Y + 30, X - .3f, Y + 17f)
                : ctor.newInstance(83, X - 10, X + 3, Y - 8, Y, X - 4f, Y - 4f);
        Object bottom = missingCrown
                ? ctor.newInstance(234, X - 13, X + 15, Y + 34, Y + 47, X + .8f, Y + 40f)
                : ctor.newInstance(955, X - 24, X + 17, Y + 3, Y + 49, X - 3f, Y + 30f);
        Object peer = ctor.newInstance(400, 94, 126, 205, 230, 110f, 217f);
        var heads = new ArrayList<>(List.of(top, bottom, peer));
        List<Object> recovered = new ArrayList<>();
        Map<Object, Integer> shafts = new IdentityHashMap<>();
        var method = OmrScoreInterpreter.class.getDeclaredMethod("recoverRuledHalfDyads",
                byte[].class, byte[].class, byte[].class, int.class, int.class,
                List.class, List.class, List.class, List.class, Map.class);
        method.setAccessible(true);
        method.invoke(null, labels, analysis, raw, WIDTH, HEIGHT, List.of(upper, lower),
                List.of(new MeasureRegion(.1f, .92f, .1f, .95f)), heads, recovered, shafts);
        assertEquals(recovered.isEmpty() ? List.of(top, bottom, peer)
                : List.of(peer, recovered.get(0), recovered.get(1)), heads);
        assertEquals(recovered.size(), shafts.size());
        for (Object head : recovered) assertEquals(Integer.valueOf(1), shafts.get(head));
        var centerY = component.getDeclaredMethod("centerY");
        centerY.setAccessible(true);
        List<Float> positions = new ArrayList<>();
        for (Object head : recovered) positions.add((float) centerY.invoke(head));
        return positions;
    }

    private static void draw(byte[] gray, boolean pocket, boolean stem) {
        Arrays.fill(gray, (byte) 248);
        for (int row = Y - 4 * GAP; row <= Y; row += GAP)
            Arrays.fill(gray, row * WIDTH + 45, row * WIDTH + 305, (byte) 155);
        Arrays.fill(gray, (Y + GAP) * WIDTH + X - 26, (Y + GAP) * WIDTH + X + 26, (byte) 155);
        if (stem)
            for (int row = Y - 105; row <= Y + GAP; row++)
                Arrays.fill(gray, row * WIDTH + X + 16, row * WIDTH + X + 19, (byte) 175);
        oval(gray, Y, pocket);
        oval(gray, Y + GAP, true);
    }

    private static void oval(byte[] gray, int yMid, boolean pocket) {
        for (int y = yMid - 14; y <= yMid + 14; y++) {
            for (int x = X - 18; x <= X + 18; x++) {
                double u = .89 * (x - X) - .46 * (y - yMid);
                double v = .46 * (x - X) + .89 * (y - yMid);
                if (u * u / 350 + v * v / 94 <= 1 && (!pocket || u * u / 141 + v * v / 26 >= 1))
                    gray[y * WIDTH + x] = 75;
            }
        }
    }
}
