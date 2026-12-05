// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.Test;

public final class PrintedBeamCompletionTest {
    private static final int WIDTH = 240;
    private static final int HEIGHT = 180;
    private static final List<PlayingTechniqueDetector.Staff> STAFFS =
            List.of(new PlayingTechniqueDetector.Staff(49, 113, 16, 0, 1));

    @Test
    public void appendsTheOpticallyConnectedFourthColumn() {
        var score = incompleteQuartet();
        var ink = raster();
        var result = PrintedBeamCompletion.apply(score, ink, ink.clone(), WIDTH, HEIGHT, STAFFS);
        assertEquals(List.of(3, 3, 3), result.beamSource().groups().get(0).bridges());
        assertEquals(score, result.withBeamSource(score.beamSource()));
    }

    @Test
    public void needsTheFinalRailInBothRasters() {
        var score = incompleteQuartet();
        var intact = raster();
        var erased = intact.clone();
        fill(erased, 163, 181, 24, 47, 255);
        assertSame(score, PrintedBeamCompletion.apply(score, intact, erased, WIDTH, HEIGHT, STAFFS));
        assertSame(score, PrintedBeamCompletion.apply(score, erased, intact, WIDTH, HEIGHT, STAFFS));
    }

    private static ScorePageInterpretation incompleteQuartet() {
        var bar = new MeasureRegion(15f / WIDTH, 232f / WIDTH, 16f / HEIGHT, 147f / HEIGHT);
        var notes = new ArrayList<ScoreNoteEvent>();
        var origins = new ArrayList<Optional<ScoreBeamSource.Anchor>>();
        var columns = new ArrayList<ScoreBeamSource.Column>();
        for (int i = 0; i < 4; i++) {
            int x = headX(i), y = headY(i);
            notes.add(new ScoreNoteEvent(0, (x - 15f) / 217, (113 - y) / 8, 0, 1, y / (float) HEIGHT,
                    false, 0, 2, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0).withStemDirection(1));
            var owner = new ScoreBeamSource.Anchor(0, i);
            origins.add(Optional.of(owner));
            if (i < 3) columns.add(new ScoreBeamSource.Column(List.of(owner)));
        }
        var source = new ScoreBeamSource(List.of(new ScoreBeamSource.Group(
                "first-three", columns, List.of(3, 3), List.of())), List.of(), origins);
        return new ScorePageInterpretation(List.of(bar), notes, 0, List.of(), List.of(), List.of(), List.of())
                .withBeamSource(source);
    }

    private static int headX(int index) {
        return 39 + 51 * index;
    }

    private static int headY(int index) {
        return 103 - 7 * index;
    }

    private static byte[] raster() {
        var ink = new byte[WIDTH * HEIGHT];
        Arrays.fill(ink, (byte) 255);
        for (int y = 49; y <= 113; y += 16) fill(ink, 15, 231, y, y, 0);
        for (int i = 0; i < 4; i++) {
            int x = headX(i), y = headY(i);
            fill(ink, x - 7, x + 7, y - 4, y + 4, 0);
            fill(ink, x + 8, x + 10, 28, y, 0);
        }
        fill(ink, headX(0) + 8, headX(3) + 10, 26, 32, 0);
        fill(ink, headX(0) + 8, headX(3) + 10, 40, 46, 0);
        return ink;
    }

    private static void fill(byte[] raster, int left, int right, int top, int bottom, int value) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(raster, y * WIDTH + left, y * WIDTH + right + 1, (byte) value);
    }
}
