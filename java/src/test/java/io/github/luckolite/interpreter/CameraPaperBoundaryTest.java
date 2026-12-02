// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

public class CameraPaperBoundaryTest {
    private static final int WIDTH = 640;
    private static final int HEIGHT = 800;

    @Test
    public void masksOnlyExteriorOfVisiblePaperWithoutChangingSourceCoordinates() {
        byte[] labels = new byte[WIDTH * HEIGHT];
        byte[] gray = new byte[labels.length];
        byte[] corrected = new byte[labels.length];
        Arrays.fill(gray, (byte) 95);
        Arrays.fill(corrected, (byte) 130);
        Arrays.fill(labels, (byte) 4);
        drawPaper(gray, y -> 60 + y / 45, y -> 580 + y / 45);
        for (int y = 240; y <= 600; y += 90) {
            for (int line = y; line < y + 30; line += 6)
                Arrays.fill(gray, line * WIDTH + 110, line * WIDTH + 450, (byte) 25);
        }
        byte[] originalGray = gray.clone();
        byte[] originalLabels = labels.clone();
        byte[] originalCorrected = corrected.clone();

        var boundary = CameraPaperBoundary.detect(gray, WIDTH, HEIGHT);
        assertNotNull(boundary);
        boundary.maskOutside(labels, gray, corrected, WIDTH, HEIGHT);

        for (int y = 72; y < HEIGHT - 68; y++) {
            int left = y * WIDTH + 60 + y / 45;
            int right = y * WIDTH + 580 + y / 45;
            assertArrayEquals(Arrays.copyOfRange(originalGray, left, right),
                    Arrays.copyOfRange(gray, left, right));
            assertArrayEquals(Arrays.copyOfRange(originalLabels, left, right),
                    Arrays.copyOfRange(labels, left, right));
            assertArrayEquals(Arrays.copyOfRange(originalCorrected, left, right),
                    Arrays.copyOfRange(corrected, left, right));
        }
        assertEquals(0, labels[WIDTH * 340 + 20]);
        assertEquals(255, gray[WIDTH * 340 + 20] & 255);
        assertEquals(255, corrected[WIDTH * 340 + 20] & 255);
    }

    @Test
    public void preservesWhiteScansAndStrongPerspective() {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        for (int y = 240; y < 650; y += 10)
            Arrays.fill(gray, y * WIDTH + 110, y * WIDTH + 500, (byte) 25);
        assertRefused(gray);

        Arrays.fill(gray, (byte) 90);
        drawPaper(gray, y -> 155 - y / 5, y -> 500 + y / 9);
        assertRefused(gray);
    }

    @Test
    public void requiresExteriorNotesAndPreservesIndependentInteriorEvidence() {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 95);
        drawPaper(gray, y -> 60 + y / 45, y -> 580 + y / 45);
        var boundary = CameraPaperBoundary.detect(gray, WIDTH, HEIGHT);
        assertNotNull(boundary);

        List<MeasureRegion> measures = List.of(new MeasureRegion(0, 1, 0, 1));
        List<ScoreNoteEvent> printed = new ArrayList<>();
        for (int i = 0; i < 30; i++)
            printed.add(new ScoreNoteEvent(0, .2f + i * .02f, 1, 0, 1, .45f, false, 0));
        for (int i = 0; i < 8; i++)
            printed.add(new ScoreNoteEvent(0, .2f + i * .02f, 1, 0, 1, .62f, false, 0));
        List<ScoreNoteEvent> withNoise = new ArrayList<>(printed);
        for (int i = 0; i < 10; i++)
            withNoise.add(new ScoreNoteEvent(0, .03f, 1, 0, 1, .2f + i * .02f, false, 0));
        var clean = new ScorePageInterpretation(measures, printed);
        var noisy = new ScorePageInterpretation(measures, withNoise);
        var trimmed = new ScorePageInterpretation(measures, printed.subList(0, 30));

        assertFalse(boundary.hasExteriorNotes(clean));
        assertTrue(boundary.hasExteriorNotes(noisy));
        assertTrue(boundary.preservesInterior(noisy, clean));
        assertFalse(boundary.preservesInterior(noisy, trimmed));
    }

    @Test
    public void retryRetainsAliasedRastersAndNeverChangesTheFirstPass() {
        byte[] gray = new byte[WIDTH * HEIGHT];
        byte[] labels = new byte[gray.length];
        Arrays.fill(gray, (byte) 95);
        Arrays.fill(labels, (byte) 4);
        drawPaper(gray, y -> 60 + y / 45, y -> 580 + y / 45);
        byte[] originalGray = gray.clone(), originalLabels = labels.clone();
        var paper = CameraPaperBoundary.detect(gray, WIDTH, HEIGHT);
        assertNotNull(paper);

        var measures = List.of(new MeasureRegion(0, 1, 0, 1));
        var retained = new ArrayList<ScoreNoteEvent>();
        for (int i = 0; i < 24; i++)
            retained.add(new ScoreNoteEvent(0, .2f + i * .02f, 1, 0, 1, .45f, false, 0));
        var noisy = new ArrayList<>(retained);
        for (int i = 0; i < 10; i++)
            noisy.add(new ScoreNoteEvent(0, .03f, 1, 0, 1, .2f + i * .02f, false, 0));
        var before = new ScorePageInterpretation(measures, noisy);
        var after = new ScorePageInterpretation(measures, retained);
        assertTrue(paper.hasExteriorNotes(before));
        record Decoded(ScorePageInterpretation score) implements CameraPaperBoundary.Recovery {}
        var result = paper.retry(before, labels, gray, gray, WIDTH, HEIGHT, rasters -> {
            assertSame(rasters.gray(), rasters.companion());
            assertNotSame(gray, rasters.gray());
            assertEquals(0, rasters.labels()[340 * WIDTH + 20]);
            assertEquals(255, rasters.gray()[340 * WIDTH + 20] & 255);
            return new Decoded(after);
        });
        assertNotNull(result);
        assertSame(after, result.score());
        assertNull(paper.retry(before, labels, gray, null, WIDTH, HEIGHT, rasters -> {
            assertNull(rasters.companion());
            throw new IllegalArgumentException("Unusable masked geometry");
        }));
        assertArrayEquals(originalGray, gray);
        assertArrayEquals(originalLabels, labels);
    }

    private static void drawPaper(byte[] gray, java.util.function.IntUnaryOperator left,
            java.util.function.IntUnaryOperator right) {
        for (int y = 72; y < HEIGHT - 68; y++) {
            Arrays.fill(gray, y * WIDTH + left.applyAsInt(y),
                    y * WIDTH + right.applyAsInt(y), (byte) 215);
        }
    }

    private static void assertRefused(byte[] gray) {
        byte[] original = gray.clone();
        assertNull(CameraPaperBoundary.detect(gray, WIDTH, HEIGHT));
        assertArrayEquals(original, gray);
    }
}
