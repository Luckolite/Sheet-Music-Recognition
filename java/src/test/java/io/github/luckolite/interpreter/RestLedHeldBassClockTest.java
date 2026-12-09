// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public final class RestLedHeldBassClockTest {
    @Test
    public void anAnchoredHalfChordStartsTogetherAndClosesTheThreeBeatBar() {
        var score = score(true, true);
        float[] spans = {4, 4};
        var white = new byte[410 * 390];
        java.util.Arrays.fill(white, (byte) 255);
        WrittenThreeBeatSpans.apply(score, white, white.clone(), 410, 390, spans);
        assertEquals(3, spans[0], 0);
        assertEquals(4, spans[1], 0);
        var bass = WrittenThreeBeatSpans.restLedEighthBassOnsets(score);
        try (var session = ScoreNoteTiming.beginTimingSession(score)) {
            for (int i = 12; i < 15; i++) {
                var half = score.notes().get(i);
                assertEquals(1, bass.get(half), 0);
                assertEquals(1, ScoreNoteTiming.beatInMeasure(half, score.notes(), 3), 0);
                assertEquals(2, ScoreNoteTiming.resolvedWrittenDurationBeats(half, score.notes(), 3), 0);
            }
        }
        assertTrue(score.notes().get(15).tiedFromPrevious());
    }

    @Test
    public void unprovedRailOrIncompleteBassCannotAssignTheThreeBeatClock() {
        var unproved = score(false, true);
        assertFalse(WrittenThreeBeatSpans.restLedEighthBassOnsets(unproved)
                .containsKey(unproved.notes().get(14)));
        var missing = score(true, false);
        float[] spans = {4, 4};
        var white = new byte[410 * 390];
        java.util.Arrays.fill(white, (byte) 255);
        WrittenThreeBeatSpans.apply(missing, white, white.clone(), 410, 390, spans);
        assertEquals(4, spans[0], 0);
    }

    private static ScorePageInterpretation score(boolean proved, boolean complete) {
        var notes = new ArrayList<ScoreNoteEvent>();
        float[] x = {.34f, .53f, .67f, .80f, .94f};
        int[][] steps = {{11, 5}, {12, 9}, {11, 5}, {10, 5}, {9, 4}};
        var anchors = new ArrayList<ScoreBeamSource.Column>();
        for (int i = 0; i < x.length; i++) {
            int owner = notes.size();
            notes.add(treble(x[i], steps[i][0], i == 0));
            notes.add(treble(x[i] + .002f, steps[i][1], i == 0));
            anchors.add(new ScoreBeamSource.Column(List.of(new ScoreBeamSource.Anchor(0, owner),
                    new ScoreBeamSource.Anchor(0, owner + 1))));
        }
        notes.add(bass(0, .146f, -2, 1, 1, false));
        notes.add(bass(0, .147f, 5, 1, 1, false));
        notes.add(bass(0, .515f, 9, 2, -1, false));
        notes.add(bass(0, .515f, 10, 2, -1, false));
        if (complete) notes.add(bass(0, .53f, 14, 2, -1, false));
        notes.add(bass(1, .15f, 14, 2, -1, true));
        var regions = List.of(new MeasureRegion(.08f, .47f, .18f, .83f),
                new MeasureRegion(.49f, .92f, .18f, .83f));
        var rests = List.of(new ScoreRestEvent(0, .146f, .33f, .05f, 0, 2, .5));
        var group = new ScoreBeamSource.Group("rest-led-eighth-chords:0:0"
                + (proved ? ":paired-held-bass" : ""), anchors, List.of(1, 1, 1, 1), List.of());
        return new ScorePageInterpretation(regions, notes).withRests(rests).withBeamSource(
                ScoreBeamSource.capture(0, notes.size(), List.of(group), List.of()));
    }

    private static ScoreNoteEvent treble(float position, int step, boolean first) {
        return new ScoreNoteEvent(0, position, step, 0, 2, .44f - step * .01f,
                false, 0, 1, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0)
                .withClef(ScoreNoteEvent.CLEF_TREBLE).withStemDirection(-1).withLeadingRest(first ? .5f : 0);
    }

    private static ScoreNoteEvent bass(int measure, float position, int step, float value, int stem, boolean tied) {
        return new ScoreNoteEvent(measure, position, step, 1, 2, .73f - step * .01f,
                tied, 0, 0, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, value)
                .withClef(ScoreNoteEvent.CLEF_BASS).withStemDirection(stem);
    }
}
