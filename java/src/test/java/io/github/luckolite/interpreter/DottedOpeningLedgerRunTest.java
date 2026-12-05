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
import java.util.Optional;
import org.junit.Test;

public final class DottedOpeningLedgerRunTest {
    private static final int W = 720, H = 500, LEFT = 25, RIGHT = 685;
    private static final int[] X = {56, 57, 264, 342, 411, 486, 563, 632};
    private static final int[] Y = {237, 186, 188, 75, 134, 182, 154, 215};
    private static final int[] STEP = {-8, -2, -3, 12, 4, -1, 2, -6};

    @Test
    public void printedRailPreservesTheDottedOpeningAndBothVoices() {
        var initial = score();
        var original = ink();
        var repaired = DottedOpeningLedgerRun.capture(initial, original, original.clone(), W, H, 0);
        assertEquals(5, repaired.beamSource().groups().size());
        assertEquals(initial.notes().subList(2, 26), repaired.notes().subList(2, 26));
        assertEquals(initial.rests(), repaired.rests());
        var bass = RepeatedTripleRailBass.onsets(repaired);
        assertEquals(18, bass.size());
        assertEquals(8, DottedOpeningLedgerRun.onsets(repaired, bass).size());
        try (var session = ScoreNoteTiming.beginTimingSession(repaired)) {
            for (int i = 0; i < repaired.notes().size(); i++) {
                var n = repaired.notes().get(i);
                double onset = i < 2 ? 0 : i < 8 ? .75 + (i - 2) * .25 : (i - 8) * .125;
                assertEquals(onset, ScoreNoteTiming.beatInMeasure(n, repaired.notes(), 4), 1e-8);
                double duration = i < 2 ? .75 : i == 5 ? .375 : i < 8 ? .25 : .125;
                assertEquals(duration, ScoreNoteTiming.resolvedWrittenDurationBeats(n, repaired.notes(), 4), 1e-8);
            }
        }
        var beam = repaired.beamSource();
        var withoutTail = repaired.withBeamSource(new ScoreBeamSource(beam.groups().subList(0, 4),
                beam.detachedColumns(), beam.noteOrigins()));
        assertTrue(DottedOpeningLedgerRun.onsets(withoutTail, bass).isEmpty());
    }

    @Test
    public void anUnprovedBassClockOrInterruptedOriginalRailWithholdsTheTiming() {
        var initial = score();
        var original = ink();
        var noBass = initial.withBeamSource(ScoreBeamSource.empty(initial.notes().size()));
        assertSame(noBass, DottedOpeningLedgerRun.capture(noBass, original, original, W, H, 0));
        var gap = original.clone();
        box(gap, 118, 30, 219, 45, (byte) 255);
        assertSame(initial, DottedOpeningLedgerRun.capture(initial, original, gap, W, H, 0));
        var brokenShaft = original.clone();
        box(brokenShaft, 59, 205, 70, 224, (byte) 255);
        assertSame(initial, DottedOpeningLedgerRun.capture(initial, brokenShaft, original, W, H, 0));
    }

    @Test
    public void provedLowerTieSharesTheReplyShaftAndSixteenthClock() {
        var initial = score();
        var notes = new ArrayList<>(initial.notes());
        notes.set(2, notes.get(2).withBeamAndStem(0, 1));
        int added = notes.size();
        notes.add(new ScoreNoteEvent(0, pos(X[2] - 1), STEP[0], 0, 2, 235f / H,
                true, 0, 0, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 1, 1, 0, 0, 30,
                false, 0, false, 0, 0, 1, 1));
        var ids = new ArrayList<>(java.util.stream.IntStream.range(0, added).boxed().toList());
        ids.add(-1);
        initial = initial.withNotes(notes, ids);
        byte[] original = ink();
        box(original, X[2] + 8, Y[2], X[2] + 9, 235, (byte) 55);
        box(original, X[2] - 6, 232, X[2] + 5, 238, (byte) 55);
        var repaired = DottedOpeningLedgerRun.capture(initial, original, original.clone(), W, H, 0);
        var bass = RepeatedTripleRailBass.onsets(repaired);
        assertEquals(18, bass.size());
        assertEquals(9, DottedOpeningLedgerRun.onsets(repaired, bass).size());
        var reply = repaired.notes().get(added);
        assertTrue(reply.tiedFromPrevious());
        try (var scope = ScoreNoteTiming.beginTimingSession(repaired)) {
            assertEquals(.75, ScoreNoteTiming.beatInMeasure(reply, repaired.notes(), 4), 0);
            assertEquals(.25, ScoreNoteTiming.resolvedWrittenDurationBeats(reply, repaired.notes(), 4), 0);
        }
        var detached = original.clone();
        box(detached, X[2] + 5, 203, X[2] + 12, 222, (byte) 255);
        assertSame(initial, DottedOpeningLedgerRun.capture(initial, detached, original, W, H, 0));
    }

