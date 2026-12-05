// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class DownstemSecondFragmentTest {
    private static final int WIDTH = 400, HEIGHT = 240;

    @Test
    public void restoresASecondWithOnlyItsTipInTheMask() {
        List<ScoreNoteEvent> notes = decode(true, true, true);
        assertEquals(List.of(2, 3, 5), steps(notes));
        var second = notes.stream().filter(note -> note.staffStep() == 3).findFirst().orElseThrow();
        assertEquals(1.0, second.unbeamedDurationBeats(), 0.0);
        assertEquals(0, second.augmentationDots());
    }

    @Test
    public void separateDotRemainsADot() {
        List<ScoreNoteEvent> notes = decode(false, false, true);
        assertEquals(List.of(2, 5), steps(notes));
        assertTrue(notes.stream().anyMatch(note -> note.augmentationDots() == 1));
    }

    @Test
    public void preparedInkAloneCannotMakeANote() {
        assertEquals(List.of(2, 5), steps(decode(true, false, true)));
    }

    @Test
    public void inkWithoutThePrintedShaftCannotMakeANote() {
        assertEquals(List.of(2, 5), steps(decode(true, true, false)));
    }

    private static List<Integer> steps(List<ScoreNoteEvent> notes) {
        return notes.stream().map(ScoreNoteEvent::staffStep).sorted().toList();
    }

    private static List<ScoreNoteEvent> decode(boolean preparedBody, boolean originalBody, boolean shaft) {
        byte[] labels = new byte[WIDTH * HEIGHT];
        byte[] prepared = new byte[labels.length], original = new byte[labels.length];
        Arrays.fill(prepared, (byte) 255);
        Arrays.fill(original, (byte) 255);
        for (int y = 80; y <= 144; y += 16) {
            Arrays.fill(labels, y * WIDTH + 20, y * WIDTH + 380, OmrMeasurePostProcessor.STAFF);
            Arrays.fill(prepared, y * WIDTH + 20, y * WIDTH + 380, (byte) 0);
            Arrays.fill(original, y * WIDTH + 20, y * WIDTH + 380, (byte) 0);
        }
        if (shaft) {
            for (int y = 103; y <= 171; y++)
                for (int x = 156; x <= 158; x++) {
                    labels[y * WIDTH + x] = OmrMeasurePostProcessor.STEM_OR_REST;
                    prepared[y * WIDTH + x] = original[y * WIDTH + x] = 0;
                }
        }
        oval(labels, 166, 104, 10, 7, OmrMeasurePostProcessor.NOTEHEAD);
        oval(labels, 152, 128, 13, 8, OmrMeasurePostProcessor.NOTEHEAD);
        for (var plane : List.of(prepared, original)) {
            oval(plane, 166, 104, 10, 7, (byte) 0);
            oval(plane, 152, 128, 13, 8, (byte) 0);
            oval(plane, 172, 121, 3, 3, (byte) 0);
        }
        oval(labels, 172, 121, 3, 3, OmrMeasurePostProcessor.NOTEHEAD);
        if (preparedBody) oval(prepared, 166, 120, 10, 8, (byte) 0);
        if (originalBody) oval(original, 166, 120, 10, 8, (byte) 0);
        return OmrScoreInterpreter.analyzePage(labels, prepared, WIDTH, HEIGHT,
                List.of(new MeasureRegion(.05f, .95f, .20f, .80f)), original, List.of()).score().notes();
    }

    private static void oval(byte[] plane, int cx, int cy, int rx, int ry, byte color) {
        for (int y = -ry; y <= ry; y++)
            for (int x = -rx; x <= rx; x++)
                if (x * x * ry * ry + y * y * rx * rx <= rx * rx * ry * ry)
                    plane[(cy + y) * WIDTH + cx + x] = color;
    }
}
