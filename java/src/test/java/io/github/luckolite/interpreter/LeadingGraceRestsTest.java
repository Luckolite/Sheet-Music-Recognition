// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class LeadingGraceRestsTest {
    private static final int W = 480, H = 200;
    private final byte[] labels = new byte[W * H];
    private final byte[] gray = new byte[W * H];

    @Test
    public void readsOnlyACompletePrefixInBothSourceViews() {
        Arrays.fill(gray, (byte) 255);
        for (int y = 60; y <= 124; y += 16)
            Arrays.fill(gray, y * W + 10, y * W + 470, (byte) 135);

        for (int y = 67; y <= 114; y++) {
            int phase = y - 67;
            int offset = phase < 12 ? phase / 2 - 4 : phase < 26
                    ? 10 - phase / 2 : phase < 38 ? 3 - (phase - 26) / 2 : (phase - 38) / 3 - 3;
            int half = phase < 7 || phase > 41 || phase >= 24 && phase <= 27 ? 2 : 5;
            ink(y, 180 + offset - half, 180 + offset + half);
            if (phase >= 33 && phase <= 37) ink(y, 182, 187);
        }
        for (int y = 84; y <= 112; y++) {
            int tip = 253 - (y - 84) * 10 / 28;
            ink(y, tip - 1, tip + 2);
            if (y >= 86 && y <= 94) ink(y, 239, 245 + Math.min(y - 86, 3));
        }
        var bars = List.of(new MeasureRegion(20f / W, 158f / W, .24f, .67f),
                new MeasureRegion(160f / W, 450f / W, .24f, .67f));
        var staffs = List.of(new SixteenthRestDetector.Staff(60, 124, 16, 0, 1));
        var notes = List.of(note(270, 2), note(288, 2), note(307, 2), note(333, 1));
        var marked = List.of(asGrace(notes.get(0)), asGrace(notes.get(1)), asGrace(notes.get(2)), notes.get(3));
        byte[] original = gray.clone();
        var rests = LeadingGraceRests.recover(List.of(), bars, staffs, notes, () -> marked,
                labels, gray, original, W, H);
        assertEquals(List.of(1.0, .5), rests.stream().map(ScoreRestEvent::durationBeats).toList());
        assertEquals(List.of(), LeadingGraceRests.recover(List.of(), bars, staffs, notes, () -> notes,
                labels, gray, original, W, H));
        for (int y = 84; y <= 113; y++) Arrays.fill(original, y * W + 238, y * W + 255, (byte) 255);
        assertEquals(List.of(), LeadingGraceRests.recover(List.of(), bars, staffs, notes, () -> marked,
                labels, gray, original, W, H));
    }

    private static ScoreNoteEvent note(int x, int beam) {
        return new ScoreNoteEvent(1, (x - 160) / 290f, 4, 0, 1, 92f / H, false, 0, beam);
    }

    private static ScoreNoteEvent asGrace(ScoreNoteEvent n) {
        return n.withArticulations(NoteOrnament.GRACE);
    }

    private void ink(int y, int left, int right) {
        Arrays.fill(gray, y * W + left, y * W + right + 1, (byte) 16);
        Arrays.fill(labels, y * W + left, y * W + right + 1, OmrMeasurePostProcessor.STEM_OR_REST);
    }
}
