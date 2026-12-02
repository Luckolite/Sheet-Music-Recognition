// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;
import org.junit.Test;

public final class SecondViolinSecondPassTest {
    private static final int WIDTH = 900, HEIGHT = 400, TOP = 150, GAP = 13;

    @Test
    public void labelOwnsTheLowerVoiceUntilWrittenPolyphonyEnds() {
        var events = capture("Second violin second time only", true).expressiveEvents();
        assertEquals(List.of(0, 1), events.stream().map(e -> e.start().orElseThrow().measureIndex()).toList());
        assertEquals(List.of(2, 3), events.stream()
                .map(e -> e.targetEventId().orElseThrow().split(",").length).toList());
        assertEquals(List.of("Second violin second time only", ""), events.stream()
                .map(e -> e.evidence().get(0).printedText()).toList());
    }

    @Test
    public void oneSharedColumnAndAmbiguousCaptionsKeepBothVoices() {
        assertTrue(capture("Second violin second time only", false).expressiveEvents().isEmpty());
        assertTrue(capture("Violin second time only", true).expressiveEvents().isEmpty());
    }

    private static ScorePageInterpretation capture(String text, boolean paired) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        for (int i = 0; i < 5; i++) {
            int y = TOP + i * GAP;
            Arrays.fill(gray, y * WIDTH + 100, y * WIDTH + 830, (byte) 0);
        }
        var bars = List.of(bar(100, 280), bar(285, 465), bar(470, 650), bar(655, 830));
        var notes = new ArrayList<ScoreNoteEvent>();
        for (int m = 0; m < bars.size(); m++) {
            notes.add(note(m, .12f, -1, 1));
            notes.add(note(m, paired || m != 0 ? .55f : .7f, -1, 2));
            if (m != 2) {
                notes.add(note(m, .12f, 1, 8));
                notes.add(note(m, .55f, 1, 9));
            }
            if (m == 1) notes.add(note(m, .85f, -1, 10));
        }
        var staff = new PlayingTechniqueDetector.Staff(TOP, TOP + 4*GAP, GAP, 0, 1);
        var word = new PlayingTechniqueDetector.Word(text,
                100f/WIDTH, 83f/HEIGHT, 245f/WIDTH, 95f/HEIGHT);
        var score = new ScorePageInterpretation(bars, notes, 1,
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
        return ParenthesizedSecondPass.captureSecondViolin(
                score, List.of(word), List.of(staff), gray, WIDTH, HEIGHT, 0);
    }

    private static MeasureRegion bar(int left, int right) {
        return new MeasureRegion(left/(float)WIDTH, right/(float)WIDTH, 125f/HEIGHT, 230f/HEIGHT);
    }

    private static ScoreNoteEvent note(int m, float x, int stem, int step) {
        return new ScoreNoteEvent(m, x, step, 0, 1, .45f, false, 0, 1, 2, 0, 1)
                .withStemDirection(stem);
    }
}
