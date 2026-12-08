// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class LedgerLowerHalfRestTest {
    private static final int WIDTH = 400, HEIGHT = 280;
    private static final List<MeasureRegion> BARS =
            List.of(new MeasureRegion(.05f, .85f, .07f, .90f));
    private static final List<PlayingTechniqueDetector.Staff> STAFFS =
            List.of(new PlayingTechniqueDetector.Staff(103, 175, 18, 1, 2));

    @Test
    public void bothRastersProveTheSilentLowerVoiceAndLeaveTheQuarterClockAlone() {
        byte[] raw = printed(), gray = raw.clone(), labels = labels(OmrMeasurePostProcessor.SYMBOL);
        var notes = notes();
        var rests = read(labels, gray, raw, notes);
        assertEquals(1, rests.size());
        var rest = rests.get(0);
        assertEquals(2, rest.durationBeats(), 0);
        assertEquals(0, RestFermataClock.provedOnset(rest, rests, notes, 4), 0);
        assertEquals(2, ScoreNoteTiming.beatInMeasure(notes.get(3), notes, 4), 0);
        assertEquals(2, ScoreNoteTiming.resolvedWrittenDurationBeats(notes.get(3), notes, 4), 0);
        assertTrue(Double.isNaN(RestFermataClock.provedOnset(rest, rests, notes, 3)));
    }

    @Test
    public void eachRasterNeedsItsSupportAndHeadLabelsVetoRecovery() {
        byte[] raw = printed(), gray = raw.clone(), labels = labels(OmrMeasurePostProcessor.SYMBOL);
        byte[] unsupported = raw.clone();
        for (int y = 220; y <= 221; y++) {
            Arrays.fill(unsupported, y * WIDTH + 61, y * WIDTH + 68, (byte) 255);
            Arrays.fill(unsupported, y * WIDTH + 89, y * WIDTH + 96, (byte) 255);
        }
        assertTrue(read(labels, gray, unsupported, notes()).isEmpty());
        assertTrue(read(labels, unsupported, raw, notes()).isEmpty());
        assertTrue(read(labels(OmrMeasurePostProcessor.NOTEHEAD), gray, raw, notes()).isEmpty());
        var noLow = notes();
        noLow.remove(3);
        assertTrue(read(labels, gray, raw, noLow).isEmpty());
    }

    private static List<ScoreRestEvent> read(byte[] labels, byte[] gray, byte[] raw, List<ScoreNoteEvent> notes) {
        return SixteenthRestDetector.recoverLedgerLowerHalfRests(
                List.of(), notes, BARS, STAFFS, labels, gray, raw, WIDTH, HEIGHT);
    }

    private static byte[] printed() {
        byte[] ink = new byte[WIDTH * HEIGHT];
        Arrays.fill(ink, (byte) 255);
        for (int y = 212; y < 220; y++) Arrays.fill(ink, y * WIDTH + 68, y * WIDTH + 89, (byte) 20);
        for (int y = 220; y <= 221; y++) Arrays.fill(ink, y * WIDTH + 61, y * WIDTH + 96, (byte) 20);
        return ink;
    }

    private static byte[] labels(byte shape) {
        byte[] result = new byte[WIDTH * HEIGHT];
        for (int y = 212; y < 220; y++) Arrays.fill(result, y * WIDTH + 68, y * WIDTH + 89, shape);
        return result;
    }

    private static ArrayList<ScoreNoteEvent> notes() {
        return new ArrayList<>(List.of(
                note(.18f, 6, 136, 1), note(.183f, 11, 93, 1), note(.41f, 8, 119, 1),
                note(.608f, -5, 239, 2), note(.614f, 6, 136, 1), note(.616f, 11, 93, 1),
                note(.83f, 8, 119, 1)));
    }

    private static ScoreNoteEvent note(float x, int step, float y, int duration) {
        return new ScoreNoteEvent(0, x, step, 1, 2, y / HEIGHT, false, 0, 0,
                ScoreNoteEvent.ACCIDENTAL_FROM_KEY, duration).withStemDirection(-1);
    }
}
