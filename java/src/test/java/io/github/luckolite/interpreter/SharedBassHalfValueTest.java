// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class SharedBassHalfValueTest {
    private static final int W = 460, H = 400, LEFT = 40, RIGHT = 420;
    private static final int QUARTER = 223, UPPER = 250, LOWER = 247;
    private static final int QY = 233, UY = 230, LY = 256;
    private static final List<MeasureRegion> BARS =
            List.of(new MeasureRegion(LEFT / (float) W, RIGHT / (float) W, .09f, .99f));
    private static final List<ScoreNoteEvent> NOTES = List.of(
            note(QUARTER, QY, 11, 1, 1), note(LOWER, LY, 9, 2, -1), note(UPPER, UY, 11, 4, 0));

    @Test
    public void repairsOnlyTheHollowVoiceOnTheSharedDownstem() {
        var prepared = page(255);
        var shadowed = page(222);
        var result = recover(prepared, shadowed);
        assertEquals(NOTES.get(0), result.get(0));
        assertEquals(NOTES.get(1), result.get(1));
        assertEquals(NOTES.get(2).withBeamAndStem(0, -1, 2), result.get(2));
    }

    @Test
    public void missingSharedShaftOrMissingHollowInEitherPlaneRejectsTheRewrite() {
        var prepared = page(255);
        var raw = page(222);
        for (int[] rect : List.of(new int[]{232, 268, 240, 330}, new int[]{242, 218, 262, 242})) {
            var erased = prepared.clone();
            box(erased, rect[0], rect[1], rect[2], rect[3], 255);
            assertSame(NOTES, recover(erased, raw));
            erased = raw.clone();
            box(erased, rect[0], rect[1], rect[2], rect[3], 222);
            assertSame(NOTES, recover(prepared, erased));
        }
    }

    private static List<ScoreNoteEvent> recover(byte[] gray, byte[] raw) {
        return OmrScoreInterpreter.restoreSharedBassHalfValue(NOTES, BARS, gray, raw, W, H);
    }

    private static ScoreNoteEvent note(int x, int y, int step, int beats, int stem) {
        return new ScoreNoteEvent(0, (x - LEFT) / (float) (RIGHT - LEFT), step, 1, 2,
                y / (float) H, false, 0, 0, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, beats)
                .withClef(ScoreNoteEvent.CLEF_BASS).withStemDirection(stem);
    }

    private static byte[] page(int paper) {
        byte[] ink = new byte[W * H];
        Arrays.fill(ink, (byte) paper);
        box(ink, 232, QY - 52, 233, QY, 30);
        box(ink, 236, UY + 2, 237, LY + 69, 30);
        oval(ink, QUARTER, QY, false);
        oval(ink, UPPER, UY, true);
        oval(ink, LOWER, LY, true);
        return ink;
    }

    private static void oval(byte[] ink, int x, int y, boolean hollow) {
        for (int dy = -11; dy <= 11; dy++) {
            for (int dx = -14; dx <= 14; dx++) {
                float area = dx * dx / 169f + dy * dy / 100f;
                if (area <= 1 && (!hollow || area >= .43f))
                    ink[(y + dy) * W + x + dx] = 37;
            }
        }
    }

    private static void box(byte[] ink, int left, int top, int right, int bottom, int value) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(ink, y * W + left, y * W + right + 1, (byte) value);
    }
}
