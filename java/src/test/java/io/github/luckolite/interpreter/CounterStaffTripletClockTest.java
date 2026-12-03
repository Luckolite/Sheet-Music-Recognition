// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

public class CounterStaffTripletClockTest {
    private static ScoreNoteEvent note(int staff, int pitch, float x, int stem, int beams, float rest) {
        return new ScoreNoteEvent(0, x, pitch, staff, 2, staff == 0 ? .3f : .7f, false,
                0, beams, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, beams == 0 ? 1 : 0, 1, rest,
                0, 30, false, 0, false, 0, 0, 1, stem, ScoreNoteEvent.Kind.PITCHED,
                ScoreNoteEvent.VisualSize.FULL, 0, null);
    }

    private static ScoreBeamSource.Group beam(String id, int... owners) {
        var columns = new ArrayList<ScoreBeamSource.Column>();
        var bridges = new ArrayList<Integer>();
        for (int owner : owners) {
            if (!columns.isEmpty()) bridges.add(1);
            columns.add(new ScoreBeamSource.Column(List.of(new ScoreBeamSource.Anchor(0, owner))));
        }
        return new ScoreBeamSource.Group(id, columns, bridges, List.of());
    }

    private static ScorePageInterpretation score(boolean rest, boolean split, boolean crossing) {
        var notes = new ArrayList<ScoreNoteEvent>();
        for (int i = 0; i < 6; i++) notes.add(note(0, i, .1f + i * .11f, -1, 1, 0));
        for (int i = 0; i < 3; i++) notes.add(note(0, 5 + i, .76f, -1, 0, 0));
        notes.add(note(1, 0, .10f, -1, 0, 1));
        notes.add(note(1, 5, .10f, 0, 0, 1));
        notes.add(note(1, 2, .76f, 1, 0, 0));
        notes.add(note(1, 6, .76f, 1, 0, 0));
        var origins = new ArrayList<Optional<ScoreBeamSource.Anchor>>();
        for (int i = 0; i < notes.size(); i++) origins.add(Optional.of(new ScoreBeamSource.Anchor(0, i)));
        var groups = crossing ? List.of(beam("a", 0, 1, 2, 3), beam("b", 4, 5))
                : split ? List.of(beam("a", 1, 2), beam("b", 3, 4))
                : List.of(beam("a", 0, 1, 2), beam("b", 3, 4, 5));
        var source = new ScoreBeamSource(groups, List.of(), origins);
        var rests = rest ? List.of(new ScoreRestEvent(0, .43f, .7f, .03f, 1, 2, 1))
                : List.<ScoreRestEvent>of();
        return new ScorePageInterpretation(List.of(new MeasureRegion(.10f, .90f, .14f, .80f)),
                notes, 0, List.of(), List.of(), List.of(), rests).withBeamSource(source);
    }

    @Test public void counterStaffQuarterRestAndBeamsProveBothTriplets() {
        assertWrittenClock(score(true, false, false));
    }

    @Test public void alignedQuarterClockCanCorroborateTwoSurvivingBeamFragments() {
        assertWrittenClock(score(true, true, false));
    }

    @Test public void beamCountsWithoutTheCounterStaffRestDoNotProveTuplets() {
        var score = score(false, false, false);
        assertSame(score, RepeatedBeamedTriplets.restoreCounterStaffRatios(score));
    }

    @Test public void aBeamCrossingTheIndicatedGroupBoundaryVetoesTheClock() {
        var score = score(true, false, true);
        assertSame(score, RepeatedBeamedTriplets.restoreCounterStaffRatios(score));
    }

    private static void assertWrittenClock(ScorePageInterpretation input) {
        var score = RepeatedBeamedTriplets.restoreCounterStaffRatios(input);
        assertEquals(input.meterChanges(), score.meterChanges());
        assertEquals(input.beamSource(), score.beamSource());
        var notes = score.notes();
        try (var clock = ScoreNoteTiming.beginTimingSession(score)) {
            for (int i = 0; i < 6; i++) {
                var placement = ScoreNoteTiming.writtenPlacement(notes.get(i), notes, 4).orElseThrow();
                assertEquals(i / 3.0, placement.onsetBeats(), 0);
                assertEquals(1 / 3.0, placement.durationBeats(), 0);
            }
            assertEquals(2, ScoreNoteTiming.beatInMeasure(notes.get(6), notes, 4), 0);
            assertEquals(2, ScoreNoteTiming.beatInMeasure(notes.get(12), notes, 4), 0);
        }
    }
}
