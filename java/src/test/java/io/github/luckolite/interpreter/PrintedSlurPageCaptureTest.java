// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class PrintedSlurPageCaptureTest {
    private static final int W = 240, H = 220;

    private byte[] pixels() {
        var gray = new byte[W * H];
        Arrays.fill(gray, (byte) 255);
        for (int x = 40; x <= 190; x++) {
            double t = 2.0 * (x - 40) / 150 - 1;
            gray[(int) Math.round(55 + 14 * t * t) * W + x] = 0;
        }
        for (int y = 82; y <= 88; y++) for (int x = 36; x <= 44; x++) gray[y * W + x] = 0;
        for (int y = 92; y <= 98; y++) for (int x = 186; x <= 194; x++) gray[y * W + x] = 0;
        return gray;
    }

    private PrintedSlurPageCapture.Frame<PrintedSlurOwners.Head> frame(int voice, int endPitch) {
        var track =
                StaffPitchTrack.fromVerifiedSamples(
                        List.of(new float[] {0, 150, 12}, new float[] {W - 1, 150, 12}));
        return new PrintedSlurPageCapture.Frame<PrintedSlurOwners.Head>(
                0,
                20,
                W - 1,
                H - 1,
                track,
                List.of(
                        new PrintedSlurOwners.Head(0, 40, 85, 0, 1, 1, 0, 60),
                        new PrintedSlurOwners.Head(1, 190, 95, 0, 1, voice, 100, endPitch)));
    }

    private PrintedSlurPageCapture.Result capture(
            int page, int voice, int pitch, Set<PrintedSlurOwners.Tie> ties) {
        return PrintedSlurPageCapture.capture(
                page, 2, pixels(), null, W, H, List.of(frame(voice, pitch)), ties);
    }

    @Test
    public void detachedRecoveryRequiresAnOwnedCompleteBowOnBothPlanes() {
        var track = StaffPitchTrack.fromVerifiedSamples(
                List.of(new float[] {0, 120, 16}, new float[] {W - 1, 120, 16}));
        var heads = List.of(new PrintedSlurOwners.GeometryHead(0, 40, 76, 0, 1, false),
                new PrintedSlurOwners.GeometryHead(1, 126, 84, 0, 1, false));
        var frame = new PrintedSlurPageCapture.Frame<>(0, 20, W - 1, H - 1, track, heads);
        byte[] gray = new byte[W * H];
        Arrays.fill(gray, (byte) 255);
        for (var head : heads) {
            int x = Math.round(head.x()), y = Math.round(head.y());
            for (int row = y - 4; row <= y + 4; row++)
                Arrays.fill(gray, row * W + x - 6, row * W + x + 7, (byte) 0);
        }
        for (int x = 43; x <= 124; x++) {
            double t = (x - 43) / 81.0;
            int y = (int) Math.round(60 + 6 * t - 72 * t * (1 - t));
            for (int row = y - 1; row <= y + 1; row++) gray[row * W + x] = 20;
        }
        var notes = List.of(detachedNote(0.20f, 0, false), detachedNote(0.60f, 2, false));
        var empty = new PrintedSlurPageCapture.Result(ScoreSlurSource.empty(2), Map.of(), false);
        var filled = DetachedPhraseBows.add(empty, 9, List.of(frame), notes, gray.clone(), gray, W, H);
        assertEquals(1, filled.source().candidates().size());
        var arc = filled.source().candidates().get(0);
        assertEquals(new ScoreSlurPages.Anchor(9, 0), arc.start());
        assertEquals(new ScoreSlurPages.Anchor(9, 1), arc.end());
        assertSame(filled, DetachedPhraseBows.add(filled, 9, List.of(frame), notes, gray.clone(), gray, W, H));
        var originalWithoutBow = gray.clone();
        for (int row = 32; row < 72; row++)
            Arrays.fill(originalWithoutBow, row * W + 81, row * W + 90, (byte) 255);
        assertSame(empty, DetachedPhraseBows.add(empty, 9, List.of(frame), notes, originalWithoutBow, gray, W, H));
        var tie = List.of(notes.get(0), detachedNote(0.60f, 0, true));
        assertSame(empty, DetachedPhraseBows.add(empty, 9, List.of(frame), tie, gray.clone(), gray, W, H));
    }

    @Test
    public void detachedUpperBowOwnsTwoDescendingAttacksOnlyWithIndependentInkAndNoTie() {
        var track = StaffPitchTrack.fromVerifiedSamples(
                List.of(new float[] {0, 145, 16}, new float[] {W - 1, 145, 16}));
        var heads = List.of(new PrintedSlurOwners.Head(0, 44, 65, 0, 1, 0, 0, 81),
                new PrintedSlurOwners.Head(1, 106, 81, 0, 1, 0, 100, 77));
        var frame = new PrintedSlurPageCapture.Frame<>(0, 20, W - 1, H - 1, track, heads);
        byte[] gray = new byte[W * H];
        Arrays.fill(gray, (byte) 255);
        for (var head : heads) {
            int x = Math.round(head.x()), y = Math.round(head.y());
            for (int row = y - 4; row <= y + 4; row++)
                Arrays.fill(gray, row * W + x - 6, row * W + x + 7, (byte) 0);
        }
        byte[] noBow = gray.clone();
        for (int x = 43; x <= 105; x++) {
            double fraction = (x - 43) / 62.0;
            int y = (int) Math.round(49 + 16 * fraction - 46 * fraction * (1 - fraction));
            for (int row = y - 1; row <= y + 1; row++) gray[row * W + x] = 20;
        }
        var notes = List.of(beamedNote(.20f, 10), beamedNote(.60f, 8));
        var empty = new PrintedSlurPageCapture.Result(ScoreSlurSource.empty(2), Map.of(), false);
        var result = DetachedPhraseBows.add(empty, 9, List.of(frame), notes, gray.clone(), gray, W, H);
        assertEquals(1, result.source().spans().size());
        assertTrue(result.source().candidates().isEmpty());
        var arc = result.source().spans().get(0);
        assertEquals(new ScoreSlurPages.Anchor(9, 0), arc.start());
        assertEquals(new ScoreSlurPages.Anchor(9, 1), arc.end());
        assertSame(empty, DetachedPhraseBows.add(empty, 9, List.of(frame), notes, noBow, gray, W, H));
        var tied = DetachedPhraseBows.add(empty, 9, List.of(frame), notes, gray.clone(), gray, W, H,
                List.of(), Set.of(new PrintedSlurOwners.Tie(0, 1)));
        assertTrue(tied.source().spans().isEmpty());
    }

    private static ScoreNoteEvent beamedNote(float position, int step) {
        return new ScoreNoteEvent(0, position, step, 0, 1, .35f, false, 0, 1,
                ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0, 1, 0, 0, 30, false, 0, false,
                0, 0, 1, -1);
    }

    @Test
    public void crossBarPhraseRequiresVisibleInkOnBothSidesOfAnObservedBarline() {
        var track = StaffPitchTrack.fromVerifiedSamples(
                List.of(new float[] {0, 126, 12}, new float[] {W - 1, 126, 12}));
        var heads = List.of(new PrintedSlurOwners.GeometryHead(0, 38, 136, 0, 1, false),
                new PrintedSlurOwners.GeometryHead(1, 215, 100, 0, 1, false));
        var frame = new PrintedSlurPageCapture.Frame<>(0, 30, W - 1, H - 1, track, heads);
        var measures = List.of(
                new MeasureRegion(.04f, 166f / W, 60f / H, 165f / H),
                new MeasureRegion(178f / W, .98f, 60f / H, 165f / H));
        var notes = List.of(detachedNote(.20f, 0, false), new ScoreNoteEvent(
                1, .60f, 3, 0, 1, .38f, false, 0, 0, ScoreNoteEvent.ACCIDENTAL_FROM_KEY,
                1, 1, 0, 0, 30, false, 0, false, 0, 0, 1, -1));
        byte[] gray = new byte[W * H];
        Arrays.fill(gray, (byte) 255);
        for (int rule = 0; rule < 5; rule++) {
            int y = 126 - 12 * rule;
            Arrays.fill(gray, y * W + 10, y * W + W - 10, (byte) 30);
        }
        for (int y = 78; y <= 126; y++)
            Arrays.fill(gray, y * W + 170, y * W + 173, (byte) 20);
        for (var head : heads) {
            int x = Math.round(head.x()), y = Math.round(head.y());
            for (int row = y - 3; row <= y + 3; row++)
                Arrays.fill(gray, row * W + x - 5, row * W + x + 6, (byte) 0);
        }
        for (int x = 39; x <= 203; x++) {
            double t = (x - 39) / 164.0;
            int y = (int) Math.round(145 - 33 * t + 65 * t * (1 - t));
            for (int row = y - 1; row <= y + 1; row++) gray[row * W + x] = 20;
        }

        var empty = new PrintedSlurPageCapture.Result(ScoreSlurSource.empty(2), Map.of(), false);
        var result = DetachedPhraseBows.add(empty, 6, List.of(frame), notes, gray.clone(), gray, W, H, measures);
        assertEquals(1, result.source().candidates().size());
        var arc = result.source().candidates().get(0);
        assertEquals(new ScoreSlurPages.Anchor(6, 0), arc.start());
        assertEquals(new ScoreSlurPages.Anchor(6, 1), arc.end());
        assertEquals(ScoreSlurSpan.Placement.BELOW, arc.placement());
        assertSame(result, DetachedPhraseBows.add(result, 6, List.of(frame), notes, gray.clone(), gray, W, H, measures));

        var noReturn = gray.clone();
        for (int y = 106; y <= 132; y++)
            Arrays.fill(noReturn, y * W + 180, y * W + 205, (byte) 255);
        assertSame(empty, DetachedPhraseBows.add(empty, 6, List.of(frame), notes, noReturn, gray, W, H, measures));
        var noBar = gray.clone();
        for (int y = 78; y < 116; y++)
            if ((126 - y) % 12 != 0)
                Arrays.fill(noBar, y * W + 170, y * W + 173, (byte) 255);
        assertSame(empty, DetachedPhraseBows.add(empty, 6, List.of(frame), notes, noBar, gray, W, H, measures));
    }

    private static ScoreNoteEvent detachedNote(float position, int step, boolean tied) {
        return new ScoreNoteEvent(0, position, step, 0, 1, .38f, tied, 0, 0,
                ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 1, 1, 0, 0, 30, false, 0, false,
                0, 0, 1, -1);
    }

    @Test
    public void rawDetectionRetainsPhysicalPageAndNoteIdentities() {
        var result = capture(9, 1, 62, Set.of());
        assertFalse(result.limitReached());
        assertEquals(Integer.valueOf(1), result.statuses().get(PrintedSlurOwners.Status.RESOLVED));
        var source = result.source();
        assertEquals(1, source.spans().size());
        assertEquals(new ScoreSlurPages.Anchor(9, 0), source.spans().get(0).start());
        assertEquals(new ScoreSlurPages.Anchor(9, 1), source.spans().get(0).end());
        assertEquals(1, source.resolve().resolved().size());
    }

    @Test
    public void joinedSelectionOrderDoesNotBecomePhysicalPageOrder() {
        var page9 = capture(9, 1, 62, Set.of()).source();
        var page2 = capture(2, 1, 62, Set.of()).source();
        var joined = ScoreSlurSource.join(List.of(page9, page2));
        assertEquals(2, joined.resolve().resolved().size());
        assertEquals(new ScoreSlurPages.Anchor(9, 0), joined.noteOrigins().get(0).orElseThrow());
        assertEquals(new ScoreSlurPages.Anchor(2, 0), joined.noteOrigins().get(2).orElseThrow());
        assertEquals(2, joined.resolve().resolved().get(1).startOwner());
    }

    @Test
    public void distinctVoiceLabelsKeepTheProvedPrintedSourceArc() {
        var result = capture(0, 2, 62, Set.of());
        assertEquals(1, result.source().spans().size());
        assertEquals(2, result.source().noteOrigins().size());
        assertEquals(Integer.valueOf(1), result.statuses().get(PrintedSlurOwners.Status.RESOLVED));
    }

    @Test
    public void retainedTieIsExcludedBeforeCapture() {
        var result = capture(0, 1, 60, Set.of(new PrintedSlurOwners.Tie(0, 1)));
        assertTrue(result.source().spans().isEmpty());
        assertEquals(
                Integer.valueOf(1),
                result.statuses().get(PrintedSlurOwners.Status.TIE_ALREADY_RETAINED));
    }

    @Test(expected = IllegalArgumentException.class)
    public void duplicateOwnershipAcrossStaffFramesIsRejected() {
        PrintedSlurPageCapture.capture(
                0, 2, pixels(), null, W, H, List.of(frame(1, 62), frame(1, 62)), Set.of());
    }

    @Test(expected = IllegalArgumentException.class)
    public void pageLocalHeadCannotEscapeRetainedNoteCount() {
        PrintedSlurPageCapture.capture(0, 1, pixels(), null, W, H, List.of(frame(1, 62)), Set.of());
    }

    @Test
    public void contradictedPreliminaryClockRetainsGeometryUntilFinalAssembly() {
        for (long endAttack : new long[] {0, 100}) {
            var frame = frame(1, 62);
            var heads = List.of(
                    new PrintedSlurOwners.Head(0, 40, 85, 0, 1, 1, 100, 60),
                    new PrintedSlurOwners.Head(1, 190, 95, 0, 1, 1, endAttack, 62));
            var captured = PrintedSlurPageCapture.capture(
                    9, 2, pixels(), null, W, H,
                    List.of(new PrintedSlurPageCapture.Frame<>(
                            frame.left(), frame.top(), frame.right(), frame.bottom(), frame.track(), heads)),
                    Set.of());
            assertEquals(Integer.valueOf(1), captured.statuses().get(PrintedSlurOwners.Status.REVERSED_CLOCK));
            var source = captured.source();
            assertTrue(source.spans().isEmpty());
            assertEquals(1, source.candidates().size());
            assertEquals(new ScoreSlurPages.Anchor(9, 0), source.candidates().get(0).start());
            assertEquals(new ScoreSlurPages.Anchor(9, 1), source.candidates().get(0).end());
            assertEquals(source, ScoreSlurClassification.resolve(source, List.of(
                    new ScoreSlurClassification.Note(0, 100, 0, 60),
                    new ScoreSlurClassification.Note(1, endAttack, 0, 62)), Set.of()));
            var finalSource = ScoreSlurClassification.resolve(source, List.of(
                    new ScoreSlurClassification.Note(0, 0, 0, 60),
                    new ScoreSlurClassification.Note(1, 100, 0, 62)), Set.of());
            assertEquals(source.candidates(), finalSource.spans());
            assertEquals(source.noteOrigins(), finalSource.noteOrigins());
            assertTrue(finalSource.candidates().isEmpty());
            assertTrue(source.spans().isEmpty());
        }
    }
}
