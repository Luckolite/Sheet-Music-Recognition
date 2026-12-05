// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class OpposedOpeningChordVoicesTest {
    private static final int W = 720, H = 340, LEFT = 40, RIGHT = 660;

    @Test
    public void preservesTheIndependentOpeningAndReplyAttacks() {
        var input = page();
        byte[] source = ink();
        var fixed = OpposedOpeningChordVoices.capture(input, source, source.clone(), W, H, 0);
        assertEquals(input.notes(), fixed.notes());
        assertEquals(input.rests(), fixed.rests());
        assertEquals(2, fixed.beamSource().groups().size());
        double[] onset = {0, 0, 0, .25, .5, .75, .75};
        double[] duration = {.75, .75, .25, .25, .25, .5, .5};
        try (var t = ScoreNoteTiming.beginTimingSession(fixed)) {
            for (int i = 0; i < onset.length; i++) {
                var note = fixed.notes().get(i);
                assertEquals(onset[i], ScoreNoteTiming.beatInMeasure(note, fixed.notes(), 4), 0);
                assertEquals(duration[i], ScoreNoteTiming.resolvedWrittenDurationBeats(note, fixed.notes(), 4), 0);
            }
        }
        var beam = fixed.beamSource();
        var partial = fixed.withBeamSource(new ScoreBeamSource(beam.groups().subList(0, 1),
                beam.detachedColumns(), beam.noteOrigins()));
        assertTrue(OpposedOpeningChordVoices.onsets(partial).isEmpty());
    }

    @Test
    public void requiresBothRailsAndSeparateOpeningShaftsInTheOriginal() {
        var input = page();
        var source = ink();
        var missing = source.clone();
        for (int y = 169; y <= 178; y++) Arrays.fill(missing, y * W + 94, y * W + 178, (byte) 255);
        assertSame(input, OpposedOpeningChordVoices.capture(input, source, missing, W, H, 0));
        var shared = source.clone();
        for (int y = 120; y < 169; y++) {
            shared[y * W + 86] = (byte) 255;
            shared[y * W + 80] = 55;
        }
        assertSame(input, OpposedOpeningChordVoices.capture(input, source, shared, W, H, 0));
    }

    @Test
    public void recoversTwoRailsWithAProcessSmudgeOnlyWhenBothRailsAreVisibleElsewhere() throws Exception {
        var proof = OpposedOpeningChordVoices.class.getDeclaredMethod("smudgedTwoRails",
                byte[].class, int.class, int.class, PairedTremoloInk.Stem.class,
                PairedTremoloInk.Stem.class, float.class);
        proof.setAccessible(true);
        var first = new PairedTremoloInk.Stem(86, 120, 189);
        var last = new PairedTremoloInk.Stem(164, 128, 189);
        byte[] source = new byte[W * H];
        Arrays.fill(source, (byte) 255);
        for (int y = 169; y <= 189; y++) {
            if (y <= 178 || y >= 181) Arrays.fill(source, y * W + 86, y * W + 165, (byte) 55);
            else Arrays.fill(source, y * W + 112, y * W + 140, (byte) 55);
        }
        assertEquals(true, proof.invoke(null, source, W, H, first, last, 17f));
        var singleThickBand = source.clone();
        for (int y = 179; y <= 180; y++)
            Arrays.fill(singleThickBand, y * W + 86, y * W + 165, (byte) 55);
        assertEquals(false, proof.invoke(null, singleThickBand, W, H, first, last, 17f));
        for (int y = 169; y <= 178; y++) Arrays.fill(source, y * W + 86, y * W + 165, (byte) 255);
        assertEquals(false, proof.invoke(null, source, W, H, first, last, 17f));
    }

    private static ScorePageInterpretation page() {
        var notes = List.of(note(70, 92, 9, 1, 1, 1, 0), note(72, 160, 1, 1, 1, 1, 0),
                note(95, 120, 6, 2, -1, 0, 0), note(143, 110, 7, 2, -1, 0, 0),
                note(196, 133, 4, 2, -1, 0, 0), note(259, 126, 5, 1, 1, 0, 1),
                note(260, 168, 0, 1, 1, 0, 1));
        var score = new ScorePageInterpretation(List.of(
                new MeasureRegion(LEFT / (float) W, RIGHT / (float) W, .16f, .92f)), notes);
        return score.withRests(List.of(new ScoreRestEvent(0, .54f, .36f, .03f, 0, 2, .25),
                new ScoreRestEvent(0, .66f, .36f, .03f, 0, 2, .75)));
    }

    private static ScoreNoteEvent note(int x, int y, int step, int beams, int stem, int dots, int after) {
        return new ScoreNoteEvent(0, (x - LEFT) / (float) (RIGHT - LEFT), step, 0, 2,
                y / (float) H, false, dots, beams, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0, 1,
                after, 0, 30, false, 0, false, 0, 0, 1, stem);
    }

    private static byte[] ink() {
        var out = new byte[W * H];
        Arrays.fill(out, (byte) 255);
        for (int x = 80; x <= 269; x++) {
            int y = 42 + Math.round((x - 80) * 24f / 189);
            for (int dy = 0; dy < 9; dy++) out[(y + dy) * W + x] = 55;
        }
        for (int y = 42; y <= 160; y++) out[y * W + 80] = 55;
        for (int y = 66; y <= 168; y++) out[y * W + 269] = 55;
        for (int y = 120; y <= 189; y++) out[y * W + 86] = 55;
        for (int y = 110; y <= 189; y++) out[y * W + 134] = 55;
        for (int y = 133; y <= 189; y++) out[y * W + 187] = 55;
        for (int y = 169; y <= 189; y++) {
            if (y <= 178 || y >= 181) Arrays.fill(out, y * W + 86, y * W + 188, (byte) 55);
        }
        return out;
    }
}
