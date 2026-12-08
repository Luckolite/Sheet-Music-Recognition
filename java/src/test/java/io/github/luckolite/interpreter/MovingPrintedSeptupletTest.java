// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class MovingPrintedSeptupletTest {
    private static final int WIDTH = 410, HEIGHT = 365;
    private static final int[] X = {90, 121, 153, 184, 215, 246, 275};
    private static final int[] Y = {185, 185, 175, 185, 195, 205, 215};

    private static byte[] engraving() {
        byte[] pixels = new byte[WIDTH * HEIGHT];
        Arrays.fill(pixels, (byte) 250);
        for (int top : new int[]{120, 250})
            for (int line = 0; line < 5; line++)
                fill(pixels, top + line * 20, 20, 388, 45);
        for (int i = 0; i < X.length; i++) {
            int x = X[i], y = Y[i];
            for (int line = y - 5; line <= y + 5; line++)
                fill(pixels, line, x - 6, x + 8, 12);
            for (int line = 100; line <= y; line++)
                fill(pixels, line, x + 8, x + 10, 48);
        }
        for (int row = 100; row <= 110; row++) fill(pixels, row, X[0] + 8, X[6] + 10, 12);
        for (int row = 119; row <= 130; row++) fill(pixels, row, X[0] + 8, X[6] + 10, 12);
        for (int row = 209; row <= 213; row++) fill(pixels, row, X[3] - 8, X[3] + 6, 22);
        for (int row = 214; row <= 229; row++) {
            int end = X[3] + 6 - (row - 214) / 2;
            fill(pixels, row, end - 4, end, 22);
        }
        return pixels;
    }

    private static List<ScoreNoteEvent> decode(byte[] prepared, byte[] source) {
        var notes = new ArrayList<ScoreNoteEvent>();
        for (int i = 0; i < X.length; i++) {
            int beams = i == 6 ? 0 : i % 2 == 0 ? 2 : 1;
            var event = new ScoreNoteEvent(0, X[i] / (float) WIDTH, (200 - Y[i]) / 10, 0, 2,
                    Y[i] / (float) HEIGHT, false, 0, beams,
                    ScoreNoteEvent.ACCIDENTAL_FROM_KEY, i == 6 ? 1 : 0);
            notes.add(event.withStemDirection(i == 6 ? 0 : 1));
        }
        var bar = new MeasureRegion(0, 1, .1f, .94f);
        return TripletRhythmDetector.withRests(notes, List.of(), List.of(bar),
                prepared, source, WIDTH, HEIGHT).notes();
    }

    private static void fill(byte[] pixels, int row, int left, int right, int shade) {
        Arrays.fill(pixels, row * WIDTH + left, row * WIDTH + right + 1, (byte) shade);
    }

    @Test
    public void sevenVaryingPitchesShareOneBeatAndLoseStaleQuarterOverride() {
        var prepared = engraving();
        var notes = decode(prepared, prepared.clone());
        assertEquals(X.length, notes.size());
        for (var note : notes) {
            assertEquals(7, note.tupletDivisor());
            assertEquals(4, note.tupletNormalNotes());
            assertEquals(2, note.beamCount());
            assertEquals(1d / 7, ScoreNoteTiming.writtenDurationBeats(note), 1e-6);
        }
    }

    @Test
    public void eachPlaneMustHaveTheNumeralAndBothContinuousRails() {
        var prepared = engraving();
        var noNumeral = prepared.clone();
        for (int row = 208; row <= 230; row++) fill(noNumeral, row, X[3] - 10, X[3] + 8, 250);
        var splitRail = prepared.clone();
        for (int row = 99; row <= 111; row++) fill(splitRail, row, X[3] + 10, X[4], 250);
        assertNoSeptuplet(decode(prepared, noNumeral));
        assertNoSeptuplet(decode(noNumeral, prepared));
        assertNoSeptuplet(decode(prepared, splitRail));
        assertNoSeptuplet(decode(splitRail, prepared));
    }

    @Test
    public void sixShaftProofChecksTheConnectionAfterTheFifthShaft() {
        var pixels = new byte[WIDTH * HEIGHT];
        Arrays.fill(pixels, (byte) 250);
        float[] x = {90, 121, 153, 184, 215, 246};
        float[] y = {60, 60, 60, 60, 60, 60};
        for (float headX : x)
            for (int row = 60; row <= 132; row++)
                fill(pixels, row, (int) headX - 13, (int) headX - 11, 0);
        for (int row = 111; row <= 119; row++) fill(pixels, row, 77, 235, 0);
        for (int row = 124; row <= 132; row++) fill(pixels, row, 77, 235, 0);
        assertTrue(CrossStaffSextuplets.sameStaffRails(pixels, WIDTH, HEIGHT, x, y, 20));
        for (int row = 124; row <= 132; row++) fill(pixels, row, 205, 206, 250);
        assertFalse(CrossStaffSextuplets.sameStaffRails(pixels, WIDTH, HEIGHT, x, y, 20));
    }
    private static void assertNoSeptuplet(List<ScoreNoteEvent> notes) {
        assertTrue(notes.stream().noneMatch(n -> n.tupletDivisor() == 7));
    }
}
