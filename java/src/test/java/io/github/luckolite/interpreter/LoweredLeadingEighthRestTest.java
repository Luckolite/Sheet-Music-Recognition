// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

import static org.junit.Assert.*;
import static io.github.luckolite.interpreter.PrintedRestTupletScaleTest.line;

public class LoweredLeadingEighthRestTest {
    private static final int W = 800, H = 420;
    private static final List<MeasureRegion> MEASURES =
            List.of(new MeasureRegion(0, 1, 100f / H, 285f / H));
    private static final SixteenthRestDetector.Staff STAFF =
            new SixteenthRestDetector.Staff(128, 208, 20, 0, 1);
    private static final ScoreNoteEvent BULB = note(300, 199);
    private static final List<ScoreNoteEvent> NOTES = List.of(BULB, note(347, 228), note(388, 208));

    private static ScoreNoteEvent note(int x, int y) {
        return new ScoreNoteEvent(0, x / (float) W, 5, 0, 1, y / (float) H, false, 0, 1);
    }

    private static byte[] ink(boolean connected, boolean rest, boolean rule) {
        byte[] gray = new byte[W * H];
        Arrays.fill(gray, (byte) 255);
        for (int y = 128; y < 208; y += 20) line(gray, 40, y, 720, y, 3);
        if (rule) line(gray, 40, 208, 720, 208, 3);
        for (int y = 193; y <= 204; y++) {
            int radius = 7 - Math.abs(y - 199) / 2;
            line(gray, 300 - radius, y, 300 + radius, y, 1);
        }
        if (rest) {
            line(gray, 303, 201, 317, 200, 5);
            line(gray, 318, 195, 306, 229, 5);
        }
        line(gray, 335, 228, 335, 272, 3);
        line(gray, 376, 208, 376, 266, 3);
        if (connected) line(gray, 335, 272, 376, 266, 5);
        return gray;
    }

    private static ScoreRestEvent read(byte[] gray) {
        return PrintedEighthRestRecovery.loweredLeadingEighth(gray, W, H, MEASURES, NOTES, STAFF, BULB, 300);
    }

    @Test
    public void provedBeamAndLoweredRestReplaceTheBulb() {
        byte[] gray = ink(true, true, true);
        byte[] original = gray.clone();
        var rest = read(gray);
        assertNotNull(rest);
        assertEquals(.5, rest.durationBeats(), 0);
        assertEquals(BULB.positionInMeasure(), rest.positionInMeasure(), 0);
        assertArrayEquals(original, gray);
    }

    @Test
    public void requiresACompleteRestAndConnectedBeamOnARealStaff() {
        assertNull(read(ink(true, false, true)));
        assertNull(read(ink(false, true, true)));
        assertNull(read(ink(true, true, false)));
    }
}
