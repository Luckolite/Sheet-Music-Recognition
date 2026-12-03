// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class PrintedEighthRelayTest {
    private static final int WIDTH = 560, HEIGHT = 540;
    private static final int[] XS = {104, 158, 204, 248, 290, 342};

    @Test
    public void ownsThreeEighthPairsAroundTwoIndependentQuarterRests() {
        var page = score(true);
        float[] beats = {4, 4};
        WrittenThreeBeatSpans.apply(page, raster(true), raster(true), WIDTH, HEIGHT, beats);
        assertArrayEquals(new float[] {4, 3}, beats, 0);
        try (var timing = ScoreNoteTiming.beginTimingSession(page)) {
            for (int i = 0; i < page.notes().size(); i++) {
                var note = page.notes().get(i);
                assertEquals((i / 2) * .5, ScoreNoteTiming.beatInMeasure(note, page.notes(), 3), 1.e-8);
                assertEquals(.5, ScoreNoteTiming.resolvedWrittenDurationBeats(note, page.notes(), 3), 1.e-8);
            }
        }
    }

    @Test
    public void brokenBeamOrMissingRestCannotShortenTheBar() {
        var raw = raster(true);
        float[] beats = {4, 4};
        WrittenThreeBeatSpans.apply(score(true), raster(false), raw, WIDTH, HEIGHT, beats);
        assertArrayEquals(new float[] {4, 4}, beats, 0);
        WrittenThreeBeatSpans.apply(score(false), raw, raw, WIDTH, HEIGHT, beats);
        assertArrayEquals(new float[] {4, 4}, beats, 0);
        var twoRails = raw.clone();
        rect(twoRails, XS[0] - 11, 197, XS[1] - 9, 206);
        WrittenThreeBeatSpans.apply(score(true), twoRails, twoRails, WIDTH, HEIGHT, beats);
        assertArrayEquals(new float[] {4, 4}, beats, 0);
    }

    private static ScorePageInterpretation score(boolean closingRest) {
        var notes = new ArrayList<ScoreNoteEvent>();
        for (int i = 0; i < XS.length; i++) {
            boolean lower = i == 2 || i == 3;
            for (int head = 0; head < 2; head++) {
                int y = (lower ? 329 : 110) + 23 * head;
                notes.add(new ScoreNoteEvent(1, position(i), 4 - 2 * head, lower ? 1 : 0,
                        2, y / (float) HEIGHT, false, 0, 1, ScoreNoteEvent.ACCIDENTAL_FROM_KEY,
                        0, 1, i == 3 ? 1 : 0, 0, lower ? 18 : 30, false, i == 2 ? 1 : 0,
                        false, 0, 0, 1, lower ? 1 : -1, ScoreNoteEvent.Kind.PITCHED,
                        ScoreNoteEvent.VisualSize.FULL));
            }
        }
        var rests = new ArrayList<ScoreRestEvent>();
        rests.add(new ScoreRestEvent(1, position(0), .64f, .02f, 1, 2, 1));
        if (closingRest) rests.add(new ScoreRestEvent(1, position(4), .64f, .02f, 1, 2, 1));
        return new ScorePageInterpretation(List.of(new MeasureRegion(.02f, .10f, .10f, .74f),
                new MeasureRegion(70 / (float) WIDTH, 380 / (float) WIDTH,
                        55 / (float) HEIGHT, 397 / (float) HEIGHT)), notes).withRests(rests);
    }

    private static float position(int i) {
        return (XS[i] - 70) / 310f;
    }

    private static byte[] raster(boolean middleBeam) {
        var image = new byte[WIDTH * HEIGHT];
        Arrays.fill(image, (byte) 255);
        for (int i = 0; i < XS.length; i++) {
            boolean lower = i == 2 || i == 3;
            int y = lower ? 329 : 110, axis = XS[i] + (lower ? 10 : -10);
            rect(image, XS[i] - 10, y - 5, XS[i] + 10, y + 5);
            rect(image, XS[i] - 10, y + 18, XS[i] + 10, y + 28);
            rect(image, axis - 1, lower ? 279 : 110, axis + 1, lower ? 352 : 188);
        }
        rect(image, XS[0] - 11, 182, XS[1] - 9, 193);
        if (middleBeam) rect(image, XS[2] + 9, 273, XS[3] + 11, 285);
        rect(image, XS[4] - 11, 182, XS[5] - 9, 193);
        return image;
    }

    private static void rect(byte[] image, int left, int top, int right, int bottom) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(image, y * WIDTH + left, y * WIDTH + right + 1, (byte) 0);
    }
}
