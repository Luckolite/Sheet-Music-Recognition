// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class OpposedClosingQuarterRestTest {
    private static final int W = 500, H = 260, STAFF_TOP = 150, GAP = 19;
    private static final int SAMPLE = 196, TARGET = 418;
    private static final List<MeasureRegion> BARS = List.of(
            new MeasureRegion(.04f, .48f, .08f, .91f),
            new MeasureRegion(.50f, .94f, .08f, .91f));
    private static final List<SixteenthRestDetector.Staff> STAFFS =
            List.of(new SixteenthRestDetector.Staff(STAFF_TOP, STAFF_TOP + 4 * GAP, GAP, 1, 2));
    private static final ScoreRestEvent OPENING =
            new ScoreRestEvent(1, .10f, .79f, .12f, 1, 2, 1);
    private static final List<ScoreRestEvent> RESTS = List.of(
            new ScoreRestEvent(0, .80f, (STAFF_TOP + 1.65f * GAP) / H, .16f, 1, 2, 1), OPENING);

    @Test
    public void fragmentedLabelCanRecoverAnOpticallyPairedQuarterRest() {
        var gray = page(245, true);
        var raw = page(211, true);
        var labels = labels();
        var recorded = notes();
        var result = recover(RESTS, recorded, labels, gray, raw);
        assertEquals(3, result.size());
        assertEquals(OPENING, result.get(1));
        var closed = result.get(2);
        assertEquals(1f, closed.durationBeats(), 0);
        assertEquals(1, closed.measureIndex());
        assertEquals(1, closed.staffIndex());
        assertEquals(.765f, closed.positionInMeasure(), .015f);
        assertSame(result, recover(result, recorded, labels, gray, raw));
    }

    @Test
    public void paperInEitherPlaneAndACompetingSoundingNoteVetoRecovery() {
        var gray = page(245, true);
        var raw = page(211, true);
        var labels = labels();
        var notes = notes();
        assertSame(RESTS, recover(RESTS, notes, labels, page(245, false), raw));
        assertSame(RESTS, recover(RESTS, notes, labels, gray, page(211, false)));
        var playedBass = new ArrayList<>(notes);
        playedBass.add(note(1, .77f, 3, 1, 1, false));
        assertSame(RESTS, recover(RESTS, playedBass, labels, gray, raw));
        assertSame(RESTS, recover(RESTS, notes.subList(1, notes.size()), labels, gray, raw));
    }

    private static List<ScoreRestEvent> recover(List<ScoreRestEvent> rests, List<ScoreNoteEvent> notes,
            byte[] labels, byte[] gray, byte[] raw) {
        return SixteenthRestDetector.recoverOpposedClosingQuarter(rests, notes, BARS, STAFFS,
                labels, gray, raw, W, H);
    }

    private static List<ScoreNoteEvent> notes() {
        return List.of(note(1, .31f, 5, 1, 1, true), note(1, .313f, -2, 1, 1, true),
                note(1, .49f, 1, 0, -1, true), note(1, .494f, -6, 0, -1, true),
                note(1, .63f, 7, 1, 1, true), note(1, .635f, 0, 1, 1, true),
                note(1, .765f, 1, 0, 1, false), note(1, .768f, -6, 0, 1, false));
    }

    private static ScoreNoteEvent note(int bar, float x, int step, int staff, int direction, boolean crossed) {
        return new ScoreNoteEvent(bar, x, step, staff, 2, staff == 0 ? .32f : .72f, false, 0,
                crossed ? 1 : 0, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, crossed ? 0 : 1,
                crossed ? 3 : 1, 0, 0, staff == 0 ? ScoreNoteEvent.CLEF_TREBLE : ScoreNoteEvent.CLEF_BASS,
                crossed, 0, false, 0, 0, crossed ? 2 : 1, direction);
    }

    private static byte[] page(int paper, boolean target) {
        byte[] ink = new byte[W * H];
        Arrays.fill(ink, (byte) paper);
        for (int rule = 0; rule < 5; rule++)
            for (int dy = 0; dy < 2; dy++)
                Arrays.fill(ink, (STAFF_TOP + rule * GAP + dy) * W + 8,
                        (STAFF_TOP + rule * GAP + dy) * W + W - 8, (byte) 82);
        draw(ink, SAMPLE);
        if (target) draw(ink, TARGET);
        return ink;
    }

    private static void draw(byte[] ink, int x) {
        for (int i = 0; i < 48; i++) {
            int center;
            int radius;
            if (i < 11) {
                center = -2 + i / 2;
                radius = 1 + i / 4;
            } else if (i < 26) {
                center = 3 - (i - 11) / 2;
                radius = 4;
            } else if (i < 38) {
                center = -4 + (i - 26) / 3;
                radius = i >= 31 ? 5 : 1;
            } else {
                center = -5;
                radius = 2;
            }
            int row = (STAFF_TOP + 12 + i) * W;
            Arrays.fill(ink, row + x + center - radius, row + x + center + radius + 1, (byte) 28);
        }
    }

    private static byte[] labels() {
        byte[] result = new byte[W * H];
        for (int y = STAFF_TOP + 43; y < STAFF_TOP + 58; y++)
            Arrays.fill(result, y * W + TARGET - 7, y * W + TARGET + 4,
                    (byte) OmrMeasurePostProcessor.STEM_OR_REST);
        return result;
    }
}
