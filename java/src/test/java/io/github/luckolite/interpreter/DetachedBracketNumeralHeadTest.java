// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;

import java.util.List;
import org.junit.Test;

public class DetachedBracketNumeralHeadTest {
    private static final int W = BracketOwnedEarlyNumeralTest.W, H = BracketOwnedEarlyNumeralTest.H;
    private static final ScoreNoteEvent LEFT =
            new ScoreNoteEvent(0, .25f, 2, 0, 1, 80f / H, false, 0, 0, 2, 1, 1);
    private static final ScoreNoteEvent RIGHT =
            new ScoreNoteEvent(0, .375f, 2, 0, 1, 83f / H, false, 0, 1, 2, 0, 1);
    private static final ScoreNoteEvent ALIAS =
            new ScoreNoteEvent(0, .3125f, -3, 0, 1, 161f / H, false, 0, 1, 2, 0, 1);
    private static final List<ScoreNoteEvent> NOTES = List.of(LEFT, ALIAS, RIGHT);

    @Test
    public void bracketNumeralCannotCreateAnExtraAttackInAMixedRhythm() {
        byte[] gray = bracket(true);
        assertEquals(List.of(LEFT, RIGHT), decode(gray, gray.clone()));
    }

    @Test
    public void openBowlOfBracketNumeralDoesNotBecomeAWholeNote() {
        var hollowAlias = new ScoreNoteEvent(0, .3125f, -3, 0, 1, 161f / H,
                false, 0, 0, 2, ScoreNoteEvent.DURATION_WHOLE, 1);
        var candidates = List.of(LEFT, hollowAlias, RIGHT);
        byte[] ink = bracket(true);
        assertEquals(List.of(LEFT, RIGHT), TripletRhythmDetector.withoutNumeralHeads(
                candidates, BracketOwnedEarlyNumeralTest.BARS, ink, ink.clone(), W, H));
        assertEquals(candidates, TripletRhythmDetector.withoutNumeralHeads(
                candidates, BracketOwnedEarlyNumeralTest.BARS, ink, bracket(false), W, H));
    }

    @Test
    public void detachedThreeWithoutBothSourceBracketArmsDoesNotClaimAHead() {
        assertEquals(NOTES, decode(bracket(true), bracket(false)));
    }

    @Test
    public void printedThreeCanBeMistakenForTheNearestLedgerHead() {
        var leading = LEFT.withStemDirection(1);
        var following = RIGHT.withStemDirection(1);
        var nearStaff = new ScoreNoteEvent(0, .3125f, -1, 0, 1, 161f / H, false, 0, 1, 2, 0, 1);
        var candidates = List.of(leading, nearStaff, following);
        byte[] ink = bracket(true);
        assertEquals(List.of(leading, following), TripletRhythmDetector.withoutNumeralHeads(
                candidates, BracketOwnedEarlyNumeralTest.BARS, ink, ink.clone(), W, H));
    }

    private static List<ScoreNoteEvent> decode(byte[] prepared, byte[] source) {
        return TripletRhythmDetector.withoutNumeralHeads(
                NOTES, BracketOwnedEarlyNumeralTest.BARS, prepared, source, W, H);
    }

    private static byte[] bracket(boolean both) {
        byte[] pixels = BracketOwnedEarlyNumeralTest.ink(false);
        for (int x = 92; x <= 116; x++) pixels[156 * W + x] = 0;
        if (both) for (int x = 134; x <= 160; x++) pixels[156 * W + x] = 0;
        return pixels;
    }
}
