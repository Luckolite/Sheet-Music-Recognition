// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.Test;

public final class RepeatBarlineNoteAliasesTest {
    private static final int W = 360, H = 260, EDGE = 320;
    private static final List<PlayingTechniqueDetector.Staff> STAVES = List.of(
            new PlayingTechniqueDetector.Staff(30, 94, 16, 0, 2),
            new PlayingTechniqueDetector.Staff(154, 218, 16, 1, 2));

    @Test
    public void removesUnownedHeadCandidatesOnBothProvedRepeatRules() {
        var score = page();
        var gray = repeat();
        var result = RepeatBarlineNoteAliases.remove(score, STAVES, gray, gray.clone(), W, H);
        assertEquals(score.notes().subList(0, 2), result.notes());
        assertSame(score.notes().get(0), result.notes().get(0));
        assertEquals(score.measures(), result.measures());
    }

    @Test
    public void preservesAnAttachedHeadAndDemandsIndependentRepeatDots() {
        var score = page();
        var gray = repeat();
        var attached = gray.clone();
        for (int y = 49; y <= 55; y++) Arrays.fill(attached, y * W + 312, y * W + 318, (byte) 50);
        assertSame(score, RepeatBarlineNoteAliases.remove(score, STAVES, gray, attached, W, H));

        var bareClosingRule = gray.clone();
        dot(bareClosingRule, 299, 194, 255);
        assertSame(score, RepeatBarlineNoteAliases.remove(score, STAVES, gray, bareClosingRule, W, H));

        var anchor = new ScoreBeamSource.Anchor(0, 3);
        var owned = score.withBeamSource(new ScoreBeamSource(List.of(), List.of(),
                List.of(Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(anchor))));
        assertSame(owned, RepeatBarlineNoteAliases.remove(owned, STAVES, gray, gray, W, H));
    }

    private static ScorePageInterpretation page() {
        var notes = List.of(note(.4f, 70, 0, 2), note(.5f, 180, 1, 3),
                note(1, 52, 0, 1), note(1, 64, 0, 1));
        return new ScorePageInterpretation(List.of(
                new MeasureRegion(35f / W, EDGE / (float) W, 22f / H, 225f / H)), notes);
    }

    private static ScoreNoteEvent note(float x, int y, int staff, int beams) {
        return new ScoreNoteEvent(0, x, 4, staff, 2, y / (float) H, false, 0, beams,
                ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0, 1, 0, 0, staff == 1 ? 18 : 30,
                false, 0, false, 0, 0, 1, -1);
    }

    private static byte[] repeat() {
        var gray = new byte[W * H];
        Arrays.fill(gray, (byte) 255);
        for (int top : new int[] {30, 154}) {
            for (int line = 0; line < 5; line++) {
                int y = top + line * 16;
                Arrays.fill(gray, y * W + 36, y * W + 327, (byte) 65);
            }
            for (int y = top; y <= top + 64; y++) {
                Arrays.fill(gray, y * W + 308, y * W + 311, (byte) 50);
                Arrays.fill(gray, y * W + 316, y * W + 327, (byte) 50);
            }
            dot(gray, 299, top + 24, 55);
            dot(gray, 299, top + 40, 55);
        }
        return gray;
    }

    private static void dot(byte[] gray, int x, int y, int shade) {
        for (int yy = y - 2; yy <= y + 2; yy++) {
            Arrays.fill(gray, yy * W + x - 2, yy * W + x + 3, (byte) shade);
        }
    }
}
