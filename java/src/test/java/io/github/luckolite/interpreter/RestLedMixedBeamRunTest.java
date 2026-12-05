// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class RestLedMixedBeamRunTest {
    private static final int W = 720, H = 320, LEFT = 25, RIGHT = 685;
    private static final int[] XS = {140, 296, 365, 436, 502, 571, 637};
    private static final int[] YS = {96, 96, 105, 71, 71, 122, 105};
    private static final int[] STEPS = {7, 7, 6, 10, 10, 4, 6};

    @Test
    public void detachedOpeningRestAndBothBeamsOwnTheClockAndPreserveTies() {
        var input = score();
        var pixels = ink();
        var after = RestLedMixedBeamRun.capture(input, pixels, pixels.clone(), W, H, 0);
        assertEquals(.25, after.rests().get(0).durationBeats(), 0);
        assertEquals(input.notes().get(0).withLeadingRest(.25f), after.notes().get(0));
        assertEquals(input.notes().subList(1, 7), after.notes().subList(1, 7));
        assertEquals(List.of(1, 3, 3), after.beamSource().groups().get(0).bridges());
        assertEquals(List.of(3, 3), after.beamSource().groups().get(1).bridges());
        try (var session = ScoreNoteTiming.beginTimingSession(after)) {
            for (int i = 0; i < XS.length; i++) {
                var n = after.notes().get(i);
                assertEquals(i == 0 ? .25 : .75 + (i - 1) * .25,
                        ScoreNoteTiming.beatInMeasure(n, after.notes(), 4), 0);
                assertEquals(i == 0 ? .5 : .25,
                        ScoreNoteTiming.resolvedWrittenDurationBeats(n, after.notes(), 4), 0);
            }
        }
        var beams = after.beamSource();
        assertTrue(RestLedMixedBeamRun.onsets(after.withBeamSource(new ScoreBeamSource(
                beams.groups().subList(0, 1), beams.detachedColumns(), beams.noteOrigins()))).isEmpty());
    }

    @Test
    public void refusesOneBulbOrAnIndeterminateBeamInEitherRaster() {
        var input = score();
        var pixels = ink();
        var falseRest = pixels.clone();
        clear(falseRest, 45, 103, 58, 116);
        assertSame(input, RestLedMixedBeamRun.capture(input, pixels, falseRest, W, H, 0));
        var unprovedRails = pixels.clone();
        clear(unprovedRails, 534, 163, 552, 172);
        assertSame(input, RestLedMixedBeamRun.capture(input, unprovedRails, pixels, W, H, 0));
    }

    @Test
    public void keepsTheGraceAndBothOwnersOfEachClosingOctave() {
        var initial = score();
        var notes = new ArrayList<>(initial.notes());
        notes.set(0, notes.get(0).withLeadingRest(.25f));
        var pixels = ink();
        for (int col = 5; col <= 6; col++) {
            int y = YS[col] - 60;
            notes.add(new ScoreNoteEvent(0, position(XS[col]), STEPS[col] + 7, 0, 2, y / (float) H,
                    false, 0, 2, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0, 1, 0, 0, 30,
                    false, 0, false, 0, 0, 1, -1));
            oval(pixels, XS[col], y, 7, 5);
            box(pixels, XS[col] - 8, y, XS[col] - 7, YS[col]);
        }
        var grace = new ScoreNoteEvent(0, position(330), 8, 0, 2, 81f / H,
                false, 0, 1, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0, 1, 0, NoteOrnament.GRACE, 30,
                false, 0, false, 0, 0, 1, 1);
        notes.add(grace);
        var literal = new ScorePageInterpretation(initial.measures(), notes)
                .withRests(List.of(new ScoreRestEvent(0, position(59), 122f / H, 46f / H, 0, 2, .25f)));
        var captured = RestLedMixedBeamRun.capture(literal, pixels, pixels.clone(), W, H, 0);
        var clock = RestLedMixedBeamRun.onsets(captured);
        assertEquals(9, clock.size());
        assertEquals(1.75, clock.get(captured.notes().get(7)), 0);
        assertEquals(2, clock.get(captured.notes().get(8)), 0);
        assertSame(grace, captured.notes().get(9));

        var brokenShaft = pixels.clone();
        clear(brokenShaft, XS[5] - 13, YS[5] - 43, XS[5] - 3, YS[5] - 14);
        assertSame(literal, RestLedMixedBeamRun.capture(literal, pixels, brokenShaft, W, H, 0));
    }

    @Test
    public void pairedOpeningAndMiddleNeedTheBackwardClosingHook() {
        var measure = new MeasureRegion(.1f, .9f, .15f, .85f);
        var notes = new ArrayList<ScoreNoteEvent>();
        float[] positions = {.16f, .27f, .39f, .50f, .61f, .72f, .89f};
        for (int i = 0; i < positions.length; i++) {
            notes.add(new ScoreNoteEvent(1, positions[i], i == 2 ? 8 : 7 + i, 0, 2, .35f,
                    i == 2, 0, i == 5 ? 1 : 2, ScoreNoteEvent.ACCIDENTAL_FROM_KEY,
                    0, 1, 0, 0, 30, false, i == 0 ? .25f : 0, false, 0, 0, 1, -1));
        }
        notes.add(new ScoreNoteEvent(1, .45f, 10, 0, 2, .3f,
                false, 0, 1, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0, 1, 0,
                NoteOrnament.GRACE, 30, false, 0, false, 0, 0, 1, 1));
        var score = new ScorePageInterpretation(List.of(measure, measure, measure), notes)
                .withRests(List.of(new ScoreRestEvent(1, .025f, .4f, .1f, 0, 2, .25f)));
        var origins = new ArrayList<java.util.Optional<ScoreBeamSource.Anchor>>();
        for (int i = 0; i < 7; i++) origins.add(java.util.Optional.of(new ScoreBeamSource.Anchor(0, i)));
        origins.add(java.util.Optional.empty());
        var groups = new ArrayList<ScoreBeamSource.Group>();
        for (int[] bounds : new int[][]{{0,2},{2,5},{5,7}}) {
            var columns = origins.subList(bounds[0], bounds[1]).stream()
                    .map(a -> new ScoreBeamSource.Column(List.of(a.orElseThrow()))).toList();
            groups.add(new ScoreBeamSource.Group("proof-" + bounds[0], columns,
                    bounds[0] == 2 ? List.of(3, 3) : bounds[0] == 0 ? List.of(3) : List.of(1),
                    bounds[0] == 5 ? List.of(new ScoreBeamSource.Hook(
                            1, 2, ScoreBeamSource.Direction.BACKWARD)) : List.of()));
        }
        var clock = RestLedMixedBeamRun.onsets(score.withBeamSource(
                new ScoreBeamSource(groups, List.of(), origins)));
        assertEquals(7, clock.size());
        assertEquals(.25, clock.get(score.notes().get(0)), 0);
        assertEquals(2, clock.get(score.notes().get(6)), 0);
        var last = groups.get(2);
        groups.set(2, new ScoreBeamSource.Group(last.id(), last.columns(), last.bridges(), List.of()));
        assertTrue(RestLedMixedBeamRun.onsets(score.withBeamSource(
                new ScoreBeamSource(groups, List.of(), origins))).isEmpty());
    }


    private static ScorePageInterpretation score() {
        var notes = new ArrayList<ScoreNoteEvent>();
        for (int i = 0; i < XS.length; i++)
            notes.add(new ScoreNoteEvent(0, position(XS[i]), STEPS[i], 0, 2, YS[i] / (float) H,
                    i == 1 || i == 4, 0, i == 0 ? 1 : 2, ScoreNoteEvent.ACCIDENTAL_FROM_KEY,
                    0, 1, 0, 0, 30, false, i == 0 ? 1 : 0, false, 0, 0, 1, -1));
        return new ScorePageInterpretation(List.of(
                new MeasureRegion(LEFT / (float) W, RIGHT / (float) W, .12f, .94f)), notes)
                .withRests(List.of(new ScoreRestEvent(0, position(59), 122f / H, 46f / H, 0, 2, 1)));
    }

    private static float position(int x) {
        return (x - LEFT) / (float) (RIGHT - LEFT);
    }

    private static byte[] ink() {
        var out = new byte[W * H];
        Arrays.fill(out, (byte) 255);
        for (int i = 0; i < XS.length; i++) {
            oval(out, XS[i], YS[i], 7, 5);
            int x = XS[i] - 8;
            box(out, x, YS[i], x + 1, i < 4 ? 167 : 182);
        }
        box(out, XS[0] - 8, 160, XS[3] - 7, 167);
        box(out, XS[1] - 8, 149, XS[3] - 7, 155);
        box(out, XS[4] - 8, 175, XS[6] - 7, 182);
        box(out, XS[4] - 8, 164, XS[6] - 7, 170);
        for (int y = 107; y <= 146; y++) {
            int x = Math.round(64 - (y - 110) * .27f);
            box(out, x, y, x + 1, y);
        }
        oval(out, 54, 110, 6, 5);
        oval(out, 50, 126, 6, 5);
        box(out, 58, 108, 64, 111);
        box(out, 54, 124, 60, 127);
        return out;
    }

    private static void oval(byte[] ink, int x, int y, int radiusX, int radiusY) {
        for (int dy = -radiusY; dy <= radiusY; dy++)
            for (int dx = -radiusX; dx <= radiusX; dx++)
                if (dx * dx / (double) (radiusX * radiusX) + dy * dy / (double) (radiusY * radiusY) <= 1)
                    ink[(y + dy) * W + x + dx] = 0;
    }

    private static void box(byte[] b, int x1, int y1, int x2, int y2) {
        for (int y = y1; y <= y2; y++) Arrays.fill(b, y * W + x1, y * W + x2 + 1, (byte) 0);
    }

    private static void clear(byte[] b, int x1, int y1, int x2, int y2) {
        for (int y = y1; y <= y2; y++) Arrays.fill(b, y * W + x1, y * W + x2 + 1, (byte) 255);
    }
}
