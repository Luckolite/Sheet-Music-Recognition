// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertArrayEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class WrittenMixedTwoBeatSpansTest {
    private static final int WIDTH = 1300;
    private static final int HEIGHT = 355;
    private static final int UPPER = 55;
    private static final int LOWER = 185;
    private static final int GAP = 16;

    @Test
    public void pairedMixedRhythmsCloseThreeBars() {
        assertArrayEquals(new float[] {2, 2, 2}, writtenSpans(false, true), 0);
    }

    @Test
    public void longerVoiceAndMissingRawBeamKeepTheOriginalClock() {
        assertArrayEquals(new float[] {4, 4, 4}, writtenSpans(true, true), 0);
        assertArrayEquals(new float[] {4, 4, 4}, writtenSpans(false, false), 0);
    }

    @Test
    public void theSamePhysicalInkCannotOverrideDupleOrTripleOpeningMeter() {
        assertArrayEquals(new float[] {4, 4, 4}, writtenSpans(false, true, new ScoreMeterChange(0, 2, 2)), 0);
        assertArrayEquals(new float[] {4, 4, 4}, writtenSpans(false, true, new ScoreMeterChange(0, 3, 4)), 0);
    }

    private static float[] writtenSpans(boolean fourQuarters, boolean rawUpperBeam) {
        return writtenSpans(fourQuarters, rawUpperBeam, new ScoreMeterChange(0, 4, 4));
    }

    private static float[] writtenSpans(boolean fourQuarters, boolean rawUpperBeam, ScoreMeterChange openingMeter) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        for (int top : new int[] {UPPER, LOWER})
            for (int line = 0; line < 5; line++)
                fill(gray, 40, 1240, top + line * GAP, top + line * GAP, (byte) 0);
        var regions = new ArrayList<MeasureRegion>();
        var notes = new ArrayList<ScoreNoteEvent>();
        var beamRanges = new ArrayList<int[]>();
        for (int bar = 0; bar < 3; bar++) {
            int left = 40 + 400 * bar;
            fill(gray, left - 1, left + 1, UPPER, LOWER + 4 * GAP, (byte) 0);
            regions.add(new MeasureRegion((left + 4f) / WIDTH, (left + 396f) / WIDTH,
                    45f / HEIGHT, 284f / HEIGHT));
            float[] positions = fourQuarters
                    ? new float[] {.12f, .24f, .36f, .57f, .69f, .81f}
                    : new float[] {.12f, .38f, .64f};
            for (int staff = 0; staff < 2; staff++) {
                int bottom = (staff == 0 ? UPPER : LOWER) + 4 * GAP;
                int yBeam = bottom - 61;
                for (int i = 0; i < positions.length; i++) {
                    int x = Math.round(left + 4 + positions[i] * 392);
                    boolean eighth = i % 3 < 2;
                    for (int step : new int[] {0, 2}) {
                        int y = bottom - step * GAP / 2;
                        notes.add(new ScoreNoteEvent(bar, positions[i], step, staff, 2, y / (float) HEIGHT,
                                false, 0, eighth ? 1 : 0, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, eighth ? 0 : 1)
                                .withStemDirection(1));
                        fill(gray, x - 7, x + 7, y - 4, y + 4, (byte) 0);
                    }
                    fill(gray, x + 6, x + 7, yBeam, bottom, (byte) 0);
                    if (i % 3 != 1) continue;
                    int prior = Math.round(left + 4 + positions[i - 1] * 392);
                    fill(gray, prior + 6, x + 7, yBeam, yBeam + 7, (byte) 0);
                    if (staff == 0) beamRanges.add(new int[] {prior + 10, x + 3, yBeam, yBeam + 7});
                }
            }
        }
        fill(gray, 1239, 1241, UPPER, LOWER + 4 * GAP, (byte) 0);
        byte[] raw = gray.clone();
        if (!rawUpperBeam) {
            for (var range : beamRanges)
                fill(raw, range[0], range[1], range[2], range[3], (byte) 255);
        }
        var score = new ScorePageInterpretation(regions, notes, 0, List.of(), List.of());
        float[] spans = {4, 4, 4};
        WrittenTwoBeatSpans.apply(score, openingMeter, gray, raw, WIDTH, HEIGHT, spans);
        return spans;
    }

    private static void fill(byte[] image, int left, int right, int top, int bottom, byte value) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(image, y * WIDTH + left, y * WIDTH + right + 1, value);
    }
}
