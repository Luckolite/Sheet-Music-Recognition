// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;

import org.junit.Test;
import static org.junit.Assert.*;

public final class CenteredWholeMeasureRestTest {
    private static final int WIDTH = 600, HEIGHT = 360;
    private static final int TOP = 80, GAP = 16, BOTTOM = TOP + 4 * GAP;
    private static final int OPEN = 88, CLOSE = 470, CENTER = (OPEN + CLOSE) / 2;
    private static final MeasureRegion BAR = new MeasureRegion(
            OPEN / (float) WIDTH, CLOSE / (float) WIDTH, .1f, .9f, 0);
    private static final PlayingTechniqueDetector.Staff UPPER =
            new PlayingTechniqueDetector.Staff(TOP, BOTTOM, GAP, 0, 2);
    private static final ScoreNoteEvent ALIAS = new ScoreNoteEvent(
            0, .5f, 5, 0, 2, (TOP + GAP + 5f) / HEIGHT, false, 0, 0);
    private static final ScoreNoteEvent LOWER = new ScoreNoteEvent(
            0, .5f, 5, 1, 2, .64f, false, 0, 0);

    @Test public void restoresFullMeasureRestAndKeepsTheOtherStaff() {
        byte[] original = raster(true, true);
        var result = reconcile(List.of(ALIAS, LOWER), original.clone(), original);
        assertEquals(List.of(LOWER), result.notes());
        assertEquals(1, result.rests().size());
        var rest = result.rests().get(0);
        assertTrue(rest.isFullMeasure());
        assertEquals(0, rest.staffIndex());
        assertEquals(2, rest.staffCount());
        assertEquals(4.5, rest.resolvedDurationBeats(4.5), 0);
    }

    @Test public void acceptsFivePhysicalLinesNearTheImageEdge() {
        int top = 7;
        byte[] source = raster(top, true, true);
        var staff = new PlayingTechniqueDetector.Staff(top, top + 4 * GAP, GAP, 0, 2);
        var alias = new ScoreNoteEvent(0, .5f, 5, 0, 2, (top + GAP + 5f) / HEIGHT, false, 0, 0);
        var result = CenteredWholeMeasureRest.reconcilePitchAliases(
                List.of(alias, LOWER), List.of(), List.of(BAR), List.of(staff), source, source, WIDTH, HEIGHT);
        assertEquals(List.of(LOWER), result.notes());
        assertTrue(result.rests().get(0).isFullMeasure());
    }

    @Test public void requiresSourcePlateAndClosingRule() {
        var notes = List.of(ALIAS, LOWER);
        assertSame(notes, reconcile(notes, raster(true, true), raster(false, true)).notes());
        byte[] open = raster(true, false);
        assertSame(notes, reconcile(notes, open, open).notes());
    }

    @Test public void keepsAnAttackWhenTheSameStaffHasOtherMusic() {
        var second = new ScoreNoteEvent(0, .70f, 5, 0, 2, ALIAS.pageY(), false, 0, 0);
        var notes = List.of(ALIAS, second, LOWER);
        byte[] raster = raster(true, true);
        assertSame(notes, reconcile(notes, raster, raster).notes());
    }

    @Test public void readsCenteredSilenceWhileTheOtherStaffPlays() {
        byte[] printed = raster(200, true, true);
        var result = reconcileGrand(List.of(ALIAS), List.of(), printed.clone(), printed);
        assertEquals(List.of(ALIAS), result.notes());
        assertEquals(1, result.rests().size());
        var rest = result.rests().get(0);
        assertTrue(rest.isFullMeasure());
        assertEquals(1, rest.staffIndex());
        assertEquals(2, rest.staffCount());
        assertEquals(2.0, rest.resolvedDurationBeats(2), 0);
    }

    @Test public void silentBassRequiresBothPlanesAndAnEmptyLane() {
        byte[] printed = raster(200, true, true);
        assertTrue(reconcileGrand(List.of(), List.of(), printed, printed).rests().isEmpty());
        assertTrue(reconcileGrand(List.of(ALIAS, LOWER), List.of(), printed, printed).rests().isEmpty());
        assertTrue(reconcileGrand(List.of(ALIAS), List.of(), raster(200, true, false), printed).rests().isEmpty());
        assertTrue(reconcileGrand(List.of(ALIAS), List.of(), printed, raster(200, false, true)).rests().isEmpty());
        var quarter = new ScoreRestEvent(0, .3f, .65f, .01f, 1, 2, 1);
        assertEquals(List.of(quarter), reconcileGrand(List.of(ALIAS), List.of(quarter), printed, printed).rests());
    }

    @Test public void readsSilentTrebleAndPromotesAnExistingLiteralPlate() {
        byte[] printed = raster(true, true);
        var notes = List.of(LOWER);
        var existing = new ScoreRestEvent(0, .5f, (TOP + GAP + 4f) / HEIGHT, 9f / HEIGHT, 0, 2, 4);
        for (var rests : List.of(List.<ScoreRestEvent>of(), List.of(existing))) {
            var result = reconcileGrand(notes, rests, printed.clone(), printed);
            assertEquals(notes, result.notes());
            assertEquals(1, result.rests().size());
            var full = result.rests().get(0);
            assertTrue(full.isFullMeasure());
            assertEquals(0, full.staffIndex());
            assertEquals(2.0, full.resolvedDurationBeats(2), 0);
        }
    }

