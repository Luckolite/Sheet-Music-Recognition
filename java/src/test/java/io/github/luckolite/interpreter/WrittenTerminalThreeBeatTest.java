// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.Test;
import static org.junit.Assert.*;

public class WrittenTerminalThreeBeatTest {
    private static final int WIDTH = 500, HEIGHT = 400, GAP = 12;
    private static final int LEFT = 370, RIGHT = 468, HEAD = 403;
    private static final float POSITION = (HEAD - LEFT) / (float) (RIGHT - LEFT);
    private static final List<MeasureRegion> BARS = List.of(
            new MeasureRegion(.15f, .724f, .215f, .815f),
            new MeasureRegion(LEFT / (float) WIDTH, RIGHT / (float) WIDTH, .215f, .815f));

    private static void ink(byte[] gray, int left, int top, int right, int bottom, byte value) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(gray, y * WIDTH + left, y * WIDTH + right + 1, value);
    }

    private static byte[] raster() {
        var gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        for (int bottom : new int[] {144, 324}) {
            for (int line = 0; line < 5; line++) {
                int y = bottom - line * GAP;
                ink(gray, 75, y, 469, y, (byte) 0);
            }
            for (int step : new int[] {3, 5}) {
                int y = bottom - step * GAP / 2;
                ink(gray, HEAD - 6, y - 4, HEAD + 6, y + 4, (byte) 0);
                ink(gray, HEAD - 4, y - 2, HEAD + 3, y + 2, (byte) 255);
                ink(gray, HEAD + 13, y - 2, HEAD + 17, y + 2, (byte) 0);
            }
        }
        ink(gray, 366, 96, 367, 324, (byte) 0);
        ink(gray, 459, 96, 460, 324, (byte) 0);
        ink(gray, 464, 96, 469, 324, (byte) 0);
        return gray;
    }

    private static ScorePageInterpretation score(boolean leadingRest) {
        var notes = new ArrayList<ScoreNoteEvent>();
        for (int lane = 0; lane < 2; lane++)
            for (int step : new int[] {3, 5}) {
                float y = (144 + lane * 180 - step * GAP / 2f) / HEIGHT;
                var note = new ScoreNoteEvent(1, POSITION, step, lane, 2, y,
                        false, 1, 0, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 2).withStemDirection(1);
                notes.add(leadingRest ? note.withLeadingRest(1) : note);
            }
        var fermata = new ScoreExpressiveEvent("fermata", ScoreExpressiveEvent.Kind.FERMATA,
                Optional.empty(), Optional.empty(), ScoreExpressiveEvent.Scope.UNRESOLVED, 0, 2,
                Optional.of("printed-attack:1:0:2:" + Float.floatToIntBits(POSITION)),
                ScoreExpressiveEvent.Strength.UNSPECIFIED, "fermata",
                List.of(new ScoreExpressiveEvent.Evidence(
                        "fermata-raw-ink", 0, HEAD / (float) WIDTH, 0, 2, "fermata")));
        return new ScorePageInterpretation(BARS, notes).withExpressiveEvents(List.of(fermata));
    }

    @Test
    public void simultaneousFinalDottedHalfChordsCloseOnBothLanes() {
        byte[] gray = raster();
        var score = score(false);
        float[] spans = {4, 4};
        WrittenThreeBeatSpans.apply(score, gray, gray, WIDTH, HEIGHT, spans);
        assertArrayEquals(new float[] {4, 3}, spans, 0);
        for (var note : score.notes())
            assertEquals(0, ScoreNoteTiming.beatInMeasure(note, score.notes(), spans[1]), 0);
    }

    @Test
    public void aRealLateAttackRetainsWrittenLeadingQuarterRest() {
        byte[] gray = raster();
        var score = score(true);
        float[] spans = {4, 4};
        WrittenThreeBeatSpans.apply(score, gray, gray, WIDTH, HEIGHT, spans);
        assertArrayEquals(new float[] {4, 4}, spans, 0);
        for (var note : score.notes())
            assertEquals(1, ScoreNoteTiming.beatInMeasure(note, score.notes(), spans[1]), 0);
    }

    @Test
    public void sourceKeepsAVisibleLeadingRestEvenWhenItsPreparedCopyLostIt() {
        byte[] gray = raster(), source = gray.clone();
        // A short zigzag between the rails occupies the slot ahead of the upper chord.
        ink(source, 382, 108, 385, 113, (byte) 0);
        ink(source, 380, 114, 383, 119, (byte) 0);
        ink(source, 381, 120, 385, 126, (byte) 0);
        ink(source, 380, 127, 383, 131, (byte) 0);
        float[] spans = {4, 4};
        WrittenThreeBeatSpans.apply(score(false), gray, source, WIDTH, HEIGHT, spans);
        assertArrayEquals(new float[] {4, 4}, spans, 0);
    }

    @Test
    public void anOrdinaryBarlineDoesNotProveAClosingClock() {
        byte[] gray = raster();
        ink(gray, 464, 96, 469, 324, (byte) 255);
        float[] spans = {4, 4};
        WrittenThreeBeatSpans.apply(score(false), gray, gray, WIDTH, HEIGHT, spans);
        assertArrayEquals(new float[] {4, 4}, spans, 0);
    }
}
