// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class CoincidentBassCadenceTest {
    private static final int W = 660, H = 400;
    private static final int LEFT = 390, RIGHT = 630, QUARTER = 475, HALF = 485, CLOSE = 555;
    private static final int QUARTER_Y = 245, LOWER_Y = 266, CLOSE_Y = 210;
    private static final List<MeasureRegion> BARS = List.of(
            new MeasureRegion(30f / W, 205f / W, .09f, .99f),
            new MeasureRegion(206f / W, (LEFT - 1f) / W, .09f, .99f),
            new MeasureRegion(LEFT / (float) W, RIGHT / (float) W, .09f, .99f));

    @Test
    public void closesBothPrintedBassVoicesIndependentlyOfCoincidentNoteOrder() {
        for (boolean reverse : List.of(false, true)) {
            var raw = ink(245);
            var gray = ink(255);
            var score = attest(score(reverse), gray, raw);
            assertEquals(10, RestLedEighthChords.opposedBassProof(score).size());
            assertEquals(3, span(score, gray, raw), 0);
            try (var session = ScoreNoteTiming.beginTimingSession(score)) {
                for (int i = 0; i < 6; i++) {
                    var n = score.notes().get(10 + i);
                    assertEquals(i < 2 ? 0 : i == 5 ? 2 : 1, ScoreNoteTiming.beatInMeasure(n, score.notes(), 3), 0);
                }
            }
        }
    }

    @Test
    public void erasedClosingShaftSuppressesTheLowerClockEvenWithAnUpperRail() {
        var gray = ink(255);
        var raw = ink(245);
        erase(raw, CLOSE + 4, CLOSE + 12, CLOSE_Y - 56, CLOSE_Y - 14);
        var score = attest(score(false), gray, raw);
        assertEquals(10, RestLedEighthChords.onsets(score).size());
        assertTrue(RestLedEighthChords.opposedBassProof(score).isEmpty());
        assertTrue(WrittenThreeBeatSpans.restLedEighthBassOnsets(score).isEmpty());
        assertEquals(4, span(score, gray, raw), 0);
    }

    @Test
    public void displacedHollowsCanShareTheSecondBeatWithAnOpposedQuarter() {
        var gray = ink(255, true);
        var raw = ink(245, true);
        var candidate = score(false, true);
        var score = attest(candidate, gray, raw);
        assertEquals(10, RestLedEighthChords.opposedBassProof(score).size());
        assertEquals(3, span(score, gray, raw), 0);
        try (var session = ScoreNoteTiming.beginTimingSession(score)) {
            for (int i = 12; i <= 15; i++) {
                var note = score.notes().get(i);
                assertEquals(i == 15 ? 2 : 1, ScoreNoteTiming.beatInMeasure(note, score.notes(), 3), 0);
            }
        }
        erase(gray, QUARTER + 8, QUARTER + 15, LOWER_Y + 12, LOWER_Y + 57);
        var erased = attest(candidate, gray, raw);
        assertTrue(WrittenThreeBeatSpans.restLedEighthBassOnsets(erased).isEmpty());
        assertEquals(4, span(erased, gray, raw), 0);
    }

    private static float span(ScorePageInterpretation score, byte[] gray, byte[] raw) {
        float[] spans = {4, 4, 4};
        WrittenThreeBeatSpans.apply(score, gray, raw, W, H, spans);
        return spans[2];
    }

    private static ScorePageInterpretation attest(ScorePageInterpretation score, byte[] gray, byte[] raw) {
        return WrittenThreeBeatSpans.captureOpposedBass(score, gray, raw, W, H);
    }

    private static ScorePageInterpretation score(boolean reverse) {
        return score(reverse, false);
    }

    private static ScorePageInterpretation score(boolean reverse, boolean displaced) {
        var notes = new ArrayList<ScoreNoteEvent>();
        var columns = new ArrayList<ScoreBeamSource.Column>();
        int[] xs = {441, displaced ? 485 : 478, 514, 555, 596};
        for (int i = 0; i < xs.length; i++) {
            int a = notes.size();
            notes.add(note(xs[i], 56, 11, 0, 0, -1, 1, i == 0 ? .5f : 0));
            notes.add(note(xs[i], 106, 6, 0, 0, -1, 1, i == 0 ? .5f : 0));
            columns.add(new ScoreBeamSource.Column(List.of(new ScoreBeamSource.Anchor(0, a),
                    new ScoreBeamSource.Anchor(0, a + 1))));
        }
        notes.add(note(404, LOWER_Y, 5, 1, 1, 1, 0, 0));
        notes.add(note(404, LOWER_Y + 70, -2, 1, 1, 1, 0, 0));
        var quarter = note(QUARTER, QUARTER_Y, 7, 1, 1, 1, 0, 0);
        var sameHalf = displaced ? note(QUARTER + 22, QUARTER_Y - 2, 7, 1, 2, 0, 0, 0)
                : note(QUARTER, QUARTER_Y, 7, 1, 2, -1, 0, 0);
        notes.add(reverse ? sameHalf : quarter);
        notes.add(reverse ? quarter : sameHalf);
        notes.add(note(displaced ? QUARTER + 22 : HALF, LOWER_Y, 5, 1, 2, -1, 0, 0));
        notes.add(note(CLOSE, CLOSE_Y, 11, 1, 1, 0, 0, 0));
        var rail = new ScoreBeamSource.Group("rest-led-eighth-chords:0:0", columns, List.of(1, 1, 1, 1), List.of());
        var rest = new ScoreRestEvent(2, .065f, .24f, .08f, 0, 2, .5f);
        return new ScorePageInterpretation(BARS, notes).withRests(List.of(rest))
                .withBeamSource(ScoreBeamSource.capture(0, notes.size(), List.of(rail), List.of()));
    }

    private static ScoreNoteEvent note(int x, int y, int step, int staff, int beats, int stem, int beams, float rest) {
        return new ScoreNoteEvent(2, (x - LEFT) / (float) (RIGHT - LEFT), step, staff, 2, y / (float) H,
                false, 0, beams, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, beats, 1, 0, 0,
                staff == 0 ? ScoreNoteEvent.CLEF_TREBLE : ScoreNoteEvent.CLEF_BASS,
                false, rest, false, 0, 0, 1, stem);
    }

    private static byte[] ink(int paper) {
        return ink(paper, false);
    }

    private static byte[] ink(int paper, boolean displaced) {
        var ink = new byte[W * H];
        Arrays.fill(ink, (byte) paper);
        for (int x : new int[]{LEFT, RIGHT})
            box(ink, x, 38, x + 1, 393);
        int filled = displaced ? QUARTER : QUARTER - 10;
        int up = displaced ? QUARTER + 8 : QUARTER;
        int half = displaced ? QUARTER + 22 : HALF;
        int down = displaced ? QUARTER + 12 : QUARTER;
        box(ink, up, QUARTER_Y - 54, up + 1, QUARTER_Y - 1);
        box(ink, down, QUARTER_Y, down + 1, LOWER_Y + 58);
        box(ink, CLOSE + 8, CLOSE_Y - 52, CLOSE + 9, CLOSE_Y);
        oval(ink, filled, QUARTER_Y, false);
        oval(ink, half, QUARTER_Y - (displaced ? 2 : 0), true);
        oval(ink, half, LOWER_Y, true);
        oval(ink, CLOSE, CLOSE_Y, false);
        return ink;
    }

    private static void oval(byte[] ink, int cx, int cy, boolean hollow) {
        for (int dy = -10; dy <= 10; dy++) {
            for (int dx = -12; dx <= 12; dx++) {
                float r = dx * dx / 121f + dy * dy / 81f;
                if (r <= 1 && (!hollow || r >= .42f)) ink[(cy + dy) * W + cx + dx] = 34;
            }
        }
    }

    private static void box(byte[] ink, int left, int top, int right, int bottom) {
        for (int y = top; y <= bottom; y++) Arrays.fill(ink, y * W + left, y * W + right + 1, (byte) 34);
    }

    private static void erase(byte[] ink, int left, int right, int top, int bottom) {
        for (int y = top; y <= bottom; y++) Arrays.fill(ink, y * W + left, y * W + right + 1, (byte) 245);
    }
}
