// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class JoinedOpeningRepeatDotTest {
    private static final int WIDTH = 480, HEIGHT = 210, TOP = 70, GAP = 14;
    private static final List<PlayingTechniqueDetector.Staff> STAFF =
            List.of(new PlayingTechniqueDetector.Staff(TOP, TOP + 4 * GAP, GAP, 0, 1));

    @Test
    public void matchedJoinedDotOpensAfterTheNarrowOpeningMeasure() {
        var repeats = detect(true, true, true);
        assertEquals(1, repeats.size());
        assertEquals(1, repeats.get(0).boundary());
        assertTrue(!repeats.get(0).outgoing());
    }

    @Test
    public void aSingleDotOrMissingRailOrFullWidthPrecedingBarIsInsufficient() {
        assertTrue(detect(false, true, true).isEmpty());
        assertTrue(detect(true, false, true).isEmpty());
        assertTrue(detect(true, true, false).isEmpty());
    }

    private static List<PrintedRepeatGlyphs.Mark> detect(boolean crown, boolean thinRail, boolean narrow) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        for (int y = TOP; y <= TOP + 4 * GAP; y += GAP) ink(gray, 37, y, 395, 1);
        ink(gray, 138, TOP, 7, 4 * GAP + 1);
        if (thinRail) ink(gray, 149, TOP, 3, 4 * GAP + 1);
        ink(gray, 157, 103, 5, 4);
        if (crown) ink(gray, 157, 89, 5, 4);
        ink(gray, 160, 92, 3, 3);
        ink(gray, 161, 94, 21, 2);
        return PrintedRepeatGlyphs.detect(gray, WIDTH, HEIGHT, STAFF, List.of(
                new MeasureRegion((narrow ? 100f : 40f) / WIDTH, 136f / WIDTH, .28f, .67f),
                new MeasureRegion(150f / WIDTH, 330f / WIDTH, .28f, .67f)));
    }

    private static void ink(byte[] gray, int x, int y, int w, int h) {
        for (int row = y; row < y + h; row++)
            Arrays.fill(gray, row * WIDTH + x, row * WIDTH + x + w, (byte) 0);
    }
}