    @Test
    public void provedReturningFlagKeepsBothWrittenValuesOnOneHead() {
        var initial = score();
        byte[] original = withSharedFlag();
        var repaired = DottedOpeningLedgerRun.capture(initial, original, original.clone(), W, H, 0);
        assertEquals(initial.notes().size() + 1, repaired.notes().size());
        int last = repaired.notes().size() - 1;
        var fast = repaired.notes().get(5);
        var slow = repaired.notes().get(last);
        assertEquals(1, fast.stemDirection());
        assertEquals(-1, slow.stemDirection());
        assertEquals(fast.positionInMeasure(), slow.positionInMeasure(), 0);
        try (var timing = ScoreNoteTiming.beginTimingSession(repaired)) {
            assertEquals(1.5, ScoreNoteTiming.beatInMeasure(fast, repaired.notes(), 4), 0);
            assertEquals(1.5, ScoreNoteTiming.beatInMeasure(slow, repaired.notes(), 4), 0);
            assertEquals(.25, ScoreNoteTiming.resolvedWrittenDurationBeats(fast, repaired.notes(), 4), 0);
            assertEquals(.75, ScoreNoteTiming.resolvedWrittenDurationBeats(slow, repaired.notes(), 4), 0);
        }
    }

    @Test
    public void missingDotOrBrokenFlagInEitherPlaneDoesNotSplitTheHead() {
        var initial = score();
        byte[] original = withSharedFlag();
        byte[] noDot = original.clone();
        box(noDot, X[5] + 23, Y[5] - 7, X[5] + 34, Y[5] + 7, (byte) 255);
        byte[] brokenFlag = original.clone();
        box(brokenFlag, X[5] + 3, Y[5] + 16, X[5] + 14, Y[5] + 35, (byte) 255);
        var result = DottedOpeningLedgerRun.capture(initial, noDot, original, W, H, 0);
        assertEquals(initial.notes().size(), result.notes().size());
        assertSame(initial.notes().get(5), result.notes().get(5));
        result = DottedOpeningLedgerRun.capture(initial, original, brokenFlag, W, H, 0);
        assertEquals(initial.notes().size(), result.notes().size());
        assertSame(initial.notes().get(5), result.notes().get(5));
    }

    @Test
    public void restoresTimingForAnAlreadyBeamedDottedOpening() {
        var initial = score();
        var notes = new ArrayList<>(initial.notes());
        for (int i = 0; i < 2; i++) notes.set(i, notes.get(i).withBeamDotsAndStem(1, 1, 1, 0));
        var beamed = initial.withNotes(notes, java.util.stream.IntStream.range(0, notes.size()).boxed().toList());
        var original = ink();

        var fixed = DottedOpeningLedgerRun.capture(beamed, original, original.clone(), W, H, 0);
        var clock = DottedOpeningLedgerRun.onsets(fixed, RepeatedTripleRailBass.onsets(fixed));
        assertEquals(8, clock.size());
        assertEquals(.75, clock.get(fixed.notes().get(2)), 0);
        assertEquals(1.25, clock.get(fixed.notes().get(4)), 0);

        var broken = original.clone();
        box(broken, 118, 30, 219, 45, (byte) 255);
        assertSame(beamed, DottedOpeningLedgerRun.capture(beamed, broken, original, W, H, 0));
    }

    @Test
    public void preservesACompactFlagAndAnOccupiedRebasedAnchor() {
        var initial = score();
        var source = initial.beamSource();
        var occupied = new ScoreBeamSource.Anchor(0, initial.notes().size());
        var retained = new ScoreBeamSource.Column(List.of(occupied));
        initial = initial.withBeamSource(new ScoreBeamSource(source.groups(), List.of(retained), source.noteOrigins()));
        var original = withSharedFlag(new int[] {14, 17, 20, 24, 30, 35, 39, 44, 55},
                new int[] {17, 19, 19, 18, 16, 14, 9, 5, 1}, 36, 19, -8);

        var repaired = DottedOpeningLedgerRun.capture(initial, original, original.clone(), W, H, 0);
        assertEquals(initial.notes().size() + 1, repaired.notes().size());
        int last = repaired.notes().size() - 1;
        var flag = repaired.notes().get(last);
        assertEquals(-1, flag.stemDirection());
        assertEquals(1, flag.augmentationDots());
        assertTrue(repaired.beamSource().detachedColumns().contains(retained));
        assertFalse(repaired.beamSource().noteOrigins().get(last).orElseThrow().equals(occupied));

        var missingDot = original.clone();
        box(missingDot, X[5] + 15, Y[5] - 12, X[5] + 23, Y[5] - 4, (byte) 255);
        var rejected = DottedOpeningLedgerRun.capture(initial, original, missingDot, W, H, 0);
        assertEquals(initial.notes().size(), rejected.notes().size());
    }

