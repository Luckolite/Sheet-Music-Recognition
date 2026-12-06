// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class ParallelTerminalQuarterRestTest {
    private static final int WIDTH = 440, HEIGHT = 370;

    @Test
    public void matchingQuarterSilhouettesGiveEachStaffItsOwnRest() throws Exception {
        var rests = recover(-1);
        assertEquals(2, rests.size());
        assertEquals(0, rests.get(0).staffIndex());
        assertEquals(1, rests.get(1).staffIndex());
        assertEquals(1.0, rests.get(0).durationBeats(), 0);
        assertEquals(1.0, rests.get(1).durationBeats(), 0);
    }

    @Test
    public void eitherUncorroboratedRestDefeatsThePair() throws Exception {
        assertEquals(List.of(), recover(0));
        assertEquals(List.of(), recover(1));
    }

    private static List<ScoreRestEvent> recover(int cutStaff) throws Exception {
        byte[] prepared = new byte[WIDTH * HEIGHT], labels = prepared.clone();
        Arrays.fill(prepared, (byte) 236);
        draw(labels, prepared, 291, 45);
        draw(labels, prepared, 292, 211);
        byte[] original = prepared.clone();
        if (cutStaff >= 0) {
            int first = cutStaff == 0 ? 59 : 225;
            Arrays.fill(original, first * WIDTH, (first + 10) * WIDTH, (byte) 236);
        }
        var bars = List.of(new MeasureRegion(50f / WIDTH, 350f / WIDTH, .08f, .83f));
        var staffs = List.of(new SixteenthRestDetector.Staff(40, 112, 18, 0, 2),
                new SixteenthRestDetector.Staff(206, 278, 18, 1, 2));
        var notes = List.of(new ScoreNoteEvent(0, .48f, 3, 0, 2, .24f, false, 0, 0,
                ScoreNoteEvent.ACCIDENTAL_FROM_KEY, ScoreNoteEvent.DURATION_QUARTER));
        var method = OmrScoreInterpreter.class.getDeclaredMethod("recoverParallelTerminalQuarterRests",
                List.class, List.class, List.class, List.class, byte[].class, byte[].class,
                byte[].class, int.class, int.class);
        method.setAccessible(true);
        @SuppressWarnings("unchecked") var result = (List<ScoreRestEvent>) method.invoke(null,
                List.of(), notes, bars, staffs, labels, prepared, original, WIDTH, HEIGHT);
        return result;
    }

    private static void draw(byte[] labels, byte[] ink, int x, int y) {
        int[] widths = {4, 8, 13, 14, 10, 5, 13, 14, 8, 4};
        int[] shifts = {2, 4, 3, 2, 1, 3, 1, -1, -2, -1};
        for (int row = 0; row < 54; row++) {
            int band = row * widths.length / 54;
            int left = x + shifts[band] - widths[band] / 2;
            for (int column = left; column < left + widths[band]; column++) {
                int at = (y + row) * WIDTH + column;
                labels[at] = OmrMeasurePostProcessor.STEM_OR_REST;
                ink[at] = 66;
            }
        }
    }
}
