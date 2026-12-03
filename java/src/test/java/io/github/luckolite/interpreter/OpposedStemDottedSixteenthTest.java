// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class OpposedStemDottedSixteenthTest {
    private static final int W = 1250, H = 460;
    private static final int[] LEFT = {50, 608};
    private static final int TARGET = 10;

    @Test
    public void twoUpperRailsRestoreTheDottedSixteenthEvenWithAnOpposedStem() {
        var score = score();
        byte[] raster = raster();
        var after = ClosedDottedSixteenths.restoreOpposedStemDottedSixteenth(score, raster, raster, W, H);
        assertEquals(.375, ScoreNoteTiming.writtenDurationBeats(after.notes().get(TARGET)), 1.e-8);
        assertEquals(0, after.notes().get(TARGET).stemDirection());
        assertEquals(score.measures(), after.measures());
        for (int i = 0; i < score.notes().size(); i++)
            if (i != TARGET) assertEquals(score.notes().get(i), after.notes().get(i));
    }

    @Test
    public void aMissingOriginalRailOrMissingRepeatedInkKeepsTheDottedQuarter() {
        var score = score();
        byte[] raster = raster();
        for (int left : LEFT) {
            byte[] missing = raster.clone();
            rect(missing, left + 393, 106, left + 425, 116, 255);
            assertSame(score, ClosedDottedSixteenths.restoreOpposedStemDottedSixteenth(
                    score, raster, missing, W, H));
        }
    }

    private static ScorePageInterpretation score() {
        var measures = new ArrayList<MeasureRegion>();
        var notes = new ArrayList<ScoreNoteEvent>();
        for (int i = 0; i < 2; i++) {
            measures.add(new MeasureRegion(LEFT[i] / (float) W, (LEFT[i] + 540) / (float) W,
                    26f / H, 315f / H));
            notes.add(head(i, 20, 160, 0, 0, 1, 1, 1, false));
            notes.add(head(i, 200, 160, 0, 0, 2, 0, 1, true));
            notes.add(head(i, 257, 143, 0, 2, 2, 0, 1, false));
            notes.add(head(i, 370, 198, 0, i == 0 ? -4 : -5, i == 0 ? 2 : 0, 1, 0, false));
            notes.add(head(i, 430, 169, 0, -1, 2, 0, 1, false));
            notes.add(head(i, 40, 286, 1, 0, 0, 0, -1, false));
            notes.add(head(i, 260, 286, 1, 0, 0, 0, -1, false));
        }
        return new ScorePageInterpretation(measures, notes);
    }

    private static ScoreNoteEvent head(int measure, int x, int y, int staff, int step,
            int beams, int dots, int stem, boolean tied) {
        return new ScoreNoteEvent(measure, x / 540f, step, staff, 2, y / (float) H,
                tied, dots, beams, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, beams == 0 ? 1 : 0,
                1, 0, 0, staff == 0 ? 30 : 18, false, 0, false, 0, 0, 1, stem,
                ScoreNoteEvent.Kind.PITCHED, ScoreNoteEvent.VisualSize.FULL);
    }

    private static byte[] raster() {
        byte[] ink = new byte[W * H];
        Arrays.fill(ink, (byte) 255);
        for (int start : LEFT) {
            int x = start + 370;
            rect(ink, x - 8, 194, x + 8, 202, 0);
            rect(ink, x + 9, 109, x + 11, 198, 0);
            rect(ink, x + 69, 109, x + 71, 169, 0);
            rect(ink, x + 9, 108, x + 74, 114, 0);
            rect(ink, x + 9, 122, x + 74, 128, 0);
            rect(ink, x - 10, 199, x - 8, 229, 0);
            for (int dy = -3; dy <= 3; dy++)
                for (int dx = -3; dx <= 3; dx++)
                    if (dx * dx + dy * dy <= 10)
                        ink[(192 + dy) * W + x + 20 + dx] = 0;
        }
        return ink;
    }

    private static void rect(byte[] ink, int left, int top, int right, int bottom, int tone) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(ink, y * W + left, y * W + right + 1, (byte) tone);
    }
}
