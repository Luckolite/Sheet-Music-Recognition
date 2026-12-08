// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.Test;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public class CrossStaffTripletSpanTest {
    private static final int WIDTH = 600, HEIGHT = 400;

    @Test
    public void repeatedProvedTripletsCloseAtThreeBeatsAndKeepTheirOffbeats() {
        var score = score(true, true, true);
        var spans = spans(score);
        assertArrayEquals(new float[]{3, 3}, spans, 0);
        try (var ignored = ScoreNoteTiming.beginTimingSession(score)) {
            for (int bar = 0; bar < 2; bar++) {
                for (int pulse = 0; pulse < 3; pulse++) {
                    for (int subdivision = 0; subdivision < 3; subdivision++) {
                        var note = score.notes().get(bar * 12 + pulse * 4 + subdivision);
                        assertEquals(pulse + subdivision / 3.0,
                                ScoreNoteTiming.beatInMeasure(note, score.notes(), spans[bar]), 1e-6);
                    }
                }
            }
        }
    }

    @Test
    public void requiresLiteralGroupsOpposedNotesAndARepeatedRow() {
        for (var score : List.of(score(false, true, true), score(true, false, true), score(true, true, false)))
            assertArrayEquals(new float[]{4, 4}, spans(score), 0);
    }

    @Test
    public void printedCommonTimeTakesPrecedence() {
        var score = score(true, true, true).withMeterChanges(List.of(new ScoreMeterChange(0, 4, 4)));
        assertArrayEquals(new float[]{4, 4}, spans(score), 0);
    }

    private static float[] spans(ScorePageInterpretation score) {
        var plane = new byte[WIDTH * HEIGHT];
        java.util.Arrays.fill(plane, (byte) 255);
        float[] result = {4, 4};
        WrittenThreeBeatSpans.apply(score, plane, plane, WIDTH, HEIGHT, result);
        return result;
    }

    private static ScorePageInterpretation score(boolean complete, boolean opposed, boolean sameRow) {
        var notes = new ArrayList<ScoreNoteEvent>();
        var origins = new ArrayList<Optional<ScoreBeamSource.Anchor>>();
        var groups = new ArrayList<ScoreBeamSource.Group>();
        for (int bar = 0; bar < 2; bar++) {
            for (int pulse = 0; pulse < 3; pulse++) {
                float x = .06f + pulse * .33f;
                var columns = new ArrayList<ScoreBeamSource.Column>();
                for (int subdivision = 0; subdivision < 3; subdivision++) {
                    int staff = subdivision == 0 ? 1 : 0;
                    var anchor = new ScoreBeamSource.Anchor(0, notes.size());
                    origins.add(Optional.of(anchor));
                    columns.add(new ScoreBeamSource.Column(List.of(anchor)));
                    notes.add(note(bar, x + subdivision * .10f, staff, staff == 1 ? 1 : -1, subdivision)
                            .withTupletRatio(3, 2).withCrossStaffBeam());
                }
                origins.add(Optional.empty());
                notes.add(note(bar, x, 1, opposed || bar == 0 || pulse != 1 ? -1 : 1, -2));
                if (complete || bar == 0 || pulse != 1)
                    groups.add(new ScoreBeamSource.Group("triplet:" + bar + ":" + pulse,
                            columns, List.of(1, 1), List.of(), ScoreBeamSource.TupletMark.UNNUMBERED));
            }
        }
        var second = sameRow ? new MeasureRegion(.51f, .95f, .10f, .39f)
                : new MeasureRegion(.05f, .49f, .55f, .84f);
        return new ScorePageInterpretation(List.of(new MeasureRegion(.05f, .49f, .10f, .39f), second), notes)
                .withBeamSource(new ScoreBeamSource(groups, List.of(), origins));
    }

    private static ScoreNoteEvent note(int bar, float x, int staff, int stem, int step) {
        return new ScoreNoteEvent(bar, x, step, staff, 2, staff == 0 ? .23f : .34f,
                false, 0, 1, ScoreNoteEvent.ACCIDENTAL_FROM_KEY).withBeamAndStem(1, stem);
    }
}
