// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class RepeatedSforzandoPianoTest {
    private static final int WIDTH = 720, HEIGHT = 360;

    @Test
    public void requiresThePrintedShapeOnBothPlanesAndAStaffColumn() {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        for (int y = 200; y <= 264; y += 16) ink(gray, 42, y, 680, y + 1);
        mark(gray, 158, 280);
        mark(gray, 344, 280);
        mark(gray, 530, 280);
        byte[] original = gray.clone();

        var staff = List.of(new PlayingTechniqueDetector.Staff(200, 264, 16, 0, 1));
        var measures = List.of(new MeasureRegion(84f / WIDTH, 278f / WIDTH, .50f, .75f),
                new MeasureRegion(280f / WIDTH, 462f / WIDTH, .50f, .75f),
                new MeasureRegion(464f / WIDTH, 660f / WIDTH, .50f, .75f));
        var notes = List.of(note(measures, 0, 184), note(measures, 1, 370), note(measures, 2, 573));
        var score = new ScorePageInterpretation(measures, notes);
        var seed = new PlayingTechniqueDetector.Word("sfp",
                154f / WIDTH, 276f / HEIGHT, 214f / WIDTH, 324f / HEIGHT);
        var words = List.of(seed);

        assertEquals(2, recover(words, score, staff, gray, original).size());
        assertEquals(0, recover(List.of(), score, staff, gray, original).size());

        for (int y = 279; y < 321; y++)
            Arrays.fill(original, y * WIDTH + 343, y * WIDTH + 397, (byte) 255);
        assertEquals(words, recover(words, score, staff, gray, original));
    }

    @Test
    public void removesOnlyThePaddingBeforeAProvedGracePrincipal() {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        for (int y = 200; y <= 264; y += 16) ink(gray, 42, y, 680, y + 1);
        mark(gray, 158, 280);
        var measures = List.of(new MeasureRegion(84f / WIDTH, 278f / WIDTH, .50f, .75f));
        var staff = List.of(new PlayingTechniqueDetector.Staff(200, 264, 16, 0, 1));
        var first = note(measures, 0, 136).withArticulations(NoteOrnament.GRACE);
        var last = note(measures, 0, 157).withArticulations(NoteOrnament.GRACE);
        var principal = note(measures, 0, 184).withStemDirection(-1);
        var score = new ScorePageInterpretation(measures, List.of(first, last, principal));
        var padded = new PlayingTechniqueDetector.Word("sfp",
                154f / WIDTH, 276f / HEIGHT, 214f / WIDTH, 324f / HEIGHT);
        var exact = new PlayingTechniqueDetector.Word("sfp",
                158f / WIDTH, 280f / HEIGHT, 210f / WIDTH, 319f / HEIGHT);
        assertEquals(List.of(exact), recover(List.of(padded), score, staff, gray, gray.clone()));
        assertEquals(List.of(padded), recover(List.of(padded), score, staff, gray, gray));
        var raw = gray.clone();
        for (int y = 291; y < 306; y++) Arrays.fill(raw, y * WIDTH + 196, y * WIDTH + 211, (byte) 255);
        assertEquals(List.of(padded), recover(List.of(padded), score, staff, gray, raw));
    }

    private static List<PlayingTechniqueDetector.Word> recover(List<PlayingTechniqueDetector.Word> words,
            ScorePageInterpretation score, List<PlayingTechniqueDetector.Staff> staff, byte[] gray, byte[] original) {
        return RepeatedSforzandoPiano.recover(words, score, staff, gray, original, WIDTH, HEIGHT);
    }

    private static ScoreNoteEvent note(List<MeasureRegion> measures, int bar, int x) {
        var range = measures.get(bar);
        return new ScoreNoteEvent(bar, (x / (float) WIDTH - range.left()) / (range.right() - range.left()),
                4, 0, 1, 232f / HEIGHT, false, 0, 1);
    }

    private static void mark(byte[] gray, int x, int y) {
        ink(gray, x + 5, y, x + 36, y + 6);
        ink(gray, x, y + 4, x + 6, y + 28);
        ink(gray, x + 4, y + 22, x + 24, y + 28);
        ink(gray, x + 18, y + 24, x + 24, y + 39);
        ink(gray, x + 29, y + 11, x + 35, y + 39);
        ink(gray, x + 33, y + 11, x + 52, y + 26);
    }

    private static void ink(byte[] gray, int left, int top, int right, int bottom) {
        for (int y = top; y < bottom; y++) Arrays.fill(gray, y * WIDTH + left, y * WIDTH + right, (byte) 36);
    }
}
