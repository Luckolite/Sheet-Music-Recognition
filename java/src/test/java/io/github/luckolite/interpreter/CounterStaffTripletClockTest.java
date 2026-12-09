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
        return note(staff, pitch, x, stem, beams, rest, staff == 0 ? .3f : .7f);
    }

    private static ScoreNoteEvent note(int staff, int pitch, float x, int stem, int beams, float rest, float y) {
        return new ScoreNoteEvent(0, x, pitch, staff, 2, y, false,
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

    @Test
    public void closedTripletVoicesNeedThePrintedBoundaryInBothPlanes() {
        var score = RepeatedBeamedTriplets.restoreCounterStaffRatios(score(true, false, false));
        int width = 200, height = 240;
        var paper = new byte[width * height];
        java.util.Arrays.fill(paper, (byte) 255);
        var ruled = paper.clone();
        for (int y = 34; y <= 192; y++) ruled[y * width + 180] = 0;
        float[] spans = {4};
        WrittenThreeBeatSpans.apply(score, ruled, ruled.clone(), width, height, spans);
        assertEquals(3, spans[0], 0);
        spans[0] = 4;
        WrittenThreeBeatSpans.apply(score, ruled, paper, width, height, spans);
        assertEquals(4, spans[0], 0);
        var explicit = score.withMeterChanges(List.of(new ScoreMeterChange(0, 4, 4)));
        WrittenThreeBeatSpans.apply(explicit, ruled, ruled.clone(), width, height, spans);
        assertEquals(4, spans[0], 0);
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

    @Test
    public void quarterAliasNeedsTheSameSingleRailAndShaftInBothPlanes() throws Exception {
        int width = 180, height = 145, gap = 18;
        var region = new MeasureRegion(0, 1, 0, 1);
        var lead = note(0, 1, 60f / width, -1, 0, 0, 55f / height);
        var peer = note(0, 4, 107f / width, -1, 1, 0, 35f / height);
        byte[] complete = pulseRail(width, height, true);
        byte[] broken = pulseRail(width, height, false);
        var proof = RepeatedBeamedTriplets.class.getDeclaredMethod("pairedCounterStaffEndpoint",
                byte[].class, byte[].class, int.class, int.class, MeasureRegion.class,
                ScoreNoteEvent.class, ScoreNoteEvent.class, float.class);
        proof.setAccessible(true);
        assertEquals(true, proof.invoke(null, complete, complete.clone(), width, height, region, lead, peer, (float) gap));
        assertEquals(false, proof.invoke(null, complete, broken, width, height, region, lead, peer, (float) gap));
        assertEquals(false, proof.invoke(null, broken, complete, width, height, region, lead, peer, (float) gap));
    }

    private static byte[] pulseRail(int width, int height, boolean continuous) {
        byte[] pixels = new byte[width * height];
        java.util.Arrays.fill(pixels, (byte) 248);
        for (int[] head : new int[][] {{60, 55, 102}, {107, 35, 85}}) {
            for (int y = head[1] - 7; y <= head[1] + 7; y++)
                for (int x = head[0] - 10; x <= head[0] + 10; x++)
                    if (Math.pow((x - head[0]) / 10.0, 2) + Math.pow((y - head[1]) / 7.0, 2) <= 1)
                        pixels[y * width + x] = 28;
            for (int y = head[1]; y <= head[2]; y++)
                java.util.Arrays.fill(pixels, y * width + head[0] - 10, y * width + head[0] - 7, (byte) 28);
        }
        for (int x = 50; x <= 97; x++) {
            if (!continuous && x >= 66 && x <= 82) continue;
            int center = 100 - Math.round((x - 50) * .36f);
            for (int y = center - 3; y <= center + 3; y++) pixels[y * width + x] = 28;
        }
        return pixels;
    }

}
