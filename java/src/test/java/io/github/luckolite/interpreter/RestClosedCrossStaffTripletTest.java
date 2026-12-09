// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.Test;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class RestClosedCrossStaffTripletTest {
    private static final int WIDTH = 600, HEIGHT = 400;

    @Test
    public void movingStaffChangesDoNotRestartTheTripletClock() {
        verifyClock(score(true, true, 1, .70f));
        verifyClock(score(true, true, 1, .70f, -1));
    }

    private static void verifyClock(ScorePageInterpretation score) {
        float[] spans = spans(score);
        assertArrayEquals(new float[] {3}, spans, 0);
        try (var ignored = ScoreNoteTiming.beginTimingSession(score)) {
            for (int i = 0; i < 9; i++) {
                var note = score.notes().get(i);
                assertEquals(i / 3d, ScoreNoteTiming.beatInMeasure(note, score.notes(), spans[0]), 1e-6);
                assertEquals(1 / 3d, ScoreNoteTiming.resolvedWrittenDurationBeats(note, score.notes(), spans[0]), 1e-6);
            }
            for (int i = 0; i < 2; i++) {
                var note = score.notes().get(9 + i);
                assertEquals(i, ScoreNoteTiming.beatInMeasure(note, score.notes(), spans[0]), 1e-6);
                assertEquals(.5, ScoreNoteTiming.resolvedWrittenDurationBeats(note, score.notes(), spans[0]), 1e-6);
            }
        }
    }

    @Test
    public void requiresTheLiteralCrossingsIndependentBassAndClosingBassRest() {
        for (var score : List.of(score(false, true, 1, .70f),
                score(true, false, 1, .70f), score(true, true, 0, .70f), score(true, true, 1, .60f))) {
            assertArrayEquals(new float[] {4}, spans(score), 0);
            assertTrue(WrittenThreeBeatSpans.restClosedTripletOnsets(score).isEmpty());
        }
        var inCommonTime = score(true, true, 1, .70f)
                .withMeterChanges(List.of(new ScoreMeterChange(0, 4, 4)));
        assertArrayEquals(new float[] {4}, spans(inCommonTime), 0);
    }

    private static float[] spans(ScorePageInterpretation score) {
        var plane = new byte[WIDTH * HEIGHT];
        java.util.Arrays.fill(plane, (byte) 255);
        float[] result = {4};
        WrittenThreeBeatSpans.apply(score, plane, plane, WIDTH, HEIGHT, result);
        return result;
    }

    private static ScorePageInterpretation score(boolean allGroups, boolean opposed, int restStaff, float restX) {
        return score(allGroups, opposed, restStaff, restX, 1);
    }

    private static ScorePageInterpretation score(
            boolean allGroups, boolean opposed, int restStaff, float restX, int upperDirection) {
        float[] positions = {.07f, .19f, .27f, .36f, .49f, .61f, .70f, .82f, .95f};
        var notes = new ArrayList<ScoreNoteEvent>();
        var origins = new ArrayList<Optional<ScoreBeamSource.Anchor>>();
        var groups = new ArrayList<ScoreBeamSource.Group>();
        for (int pulse = 0; pulse < 3; pulse++) {
            var columns = new ArrayList<ScoreBeamSource.Column>();
            for (int j = 0; j < 3; j++) {
                int i = 3 * pulse + j, staff = j == 0 && pulse < 2 ? 1 : 0;
                var anchor = new ScoreBeamSource.Anchor(0, i);
                origins.add(Optional.of(anchor));
                columns.add(new ScoreBeamSource.Column(List.of(anchor)));
                notes.add(note(positions[i], staff, staff == 1 ? 1 : upperDirection, 4 + j).withTupletRatio(3, 2));
            }
            if (allGroups || pulse != 1)
                groups.add(new ScoreBeamSource.Group("triplet:" + pulse, columns,
                        List.of(1, 1), List.of(), ScoreBeamSource.TupletMark.UNNUMBERED));
        }
        notes.add(note(.071f, 1, -1, 2));
        notes.add(note(.361f, 1, opposed ? -1 : 1, 2));
        origins.add(Optional.empty());
        origins.add(Optional.empty());
        var rest = new ScoreRestEvent(0, restX, .37f, .05f, restStaff, 2, 1);
        return new ScorePageInterpretation(List.of(new MeasureRegion(.05f, .95f, .1f, .45f)), notes)
                .withRests(List.of(rest)).withBeamSource(new ScoreBeamSource(groups, List.of(), origins));
    }

    private static ScoreNoteEvent note(float x, int staff, int stem, int step) {
        return new ScoreNoteEvent(0, x, step, staff, 2, staff == 0 ? .22f : .30f,
                false, 0, 1, ScoreNoteEvent.ACCIDENTAL_FROM_KEY).withBeamAndStem(1, stem);
    }
}
