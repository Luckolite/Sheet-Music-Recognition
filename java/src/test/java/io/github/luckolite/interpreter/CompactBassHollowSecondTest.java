// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import org.junit.Test;

public class CompactBassHollowSecondTest {
    private static final int WIDTH = 140, HEIGHT = 170;

    @Test
    public void separatesTwoOpenNoteheadsOnOneDownstem() throws Exception {
        assertEquals(2, portions(raster(true, true), raster(true, true)));
    }

    @Test
    public void aMissingSourceShaftOrAFilledCenterKeepsTheOriginalComponent() throws Exception {
        assertEquals(0, portions(raster(true, true), raster(true, false)));
        assertEquals(0, portions(raster(true, false), raster(true, true)));
        assertEquals(0, portions(raster(true, true), raster(false, true)));
    }

    private record Raster(byte[] ink, byte[] labels) {}

    private static Raster raster(boolean open, boolean shaft) {
        byte[] labels = new byte[WIDTH * HEIGHT], ink = new byte[labels.length];
        Arrays.fill(ink, (byte) 244);
        for (int[] c : new int[][] {{50, 74}, {68, 63}})
            for (int y = c[1] - 10; y <= c[1] + 10; y++)
                for (int x = c[0] - 12; x <= c[0] + 12; x++) {
                    double dx = x - c[0], dy = y - c[1];
                    double a = (.866 * dx - .5 * dy) / 11, b = (.5 * dx + .866 * dy) / 7.5;
                    double radius = a * a + b * b;
                    if (radius > 1) continue;
                    labels[y * WIDTH + x] = OmrMeasurePostProcessor.NOTEHEAD;
                    if (radius > .46 || !open && c[0] == 68) ink[y * WIDTH + x] = 36;
                }
        if (shaft)
            for (int y = 71; y <= 139; y++)
                Arrays.fill(ink, y * WIDTH + 59, y * WIDTH + 62, (byte) 42);
        return new Raster(ink, labels);
    }

    private static int portions(Raster prepared, Raster source) throws Exception {
        var owner = new OmrScoreInterpreter.Staff(72f, 148f, 19f);
        owner.index = 1;
        owner.count = 2;
        var members = OmrScoreInterpreter.tremoloMemberCollector(prepared.ink(), prepared.labels(), WIDTH, HEIGHT);
        var find = OmrScoreInterpreter.class.getDeclaredMethod("findComponents", byte[].class, int.class,
                int.class, byte.class, byte[].class, IdentityHashMap.class, ExactComponentMembers.Collector.class);
        find.setAccessible(true);
        var roster = (List<?>) find.invoke(null, prepared.labels(), WIDTH, HEIGHT,
                OmrMeasurePostProcessor.NOTEHEAD, prepared.ink(), null, members);
        assertEquals(1, roster.size());
        Object component = roster.get(0);
        var split = OmrScoreInterpreter.class.getDeclaredMethod("splitCompactBassHollowSecond", byte[].class,
                byte[].class, byte[].class, int.class, int.class, component.getClass(),
                OmrScoreInterpreter.Staff.class, ExactComponentMembers.Collector.class);
        split.setAccessible(true);
        return ((List<?>) split.invoke(null, prepared.labels(), prepared.ink(), source.ink(), WIDTH, HEIGHT,
                component, owner, members)).size();
    }
}
