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
    public void abandonsAnApronBandOnlyWhenTheOriginalPhotoPutsEveryLostHeadOffPaper() {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 95);
        drawPaper(gray, y -> 60, y -> 580);
        var boundary = CameraPaperBoundary.detect(gray, WIDTH, HEIGHT);
        assertNotNull(boundary);
        var measures = List.of(new MeasureRegion(0, 1, 0, 1));
        var printed = new ArrayList<ScoreNoteEvent>();
        for (int i = 0; i < 40; i++)
            printed.add(new ScoreNoteEvent(0, .2f + i * .015f, 1, 0, 1, .33f, false, 0));
        var withTable = new ArrayList<>(printed);
        for (int i = 0; i < 10; i++)
            withTable.add(new ScoreNoteEvent(0, .96f, 1, 0, 1, .38f + i * .015f, false, 0));
        for (int i = 0; i < 9; i++)
            withTable.add(new ScoreNoteEvent(0, .919f, 1, 0, 1, .65f + i * .0015f, false, 0));
        var noisy = new ScorePageInterpretation(measures, withTable);
        var clean = new ScorePageInterpretation(measures, printed);
        assertFalse(boundary.preservesInterior(noisy, clean));
        assertTrue(boundary.preservesInterior(noisy, clean, null, gray, WIDTH, HEIGHT));

        byte[] irregularEdge = gray.clone();
        for (int y = 512; y <= 547; y++)
            Arrays.fill(irregularEdge, y * WIDTH + 580, y * WIDTH + 595, (byte) 218);
        assertFalse(boundary.preservesInterior(noisy, clean, null, irregularEdge, WIDTH, HEIGHT));
        assertFalse(boundary.preservesInterior(noisy,
                new ScorePageInterpretation(measures, printed.subList(1, 40)), null, gray, WIDTH, HEIGHT));
    }

    @Test
    public void sparseExteriorRecoveryRequiresTheWholeMeasureAndEveryInteriorHead() {
        byte[] gray = new byte[WIDTH * HEIGHT];
        byte[] labels = new byte[gray.length];
        Arrays.fill(gray, (byte) 95);
        Arrays.fill(labels, (byte) 4);
        drawPaper(gray, y -> 60, y -> 580);
        var boundary = CameraPaperBoundary.detect(gray, WIDTH, HEIGHT);
        assertNotNull(boundary);

        var measures = List.of(new MeasureRegion(0, 1, 0, 1), new MeasureRegion(0, 1, 0, 1));
        var interior = new ArrayList<ScoreNoteEvent>();
        for (int i = 0; i < 40; i++)
            interior.add(new ScoreNoteEvent(0, .18f + i * .017f, 1, 0, 1, .45f, false, 0));
        var exterior = new ArrayList<>(interior);
        for (float x : new float[]{.923f, .924f, .96f, .98f})
            exterior.add(new ScoreNoteEvent(1, x, 1, 0, 1, .45f, false, 0));
        var noisy = new ScorePageInterpretation(measures, exterior);
        assertFalse(boundary.hasExteriorNotes(noisy));
        var recovery = boundary.recoveryBoundary(noisy);
        assertNotNull(recovery);
        var clean = new ScorePageInterpretation(measures, interior);
        assertTrue(recovery.preservesInterior(noisy, clean));
        assertFalse(recovery.preservesInterior(noisy,
                new ScorePageInterpretation(measures, interior.subList(0, 39))));

        recovery.maskOutside(labels, gray, null, WIDTH, HEIGHT);
        int row = 360 * WIDTH;
        assertEquals(4, labels[row + 578]);
        assertEquals(0, labels[row + 592]);
        exterior.add(new ScoreNoteEvent(1, .8f, 1, 0, 1, .45f, false, 0));
        assertNull(boundary.recoveryBoundary(new ScorePageInterpretation(measures, exterior)));
    }

    @Test
    public void repeatedPaperCrossingsKeepTheNormalMargin() {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 95);
        drawPaper(gray, y -> 60, y -> 580);
        var boundary = CameraPaperBoundary.detect(gray, WIDTH, HEIGHT);
        assertNotNull(boundary);

        var regions = new ArrayList<>(List.of(new MeasureRegion(.19f, .87f, .3f, .4f),
                new MeasureRegion(.19f, .87f, .5f, .6f), new MeasureRegion(0, .16f, .3f, .4f)));
        var inside = new ArrayList<ScoreNoteEvent>();
        for (int i = 0; i < 42; i++) {
            int staffRow = i / 21;
            inside.add(new ScoreNoteEvent(staffRow, .12f + (i % 21) * .034f,
                    1, 0, 1, .35f + staffRow * .2f, false, 0));
        }
        var withTable = new ArrayList<>(inside);
        for (float x : new float[]{.05f, .12f, .20f, .30f})
            withTable.add(new ScoreNoteEvent(2, x, 1, 0, 1, .35f, false, 0));
        var clean = new ScorePageInterpretation(regions.subList(0, 2), inside.subList(0, 41));
        var oneMargin = new ScorePageInterpretation(regions, withTable);
        var tight = boundary.recoveryBoundary(oneMargin);
        assertNotNull(tight);
        assertFalse(tight.preservesInterior(oneMargin, clean));

        regions.add(new MeasureRegion(0, .16f, .5f, .6f));
        var repeated = new ScorePageInterpretation(regions, withTable);
        var normal = boundary.recoveryBoundary(repeated);
        assertNotNull(normal);
        assertTrue(normal.preservesInterior(repeated, clean));

        withTable.add(new ScoreNoteEvent(3, .92f, 1, 0, 1, .55f, false, 0));
        var crossingWithNote = new ScorePageInterpretation(regions, withTable);
        assertFalse(boundary.recoveryBoundary(crossingWithNote).preservesInterior(crossingWithNote, clean));
    }

    @Test
    public void severeExteriorCanHideTwoOriginalPrintedRows() {
        byte[] gray = new byte[WIDTH * HEIGHT];
        byte[] labels = new byte[gray.length];
        Arrays.fill(gray, (byte) 95);
        drawPaper(gray, y -> 60, y -> 580);
        var boundary = CameraPaperBoundary.detect(gray, WIDTH, HEIGHT);
        assertNotNull(boundary);

        var merged = List.of(new MeasureRegion(0, 1, .27f, .75f),
                new MeasureRegion(0, .08f, .28f, .4f),
                new MeasureRegion(0, .08f, .47f, .54f),
                new MeasureRegion(.92f, 1, .6f, .7f));
        var separated = List.of(new MeasureRegion(0, 1, .28f, .38f),
                new MeasureRegion(0, 1, .47f, .54f),
                new MeasureRegion(0, 1, .6f, .7f));
        var baseline = new ArrayList<ScoreNoteEvent>();
        for (int i = 0; i < 32; i++)
            baseline.add(new ScoreNoteEvent(0, .18f + i * .019f, 1, 0, 1, .33f, false, 0));
        var clean = new ArrayList<>(baseline);
        for (int i = 0; i < 24; i++)
            baseline.add(new ScoreNoteEvent(0, .025f, 1, 0, 1, .25f + i * .02f, false, 0));
        for (int m = 1; m < 3; m++) {
            float y = m == 1 ? .5f : .64f;
            for (int i = 0; i < 4; i++) {
                float x = .24f + i * .14f;
                clean.add(new ScoreNoteEvent(m, x, 1, 0, 1, y, false, 0));
                int px = Math.round(x * WIDTH), py = Math.round(y * HEIGHT);
                for (int row = py - 2; row <= py + 2; row++) {
                    Arrays.fill(gray, row * WIDTH + px - 2, row * WIDTH + px + 3, (byte) 12);
                    Arrays.fill(labels, row * WIDTH + px - 2, row * WIDTH + px + 3,
                            OmrMeasurePostProcessor.NOTEHEAD);
                }
            }
        }
        var before = new ScorePageInterpretation(merged, baseline);
        var after = new ScorePageInterpretation(separated, clean);
        assertFalse(boundary.preservesInterior(before, after));
        assertTrue(boundary.preservesInterior(before, after, labels, gray, WIDTH, HEIGHT));
        assertFalse(boundary.preservesInterior(before, after, new byte[gray.length], gray, WIDTH, HEIGHT));
        assertFalse(boundary.preservesInterior(before,
                new ScorePageInterpretation(List.of(separated.get(0), separated.get(1), separated.get(1)), clean),
                labels, gray, WIDTH, HEIGHT));
        assertFalse(boundary.preservesInterior(new ScorePageInterpretation(merged, baseline.subList(0, 42)),
                after, labels, gray, WIDTH, HEIGHT));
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
        var result = paper.retry(before, labels, gray, gray, gray, WIDTH, HEIGHT, rasters -> {
            assertSame(rasters.gray(), rasters.companion());
            assertNotSame(gray, rasters.gray());
            assertEquals(0, rasters.labels()[340 * WIDTH + 20]);
            assertEquals(255, rasters.gray()[340 * WIDTH + 20] & 255);
            return new Decoded(after);
        });
        assertNotNull(result);
        assertSame(after, result.score());
        assertNull(paper.retry(before, labels, gray, null, gray, WIDTH, HEIGHT, rasters -> {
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
