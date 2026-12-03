// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertArrayEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class WrittenMixedThreeBeatSpansTest {
    private static final int WIDTH = 1300;
    private static final int HEIGHT = 355;
    private static final int[] STAFF_TOPS = {55, 185};
    private static final int STAFF_GAP = 16;
    private static final float[] SHORT = {3, 3, 3, 3};
    private static final float[] LONG = {4, 4, 4, 4};

    @Test
    public void mixedThreeQuarterRowPreservesItsLiteralClock() {
        assertArrayEquals(SHORT, recognize(false, false), 0);
    }

    @Test
    public void longerBarAndMissingSourceDotRetainDefaultClock() {
        assertArrayEquals(LONG, recognize(true, false), 0);
        assertArrayEquals(LONG, recognize(false, true), 0);
    }

    private static float[] recognize(boolean longerBar, boolean missingRawDot) {
        int start = 40, barWidth = 300;
        byte[] ink = new byte[WIDTH * HEIGHT];
        Arrays.fill(ink, (byte) 255);
        var notes = new ArrayList<ScoreNoteEvent>();
        var rests = new ArrayList<ScoreRestEvent>();
        var bars = new ArrayList<MeasureRegion>();
        var removable = new ArrayList<int[]>();
        for (int top : STAFF_TOPS)
            for (int line = 0; line < 5; line++)
                fill(ink, start, start + 4 * barWidth, top + line * STAFF_GAP, top + line * STAFF_GAP, 0);
        for (int i = 0; i <= 4; i++) {
            int x = start + i * barWidth;
            fill(ink, x - 1, x + 1, STAFF_TOPS[0], STAFF_TOPS[1] + 4 * STAFF_GAP, 0);
        }
        for (int bar = 0; bar < 4; bar++) {
            int left = start + bar * barWidth + 4;
            bars.add(new MeasureRegion(left / (float) WIDTH, (left + barWidth - 8f) / WIDTH,
                    45f / HEIGHT, 284f / HEIGHT));
            for (int staff = 0; staff < 2; staff++) {
                int y = STAFF_TOPS[staff] + 3 * STAFF_GAP + STAFF_GAP / 2;
                if (bar < 2) {
                    add(notes, ink, bar, staff, left, .14f, y, 0, 0, 2);
                    add(notes, ink, bar, staff, left, .53f, y, 0, 0, 1);
                    continue;
                }
                add(notes, ink, bar, staff, left, .12f, y, 1, 0, 0);
                rests.add(new ScoreRestEvent(bar, .24f, y / (float) HEIGHT, .03f,
                        staff, 2, .25, ScoreRestEvent.Kind.LITERAL));
                add(notes, ink, bar, staff, left, .34f, y, 2, 0, 0);
                add(notes, ink, bar, staff, left, .49f, y, 0, 1, 1);
                if (bar == 3) removable.add(new int[] {position(left, .49f) + 18, y});
                add(notes, ink, bar, staff, left, .81f, y, 1, 0, 0);
                if (longerBar && bar == 3) add(notes, ink, bar, staff, left, .94f, y, 0, 0, 1);
            }
        }
        byte[] raw = ink.clone();
        if (missingRawDot)
            for (var dot : removable) fill(raw, dot[0] - 2, dot[0] + 2, dot[1] - 2, dot[1] + 2, 255);
        var score = new ScorePageInterpretation(bars, notes, 0, List.of(), List.of(), List.of(),
                rests, List.of(), List.of(), List.of(), List.of(), ScoreSlurSource.empty(notes.size()), false);
        float[] result = LONG.clone();
        WrittenThreeBeatSpans.apply(score, ink, raw, WIDTH, HEIGHT, result);
        return result;
    }

    private static void add(List<ScoreNoteEvent> notes, byte[] ink, int bar, int staff, int left,
            float position, int y, int beams, int dots, float base) {
        int x = position(left, position);
        notes.add(new ScoreNoteEvent(bar, position, 1, staff, 2, y / (float) HEIGHT,
                false, dots, beams, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, base).withStemDirection(1));
        fill(ink, x - 7, x + 6, y - 4, y + 4, 0);
        if (base == 2) fill(ink, x - 4, x + 3, y - 2, y + 2, 255);
        if (dots == 1) fill(ink, x + 16, x + 20, y - 2, y + 2, 0);
        fill(ink, x + 5, x + 6, y - 32, y, 0);
    }

    private static int position(int left, float position) {
        return Math.round(left + position * 292);
    }

    private static void fill(byte[] ink, int left, int right, int top, int bottom, int value) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(ink, y * WIDTH + left, y * WIDTH + right + 1, (byte) value);
    }
}