// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class LocallyFramedEighthRestTest {
    private static final int WIDTH = 480, HEIGHT = 280, TOP = 80, GAP = 18, BOTTOM = TOP + GAP * 4;
    private final byte[] labels = new byte[WIDTH * HEIGHT];
    private final byte[] gray = new byte[WIDTH * HEIGHT];
    private final List<MeasureRegion> measures = List.of(new MeasureRegion(0, 1, .2f, .95f));
    private final List<ScoreNoteEvent> notes = List.of(
            note(97, 4, 0), note(259, 5, 2), note(315, 6, 2), note(372, 7, 2));

    @Test
    public void recoversTheRestUnderTheLocallyProvedStaff() {
        draw();
        var rests = recover(gray.clone(), 8, notes);
        assertEquals(1, rests.size());
        assertEquals(.5, rests.get(0).durationBeats(), 0);
        assertEquals(178f / WIDTH, rests.get(0).positionInMeasure(), .012);
    }

    @Test
    public void requiresTheBodyOnTheOriginalPlane() {
        draw();
        byte[] original = gray.clone();
        for (int y = 101; y < 113; y++)
            Arrays.fill(original, y * WIDTH + 165, y * WIDTH + 190, (byte) 255);
        assertTrue(recover(original, 8, notes).isEmpty());
    }

    @Test
    public void requiresBothTheShiftedTrackAndTheSixteenthRun() {
        draw();
        assertTrue(recover(gray.clone(), 0, notes).isEmpty());
        assertTrue(recover(gray.clone(), 8, List.of(
                notes.get(0), note(259, 5, 1), notes.get(2), notes.get(3))).isEmpty());
    }

    private static ScoreNoteEvent note(int x, int step, int beams) {
        return new ScoreNoteEvent(0, x / (float) WIDTH, step, 0, 1,
                (BOTTOM - step * GAP * .5f) / HEIGHT, false, 0, beams,
                ScoreNoteEvent.ACCIDENTAL_FROM_KEY, beams == 0 ? 1 : 0);
    }

    private List<ScoreRestEvent> recover(byte[] original, int shift, List<ScoreNoteEvent> voice) {
        var track = StaffPitchTrack.linear(WIDTH, BOTTOM + shift, GAP, 0);
        var staff = new SixteenthRestDetector.Staff(TOP + shift, BOTTOM + shift, GAP, 0, 1, track);
        return SixteenthRestDetector.recoverLocallyFramedEighths(
                List.of(), voice, measures, List.of(staff), labels, gray, original, WIDTH, HEIGHT);
    }

    private void draw() {
        Arrays.fill(gray, (byte) 255);
        for (int y = TOP; y <= BOTTOM; y += GAP)
            Arrays.fill(gray, y * WIDTH + 10, (y + 1) * WIDTH - 10, (byte) 0);
        for (int y = 108; y <= 133; y++) {
            int x = 185 - (y - 108) * 10 / 25;
            for (int dx = 0; dx < 3; dx++) ink(x + dx, y);
        }
        for (int y = 102; y <= 114; y++)
            for (int x = 168; x <= 186; x++) {
                int dx = x - 175, dy = y - 108;
                if (dx * dx * 36 + dy * dy * 49 <= 49 * 36
                        || (y >= 107 && y <= 111 && x >= 176)) ink(x, y);
            }
    }

    private void ink(int x, int y) {
        int index = y * WIDTH + x;
        gray[index] = 0;
        labels[index] = OmrMeasurePostProcessor.STEM_OR_REST;
    }
}
