// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class NearHeadBeamedTripletsTest {
    private static final int WIDTH = 500, HEIGHT = 480;
    private static final int[] STARTS = {105, 278};

    @Test
    public void replacesTwoIndependentlyNumberedFiguresInTheirDownstemVoice() throws Exception {
        var score = score();
        var raster = page(true, true);
        var corrected = raster.clone();
        var result = NearHeadBeamedTriplets.recover(score, raster, corrected, WIDTH, HEIGHT);
        assertEquals(List.of(1, 3, 3, 3, 1, 3, 3, 3),
                result.notes().stream().map(ScoreNoteEvent::tupletDivisor).toList());
        assertEquals(-1, result.notes().get(2).stemDirection());
        assertEquals(1, result.notes().get(0).stemDirection());
    }

    @Test
    public void bothRastersRequireBothNumeralsAndContinuousOwnedRails() throws Exception {
        var score = score();
        var full = page(true, true);
        assertSame(score, NearHeadBeamedTriplets.recover(score, full, page(false, true), WIDTH, HEIGHT));
        assertSame(score, NearHeadBeamedTriplets.recover(score, page(true, false), full, WIDTH, HEIGHT));
    }

    @Test
    public void assignsTheLargeThreeToTheClosedSixteenthTriplet() throws Exception {
        var score = shortTripletScore();
        var raster = shortTripletPage(true, true, 3);
        var result = NearHeadBeamedTriplets.recover(score, raster, raster.clone(), WIDTH, HEIGHT);
        assertEquals(List.of(3, 3, 3, 1, 1, 1, 1),
                result.notes().stream().map(ScoreNoteEvent::tupletDivisor).toList());
        assertEquals(score.rests(), result.rests());
    }

    @Test
    public void preparedOnlyThreeWrongNumeralOrContinuousGroupRetainsOrdinarySixteenths() throws Exception {
        var score = shortTripletScore();
        var full = shortTripletPage(true, true, 3);
        assertSame(score, NearHeadBeamedTriplets.recover(
                score, shortTripletPage(false, true, 3), full, WIDTH, HEIGHT));
        assertSame(score, NearHeadBeamedTriplets.recover(
                score, shortTripletPage(true, true, 2), full, WIDTH, HEIGHT));
        assertSame(score, NearHeadBeamedTriplets.recover(
                score, shortTripletPage(true, false, 3), full, WIDTH, HEIGHT));
    }

    private static ScorePageInterpretation shortTripletScore() {
        var bar = new MeasureRegion(0, 1, 42f / HEIGHT, 331f / HEIGHT);
        var notes = new ArrayList<ScoreNoteEvent>();
        for (int i = 0; i < 7; i++) {
            int x = 145 + 25 * i, y = 287 - 8 * Math.min(i, 4);
            notes.add(new ScoreNoteEvent(0, x / (float) WIDTH, 4 + i, 1, 2, y / (float) HEIGHT,
                    false, 0, 2, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0).withStemDirection(-1));
        }
        return new ScorePageInterpretation(List.of(bar), notes).withRests(
                List.of(new ScoreRestEvent(0, .22f, 280f / HEIGHT, .035f, 1, 2, .5)));
    }

    private static byte[] shortTripletPage(boolean printNumeral, boolean cut, int digit) throws Exception {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        for (int i = 0; i < 7; i++) {
            int x = 145 + 25 * i, y = 287 - 8 * Math.min(i, 4);
            fill(gray, x - 8, x + 8, y - 4, y + 4, (byte) 0);
            int tip = i < 3 ? 357 - 9 * i : 330;
            fill(gray, x - 9, x - 7, y, tip, (byte) 95);
        }
        for (int x = 136; x <= (cut ? 188 : 213); x++) {
            int tip = Math.round(357 - (x - 136) * .36f);
            fill(gray, x, x, tip - 7, tip, (byte) 0);
            fill(gray, x, x, tip - 21, tip - 14, (byte) 0);
        }
        fill(gray, 211, 288, 323, 330, (byte) 0);
        fill(gray, 211, 288, 309, 316, (byte) 0);
        if (printNumeral) {
            var glyph = CurledTupletThreeTest.glyph(digit, 24, 0, .15f, .8f);
            for (int y = 0; y < glyph.height(); y++)
                for (int x = 0; x < glyph.width(); x++)
                    gray[(230 + y) * WIDTH + 170 - glyph.width() / 2 + x] =
                            glyph.gray()[(glyph.top() + y) * 100 + glyph.left() + x];
        }
        return gray;
    }

    private static ScorePageInterpretation score() {
        var notes = new ArrayList<ScoreNoteEvent>();
        for (int first : STARTS) {
            notes.add(note(first, 242, 1));
            notes.add(note(first, 260, -1));
            notes.add(note(first + 43, 281, 0));
            notes.add(note(first + 86, 261, -1));
        }
        var bar = new MeasureRegion(0, 1, 45f / HEIGHT, 402f / HEIGHT);
        return new ScorePageInterpretation(List.of(bar), notes);
    }

    private static ScoreNoteEvent note(int x, int y, int direction) {
        return new ScoreNoteEvent(0, x / (float) WIDTH, 9, 1, 2, y / (float) HEIGHT,
                false, 0, 1, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0)
                .withStemDirection(direction);
    }

    private static byte[] page(boolean secondDigit, boolean secondRail) throws Exception {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        for (int i = 0; i < STARTS.length; i++) {
            int left = STARTS[i];
            for (int column = 0; column < 3; column++) {
                int x = left + 43 * column, y = column == 1 ? 281 : 260 + column / 2;
                fill(gray, x - 8, x + 8, y - 4, y + 4, (byte) 0);
                fill(gray, x - 11, x - 9, y, 336, (byte) 192);
            }
            fill(gray, left - 11, left + 77, 331, 339, (byte) 0);
            if (i == 1 && !secondRail)
                fill(gray, left + 14, left + 20, 331, 339, (byte) 255);
            if (i == 0 || secondDigit) {
                var glyph = CurledTupletThreeTest.glyph(3, 16, 0, .15f, .8f);
                for (int y = 0; y < glyph.height(); y++)
                    for (int x = 0; x < glyph.width(); x++)
                        gray[(235 + y) * WIDTH + left + 43 - glyph.width() / 2 + x] =
                                glyph.gray()[(glyph.top() + y) * 100 + glyph.left() + x];
            }
        }
        return gray;
    }

    private static void fill(byte[] gray, int left, int right, int top, int bottom, byte shade) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(gray, y * WIDTH + left, y * WIDTH + right + 1, shade);
    }
}
