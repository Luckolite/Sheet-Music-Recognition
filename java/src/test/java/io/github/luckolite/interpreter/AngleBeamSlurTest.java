// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.Test;

public final class AngleBeamSlurTest {
    private static final int WIDTH = 720, HEIGHT = 370, FLOOR = 250, GAP = 16;
    private static final int FIRST = 245, STRIDE = 57, LAST = FIRST + 5 * STRIDE, END = 568;

    @Test public void readsTheCompletePhraseNearTheLastFiveStaffRules() {
        var fixture = new Fixture();
        var result = fixture.detect(fixture.ink, fixture.ink.clone());
        assertEquals(1, result.size());
        assertEquals(0, result.get(0).start().noteIndex());
        assertEquals(5, result.get(0).end().noteIndex());
    }

    @Test public void requiresIndependentCrestAndTerminalStaffEvidence() {
        var fixture = new Fixture();
        byte[] missingCrest = fixture.ink.clone();
        erase(missingCrest, 375, 414, 160, 187);
        assertTrue(fixture.detect(fixture.ink, missingCrest).isEmpty());
        assertTrue(fixture.detect(missingCrest, fixture.ink).isEmpty());
        byte[] missingFlank = fixture.ink.clone();
        erase(missingFlank, END - 19, END + 55, FLOOR - GAP * 4 - 2, FLOOR + 2);
        assertTrue(fixture.detect(fixture.ink, missingFlank).isEmpty());
    }

    private static void erase(byte[] mask, int left, int right, int top, int bottom) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(mask, y * WIDTH + left, y * WIDTH + right, (byte) 255);
    }

    private static final class Fixture {
        final byte[] ink = new byte[WIDTH * HEIGHT], labels = new byte[WIDTH * HEIGHT];
        final List<PrintedSlurOwners.Head> heads = new ArrayList<>();
        final ScorePageInterpretation score;

        Fixture() {
            Arrays.fill(ink, (byte) 255);
            for (int y = FLOOR - 4 * GAP; y <= FLOOR; y += GAP)
                for (int dy = 0; dy < 3; dy++) {
                    Arrays.fill(ink, (y + dy) * WIDTH + 40, (y + dy) * WIDTH + END + 55, (byte) 15);
                    Arrays.fill(labels, (y + dy) * WIDTH + 40, (y + dy) * WIDTH + END + 55,
                            OmrMeasurePostProcessor.STAFF);
                }
            var notes = new ArrayList<ScoreNoteEvent>();
            int[] steps = {3, 4, 5, 6, 7, 5};
            for (int i = 0; i < steps.length; i++) {
                int x = FIRST + i * STRIDE, y = FLOOR - steps[i] * (GAP / 2);
                heads.add(new PrintedSlurOwners.Head(i, x, y, 0, 1, 0, 2520L * i, 69 + steps[i]));
                notes.add(new ScoreNoteEvent(0, (x - 40f) / (END - 40), steps[i], 0, 1,
                        y / (float) HEIGHT, false, 0, 2, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0)
                        .withStemDirection(-1));
                for (int dy = -7; dy <= 7; dy++)
                    for (int dx = -10; dx <= 10; dx++)
                        if (dx * dx / 100f + dy * dy / 49f <= 1) {
                            ink[(y + dy) * WIDTH + x + dx] = 16;
                            labels[(y + dy) * WIDTH + x + dx] = OmrMeasurePostProcessor.NOTEHEAD;
                        }
            }
            for (int x = FIRST; x <= LAST; x++) {
                double t = (x - FIRST) / (double) (LAST - FIRST);
                int y = (int) Math.round(211 - 25 * t - 120 * t * (1 - t));
                for (int dy = 0; dy < 3; dy++) {
                    ink[(y + dy) * WIDTH + x] = 28;
                    labels[(y + dy) * WIDTH + x] = OmrMeasurePostProcessor.SYMBOL;
                }
            }
            var terminal = new MeasureRegion(40f / WIDTH, END / (float) WIDTH,
                    (FLOOR - 84f) / HEIGHT, (FLOOR + 52f) / HEIGHT);
            score = new ScorePageInterpretation(List.of(terminal), notes, 1,
                    List.of(), List.of(), List.of(), List.of(), List.of());
        }

        List<ScoreSlurPages.Span> detect(byte[] prepared, byte[] original) {
            return LocalBeamSlurs.append(ScoreSlurSource.empty(heads.size()), 0, score, heads,
                    original, prepared, labels, WIDTH, HEIGHT, Set.of()).spans();
        }
    }
}
