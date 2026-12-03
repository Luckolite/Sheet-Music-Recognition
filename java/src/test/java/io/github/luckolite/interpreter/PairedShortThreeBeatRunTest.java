// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertArrayEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class PairedShortThreeBeatRunTest {
    private static final int WIDTH = 1250;
    private static final int HEIGHT = 340;
    private static final int GAP = 14;
    private static final int UPPER = 75;
    private static final int LOWER = 200;
    private static final int BAR_WIDTH = 400;

    @Test
    public void attachedEighthsCorroborateBothThreeBeatLanes() {
        assertArrayEquals(new float[] {3, 3, 3}, spans(6, true), 0);
    }

    @Test
    public void onePlaneOfBeamInkCannotCorroborateTheClock() {
        assertArrayEquals(new float[] {4, 4, 4}, spans(6, false), 0);
    }

    @Test
    public void visibleFourthBeatKeepsTheFullMeasure() {
        assertArrayEquals(new float[] {4, 4, 4}, spans(8, true), 0);
    }

    private static float[] spans(int eighths, boolean pairedBeamInk) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        for (int top : new int[] {UPPER, LOWER}) {
            for (int line = 0; line < 5; line++)
                fill(gray, 25, 1225, top + line * GAP, top + line * GAP);
        }
        for (int bar = 0; bar <= 3; bar++) {
            int x = 25 + BAR_WIDTH * bar;
            fill(gray, x - 1, x + 1, UPPER, LOWER + 4 * GAP);
        }
        var regions = new ArrayList<MeasureRegion>();
        var notes = new ArrayList<ScoreNoteEvent>();
        byte[] raw = gray.clone();
        for (int bar = 0; bar < 3; bar++) {
            int left = 25 + BAR_WIDTH * bar;
            regions.add(new MeasureRegion((left + 4f) / WIDTH, (left + 396f) / WIDTH,
                    48f / HEIGHT, 316f / HEIGHT));
            for (int staff = 0; staff < 2; staff++) {
                int y = (staff == 0 ? UPPER : LOWER) + 3 * GAP;
                int[] stemXs = new int[eighths];
                int rail = y - 3 * GAP;
                for (int attack = 0; attack < eighths; attack++) {
                    float position = (attack + .5f) / eighths;
                    int x = Math.round(left + 4 + 392 * position);
                    stemXs[attack] = x + 7;
                    notes.add(new ScoreNoteEvent(bar, position, 2, staff, 2, y / (float) HEIGHT,
                            false, 0, 1, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0).withStemDirection(1));
                    for (byte[] plane : new byte[][] {gray, raw}) {
                        fill(plane, x - 7, x + 7, y - 4, y + 4);
                        fill(plane, x + 6, x + 8, rail, y);
                    }
                }
                for (int attack = 0; attack + 1 < eighths; attack += 2) {
                    fill(gray, stemXs[attack], stemXs[attack + 1], rail, rail + 5);
                    if (pairedBeamInk) fill(raw, stemXs[attack], stemXs[attack + 1], rail, rail + 5);
                }
            }
        }
        var score = new ScorePageInterpretation(regions, notes, 0, List.of(), List.of(), List.of());
        float[] spans = {4, 4, 4};
        WrittenThreeBeatSpans.apply(score, gray, raw, WIDTH, HEIGHT, spans);
        return spans;
    }

    private static void fill(byte[] image, int left, int right, int top, int bottom) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(image, y * WIDTH + left, y * WIDTH + right + 1, (byte) 0);
    }
}
