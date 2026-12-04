// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class AdjacentFootlessVoltaTest {
    private static final int WIDTH = 560, HEIGHT = 270, ROOF = 88;
    private static final int FIRST = 180, CLOSE = 308, SECOND = 320, END = 506;
    private static final List<MeasureRegion> BARS = List.of(
            new MeasureRegion(40f / WIDTH, 176f / WIDTH, .48f, .83f),
            new MeasureRegion(184f / WIDTH, 305f / WIDTH, .48f, .83f),
            new MeasureRegion(324f / WIDTH, 503f / WIDTH, .48f, .83f));
    private static final List<PlayingTechniqueDetector.Staff> STAFF = List.of(
            new PlayingTechniqueDetector.Staff(143, 207, 16, 0, 1));

    @Test
    public void solidOneWithPrintedPeriodRequiresTheBoundSecondSelector() {
        var marks = decode(true, true, true, 0);
        assertEquals(List.of(List.of(1), List.of(2)), marks.stream().map(
                PrintedEndingBrackets.Mark::passes).toList());
        assertEquals(List.of(1, 2), marks.stream().map(PrintedEndingBrackets.Mark::start).toList());
        assertEquals(List.of(2, 3), marks.stream().map(PrintedEndingBrackets.Mark::end).toList());
        assertFalse(marks.get(0).openRight());
    }

    @Test
    public void unpairedUnclosedMisalignedAndPeriodlessStrokesStayUnclaimed() {
        for (var marks : List.of(decode(true, true, false, 0), decode(false, true, true, 0),
                decode(true, false, true, 0), decode(true, true, true, 8)))
            assertFalse(marks.stream().anyMatch(m -> m.passes().contains(1)));
    }

    private static List<PrintedEndingBrackets.Mark> decode(
            boolean close, boolean period, boolean second, int offset) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        rect(gray, FIRST, ROOF, CLOSE - FIRST + 2, 2);
        rect(gray, FIRST, ROOF, 2, 31);
        if (close) rect(gray, CLOSE, ROOF, 2, 31);
        rect(gray, FIRST + 19, ROOF + 15, 4, 21);
        if (period) rect(gray, FIRST + 30, ROOF + 32, 4, 4);
        List<PlayingTechniqueDetector.Word> words = List.of();
        if (second) {
            rect(gray, SECOND, ROOF + offset, END - SECOND + 1, 2);
            rect(gray, SECOND, ROOF + offset, 2, 31);
            words = List.of(new PlayingTechniqueDetector.Word("2.", (SECOND + 12f) / WIDTH,
                    (ROOF + offset + 12f) / HEIGHT, (SECOND + 29f) / WIDTH,
                    (ROOF + offset + 29f) / HEIGHT));
        }
        return PrintedEndingBrackets.detect(gray, WIDTH, HEIGHT, STAFF, BARS, words);
    }

    private static void rect(byte[] gray, int x, int y, int w, int h) {
        for (int row = y; row < y + h; row++)
            Arrays.fill(gray, row * WIDTH + x, row * WIDTH + x + w, (byte) 0);
    }
}
