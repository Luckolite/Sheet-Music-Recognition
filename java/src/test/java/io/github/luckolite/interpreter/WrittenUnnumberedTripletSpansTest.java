// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertArrayEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class WrittenUnnumberedTripletSpansTest {
    private static final int W = 1300;
    private static final int H = 355;
    private static final int UPPER = 55;
    private static final int LOWER = 185;
    private static final int GAP = 16;
    private static final float[] POSITIONS = {.10f, .25f, .40f, .57f, .73f, .88f};
    private static final float[] DEFAULT = {4, 4, 4, 4};

    @Test
    public void pairedTripletBeamsAndCompleteBassProveTwoQuarters() {
        assertArrayEquals(new float[] {2, 2, 2, 2}, spans(false, false), 0);
    }

    @Test
    public void compoundBassAndBrokenSourceBeamsRetainTheOriginalSpan() {
        assertArrayEquals(DEFAULT, spans(true, false), 0);
        assertArrayEquals(DEFAULT, spans(false, true), 0);
    }

    private static float[] spans(boolean compound, boolean brokenSource) {
        byte[] gray = new byte[W * H];
        Arrays.fill(gray, (byte) 255);
        for (int top : new int[] {UPPER, LOWER})
            for (int line = 0; line < 5; line++)
                fill(gray, 40, 1240, top + line * GAP, top + line * GAP, 0);
        var regions = new ArrayList<MeasureRegion>();
        var notes = new ArrayList<ScoreNoteEvent>();
        var gaps = new ArrayList<int[]>();
        int yHead = UPPER + 2 * GAP + 8, yBeam = yHead - 49, yBass = LOWER + 2 * GAP + 8;
        for (int bar = 0; bar < 4; bar++) {
            int left = 44 + 300 * bar;
            fill(gray, left - 5, left - 3, UPPER, LOWER + 4 * GAP, 0);
            regions.add(new MeasureRegion(left / (float) W, (left + 292f) / W, 45f / H, 284f / H));
            for (int i = 0; i < POSITIONS.length; i++) {
                float x = POSITIONS[i];
                add(notes, gray, bar, 0, left, x, yHead, 1, 0, 0);
                fill(gray, px(left, x) + 6, px(left, x) + 7, yBeam, yHead, 0);
            }
            for (int first : new int[] {0, 3}) {
                int x = px(left, POSITIONS[first]) + 6, end = px(left, POSITIONS[first + 2]) + 7;
                fill(gray, x, end, yBeam, yBeam + 6, 0);
                gaps.add(new int[] {x + 12, x + 24});
            }
            if (bar < 2 || compound) {
                add(notes, gray, bar, 1, left, POSITIONS[0], yBass, 0, compound ? 1 : 0, 1);
                add(notes, gray, bar, 1, left, POSITIONS[3], yBass, 0, compound ? 1 : 0, 1);
            } else {
                add(notes, gray, bar, 1, left, POSITIONS[0], yBass, 0, 0, 2);
            }
        }
        fill(gray, 1239, 1241, UPPER, LOWER + 4 * GAP, 0);
        byte[] raw = gray.clone();
        if (brokenSource)
            for (var range : gaps) fill(raw, range[0], range[1], yBeam, yBeam + 6, 255);
        var score = new ScorePageInterpretation(regions, notes, 0, List.of(), List.of());
        float[] result = DEFAULT.clone();
        WrittenTwoBeatSpans.apply(score, new ScoreMeterChange(0, 4, 4), gray, raw, W, H, result);
        return result;
    }

    private static void add(List<ScoreNoteEvent> notes, byte[] gray, int bar, int staff, int left,
            float pos, int y, int beams, int dots, float duration) {
        int x = px(left, pos);
        notes.add(new ScoreNoteEvent(bar, pos, 3, staff, 2, y / (float) H, false, dots,
                beams, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, duration).withStemDirection(1));
        fill(gray, x - 7, x + 6, y - 4, y + 4, 0);
        if (duration == 2) fill(gray, x - 4, x + 3, y - 2, y + 2, 255);
        if (dots > 0) fill(gray, x + 17, x + 21, y - 2, y + 2, 0);
        fill(gray, x + 5, x + 7, y - 32, y, 0);
    }

    private static int px(int left, float position) {
        return Math.round(left + position * 292);
    }

    private static void fill(byte[] gray, int left, int right, int top, int bottom, int value) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(gray, y * W + left, y * W + right + 1, (byte) value);
    }
}