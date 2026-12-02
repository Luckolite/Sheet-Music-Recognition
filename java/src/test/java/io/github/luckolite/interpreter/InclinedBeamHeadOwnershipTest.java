// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class InclinedBeamHeadOwnershipTest {
    private static final int WIDTH = 180, HEIGHT = 210;
    private static final float GAP = 18.25f;

    private boolean isBeamAlias(boolean independentStem) throws Exception {
        byte[] gray = new byte[WIDTH * HEIGHT], labels = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        for (int x = 46; x <= 102; x++) {
            int y = Math.round(91 - (x - 46) * 17f / 56);
            for (int d = 0; d < 15; d++) {
                gray[(y + d) * WIDTH + x] = 0;
                if (x >= 63 && x <= 74 && y + d >= 83 && y + d <= 101)
                    labels[(y + d) * WIDTH + x] = OmrMeasurePostProcessor.NOTEHEAD;
            }
        }
        for (int y = 91; y <= 145; y++) {
            gray[y * WIDTH + 46] = 0;
            gray[y * WIDTH + 45] = 0;
        }
        for (int y = 74; y <= 127; y++) {
            gray[y * WIDTH + 102] = 0;
            gray[y * WIDTH + 101] = 0;
        }
        if (independentStem)
            for (int y = 38; y <= 94; y++) {
                gray[y * WIDTH + 74] = 0;
                gray[y * WIDTH + 73] = 0;
            }

        var host = OmrScoreInterpreter.class;
        var component = Class.forName(host.getName() + "$Component");
        var ctor = component.getDeclaredConstructor(int.class, int.class, int.class, int.class,
                int.class, float.class, float.class);
        ctor.setAccessible(true);
        var left = ctor.newInstance(355, 23, 47, 133, 154, 35f, 145f);
        var right = ctor.newInstance(355, 79, 103, 116, 137, 91f, 127f);
        var suspect = ctor.newInstance(145, 63, 74, 83, 101, 69f, 92f);
        var staff = Class.forName(host.getName() + "$Staff");
        var createStaff = staff.getDeclaredConstructor(float.class, float.class, float.class);
        createStaff.setAccessible(true);
        var region = createStaff.newInstance(84f, 157f, GAP);
        var count = staff.getDeclaredField("count");
        count.setAccessible(true);
        count.setInt(region, 2);
        var owns = host.getDeclaredMethod("inclinedBeamHeadAlias", byte[].class, byte[].class,
                byte[].class, int.class, int.class, component, staff, List.class);
        owns.setAccessible(true);
        return (boolean) owns.invoke(null, labels, gray, gray.clone(), WIDTH, HEIGHT, suspect,
                region, List.of(left, suspect, right));
    }

    @Test
    public void thePrintedBeamOwnsItsLabeledPatch() throws Exception {
        assertTrue(isBeamAlias(false));
    }

    @Test
    public void aSeparateStemPreservesTheNote() throws Exception {
        assertFalse(isBeamAlias(true));
    }
}
