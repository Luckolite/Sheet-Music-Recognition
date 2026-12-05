// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class RepeatedArpeggioQuarterChordTest {
    private static final int WIDTH = 630;
    private static final int HEIGHT = 450;
    private static final int LOWER_HEAD = 3;
    private static final int FIRST_X = 135;
    private static final int REPEAT_X = 377;

    @Test
    public void fadedLowestShaftBorrowsThePrintedQuarter() {
        var score = score(2);
        var gray = ink(true, true, false, true);
        var fixed = ScoreArpeggioDetector.restoreRepeatedQuarterChord(score, gray, gray.clone(), WIDTH, HEIGHT);
        var lowerHead = fixed.notes().get(LOWER_HEAD);
        assertEquals(0, lowerHead.beamCount());
        assertEquals(1, lowerHead.stemDirection());
        assertEquals(1, lowerHead.unbeamedDurationBeats(), 0);
        assertEquals(1, lowerHead.writtenAccidental());
        for (int i = 0; i < fixed.notes().size(); i++) {
            if (i != LOWER_HEAD) assertSame(score.notes().get(i), fixed.notes().get(i));
        }
        for (int i = 0; i < 7; i++) {
            assertEquals(i < 4 ? 0 : 1,
                    ScoreNoteTiming.beatInMeasure(fixed.notes().get(i), fixed.notes(), 2), .001);
        }
        assertEquals(score.measures(), fixed.measures());
    }

    @Test
    public void rawWaveAndRepeatedShaftBothOwnTheCorrection() {
        var score = score(2);
        var gray = ink(true, true, false, true);
        assertUnchanged(score, gray, ink(false, true, false, true));
        assertUnchanged(score, gray, ink(true, false, false, true));
        assertUnchanged(score, gray, ink(true, true, false, false));
    }

    @Test
    public void preservesSeparateEighthAndOtherMeters() {
        var gray = ink(true, true, false, true);
        assertUnchanged(score(2), gray, ink(true, true, true, true));
        assertUnchanged(score(3), gray, gray.clone());
    }

    private static void assertUnchanged(ScorePageInterpretation score, byte[] gray, byte[] source) {
        assertSame(score, ScoreArpeggioDetector.restoreRepeatedQuarterChord(score, gray, source, WIDTH, HEIGHT));
    }

    private static ScorePageInterpretation score(int numerator) {
        var notes = new ArrayList<ScoreNoteEvent>();
        int[] steps = {5, 3, 1, -2, 5, 3, 1};
        for (int bar = 0; bar < 2; bar++) {
            for (int i = 0; i < steps.length; i++) {
                int step = steps[i];
                boolean loose = bar == 0 && i == LOWER_HEAD;
                notes.add(new ScoreNoteEvent(bar, i < 4 ? 35f / 230 : 150f / 230, step, 0, 2,
                        (160 - 10f * step) / HEIGHT, false, 0, loose ? 1 : 0, i == 3 ? 1 : 0,
                        loose ? 0 : 1, 1, 0, 0, 30, false, 0, false, 0, 0, 1, loose ? 0 : 1));
            }
        }
        notes.add(new ScoreNoteEvent(0, .18f, 4, 1, 2, .72f, false, 0, 1, 0,
                0, 1, 0, 0, 18, false, 0, false, 0, 0, 1, -1));
        return new ScorePageInterpretation(List.of(
                new MeasureRegion(100f / WIDTH, 330f / WIDTH, .12f, .92f),
                new MeasureRegion(342f / WIDTH, 572f / WIDTH, .12f, .92f)), notes)
                .withMeterChanges(List.of(new ScoreMeterChange(0, numerator, 4)));
    }

    private static byte[] ink(boolean wave, boolean modelStem, boolean independentStem, boolean filledHead) {
        var gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 250);
        line(gray, FIRST_X + 10, 54, 150);
        if (modelStem) line(gray, REPEAT_X + 10, 54, 180);
        if (independentStem) line(gray, FIRST_X - 10, 185, 239);
        if (wave) for (int y = 105; y <= 183; y++) {
            int x = FIRST_X - 24 + Math.abs((y - 105) % 8 - 4) - 2;
            for (int dx = -1; dx <= 1; dx++) gray[y * WIDTH + x + dx] = 50;
        }
        if (filledHead) for (int y = -8; y <= 8; y++) {
            for (int x = -12; x <= 12; x++) {
                if (x * x / 144f + y * y / 64f <= 1)
                    gray[(180 + y) * WIDTH + FIRST_X + x] = 60;
            }
        }
        return gray;
    }

    private static void line(byte[] gray, int x, int top, int bottom) {
        for (int y = top; y <= bottom; y++) {
            gray[y * WIDTH + x] = 80;
        }
    }
}
