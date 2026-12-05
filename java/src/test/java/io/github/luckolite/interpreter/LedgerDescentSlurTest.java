// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.Test;

public final class LedgerDescentSlurTest {
    private static final int WIDTH = 300, HEIGHT = 250;
    private static final int START_X = 72, GAP = 16, FLOOR = 192;

    @Test public void readsBothCompactAndWidelySpacedLedgerDescents() {
        for (int end : new int[]{128, 226}) {
            var prepared = raster(end, true, 255);
            var original = raster(end, true, 179);
            var found = detect(prepared, original, end, 1);
            assertEquals(1, found.size());
            assertEquals(0, found.get(0).start().noteIndex());
            assertEquals(1, found.get(0).end().noteIndex());
            assertEquals(ScoreSlurSpan.Placement.ABOVE, found.get(0).placement());
        }
    }

    @Test public void requiresTheContourInBothPlanesAndTheDottedAttack() {
        int end = 128;
        var glyphs = raster(end, true, 255);
        var withoutSlur = raster(end, false, 255);
        assertTrue(detect(glyphs, withoutSlur, end, 1).isEmpty());
        assertTrue(detect(withoutSlur, glyphs, end, 1).isEmpty());
        assertTrue(detect(glyphs, glyphs.clone(), end, 0).isEmpty());
    }

    private static List<ScoreSlurPages.Span> detect(byte[] prepared, byte[] original, int end, int dots) {
        var notes = List.of(note(START_X, 14, dots), note(end, 12, 0));
        var track = StaffPitchTrack.fromVerifiedSamples(
                List.of(new float[] {0, FLOOR, GAP}, new float[] {WIDTH - 1, FLOOR, GAP}));
        var heads = List.of(new PrintedSlurOwners.Head(0, START_X, 80, 0, 1, 0, 0, 88),
                new PrintedSlurOwners.Head(1, end, 96, 0, 1, 0, 15120, 85));
        var frame = new PrintedSlurPageCapture.Frame<>(0, 0, WIDTH - 1, HEIGHT - 1, track, heads);
        return DetachedLedgerSlurComponents.recoverLedgerPairs(ScoreSlurSource.empty(notes.size()), notes, 0,
                prepared, original, WIDTH, HEIGHT, List.of(frame), Set.of()).spans();
    }

    private static ScoreNoteEvent note(int x, int step, int dots) {
        return new ScoreNoteEvent(0, x / (float) WIDTH, step, 0, 1,
                (FLOOR - step * (GAP / 2f)) / HEIGHT, false, dots, 0,
                ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 1).withStemDirection(-1);
    }

    private static byte[] raster(int end, boolean ribbon, int paper) {
        var gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) paper);
        for (int y = FLOOR - 4 * GAP; y <= FLOOR; y += GAP)
            Arrays.fill(gray, y * WIDTH + 12, y * WIDTH + WIDTH - 12, (byte) 20);
        paintHead(gray, START_X, 80);
        paintHead(gray, end, 96);
        if (ribbon) {
            for (int x = START_X; x <= end; x++) {
                double t = (x - START_X) / (double) (end - START_X);
                int y = (int) Math.round(65 + 16 * t - 50 * t * (1 - t));
                gray[y * WIDTH + x] = 20;
                gray[(y + 1) * WIDTH + x] = 20;
            }
        }
        return gray;
    }

    private static void paintHead(byte[] gray, int center, int y) {
        for (int rail = y; rail < FLOOR - 4 * GAP; rail += GAP)
            Arrays.fill(gray, rail * WIDTH + center - 12, rail * WIDTH + center + 13, (byte) 20);
        for (int dy = -7; dy <= 7; dy++)
            for (int dx = -9; dx <= 9; dx++)
                if (dx * dx / 81f + dy * dy / 49f <= 1)
                    gray[(y + dy) * WIDTH + center + dx] = 20;
        for (int dy = 0; dy < 47; dy++) gray[(y + dy) * WIDTH + center - 9] = 20;
    }
}
