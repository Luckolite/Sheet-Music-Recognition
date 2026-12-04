// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class AlignedDottedEighthRestTest {
    private static final int WIDTH = 480, HEIGHT = 280, TOP = 80, GAP = 18, BOTTOM = TOP + 4 * GAP;
    private static final int REST_X = 178, DOT_X = 201, DOT_Y = 108, CHORD_X = 228;
    private final byte[] labels = new byte[WIDTH * HEIGHT];
    private final byte[] gray = new byte[WIDTH * HEIGHT];
    private final List<MeasureRegion> measures = List.of(new MeasureRegion(0, 1, .2f, .95f));
    private final List<SixteenthRestDetector.Staff> staffs =
            List.of(new SixteenthRestDetector.Staff(TOP, BOTTOM, GAP, 0, 2));
    private final ScoreRestEvent witness = new ScoreRestEvent(0, .14f, 116f / HEIGHT, .1f, 0, 2, .75);
    private final ScoreRestEvent lower = new ScoreRestEvent(0, REST_X / (float) WIDTH, .8f, .1f, 1, 2, .5);
    private final List<ScoreNoteEvent> chord = List.of(note(1, 2), note(3, 2));

    private static ScoreNoteEvent note(int step, int beams) {
        return new ScoreNoteEvent(0, CHORD_X / (float) WIDTH, step, 0, 2,
                (BOTTOM - step * GAP * .5f) / HEIGHT, false, 0, beams);
    }

    private void setup() {
        Arrays.fill(gray, (byte) 255);
        for (int y = TOP; y <= BOTTOM; y += GAP)
            Arrays.fill(gray, y * WIDTH + 10, (y + 1) * WIDTH - 10, (byte) 0);
        for (int y = 108; y <= 133; y++) {
            int x = 185 - (y - 108) * 10 / 25;
            for (int dx = 0; dx < 3; dx++) bodyPixel(x + dx, y);
        }
        for (int y = 102; y <= 114; y++)
            for (int x = 168; x <= 186; x++) {
                int dx = x - 175, dy = y - 108;
                if (dx * dx * 36 + dy * dy * 49 <= 49 * 36
                        || (y >= 107 && y <= 111 && x >= 176)) bodyPixel(x, y);
            }
        for (int y = DOT_Y - 4; y <= DOT_Y + 4; y++)
            for (int x = DOT_X - 4; x <= DOT_X + 4; x++) {
                int dx = x - DOT_X, dy = y - DOT_Y;
                if (dx * dx + dy * dy <= 16) gray[y * WIDTH + x] = 0;
            }
    }

    private void bodyPixel(int x, int y) {
        int index = y * WIDTH + x;
        gray[index] = 0;
        labels[index] = OmrMeasurePostProcessor.STEM_OR_REST;
    }

    private List<ScoreRestEvent> recover(
            List<ScoreRestEvent> existing, List<ScoreNoteEvent> notes, byte[] source) {
        return PrintedEighthRestRecovery.recoverAlignedDottedEighths(
                existing, notes, measures, staffs, labels, gray, source, WIDTH, HEIGHT);
    }

    @Test
    public void placesDottedEighthAtThePrintedUpperRest() {
        setup();
        var found = recover(List.of(witness, lower), chord, gray.clone());
        assertEquals(found.toString(), 3, found.size());
        var upper = found.stream().filter(rest -> rest.staffIndex() == 0 && rest != witness)
                .findFirst().orElseThrow();
        assertEquals(.75, upper.durationBeats(), 0);
        assertEquals(REST_X / (float) WIDTH, upper.positionInMeasure(), .01);
    }

    @Test
    public void requiresThePrintedDotOnTheSourcePlane() {
        setup();
        byte[] source = gray.clone();
        for (int y = DOT_Y - 4; y <= DOT_Y + 4; y++)
            Arrays.fill(source, y * WIDTH + DOT_X - 4, y * WIDTH + DOT_X + 5, (byte) 255);
        var existing = List.of(witness, lower);
        assertSame(existing, recover(existing, chord, source));
    }

    @Test
    public void rejectsAnUncorroboratedRestOrAnEighthNoteReply() {
        setup();
        var noWitness = List.of(lower);
        assertSame(noWitness, recover(noWitness, chord, gray));
        var existing = List.of(witness, lower);
        assertSame(existing, recover(existing, List.of(note(1, 1), note(3, 1)), gray));
    }
}
