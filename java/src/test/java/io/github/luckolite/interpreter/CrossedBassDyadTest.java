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

    @Test
    public void paleBassShaftMustJoinTheRailInBothImagePlanes() {
        var fixture = fixture(3);
        var original = List.copyOf(fixture.notes);
        int right = 45 + 120 + 58 + 10;
        for (int y = 175; y <= 226; y++)
            for (int x = right - 1; x <= right + 1; x++)
                fixture.gray[y * WIDTH + x] = (byte) 194;
        byte[] source = fixture.gray.clone();
        for (int y = 186; y <= 203; y++)
            for (int x = right - 4; x <= right + 4; x++)
                source[y * WIDTH + x] = (byte) 255;
        CrossStaffBeamDetector.restoreCrossedBassDyads(fixture.notes, fixture.heads,
                fixture.gray, source, WIDTH, HEIGHT);
        assertEquals(original, fixture.notes);
        CrossStaffBeamDetector.restoreCrossedBassDyads(fixture.notes, fixture.heads,
                fixture.gray, fixture.gray.clone(), WIDTH, HEIGHT);
        for (int i = 0; i < 3; i++) {
            assertEquals(1, fixture.notes.get(i * 4 + 1).staffIndex());
            assertEquals(1, fixture.notes.get(i * 4 + 2).staffIndex());
        }
    }


    @Test
    public void threeEqualBassAttacksClearOneUnsupportedDotAndRestoreAllSixChordHeads() {
        var source = fixture(3);
        int bass = 7;
        var note = source.notes.get(bass);
        source.notes.set(bass, note.withBeamDotsAndStem(1, 1, 1));
        CrossStaffBeamDetector.restoreCrossedBassDyads(source.notes, source.heads,
                source.gray, source.gray.clone(), WIDTH, HEIGHT);
        assertEquals(note, source.notes.get(bass));
        for (int i = 0; i < 3; i++) {
            assertEquals(1, source.notes.get(i * 4 + 1).staffIndex());
            assertEquals(1, source.notes.get(i * 4 + 2).staffIndex());
        }
    }

    @Test
    public void dotInEitherRasterPreservesTheRecognizedRhythmAndStaffs() {
        for (boolean prepared : new boolean[] {false, true}) {
            var source = fixture(3);
            int bass = 7;
            var note = source.notes.get(bass);
            source.notes.set(bass, note.withBeamDotsAndStem(1, 1, 1));
            var before = List.copyOf(source.notes);
            byte[] raw = source.gray.clone();
            var head = source.heads.get(bass);
            ink(prepared ? source.gray : raw, Math.round(head.x() + 24), Math.round(head.y() - 6), 2, 2);
            CrossStaffBeamDetector.restoreCrossedBassDyads(source.notes, source.heads, source.gray, raw, WIDTH, HEIGHT);
            assertEquals(before, source.notes);
        }
    }

    private static void restore(Fixture fixture) {
        CrossStaffBeamDetector.restoreCrossedBassDyads(fixture.notes, fixture.heads,
                fixture.gray, null, WIDTH, HEIGHT);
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
