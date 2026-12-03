// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertArrayEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class WrittenAlternatingRestSpansTest {
    private static final int WIDTH = 1660, HEIGHT = 355;
    private static final float GAP = 14.25f;
    private static final int UPPER = 55, LOWER = 185, LOWER_BOTTOM = 242;

    @Test
    public void theSameVisibleRestPhraseClosesWithQuarterOrEighthDyads() {
        assertArrayEquals(new float[] {3, 3, 3, 3}, spans(false, true), 0);
        assertArrayEquals(new float[] {2, 2, 2, 2}, spans(true, true), 0);
    }

    @Test
    public void anUnprovedRestKeepsTheOriginalClock() {
        assertArrayEquals(new float[] {4, 4, 4, 4}, spans(false, false), 0);
    }

    private static float[] spans(boolean eighths, boolean bothRasters) {
        var scoreBars = new ArrayList<MeasureRegion>();
        var notes = new ArrayList<ScoreNoteEvent>();
        var rests = new ArrayList<ScoreRestEvent>();
        var raw = new byte[WIDTH * HEIGHT];
        Arrays.fill(raw, (byte) 255);
        for (int first : new int[] {UPPER, LOWER})
            for (int line = 0; line < 5; line++)
                fill(raw, 30, 1630, Math.round(first + line * GAP), Math.round(first + line * GAP), (byte) 0);

        for (int bar = 0; bar < 4; bar++) {
            int left = 30 + 400 * bar, right = left + 400;
            fill(raw, left - 1, left + 1, UPPER, LOWER_BOTTOM, (byte) 0);
            scoreBars.add(new MeasureRegion((left + 4f) / WIDTH, (right - 4f) / WIDTH,
                    44f / HEIGHT, 290f / HEIGHT));
            for (float position : new float[] {.09f, .56f}) {
                int x = Math.round(left + 4 + position * 392);
                for (int step : new int[] {0, -6}) {
                    int y = Math.round(LOWER_BOTTOM - step * GAP * .5f);
                    notes.add(new ScoreNoteEvent(bar, position, step, 1, 2, y / (float) HEIGHT,
                            false, 0, eighths ? 1 : 0, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, eighths ? 0 : 1)
                            .withStemDirection(1));
                    ellipse(raw, x, y, 9, 5);
                }
                fill(raw, x + 7, x + 8, LOWER_BOTTOM - 31, 284, (byte) 0);
                rests.add(new ScoreRestEvent(bar, position, (UPPER + 45f) / HEIGHT, .09f, 0, 2, .25));
            }
            for (float position : new float[] {.40f, .85f}) {
                int x = Math.round(left + 4 + position * 392);
                ellipse(raw, x, LOWER + 20, 5, 4);
                for (int y = LOWER + 17; y <= LOWER + 43; y++) {
                    int xx = x + 7 - (y - LOWER - 17) * 10 / 26;
                    fill(raw, xx, xx + 1, y, y, (byte) 0);
                }
            }
        }
        fill(raw, 1629, 1631, UPPER, LOWER_BOTTOM, (byte) 0);
        var normalized = raw.clone();
        if (!bothRasters) fill(normalized, 1380, 1398, LOWER + 13, LOWER + 45, (byte) 255);
        var score = new ScorePageInterpretation(scoreBars, notes, 0, List.of(), List.of(), List.of(), rests);
        float[] spans = {4, 4, 4, 4};
        WrittenTwoBeatSpans.apply(score, new ScoreMeterChange(0, 4, 4), normalized, raw, WIDTH, HEIGHT, spans);
        return spans;
    }

    private static void fill(byte[] image, int left, int right, int top, int bottom, byte value) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(image, y * WIDTH + left, y * WIDTH + right + 1, value);
    }

    private static void ellipse(byte[] image, int cx, int cy, int rx, int ry) {
        for (int y = -ry; y <= ry; y++)
            for (int x = -rx; x <= rx; x++)
                if (x * x / (double) (rx * rx) + y * y / (double) (ry * ry) <= 1)
                    image[(cy + y) * WIDTH + cx + x] = 0;
    }
}
