// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;

import java.util.List;
import org.junit.Test;

public class BelowStaffMixedBracketTest {
    private static final int W = 400, H = 240;
    private static final List<MeasureRegion> BARS = List.of(new MeasureRegion(0, 1, .1f, .68f));
    private static final List<ScoreNoteEvent> NOTES = List.of(
            new ScoreNoteEvent(0, .25f, 13, 0, 1, 27f / H, false, 0, 0, 2, 1, 1),
            new ScoreNoteEvent(0, .375f, 13, 0, 1, 27f / H, false, 0, 1, 2, 0, 1));

    @Test
    public void hooksBelowStaffOwnQuarterAndEighthAboveIt() {
        var output = decode(true);
        assertEquals(2.0 / 3, ScoreNoteTiming.writtenDurationBeats(output.get(0)), .0001);
        assertEquals(1.0 / 3, ScoreNoteTiming.writtenDurationBeats(output.get(1)), .0001);
    }

    @Test
    public void aMissingHookDoesNotAssignAStaffDistantNumeral() {
        assertEquals(NOTES, decode(false));
    }

    private static List<ScoreNoteEvent> decode(boolean rightHook) {
        byte[] pixels = BracketOwnedEarlyNumeralTest.ink(false);
        for (int x = 92; x <= 117; x++) pixels[154 * W + x] = 0;
        for (int x = 131; x <= 158; x++) pixels[154 * W + x] = 0;
        for (int y = 140; y <= 154; y++) {
            pixels[y * W + 92] = 0;
            if (rightHook) pixels[y * W + 158] = 0;
        }
        return TripletRhythmDetector.apply(NOTES, BARS, pixels, W, H);
    }
}
