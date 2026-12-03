// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertArrayEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class WrittenDottedPulseSpansTest {
    private static final int W = 1000, H = 355, UPPER = 55, LOWER = 185, GAP = 16;
    private static final float[] DEFAULT = {4, 4, 4};

    @Test
    public void literalEighthRestsAndDottedBassProveThreeQuarters() {
        assertArrayEquals(new float[] {3, 3, 3}, spans(false, false), 0);
    }

    @Test
    public void longerUpperVoiceAndMissingRawDotRetainFourQuarters() {
        assertArrayEquals(DEFAULT, spans(true, false), 0);
        assertArrayEquals(DEFAULT, spans(false, true), 0);
    }

    private static float[] spans(boolean longerUpper, boolean missingSourceDot) {
        byte[] gray = new byte[W * H];
        Arrays.fill(gray, (byte) 255);
        for (int top : new int[] {UPPER, LOWER})
            for (int line = 0; line < 5; line++)
                fill(gray, 40, 940, top + line * GAP, top + line * GAP, 0);

        var regions = new ArrayList<MeasureRegion>();
        var notes = new ArrayList<ScoreNoteEvent>();
        var rests = new ArrayList<ScoreRestEvent>();
        int lowerY = LOWER + 3 * GAP + GAP / 2;
        for (int bar = 0; bar < 3; bar++) {
            int left = 44 + bar * 300;
            fill(gray, left - 5, left - 3, UPPER, LOWER + 4 * GAP, 0);
            regions.add(new MeasureRegion(left / (float) W, (left + 292f) / W,
                    45f / H, 284f / H));
            for (float x : new float[] {.10f, .57f}) {
                notes.add(note(bar, 1, x, lowerY, 0, 1, 1));
                int center = xPixel(left, x);
                fill(gray, center - 7, center + 6, lowerY - 4, lowerY + 4, 0);
                fill(gray, center + 5, center + 6, lowerY - 32, lowerY, 0);
                fill(gray, center + 16, center + 20, lowerY - 2, lowerY + 2, 0);
                rests.add(new ScoreRestEvent(bar, x, .34f, .04f, 0, 2, .5,
                        ScoreRestEvent.Kind.LITERAL));
            }
            int upperY = UPPER + 2 * GAP + GAP / 2;
            for (float x : new float[] {.24f, .39f, .71f, .86f})
                notes.add(note(bar, 0, x, upperY, 1, 0, 0));
            if (longerUpper && bar == 1) notes.add(note(bar, 0, .97f, upperY, 1, 0, 0));
        }
        fill(gray, 939, 941, UPPER, LOWER + 4 * GAP, 0);
        byte[] raw = gray.clone();
        if (missingSourceDot) {
            int lastDot = xPixel(644, .57f) + 18;
            fill(raw, lastDot - 2, lastDot + 2, lowerY - 2, lowerY + 2, 255);
        }
        var score = new ScorePageInterpretation(regions, notes, 0, List.of(), List.of(), List.of(),
                rests, List.of(), List.of(), List.of(), List.of(), ScoreSlurSource.empty(notes.size()), false);
        float[] observed = DEFAULT.clone();
        WrittenThreeBeatSpans.apply(score, gray, raw, W, H, observed);
        return observed;
    }

    private static ScoreNoteEvent note(int bar, int staff, float x, int y, int beams, int dots, float base) {
        return new ScoreNoteEvent(bar, x, 1, staff, 2, y / (float) H, false, dots, beams,
                ScoreNoteEvent.ACCIDENTAL_FROM_KEY, base).withStemDirection(1);
    }

    private static int xPixel(int left, float position) {
        return Math.round(left + 292 * position);
    }

    private static void fill(byte[] gray, int left, int right, int up, int down, int value) {
        for (int y = up; y <= down; y++)
            Arrays.fill(gray, y * W + left, y * W + right + 1, (byte) value);
    }
}