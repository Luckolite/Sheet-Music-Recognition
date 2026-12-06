// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class OpeningBassClockTest {
    private static ScoreNoteEvent note(int staff, float position, int beams) {
        return new ScoreNoteEvent(0, position, 3, staff, 2, staff == 0 ? .3f : .7f, false,
                0, beams, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0, 1, 0, 0, 30, false, 0,
                false, 0, 0, 1, -1, ScoreNoteEvent.Kind.PITCHED,
                ScoreNoteEvent.VisualSize.FULL, 0, null);
    }

    private static List<ScoreNoteEvent> notes() {
        var notes = new ArrayList<ScoreNoteEvent>();
        for (int i = 0; i < 16; i++) notes.add(note(1, .06f + i * .061f, 3));
        for (int i = 0; i < 3; i++) notes.add(note(0, .061f + i * .122f, 2));
        return notes;
    }

    private static ScorePageInterpretation score(List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests) {
        return new ScorePageInterpretation(List.of(new MeasureRegion(.10f, .90f, .16f, .82f)),
                notes, 0, List.of(), List.of(), List.of(), rests);
    }

    @Test public void alignedUpperPulsesKeepBassAttacksConsecutive() {
        var notes = notes();
        var score = score(notes, List.of());
        assertNotNull(ScoreNoteTiming.openingBassClock(score));
        try (var clock = ScoreNoteTiming.beginTimingSession(score)) {
            for (int i = 0; i < 16; i++) {
                var placement = ScoreNoteTiming.writtenPlacement(notes.get(i), notes, 4).orElseThrow();
                assertEquals(i * .125, placement.onsetBeats(), 0);
                assertEquals(.125, placement.durationBeats(), 0);
            }
        }
    }

    @Test public void matchingBeamCountsAloneDoNotAuthorizeTheClock() {
        var notes = notes();
        notes.subList(16, notes.size()).clear();
        assertFallback(notes, List.of());
    }

    @Test public void aMissingColumnKeepsTheExistingClock() {
        var notes = notes();
        notes.remove(8);
        assertFallback(notes, List.of());
    }

    @Test public void aPrintedBassRestKeepsTheExistingClock() {
        assertFallback(notes(), List.of(new ScoreRestEvent(0, .4f, .7f, .02f, 1, 2, .125)));
    }

    @Test public void anUpperRestBetweenAnchorsKeepsTheExistingClock() {
        assertFallback(notes(), List.of(new ScoreRestEvent(0, .12f, .3f, .02f, 0, 2, .125)));
    }

    private static void assertFallback(List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests) {
        var score = score(notes, rests);
        assertNull("The optical evidence must not authorize the opening bass clock",
                ScoreNoteTiming.openingBassClock(score));
        var bass = notes.stream().filter(note -> note.staffIndex() == 1).toList();
        var fallback = bass.stream().map(note ->
                ScoreNoteTiming.writtenPlacement(note, notes, 4).orElseThrow()).toList();
        try (var clock = ScoreNoteTiming.beginTimingSession(score)) {
            var contextual = bass.stream().map(note ->
                    ScoreNoteTiming.writtenPlacement(note, notes, 4).orElseThrow()).toList();
            assertEquals(fallback, contextual);
        }
    }
}
