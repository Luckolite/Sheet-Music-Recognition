// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

/** Original rasterized signature and synthetic decoded events. */
public class PairedRestMeterTest {
    private static final int WIDTH = 610, HEIGHT = 320, X = 161, GAP = 16;
    private static final int UPPER = 58, LOWER = 186;
    private static final float LEFT = 145f / WIDTH, RIGHT = 248f / WIDTH;
    private static final MeasureRegion FIRST = new MeasureRegion(LEFT, RIGHT, .13f, .81f);

    private record Page(byte[] labels, byte[] gray) {}

    private static Page page(boolean upperStamp, boolean bassStamp) {
        var labels = new byte[WIDTH * HEIGHT];
        var gray = new byte[labels.length];
        Arrays.fill(gray, (byte) 255);
        for (int top : new int[]{UPPER, LOWER}) {
            for (int line = 0; line < 5; line++) {
                int start = (top + line * GAP) * WIDTH + 24;
                Arrays.fill(gray, start, start + 565, (byte) 0);
                Arrays.fill(labels, start, start + 565, (byte) 4);
            }
            if (top == UPPER ? upperStamp : bassStamp) stamp(labels, gray, top, top == LOWER);
        }
        return new Page(labels, gray);
    }

    private static void stamp(byte[] labels, byte[] gray, int top, boolean bass) {
        for (int y = 0; y <= 4 * GAP; y++) {
            for (int x = -18; x <= 18; x++) {
                boolean ink = ring(x, y, -1, 23, 12, 10, 5, 7)
                        || y < 18 && ring(x, y, 2, 11, 13, 11, 7, 6) && (y < 9 || x < -4)
                        || y < 23 && x >= -12 && x <= -6 && y >= 8
                        || y < 11 && inside(x, y, 9, 6, 4, 5)
                        || ring(x, y, 1, 40, 12, 9, 5, 7)
                        || ring(x, y, 1, 55, 13, 10, 5, 7);
                if (!ink) continue;
                int at = (top + y) * WIDTH + X + x;
                gray[at] = 0;
                labels[at] = bass && y >= 36 && y <= 47 && x < -5 ? (byte) 2 : (byte) 5;
            }
        }
    }

    private static boolean ring(int x, int y, int cx, int cy, int rx, int ry, int holeX, int holeY) {
        return inside(x, y, cx, cy, rx, ry) && !inside(x, y, cx, cy, holeX, holeY);
    }

    private static boolean inside(int x, int y, int cx, int cy, int rx, int ry) {
        double dx = (x - cx) / (double) rx, dy = (y - cy) / (double) ry;
        return dx * dx + dy * dy <= 1;
    }

    private static ScoreNoteEvent alias(float position) {
        return new ScoreNoteEvent(0, position, 3, 1, 2, (LOWER + 41f) / HEIGHT,
                false, 0, 0, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 1).withFollowingRest(.5f);
    }

    private static final List<ScoreRestEvent> RESTS = List.of(
            new ScoreRestEvent(0, .78f, (UPPER + 32f) / HEIGHT, .06f, 0, 2, .5),
            new ScoreRestEvent(0, .79f, (LOWER + 32f) / HEIGHT, .06f, 1, 2, .5));

    private static MeterChangeDetector.OpeningMeterOwnership capture(Page page, Page source, ScoreNoteEvent note) {
        return MeterChangeDetector.captureOpeningMeterAlias(
                page.labels(), page.gray(), source.gray(), WIDTH, HEIGHT,
                List.of(FIRST), List.of(note), RESTS);
    }

    @Test
    public void pairedSixEightClaimsAliasedHeadBeforePairedRests() {
        var page = page(true, true);
        var solved = capture(page, page, alias(.06f));
        assertEquals(new ScoreMeterChange(0, 6, 8), solved.meter());
        assertTrue(solved.notes().isEmpty());
    }

    @Test
    public void missingSourceCopyLeavesHeadAndMeterUnclaimed() {
        var page = page(true, true);
        var note = alias(.06f);
        var solved = capture(page, page(false, true), note);
        assertNull(solved.meter());
        assertEquals(List.of(note), solved.notes());
    }

    @Test
    public void realBassAttackInSameSlotIsNotClaimed() {
        var page = page(true, false);
        int headX = 151, headY = LOWER + 41;
        for (int y = headY - 6; y <= headY + 6; y++)
            for (int x = headX - 7; x <= headX + 7; x++) {
                if (!inside(x, y, headX, headY, 7, 6)) continue;
                page.gray()[y * WIDTH + x] = 0;
                page.labels()[y * WIDTH + x] = 2;
            }
        for (int y = headY - 26; y < headY; y++)
            page.gray()[y * WIDTH + headX + 6] = 0;
        var note = alias(.06f);
        var solved = capture(page, page, note);
        assertNull(solved.meter());
        assertEquals(List.of(note), solved.notes());
    }

    @Test
    public void laterAttackIsNotOwnedByTheStamp() {
        var page = page(true, true);
        var note = alias(.24f);
        var solved = capture(page, page, note);
        assertNull(solved.meter());
        assertEquals(List.of(note), solved.notes());
    }
    @Test
    public void provedSilentPickupUsesEighthRestDuration() {
        var score = silentOpening(new MeasureRegion(.30f, .40f, .13f, .81f));
        var meter = new ScoreMeterChange(0, 6, 8);
        assertTrue(OpeningPickupContent.provesPairedRestPickup(score, meter, 0));
        assertEquals(.5, ScoreOpeningDuration.provedQuarterBeats(score.withOpeningPickup(true), 3), 0);
        assertFalse(OpeningPickupContent.provesPairedRestPickup(score, meter, 1));
        assertFalse(OpeningPickupContent.provesPairedRestPickup(score, null, 0));
        assertFalse(OpeningPickupContent.provesPairedRestPickup(
                silentOpening(new MeasureRegion(.125f, .43f, .13f, .81f)), meter, 0));
    }

    private static ScorePageInterpretation silentOpening(MeasureRegion first) {
        var second = new MeasureRegion(.44f, .69f, .13f, .81f);
        var third = new MeasureRegion(.70f, .97f, .13f, .81f);
        var notes = List.of(
                new ScoreNoteEvent(1, .15f, 4, 0, 2), new ScoreNoteEvent(1, .15f, 4, 1, 2),
                new ScoreNoteEvent(2, .15f, 4, 0, 2), new ScoreNoteEvent(2, .15f, 4, 1, 2));
        return new ScorePageInterpretation(List.of(first, second, third), notes, 0,
                List.of(), List.of(), List.of(new ScoreMeterChange(0, 6, 8)), RESTS);
    }


}
