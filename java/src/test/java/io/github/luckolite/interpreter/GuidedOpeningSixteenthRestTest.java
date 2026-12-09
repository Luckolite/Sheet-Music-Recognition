// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class GuidedOpeningSixteenthRestTest {
    private static final int WIDTH = 130, HEIGHT = 142, GAP = 17;
    private static final RawBeamedTwoBulbRests.Glyph PREPARED = new RawBeamedTwoBulbRests.Glyph(
            63, 52, 81, 93, new RawBeamedTwoBulbRests.Core(72, 58), new RawBeamedTwoBulbRests.Core(69, 75));

    @Test public void originalLobesAndTailSupportPreparedPlacement() {
        assertTrue(proves(draw()));
    }

    @Test public void oneMissingOriginalLobeCannotInheritThePreparedRest() {
        var upper = draw();
        var lower = draw();
        clear(upper, 54, 62);
        clear(lower, 71, 79);
        assertFalse(proves(upper));
        assertFalse(proves(lower));
    }

    @Test public void missingTailOrBroadDarkRailCannotSupplyTheRest() {
        var missing = draw();
        clear(missing, 83, 94);
        var rail = draw();
        for (int y = 55; y <= 61; y++)
            Arrays.fill(rail, y * WIDTH + 51, y * WIDTH + 96, (byte) 75);
        assertFalse(proves(missing));
        assertFalse(proves(rail));
    }

    private static boolean proves(byte[] ink) {
        return RawBeamedTwoBulbRests.confirmsOpeningRest(ink, WIDTH, HEIGHT, PREPARED, GAP);
    }

    private static byte[] draw() {
        var ink = new byte[WIDTH * HEIGHT];
        Arrays.fill(ink, (byte) 243);
        for (var lobe : new RawBeamedTwoBulbRests.Core[]{PREPARED.upper(), PREPARED.lower()}) {
            int cx = (int) lobe.x(), cy = (int) lobe.y();
            for (int dy = -4; dy <= 4; dy++)
                for (int dx = -4; dx <= 4; dx++)
                    if (dx * dx + dy * dy <= 16) ink[(cy + dy) * WIDTH + cx + dx] = (byte) 125;
        }
        for (int y = 79; y <= 94; y++) {
            int x = 76 - (y - 79)/4;
            Arrays.fill(ink, y * WIDTH + x - 1, y * WIDTH + x + 2, (byte) 105);
        }
        return ink;
    }

    private static void clear(byte[] ink, int top, int bottom) {
        for (int y = top; y <= bottom; y++) Arrays.fill(ink, y * WIDTH + 60, y * WIDTH + 84, (byte) 243);
    }
}
