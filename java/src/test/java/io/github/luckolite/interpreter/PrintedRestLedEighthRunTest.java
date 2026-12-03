// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class PrintedRestLedEighthRunTest {
    private static final int WIDTH = 560, HEIGHT = 530;
    private static final int[] ATTACKS = {180, 228, 273, 321, 369};

    @Test
    public void completePrintedUpperLaneStartsAfterTheEighthRest() {
        var score = score(true);
        byte[] ink = raster();
        assertArrayEquals(new float[]{4, 3, 4}, spans(score, ink, ink), 0);
        try (var ignored = ScoreNoteTiming.beginTimingSession(score)) {
            for (int i = 0; i < score.notes().size(); i++) {
                var note = score.notes().get(i);
                double attack = i < 10 ? (i / 2 + 1) * .5 : i < 12 ? 0 : 1;
                assertEquals(attack, ScoreNoteTiming.beatInMeasure(note, score.notes(), 3), 1.e-8);
            }
        }
    }

    @Test
    public void incompleteInkMissingWrittenRestOrMissingDividerLeavesTheFourBeatSpan() {
        byte[] ink = raster();
        byte[] broken = ink.clone();
        rect(broken, 234, 209, 255, 222, 255);
        assertArrayEquals(new float[]{4, 4, 4}, spans(score(true), broken, ink), 0);
        assertArrayEquals(new float[]{4, 4, 4}, spans(score(false), ink, ink), 0);
        byte[] doubleRail = ink.clone();
        rect(doubleRail, 169, 194, 219, 204, 0);
        assertArrayEquals(new float[]{4, 4, 4}, spans(score(true), doubleRail, doubleRail), 0);
        var explicitFour = score(true).withMeterChanges(List.of(new ScoreMeterChange(0, 4, 4)));
        assertArrayEquals(new float[]{4, 4, 4}, spans(explicitFour, ink, ink), 0);
        byte[] noDivider = ink.clone();
        rect(noDivider, 394, 54, 396, 401, 255);
        assertArrayEquals(new float[]{4, 4, 4}, spans(score(true), noDivider, noDivider), 0);
    }

    @Test
    public void displacedFilledAndHollowUnisonShareTheBeatWithoutSharingDuration() {
        var base = score(true);
        var notes = new ArrayList<>(base.notes());
        var unison = head(250, 324, 9, 1, 0, 1, 1, 0);
        var closing = head(321, 284, 13, 1, 0, 1, 1, 0);
        notes.add(unison);
        notes.add(closing);
        var page = new ScorePageInterpretation(base.measures(), notes).withRests(base.rests());
        try (var ignored = ScoreNoteTiming.beginTimingSession(page)) {
            assertEquals(1, ScoreNoteTiming.beatInMeasure(unison, page.notes(), 3), 1.e-8);
            assertEquals(2, ScoreNoteTiming.beatInMeasure(closing, page.notes(), 3), 1.e-8);
            assertEquals(1, ScoreNoteTiming.resolvedWrittenDurationBeats(unison, page.notes(), 3), 1.e-8);
            assertEquals(2, ScoreNoteTiming.resolvedWrittenDurationBeats(notes.get(13), page.notes(), 3), 1.e-8);
        }
    }

    private static float[] spans(ScorePageInterpretation score, byte[] gray, byte[] raw) {
        float[] beats = {4, 4, 4};
        WrittenThreeBeatSpans.apply(score, gray, raw, WIDTH, HEIGHT, beats);
        return beats;
    }

    private static ScorePageInterpretation score(boolean rest) {
        var notes = new ArrayList<ScoreNoteEvent>();
        for (int x : ATTACKS) {
            notes.add(head(x, 118, 12, 0, 1, -1, 0, x == ATTACKS[0] ? .5f : 0));
            notes.add(head(x, 165, 7, 0, 1, -1, 0, x == ATTACKS[0] ? .5f : 0));
        }
        notes.add(head(133, 355, 4, 1, 0, 1, 1, 0));
        notes.add(head(133, 422, -3, 1, 0, 1, 1, 0));
        notes.add(head(216, 333, 8, 1, 0, 0, 2, 0));
        notes.add(head(232, 324, 9, 1, 0, -1, 2, 0));
        return new ScorePageInterpretation(List.of(region(10, 90), region(100, 390), region(400, 545)), notes)
                .withRests(rest ? List.of(new ScoreRestEvent(1, pos(133), .36f, .04f, 0, 2, .5f)) : List.of());
    }

    private static MeasureRegion region(int left, int right) {
        return new MeasureRegion(left / (float) WIDTH, right / (float) WIDTH,
                55f / HEIGHT, 397f / HEIGHT);
    }

    private static ScoreNoteEvent head(int x, int y, int step, int staff, int beams, int stem,
            float duration, float leading) {
        return new ScoreNoteEvent(1, pos(x), step, staff, 2, y / (float) HEIGHT,
                false, 0, beams, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, duration, 1, 0, 0,
                staff == 0 ? 30 : 18, false, leading, false, 0, 0, 1, stem,
                ScoreNoteEvent.Kind.PITCHED, ScoreNoteEvent.VisualSize.FULL);
    }

    private static float pos(int x) {
        return (x - 100) / 290f;
    }

    private static byte[] raster() {
        byte[] ink = new byte[WIDTH * HEIGHT];
        Arrays.fill(ink, (byte) 255);
        for (int x : ATTACKS) {
            rect(ink, x - 9, 113, x + 10, 123, 0);
            rect(ink, x - 9, 159, x + 10, 171, 0);
            rect(ink, x - 11, 118, x - 9, 219, 0);
        }
        rect(ink, ATTACKS[0] - 11, 210, ATTACKS[4] - 9, 220, 0);
        rect(ink, 94, 55, 96, 397, 0);
        rect(ink, 394, 55, 396, 397, 0);
        hollow(ink, 216, 333);
        hollow(ink, 232, 324);
        return ink;
    }

    private static void hollow(byte[] ink, int x, int y) {
        for (int dy = -7; dy <= 7; dy++)
            for (int dx = -10; dx <= 10; dx++) {
                double ellipse = dx * dx / 100.0 + dy * dy / 49.0;
                if (ellipse >= .35 && ellipse <= 1) ink[(y + dy) * WIDTH + x + dx] = 0;
            }
    }

    private static void rect(byte[] pixels, int left, int top, int right, int bottom, int tone) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(pixels, y * WIDTH + left, y * WIDTH + right + 1, (byte) tone);
    }
}
