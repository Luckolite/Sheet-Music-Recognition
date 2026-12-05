// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class BeamedDottedLedgerVoicesTest {
    private static final int W = 740, H = 410, LEFT = 100, RIGHT = 644;

    @Test
    public void oneLowerRailAndFiveDotsRecoverTwoVoicesWithoutAnOverflow() {
        var score = score();
        byte[] raw = ink();
        var repaired = DottedOpeningLedgerRun.capture(score, raw, raw.clone(), W, H, 0);
        assertEquals(1, repaired.beamSource().groups().size());
        assertEquals(List.of(0, -4, -5, -3, -6),
                repaired.notes().stream().map(ScoreNoteEvent::staffStep).toList());
        double[] at = {0, 0, .75, 1.5, 1.5};
        try (var timing = ScoreNoteTiming.beginTimingSession(repaired)) {
            for (int i = 0; i < repaired.notes().size(); i++) {
                var note = repaired.notes().get(i);
                assertEquals(at[i], ScoreNoteTiming.beatInMeasure(note, repaired.notes(), 4), 0);
                assertEquals(i == 0 ? 1.5 : .75,
                        ScoreNoteTiming.resolvedWrittenDurationBeats(note, repaired.notes(), 4), 0);
            }
        }
        byte[] missingDot = raw.clone();
        box(missingDot, 138, 182, 146, 191, (byte) 255);
        assertSame(score, DottedOpeningLedgerRun.capture(score, raw, missingDot, W, H, 0));

        byte[] severedBeam = raw.clone();
        box(severedBeam, 132, 244, 285, 255, (byte) 255);
        assertSame(score, DottedOpeningLedgerRun.capture(score, severedBeam, raw, W, H, 0));
    }

    @Test
    public void previousDetachedEvidenceCanUseTheSameIndexAsTheNewBeamHead() {
        var original = score();
        var oldAnchor = new ScoreBeamSource.Anchor(0, 1);
        var oldColumn = new ScoreBeamSource.Column(List.of(oldAnchor));
        var beamSource = original.beamSource();
        var remapped = original.withBeamSource(new ScoreBeamSource(
                beamSource.groups(), List.of(oldColumn), beamSource.noteOrigins()));
        byte[] raster = ink();
        var fixed = DottedOpeningLedgerRun.capture(remapped, raster, raster.clone(), W, H, 0);
        assertEquals(List.of(oldColumn), fixed.beamSource().detachedColumns());
        assertEquals(1, fixed.beamSource().groups().size());
        assertEquals(List.of(1, 2, 4), fixed.beamSource().resolve().groups().get(0).columns().stream()
                .flatMap(c -> c.owners().stream()).toList());
    }

    private static ScorePageInterpretation score() {
        var notes = List.of(note(116, 160, 0, 0, 0, 1), note(116, 198, -4, 1, 0, -1),
                note(292, 207, -6, 1, 1, -1), note(470, 188, -4, 1, 1, 1),
                note(471, 215, -7, 0, 1, -1));
        return new ScorePageInterpretation(List.of(
                new MeasureRegion(LEFT / (float) W, RIGHT / (float) W, 0, 1)), notes, 1);
    }

    private static ScoreNoteEvent note(int x, int y, int step, int beams, int dots, int stem) {
        return new ScoreNoteEvent(0, (x - LEFT) / (float) (RIGHT - LEFT), step, 0, 2, y / (float) H,
                false, dots, beams, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, beams == 0 ? 1 : 0, 1)
                .withClef(ScoreNoteEvent.CLEF_TREBLE).withStemDirection(stem);
    }

    private static byte[] ink() {
        var ink = new byte[W * H];
        Arrays.fill(ink, (byte) 255);
        for (int y = 96; y <= 160; y += 16) box(ink, 20, y - 1, 713, y + 1, (byte) 45);
        int[] xs = {116, 292, 470};
        int[] ys = {198, 207, 215};
        for (int i = 0; i < xs.length; i++) {
            int x = xs[i], y = ys[i];
            for (int ledger : i == 2 ? new int[]{179, 198, 214} : new int[]{179, 198})
                box(ink, x - 16, ledger - 1, x + 16, ledger + 1, (byte) 45);
            box(ink, x - 8, y - 5, x + 8, y + 5, (byte) 45);
            box(ink, x - 8, y, x - 6, 249, (byte) 45);
            int dot = i == 0 ? y - 10 : i == 1 ? y : y - 7;
            box(ink, x + 23, dot - 2, x + 27, dot + 2, (byte) 45);
        }
        box(ink, xs[0] - 8, 244, xs[2] - 6, 252, (byte) 45);
        box(ink, 108, 155, 124, 165, (byte) 45);
        box(ink, 123, 108, 125, 160, (byte) 45);
        box(ink, 138, 147, 142, 151, (byte) 45);
        box(ink, 462, 183, 478, 193, (byte) 45);
        box(ink, 477, 129, 479, 188, (byte) 45);
        box(ink, 491, 180, 495, 184, (byte) 45);
        return ink;
    }

    private static void box(byte[] ink, int left, int top, int right, int bottom, byte shade) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(ink, y * W + left, y * W + right + 1, shade);
    }
}