    private static byte[] withSharedFlag() {
        return withSharedFlag(new int[] {10, 14, 19, 25, 30, 35, 40, 45, 49, 54, 59},
                new int[] {16, 18, 19, 19, 18, 16, 12, 8, 5, 2, 1}, 43, 28, 0);
    }

    private static byte[] withSharedFlag(int[] rows, int[] edges, int rootY, int dotX, int dotY) {
        var image = ink();
        int axis = X[5] - 10, head = Y[5];
        box(image, axis, head, axis + 1, head + 61, (byte) 55);
        for (int i = 1; i < rows.length; i++) {
            for (int y = rows[i - 1]; y <= rows[i]; y++) {
                int right = Math.round(edges[i - 1] + (edges[i] - edges[i - 1])
                        * (y - rows[i - 1]) / (float) (rows[i] - rows[i - 1]));
                int left = y >= rootY ? axis : axis + right - 2;
                box(image, left, head + y, axis + right, head + y, (byte) 55);
            }
        }
        for (int dy = -3; dy <= 3; dy++)
            for (int dx = -3; dx <= 3; dx++)
                if (dx * dx + dy * dy <= 9) image[(head + dotY + dy) * W + X[5] + dotX + dx] = 55;
        return image;
    }

    private static ScorePageInterpretation score() {
        var notes = new ArrayList<ScoreNoteEvent>();
        for (int i = 0; i < X.length; i++)
            notes.add(new ScoreNoteEvent(0, pos(X[i]), STEP[i], 0, 2, Y[i] / (float) H,
                    false, i < 2 || i == 5 ? 1 : 0, i < 2 ? 0 : 2,
                    ScoreNoteEvent.ACCIDENTAL_FROM_KEY, i < 2 ? 1 : 0, 1, 0, 0, 30,
                    false, 0, false, 0, 0, 1, i == 5 ? 0 : 1));
        var origins = new ArrayList<Optional<ScoreBeamSource.Anchor>>();
        for (int i = 0; i < X.length; i++) origins.add(Optional.empty());
        var groups = new ArrayList<ScoreBeamSource.Group>();
        for (int i = 0; i < 18; i++) {
            int x = 48 + i * 36;
            notes.add(new ScoreNoteEvent(0, pos(x), 0, 1, 2, .72f,
                    false, 0, 3).withStemDirection(-1));
            origins.add(Optional.of(new ScoreBeamSource.Anchor(0, i + X.length)));
            if (i % 6 == 5) {
                var columns = new ArrayList<ScoreBeamSource.Column>();
                for (int j = i - 5; j <= i; j++)
                    columns.add(new ScoreBeamSource.Column(List.of(origins.get(j + X.length).orElseThrow())));
                groups.add(new ScoreBeamSource.Group("proved-bass-" + i, columns,
                        List.of(7, 7, 7, 7, 7), List.of()));
            }
        }
        return new ScorePageInterpretation(List.of(
                new MeasureRegion(LEFT / (float) W, RIGHT / (float) W, .04f, .94f)), notes)
                .withBeamSource(new ScoreBeamSource(groups, List.of(), origins));
    }

    private static float pos(int x) {
        return (x - LEFT) / (float) (RIGHT - LEFT);
    }

    private static byte[] ink() {
        var image = new byte[W * H];
        Arrays.fill(image, (byte) 255);
        for (int i = 0; i < X.length; i++) {
            int shaft = i < 2 ? 65 : X[i] + 9;
            box(image, shaft - 1, i < 5 ? 34 : 94, shaft, Y[i], (byte) 55);
            for (int dy = -5; dy <= 5; dy++)
                for (int dx = -9; dx <= 9; dx++)
                    if (dx * dx / 81.0 + dy * dy / 25.0 <= 1)
                        image[(Y[i] + dy) * W + X[i] + dx] = 55;
        }
        box(image, 65, 34, X[4] + 9, 42, (byte) 55);
        box(image, X[2] + 9, 47, X[4] + 9, 54, (byte) 55);
        box(image, X[5] + 9, 94, X[7] + 9, 102, (byte) 55);
        box(image, X[5] + 9, 107, X[7] + 9, 114, (byte) 55);
        return image;
    }

    private static void box(byte[] image, int left, int top, int right, int bottom, byte value) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(image, y * W + left, y * W + right + 1, value);
    }
}