    @Test public void silentTrebleStillRequiresBothPlatesAndNoSameStaffMusic() {
        byte[] printed = raster(true, true);
        byte[] erased = raster(false, true);
        var notes = List.of(LOWER);
        assertTrue(reconcileGrand(notes, List.of(), printed, erased).rests().isEmpty());
        assertTrue(reconcileGrand(notes, List.of(), erased, printed).rests().isEmpty());
        assertTrue(reconcileGrand(notes, List.of(), raster(true, false), printed).rests().isEmpty());
        var treble = new ScoreNoteEvent(0, .28f, 6, 0, 2, TOP / (float) HEIGHT,
                false, 0, 0).withStemDirection(-1);
        assertTrue(reconcileGrand(List.of(treble, LOWER), List.of(), printed, printed).rests().isEmpty());
        var elsewhere = new ScoreRestEvent(0, .25f, .27f, .01f, 0, 2, 4);
        assertEquals(List.of(elsewhere), reconcileGrand(notes, List.of(elsewhere), printed, printed).rests());
    }

    @Test public void provesNarrowWholeMeasureRestOnShadowedPaper() {
        var score = narrowScore();
        var result = recoverNarrow(score, narrowBar(255, true, true, true, false),
                narrowBar(148, true, true, true, false));
        assertEquals(1, result.rests().size());
        var rest = result.rests().get(0);
        assertTrue(rest.isFullMeasure());
        assertEquals(6.0, rest.resolvedDurationBeats(6), 0);
        assertEquals(score.notes(), result.notes());
        assertEquals(score.clockContextSource(), result.clockContextSource());
    }

    @Test public void narrowRestNeedsThePlateAndBothBarlinesWithoutACompetingDot() {
        byte[] prepared = narrowBar(255, true, true, true, false);
        byte[] original = narrowBar(148, true, true, true, false);
        var score = narrowScore();
        assertSame(score, recoverNarrow(score, prepared, narrowBar(148, false, true, true, false)));
        assertSame(score, recoverNarrow(score, narrowBar(255, true, false, true, false), original));
        assertSame(score, recoverNarrow(score, narrowBar(255, true, true, false, false), original));
        assertSame(score, recoverNarrow(score, prepared, narrowBar(148, true, true, true, true)));
    }

    private static ScorePageInterpretation narrowScore() {
        var before = new MeasureRegion(80f / WIDTH, 236f / WIDTH, 48f / HEIGHT, 178f / HEIGHT, 0);
        var bar = new MeasureRegion(236f / WIDTH, 324f / WIDTH, 48f / HEIGHT, 178f / HEIGHT, 0);
        var rest = new ScoreRestEvent(1, .5f, (TOP + GAP + 4f) / HEIGHT, 9f / HEIGHT, 0, 1, 4);
        var note = new ScoreNoteEvent(0, .5f, 5, 0, 1, TOP / (float) HEIGHT, false, 0, 0);
        return new ScorePageInterpretation(List.of(before, bar), List.of(note), 1, List.of(),
                List.of(), List.of(new ScoreMeterChange(0, 3, 2)), List.of(rest), List.of());
    }

    private static ScorePageInterpretation recoverNarrow(ScorePageInterpretation score,
            byte[] prepared, byte[] original) {
        return CenteredWholeMeasureRest.recover(score, prepared, original, WIDTH, HEIGHT);
    }

    private static byte[] narrowBar(int paper, boolean plate, boolean opening, boolean closing, boolean dot) {
        byte[] image = new byte[WIDTH * HEIGHT];
        Arrays.fill(image, (byte) paper);
        for (int y = TOP; y <= BOTTOM; y += GAP)
            Arrays.fill(image, y * WIDTH + 80, y * WIDTH + 410, (byte) 0);
        for (int y = TOP; y <= BOTTOM; y++) {
            if (opening) image[y * WIDTH + 236] = 0;
            if (closing) image[y * WIDTH + 324] = 0;
        }
        if (plate)
            for (int y = TOP + GAP; y <= TOP + GAP + 8; y++)
                Arrays.fill(image, y * WIDTH + 270, y * WIDTH + 291, (byte) 0);
        if (dot)
            for (int y = TOP + GAP + 6; y <= TOP + GAP + 10; y++)
                Arrays.fill(image, y * WIDTH + 300, y * WIDTH + 305, (byte) 0);
        return image;
    }

    private static CenteredWholeMeasureRest.OwnedSilence reconcileGrand(List<ScoreNoteEvent> notes,
            List<ScoreRestEvent> rests, byte[] prepared, byte[] original) {
        var bass = new PlayingTechniqueDetector.Staff(200, 200 + 4 * GAP, GAP, 1, 2);
        return CenteredWholeMeasureRest.reconcilePitchAliases(notes, rests, List.of(BAR),
                List.of(UPPER, bass), prepared, original, WIDTH, HEIGHT);
    }

    private static CenteredWholeMeasureRest.OwnedSilence reconcile(
            List<ScoreNoteEvent> notes, byte[] decoded, byte[] original) {
        return CenteredWholeMeasureRest.reconcilePitchAliases(notes, List.of(), List.of(BAR),
                List.of(UPPER), decoded, original, WIDTH, HEIGHT);
    }

    private static byte[] raster(boolean plate, boolean closed) {
        return raster(TOP, plate, closed);
    }

    private static byte[] raster(int top, boolean plate, boolean closed) {
        byte[] image = new byte[WIDTH * HEIGHT];
        Arrays.fill(image, (byte) 255);
        int bottom = top + 4 * GAP;
        for (int y = top; y <= bottom; y += GAP)
            Arrays.fill(image, y * WIDTH + 60, y * WIDTH + 511, (byte) 0);
        if (closed)
            for (int y = top; y <= bottom; y++) image[y * WIDTH + CLOSE] = 0;
        if (plate)
            for (int y = top + GAP; y <= top + GAP + 8; y++)
                Arrays.fill(image, y * WIDTH + CENTER - 10, y * WIDTH + CENTER + 11, (byte) 0);
        return image;
    }
}
