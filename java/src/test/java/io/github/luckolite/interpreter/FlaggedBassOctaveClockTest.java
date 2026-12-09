// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class FlaggedBassOctaveClockTest {
    @Test
    public void provedRailAndBassRestsShareAThreeBeatClock() {
        var score = score(true, true);
        var span = spans(score);
        assertEquals(3, span[0], 0);
        var events = score.notes();
        try (var session = ScoreNoteTiming.beginTimingSession(score)) {
            for (int i = 0; i < 12; i++)
                assertEquals((i / 2) * .5, ScoreNoteTiming.beatInMeasure(events.get(i), events, span[0]), 0);
            for (int i = 12; i < 15; i++) {
                assertTrue(events.get(i).tiedFromPrevious());
                assertEquals(0, ScoreNoteTiming.beatInMeasure(events.get(i), events, span[0]), 0);
            }
            for (int i = 15; i < 17; i++)
                assertEquals(2, ScoreNoteTiming.beatInMeasure(events.get(i), events, span[0]), 0);
        }
    }

    @Test
    public void missingLiteralRestOrSourceProofRetainsThePriorSpan() {
        assertEquals(4, spans(score(true, false))[0], 0);
        assertEquals(4, spans(score(false, true))[0], 0);
    }

    private static float[] spans(ScorePageInterpretation score) {
        var ink = new byte[420 * 380];
        Arrays.fill(ink, (byte) 255);
        float[] spans = {4, 4};
        WrittenThreeBeatSpans.apply(score, ink, ink.clone(), 420, 380, spans);
        return spans;
    }

    private static ScorePageInterpretation score(boolean proved, boolean quarter) {
        var notes = new ArrayList<ScoreNoteEvent>();
        var columns = new ArrayList<ScoreBeamSource.Column>();
        float[] positions = {.10f, .24f, .42f, .61f, .77f, .92f};
        for (int i = 0; i < positions.length; i++) {
            int owner = notes.size();
            notes.add(note(positions[i], 8 - i, 0, 1, 0, 1, false));
            notes.add(note(positions[i] + .002f, 4 - i, 0, 1, 0, 1, false));
            columns.add(new ScoreBeamSource.Column(List.of(new ScoreBeamSource.Anchor(0, owner),
                    new ScoreBeamSource.Anchor(0, owner + 1))));
        }
        for (int step : new int[] {9, 10, 14})
            notes.add(note(.105f, step, 1, 1, 0, -1, true).withFollowingRest(1.5f));
        notes.add(note(.774f, 5, 1, 0, 1, 1, false));
        notes.add(note(.775f, -2, 1, 0, 1, 1, false));
        var rests = new ArrayList<ScoreRestEvent>();
        rests.add(new ScoreRestEvent(0, .24f, .70f, .09f, 1, 2, .5));
        if (quarter) rests.add(new ScoreRestEvent(0, .42f, .70f, .12f, 1, 2, 1));
        var source = new ScoreBeamSource.Group(proved ? "flagged-bass-octave-rail:0:0" : "printed-beam:0:0",
                columns, List.of(1, 1, 1, 1, 1), List.of());
        return new ScorePageInterpretation(List.of(new MeasureRegion(.05f, .46f, .15f, .8f),
                new MeasureRegion(.49f, .92f, .15f, .8f)), notes).withRests(rests)
                .withBeamSource(ScoreBeamSource.capture(0, notes.size(), List.of(source), List.of()));
    }

    private static ScoreNoteEvent note(float x, int step, int staff, int beam,
            float duration, int stem, boolean tied) {
        return new ScoreNoteEvent(0, x, step, staff, 2, (staff == 0 ? .43f : .83f) - step * .014f,
                tied, 0, beam, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, duration)
                .withClef(staff == 0 ? ScoreNoteEvent.CLEF_TREBLE : ScoreNoteEvent.CLEF_BASS).withStemDirection(stem);
    }
}
