// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class RestLedEighthChordsTest {
    private static final int W = 430, H = 340, LEFT = 28, RIGHT = 382;
    private static final int[] XS = {131, 190, 247, 303, 356};

    @Test
    public void shortOpenHalfRimRequiresItsOwnDownshaft() {
        byte[] ink = new byte[W * H];
        Arrays.fill(ink, (byte) 255);
        int x = 200, line = 210;
        for (int y = 2; y <= 10; y++) {
            int right = x + 7 - (y - 2);
            box(ink, right - 4, line + y, right, line + y, 0);
        }
        box(ink, x - 12, line + 3, x - 11, line + 57, 0);
        assertTrue(RestLedEighthChords.openBassHalfRim(ink, W, H, x, line, 19));
        var noRim = ink.clone();
        box(noRim, x - 7, line + 6, x + 9, line + 10, 255);
        assertFalse(RestLedEighthChords.openBassHalfRim(noRim, W, H, x, line, 19));
        var noShaft = ink.clone();
        box(noShaft, x - 13, line + 23, x - 10, line + 42, 255);
        assertFalse(RestLedEighthChords.openBassHalfRim(noShaft, W, H, x, line, 19));
    }

    @Test
    public void literalRestAndSingleRailAnchorFiveChordsAndPreserveBass() {
        var input = score();
        var ink = ink();
        var result = RestLedEighthChords.capture(input, ink, ink.clone(), W, H, 0);
        assertEquals(input.notes(), result.notes());
        assertEquals(input.rests(), result.rests());
        assertEquals(10, RestLedEighthChords.onsets(result).size());
        try (var session = ScoreNoteTiming.beginTimingSession(result)) {
            for (int i = 0; i < 10; i++) {
                var n = result.notes().get(i);
                assertEquals((i / 2 + 1) * .5, ScoreNoteTiming.beatInMeasure(n, result.notes(), 4), 0);
                assertEquals(.5, ScoreNoteTiming.resolvedWrittenDurationBeats(n, result.notes(), 4), 0);
            }
        }
    }

    @Test
    public void missingRestOrBrokenRailInEitherRasterLeavesNoClock() {
        var input = score();
        var ink = ink();
        var noRest = ink.clone();
        box(noRest, 66, 103, 87, 141, 255);
        assertSame(input, RestLedEighthChords.capture(input, ink, noRest, W, H, 0));
        assertSame(input, RestLedEighthChords.capture(input, noRest, ink, W, H, 0));
        var noRail = ink.clone();
        box(noRail, 211, 176, 222, 194, 255);
        assertSame(input, RestLedEighthChords.capture(input, ink, noRail, W, H, 0));
        assertSame(input, RestLedEighthChords.capture(input, noRail, ink, W, H, 0));
    }

    @Test
    public void aSecondRailOrAnAdditionalVoiceDoesNotQualify() {
        var input = score();
        var ink = ink();
        var doubleRail = ink.clone();
        box(doubleRail, 121, 162, 347, 170, 0);
        assertSame(input, RestLedEighthChords.capture(input, doubleRail, doubleRail, W, H, 0));
        var notes = new ArrayList<>(input.notes());
        notes.add(note(220, 126, 5, 0));
        var extra = new ScorePageInterpretation(input.measures(), notes).withRests(input.rests());
        assertSame(extra, RestLedEighthChords.capture(extra, ink, ink, W, H, 0));
    }

    @Test
    public void anEntireClosedRailReplacesOnlyTheOwnedShortFragment() {
        var input = fragment(List.of(new ScoreBeamSource.Column(List.of(new ScoreBeamSource.Anchor(0, 1))),
                new ScoreBeamSource.Column(List.of(new ScoreBeamSource.Anchor(0, 3)))), List.of());
        var ink = ink();
        var result = RestLedEighthChords.capture(input, ink, ink.clone(), W, H, 0);
        assertEquals(10, RestLedEighthChords.onsets(result).size());
        assertEquals(1, result.beamSource().groups().size());
        assertEquals(5, result.beamSource().groups().get(0).columns().size());
        assertEquals(input.beamSource().detachedColumns(), result.beamSource().detachedColumns());
        assertEquals(input.notes(), result.notes());
    }

    @Test
    public void aContinuationOutsideEitherEndPreservesTheExistingFragment() {
        var input = fragment(List.of(new ScoreBeamSource.Column(List.of(new ScoreBeamSource.Anchor(0, 1))),
                new ScoreBeamSource.Column(List.of(new ScoreBeamSource.Anchor(0, 3)))), List.of());
        var ink = ink();
        var continued = ink.clone();
        box(continued, 347, 178, 366, 186, 0);
        assertSame(input, RestLedEighthChords.capture(input, ink, continued, W, H, 0));
        continued = ink.clone();
        box(continued, 103, 178, 121, 186, 0);
        assertSame(input, RestLedEighthChords.capture(input, continued, ink, W, H, 0));
    }

    @Test
    public void anExplicitHookOrDifferentOwnerPreventsReplacement() {
        var ink = ink();
        var first = new ScoreBeamSource.Column(List.of(new ScoreBeamSource.Anchor(0, 1)));
        var second = new ScoreBeamSource.Column(List.of(new ScoreBeamSource.Anchor(0, 3)));
        var hook = new ScoreBeamSource.Hook(0, 2, ScoreBeamSource.Direction.FORWARD);
        var marked = fragment(List.of(first, second), List.of(hook));
        assertSame(marked, RestLedEighthChords.capture(marked, ink, ink, W, H, 0));
        var other = fragment(List.of(first,
                new ScoreBeamSource.Column(List.of(new ScoreBeamSource.Anchor(0, 10)))), List.of());
        assertSame(other, RestLedEighthChords.capture(other, ink, ink, W, H, 0));
    }

    @Test
    public void aCompetingDetachedOwnerLeavesTheOriginalGroupInPlace() {
        var input = fragment(List.of(new ScoreBeamSource.Column(List.of(new ScoreBeamSource.Anchor(0, 1))),
                new ScoreBeamSource.Column(List.of(new ScoreBeamSource.Anchor(0, 3)))), List.of());
        var detached = new ScoreBeamSource.Column(List.of(new ScoreBeamSource.Anchor(0, 4)));
        var competing = input.withBeamSource(ScoreBeamSource.capture(
                0, input.notes().size(), input.beamSource().groups(), List.of(detached)));
        var pixels = ink();
        assertSame(competing, RestLedEighthChords.capture(competing, pixels, pixels, W, H, 0));
    }

    @Test
    public void correctMisreadChordMembersOnlyWithThePairedPrintedRail() {
        var base = score();
        var notes = new ArrayList<>(base.notes());
        notes.set(4, notes.get(4).withBeamAndStem(0, 0, 1));
        notes.set(7, notes.get(7).withBeamAndStem(2, -1, 0));
        var input = new ScorePageInterpretation(base.measures(), notes).withRests(base.rests());
        var ink = ink();
        var repaired = RestLedEighthChords.capture(input, ink, ink.clone(), W, H, 0);
        assertEquals(10, RestLedEighthChords.onsets(repaired).size());
        assertEquals(1, repaired.notes().get(4).beamCount());
        assertEquals(1, repaired.notes().get(7).beamCount());
        assertEquals(input.notes().get(10), repaired.notes().get(10));

        var secondRail = ink.clone();
        box(secondRail, 121, 162, 347, 170, 0);
        assertSame(input, RestLedEighthChords.capture(input, ink, secondRail, W, H, 0));
        var missingRest = ink.clone();
        box(missingRest, 64, 102, 90, 145, 255);
        assertSame(input, RestLedEighthChords.capture(input, missingRest, ink, W, H, 0));
    }

    private static ScorePageInterpretation fragment(
            List<ScoreBeamSource.Column> columns, List<ScoreBeamSource.Hook> hooks) {
        var input = score();
        var group = new ScoreBeamSource.Group("printed-beam:0:1", columns, List.of(1), hooks);
        boolean ownsBass = columns.get(1).members().contains(new ScoreBeamSource.Anchor(0, 10));
        var detached = ownsBass ? List.<ScoreBeamSource.Column>of() : List.of(new ScoreBeamSource.Column(
                List.of(new ScoreBeamSource.Anchor(0, 10))));
        return input.withBeamSource(ScoreBeamSource.capture(0, input.notes().size(), List.of(group), detached));
    }

    private static ScorePageInterpretation score() {
        var notes = new ArrayList<ScoreNoteEvent>();
        for (int i = 0; i < XS.length; i++) {
            notes.add(note(XS[i], 82, 9, i == 0 ? .5f : 0));
            notes.add(note(XS[i] + 1, 122, 5, i == 0 ? .5f : 0));
        }
        notes.add(new ScoreNoteEvent(0, position(72), 0, 1, 2, .75f, false, 0, 0,
                ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 1).withClef(ScoreNoteEvent.CLEF_BASS));
        return new ScorePageInterpretation(List.of(new MeasureRegion(LEFT / (float) W,
                RIGHT / (float) W, .16f, .9f)), notes).withRests(List.of(
                new ScoreRestEvent(0, position(76), 120f / H, 40f / H, 0, 2, .5)));
    }

    private static ScoreNoteEvent note(int x, int y, int step, float rest) {
        return new ScoreNoteEvent(0, position(x), step, 0, 2, y / (float) H, false, 0, 1,
                ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 1).withClef(ScoreNoteEvent.CLEF_TREBLE)
                .withStemDirection(-1).withLeadingRest(rest);
    }

    private static float position(int x) {
        return (x - LEFT) / (float) (RIGHT - LEFT);
    }

    private static byte[] ink() {
        var ink = new byte[W * H];
        Arrays.fill(ink, (byte) 255);
        for (int x : XS) {
            box(ink, x - 10, 82, x - 8, 186, 0);
            box(ink, x - 10, 78, x + 5, 87, 0);
            box(ink, x - 10, 117, x + 5, 126, 0);
        }
        box(ink, 121, 178, 347, 186, 0);
        box(ink, 67, 109, 75, 118, 0);
        for (int y = 111; y <= 139; y++) {
            int x = Math.round(84 - .38f * (y - 111));
            box(ink, x - 1, y, x + 1, y, 0);
        }
        return ink;
    }

    private static void box(byte[] ink, int left, int top, int right, int bottom, int shade) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(ink, y * W + left, y * W + right + 1, (byte) shade);
    }
}
