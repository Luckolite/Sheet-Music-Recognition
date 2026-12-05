// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class LowerChordRailAliasTest {
    private static final int WIDTH = 400, HEIGHT = 340;
    private static final int LEFT = 50, RIGHT = 350;
    private static final int[] SHAFT_COLUMNS = {140, 205, 262};
    private static final MeasureRegion BAR =
            new MeasureRegion(LEFT / (float) WIDTH, RIGHT / (float) WIDTH, .2f, .9f);

    @Test
    public void removesOnlyTheFalseLedgerReadingOnTheRail() {
        var ink = ink();
        var notes = notes();
        assertEquals(notes.subList(0, 7), remove(notes, ink, ink.clone()));
    }

    @Test
    public void requiresTheRailAndTheOuterShaftInBothPlanes() {
        var ink = ink();
        var notes = notes();
        var erased = ink.clone();
        fill(erased, 210, 231, 235, 251, 255);
        assertEquals(notes, remove(notes, ink, erased));
        assertEquals(notes, remove(notes, erased, ink));
        erased = ink.clone();
        fill(erased, 247, 188, 257, 231, 255);
        assertEquals(notes, remove(notes, ink, erased));
    }

    @Test
    public void preservesAnIndependentStrokeAndTheDetachedOpeningLedgerHead() {
        var ink = ink();
        var notes = notes();
        var independent = ink.clone();
        fill(independent, 194, 236, 197, 282, 0);
        assertEquals(notes, remove(notes, ink, independent));
        assertEquals(notes, remove(notes, independent, ink));
        assertEquals(notes.subList(0, 7),
                remove(notes.subList(0, 7), ink, ink));
    }

    private static List<ScoreNoteEvent> remove(List<ScoreNoteEvent> notes, byte[] prepared, byte[] raw) {
        return SixteenthBeamRailAlias.removeSharedShaftAliases(
                notes, List.of(BAR), prepared, raw, WIDTH, HEIGHT);
    }

    private static List<ScoreNoteEvent> notes() {
        var notes = new ArrayList<ScoreNoteEvent>();
        notes.add(note(79, 263, -4, 1, 1));
        for (int i = 0; i < SHAFT_COLUMNS.length; i++) {
            int x = SHAFT_COLUMNS[i], y = i == 1 ? 178 : 198, step = i == 1 ? 5 : 3;
            notes.add(note(x, y, step, 1, -1));
            notes.add(note(x + 1, y - 40, step + 4, 1, -1));
        }
        notes.add(note(205, 241, -2, 1, 0));
        return notes;
    }

    private static ScoreNoteEvent note(int x, int y, int step, int beams, int stem) {
        return new ScoreNoteEvent(0, (x - LEFT) / (float) (RIGHT - LEFT), step,
                1, 2, y / (float) HEIGHT, false, 0, beams, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 1)
                .withClef(ScoreNoteEvent.CLEF_BASS).withStemDirection(stem);
    }

    private static byte[] ink() {
        byte[] ink = new byte[WIDTH * HEIGHT];
        Arrays.fill(ink, (byte) 255);
        fill(ink, 130, 235, 253, 247, 0);
        for (int i = 0; i < SHAFT_COLUMNS.length; i++) {
            int x = SHAFT_COLUMNS[i], y = i == 1 ? 178 : 198;
            fill(ink, x - 10, y - 40, x - 8, 246, 0);
            fill(ink, x - 10, y - 6, x + 6, y + 5, 0);
            fill(ink, x - 10, y - 46, x + 6, y - 35, 0);
        }
        fill(ink, 67, 261, 90, 263, 0);
        fill(ink, 74, 257, 83, 270, 0);
        return ink;
    }

    private static void fill(byte[] ink, int left, int top, int right, int bottom, int shade) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(ink, y * WIDTH + left, y * WIDTH + right + 1, (byte) shade);
    }
}
