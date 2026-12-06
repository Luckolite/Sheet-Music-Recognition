// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CompactDownstemBeamBodyAliasTest {
    private static final int WIDTH = 240, HEIGHT = 230;
    private static final float GAP = 20;

    @Test
    public void continuousTwoOwnerBeamRejectsOnlyTheAlias() throws Exception {
        var page = new Page();
        assertTrue(page.alias(page.fragment));
        assertFalse(page.alias(page.left));
        assertFalse(page.alias(page.right));
    }

    @Test
    public void eitherOriginalShaftOrAWholeRailGapVetoesRemoval() throws Exception {
        Page left = new Page();
        left.erase(55, 77, 65, 87);
        assertFalse(left.alias(left.fragment));
        Page right = new Page();
        right.erase(100, 80, 109, 90);
        assertFalse(right.alias(right.fragment));
        Page beam = new Page();
        beam.erase(78, 115, 84, 132);
        assertFalse(beam.alias(beam.fragment));
    }

    private static final class Page {
        final byte[] labels = new byte[WIDTH * HEIGHT];
        final byte[] prepared = new byte[WIDTH * HEIGHT];
        final byte[] source = new byte[WIDTH * HEIGHT];
        final Class<?> component;
        final Object left, right, fragment;

        Page() throws Exception {
            Arrays.fill(prepared, (byte) 255);
            Arrays.fill(source, (byte) 230);
            head(69, 53, 61, 127);
            head(113, 63, 105, 130);
            for (int x = 61; x <= 105; x++) {
                int bottom = Math.round(127 + (x - 61) * 3f / 44);
                for (int y = bottom - 14; y <= bottom; y++)
                    pixel(x, y, x >= 83 && x <= 104 && y >= 116 && y <= 126 ? 2 : 5);
            }
            component = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
            var ctor = component.getDeclaredConstructors()[0];
            ctor.setAccessible(true);
            left = ctor.newInstance(280, 61, 77, 43, 63, 69f, 53f);
            right = ctor.newInstance(280, 105, 121, 53, 73, 113f, 63f);
            fragment = ctor.newInstance(230, 83, 104, 116, 126, 94f, 121f);
        }

        private void head(int cx, int cy, int shaft, int end) {
            for (int y = cy; y <= end; y++)
                for (int x = shaft - 1; x <= shaft + 1; x++) pixel(x, y, 1);
            for (int dy = -10; dy <= 10; dy++)
                for (int dx = -10; dx <= 10; dx++) {
                    float tilt = dy + .40f * dx;
                    if (dx * dx / 91f + tilt * tilt / 80f <= 1) pixel(cx + dx, cy + dy, 2);
                }
        }

        private void pixel(int x, int y, int label) {
            int at = y * WIDTH + x;
            labels[at] = (byte) label;
            prepared[at] = 6;
            source[at] = 91;
        }

        void erase(int left, int top, int right, int bottom) {
            for (int y = top; y <= bottom; y++)
                Arrays.fill(source, y * WIDTH + left, y * WIDTH + right + 1, (byte) 230);
        }

        boolean alias(Object candidate) throws Exception {
            var staff = new OmrScoreInterpreter.Staff(56, 136, GAP);
            staff.count = 2;
            var proof = OmrScoreInterpreter.class.getDeclaredMethod(
                    "compactDownstemBeamBodyAlias", byte[].class, byte[].class, byte[].class,
                    int.class, int.class, component, OmrScoreInterpreter.Staff.class, List.class);
            proof.setAccessible(true);
            return (boolean) proof.invoke(null, labels, prepared, source, WIDTH, HEIGHT, candidate, staff,
                    List.of(left, right, fragment));
        }
    }
}
