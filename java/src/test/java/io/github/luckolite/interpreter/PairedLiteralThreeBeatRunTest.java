// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertArrayEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class PairedLiteralThreeBeatRunTest {
    private static final int WIDTH = 2070;
    private static final int HEIGHT = 355;
    private static final int UPPER = 55;
    private static final int LOWER = 185;
    private static final int GAP = 14;

    @Test
    public void complementaryLiteralRestsProveOnlyTheClosedRun() {
        assertArrayEquals(new float[] {4, 3, 3, 3, 4}, spans(false), 0);
    }

    @Test
    public void independentClocksMustShareTheSamePrintedAttacks() {
        assertArrayEquals(new float[] {4, 4, 4, 4, 4}, spans(true), 0);
    }

    private static float[] spans(boolean conflictingAnchor) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        for (int top : new int[] {UPPER, LOWER})
            for (int line = 0; line < 5; line++)
                fill(gray, 30, 2030, top + line * GAP, top + line * GAP);
        var regions = new ArrayList<MeasureRegion>();
        var notes = new ArrayList<ScoreNoteEvent>();
        var rests = new ArrayList<ScoreRestEvent>();
        for (int bar = 0; bar < 5; bar++) {
            int left = 30 + 400 * bar;
            fill(gray, left - 1, left + 1, UPPER, LOWER + 4 * GAP);
            regions.add(new MeasureRegion((left + 4f) / WIDTH, (left + 396f) / WIDTH,
                    44f / HEIGHT, 290f / HEIGHT));
            float upperY = (UPPER + 2f * GAP) / HEIGHT;
            float lowerY = (LOWER + 2f * GAP) / HEIGHT;
            rest(rests, bar, 0, .10f, upperY, 1);
            rest(rests, bar, 0, .40f, upperY, .5);
            for (float position : new float[] {.55f, .70f, .85f}) note(notes, bar, 0, position, upperY);
            for (float position : new float[] {.10f, .25f, .40f, .70f})
                note(notes, bar, 1, position, lowerY);
            rest(rests, bar, 1, conflictingAnchor && bar == 2 ? .61f : .55f, lowerY, .5);
            rest(rests, bar, 1, .85f, lowerY, .5);
            // Genuine fourth-beat rests keep these bars outside the recovered run.
            if (bar == 0 || bar == 4) {
                rest(rests, bar, 0, .93f, upperY, 1);
                rest(rests, bar, 1, .93f, lowerY, 1);
            }
        }
        fill(gray, 2029, 2031, UPPER, LOWER + 4 * GAP);
        var score = new ScorePageInterpretation(regions, notes, 0, List.of(), List.of(), List.of(), rests);
        float[] spans = {4, 4, 4, 4, 4};
        WrittenThreeBeatSpans.apply(score, gray, gray, WIDTH, HEIGHT, spans);
        return spans;
    }

    private static void note(List<ScoreNoteEvent> notes, int bar, int staff, float x, float y) {
        notes.add(new ScoreNoteEvent(bar, x, 4, staff, 2, y, false, 0, 1,
                ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0).withStemDirection(1));
    }

    private static void rest(List<ScoreRestEvent> rests, int bar, int staff, float x, float y, double duration) {
        rests.add(new ScoreRestEvent(bar, x, y, .02f, staff, 2, duration));
    }

    private static void fill(byte[] image, int left, int right, int top, int bottom) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(image, y * WIDTH + left, y * WIDTH + right + 1, (byte) 0);
    }
}
