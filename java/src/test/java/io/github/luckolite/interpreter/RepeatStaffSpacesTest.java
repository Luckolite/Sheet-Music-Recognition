// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class RepeatStaffSpacesTest {
    private static final int WIDTH = 240, HEIGHT = 150;

    @Test
    public void rejectsAStemAndStackedHeadsThatDoNotSpanTheStaff() {
        assertEquals(List.of(), marks(false));
    }

    @Test
    public void retainsTheSameDotPairBesideFullHeightRepeatBars() {
        var marks = marks(true);
        assertEquals(1, marks.size());
        assertEquals(false, marks.get(0).outgoing());
    }

    private static List<PrintedRepeatGlyphs.Mark> marks(boolean actualBars) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        for (int y = 40; y <= 104; y += 16) ink(gray, 13, y, 228, y);
        ink(gray, 102, actualBars ? 40 : 48, 107, actualBars ? 104 : 101);
        ink(gray, 113, actualBars ? 40 : 34, 114, actualBars ? 104 : 94);
        for (int y : new int[] {64, 80}) ink(gray, 124, y - 2, 128, y + 2);
        return PrintedRepeatGlyphs.detect(gray, WIDTH, HEIGHT,
                List.of(new PlayingTechniqueDetector.Staff(40, 104, 16, 0, 1)),
                List.of(new MeasureRegion(18f / WIDTH, 104f / WIDTH, .2f, .8f),
                        new MeasureRegion(117f / WIDTH, 226f / WIDTH, .2f, .8f)));
    }

    private static void ink(byte[] gray, int left, int top, int right, int bottom) {
        for (int y = top; y <= bottom; y++) Arrays.fill(gray, y * WIDTH + left, y * WIDTH + right + 1, (byte) 0);
    }
}
