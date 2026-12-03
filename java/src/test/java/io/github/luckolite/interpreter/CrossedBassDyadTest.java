// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class CrossedBassDyadTest {
    private static final int WIDTH = 420;
    private static final int HEIGHT = 265;
    private static final float GAP = 18;

    @Test
    public void taperedOpposedShaftsKeepTheDyadsInTheMovingBassVoice() {
        var fixture = fixture(3);
        var original = List.copyOf(fixture.notes);
        restore(fixture);
        for (int i = 0; i < original.size(); i += 4) {
            for (int member : new int[] {i + 1, i + 2}) {
                var before = original.get(member);
                var after = fixture.notes.get(member);
                assertEquals(1, after.staffIndex());
                assertEquals(1, after.beamCount());
                assertEquals(0, after.unbeamedDurationBeats(), 0);
                assertEquals(-1, after.stemDirection());
                assertEquals(before.diatonicPitchIdentity(), after.diatonicPitchIdentity());
                assertEquals(before.pageY(), after.pageY(), 0);
                assertFalse(after.crossStaffBeam());
            }
            assertEquals(original.get(i), fixture.notes.get(i));
            assertEquals(original.get(i + 3), fixture.notes.get(i + 3));
        }
    }

    @Test
    public void incompleteBassRailRunDoesNotMoveAnyHeads() {
        var fixture = fixture(2);
        var original = List.copyOf(fixture.notes);
        restore(fixture);
        assertEquals(original, fixture.notes);
    }

    @Test
    public void crossStaffSlursWithoutBeamsKeepTheirStaffAssignments() {
        var fixture = fixture(0);
        var original = List.copyOf(fixture.notes);
        restore(fixture);
        assertEquals(original, fixture.notes);
    }

    private static void restore(Fixture fixture) {
        CrossStaffBeamDetector.restoreCrossedBassDyads(fixture.notes, fixture.heads,
                fixture.gray, WIDTH, HEIGHT);
    }

    private record Fixture(List<ScoreNoteEvent> notes, List<CrossStaffBeamDetector.Head> heads, byte[] gray) {}

    private static Fixture fixture(int rails) {
        var fixture = new Fixture(new ArrayList<>(), new ArrayList<>(), new byte[WIDTH * HEIGHT]);
        Arrays.fill(fixture.gray, (byte) 255);
        for (int group = 0; group < 3; group++) {
            int high = 45 + group * 120;
            int low = high + 58;
            head(fixture, high, 42, 0, 10, 0, 1);
            head(fixture, high, 81, 0, 4, 0, -1);
            head(fixture, high, 99, 0, 2, 0, -1);
            head(fixture, low, 236, 1, 8, 1, 1);
            int left = high - 10;
            int right = low + 10;
            for (int y = 81; y <= 155; y++)
                if (y < 105 || y > 118) ink(fixture.gray, left, y, 1, 0);
            for (int y = 171; y <= 236; y++)
                if (y < 213 || y > 223) ink(fixture.gray, right, y, 1, 0);
            if (group < rails)
                for (int x = left; x <= right; x++)
                    ink(fixture.gray, x, Math.round(155 + 16f * (x - left) / (right - left)), 0, 4);
            for (int x = left; x <= right; x++) {
                float pos = (x - left) / (float) (right - left);
                ink(fixture.gray, x, Math.round(157 + 76 * (2 * pos - pos * pos)), 0, 0);
            }
        }
        return fixture;
    }

    private static void head(Fixture fixture, int x, int y, int staff, int step, int beam, int direction) {
        fixture.heads.add(new CrossStaffBeamDetector.Head(x, y, GAP));
        fixture.notes.add(new ScoreNoteEvent(0, x / (float) WIDTH, step, staff, 2, y / (float) HEIGHT,
                false, 0, beam, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, beam == 0 ? 1 : 0, 1, 0, 0,
                staff == 0 ? ScoreNoteEvent.CLEF_TREBLE : ScoreNoteEvent.CLEF_BASS,
                false, 0, false, 0, 0, 1, direction, ScoreNoteEvent.Kind.PITCHED, ScoreNoteEvent.VisualSize.FULL));
        ink(fixture.gray, x, y, 10, 6);
    }

    private static void ink(byte[] gray, int x, int y, int across, int vertical) {
        for (int row = y - vertical; row <= y + vertical; row++)
            for (int col = x - across; col <= x + across; col++)
                gray[row * WIDTH + col] = 35;
    }
}
