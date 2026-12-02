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
