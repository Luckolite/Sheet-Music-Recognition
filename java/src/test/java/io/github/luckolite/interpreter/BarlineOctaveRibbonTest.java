// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public final class BarlineOctaveRibbonTest {
    private static final int WIDTH = 680, HEIGHT = 375;
    private static final List<PlayingTechniqueDetector.Staff> STAFFS = List.of(
            new PlayingTechniqueDetector.Staff(175, 215, 10, 0, 2),
            new PlayingTechniqueDetector.Staff(280, 320, 10, 1, 2));
    private static final List<MeasureRegion> BARS = List.of(
            new MeasureRegion(100f / WIDTH, 300f / WIDTH, 0, 1),
            new MeasureRegion(300f / WIDTH, 620f / WIDTH, 0, 1));

    @Test
    public void barlineAttachedEightOwnsOnlyTheLowerStaffUntilItsDottedReturn() {
        byte[] source = page();
        var notes = List.of(note(0, 0, .38f), note(0, 1, .10f), note(1, 1, .54f), note(1, 1, .80f));
        assertEquals(List.of(0, 1, 1, 0), shifts(notes, source, source.clone()));

        byte[] noHook = source.clone();
        for (int y = 245; y <= 262; y++) {
            Arrays.fill(noHook, y * WIDTH + 503, y * WIDTH + 506, (byte) 255);
        }
        assertEquals(List.of(0, 0, 0, 0), shifts(notes, source, noHook));

        byte[] noDigit = source.clone();
        for (int y = 249; y <= 264; y++) {
            Arrays.fill(noDigit, y * WIDTH + 101, y * WIDTH + 113, (byte) 255);
        }
        assertEquals(List.of(0, 0, 0, 0), shifts(notes, noDigit, source));
    }

    private static byte[] page() {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        fill(gray, 100, 200, 101, 318);
        fill(gray, 298, 200, 299, 318);
        fill(gray, 104, 249, 110, 249);
        fill(gray, 103, 250, 104, 255);
        fill(gray, 110, 250, 111, 255);
        fill(gray, 104, 256, 111, 257);
        fill(gray, 101, 258, 105, 261);
        fill(gray, 110, 258, 112, 262);
        fill(gray, 104, 262, 106, 262);
        fill(gray, 109, 262, 110, 262);
        for (int x = 113; x <= 503; x += 5) {
            int rise = Math.max(0, Math.min(x - 410, 65)) / 6;
            fill(gray, x, 252 - rise, x + 2, 253 - rise);
        }
        fill(gray, 503, 247, 504, 249);
        fill(gray, 503, 252, 504, 254);
        return gray;
    }

    private static void fill(byte[] ink, int left, int top, int right, int bottom) {
        for (int y = top; y <= bottom; y++) {
            Arrays.fill(ink, y * WIDTH + left, y * WIDTH + right + 1, (byte) 0);
        }
    }

    private static ScoreNoteEvent note(int bar, int staff, float position) {
        return new ScoreNoteEvent(bar, position, 2, staff, 2, (staff == 0 ? 200 : 300) / (float) HEIGHT,
                false, 0, 1, 0, 1).withClef(ScoreNoteEvent.CLEF_TREBLE);
    }

    private static List<Integer> shifts(List<ScoreNoteEvent> notes, byte[] source, byte[] prepared) {
        return OctaveMarkDetector.apply(List.of(), STAFFS, BARS, notes, source, WIDTH, HEIGHT,
                null, List.of(), prepared).stream().map(ScoreNoteEvent::octaveShift).toList();
    }
}
