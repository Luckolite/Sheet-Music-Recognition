// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class HollowHeadSymbolShaftTest {
    private static final int WIDTH = 360, HEIGHT = 320, HEAD_X = 150, HEAD_Y = 190;

    @Test
    public void symbolLabelCannotHideAttachedHalfShaft() {
        assertEquals(2, readDuration(HEAD_Y), 0);
    }

    @Test
    public void detachedSymbolShaftCannotShortenOpenHead() {
        assertEquals(4, readDuration(HEAD_Y - 24), 0);
    }

    private static float readDuration(int shaftBottom) {
        byte[] labels = new byte[WIDTH * HEIGHT], gray = new byte[labels.length];
        Arrays.fill(gray, (byte) 245);
        for (int row = 120; row <= 200; row += 20) {
            for (int x = 24; x <= WIDTH - 24; x++) {
                int at = row * WIDTH + x;
                labels[at] = OmrMeasurePostProcessor.STAFF;
                gray[at] = 35;
            }
        }
        for (int y = HEAD_Y - 11; y <= HEAD_Y + 11; y++) {
            for (int x = HEAD_X - 15; x <= HEAD_X + 15; x++) {
                double u = .89 * (x - HEAD_X) - .46 * (y - HEAD_Y);
                double v = .46 * (x - HEAD_X) + .89 * (y - HEAD_Y);
                double oval = u * u / 196 + v * v / 85;
                if (oval <= 1) {
                    int at = y * WIDTH + x;
                    labels[at] = OmrMeasurePostProcessor.NOTEHEAD;
                    gray[at] = (byte) (oval < .46 ? 245 : 25);
                }
            }
        }
        for (int y = HEAD_Y - 68; y <= shaftBottom; y++) {
            for (int x = HEAD_X + 10; x <= HEAD_X + 12; x++) {
                int at = y * WIDTH + x;
                if (labels[at] != OmrMeasurePostProcessor.NOTEHEAD)
                    labels[at] = OmrMeasurePostProcessor.SYMBOL;
                gray[at] = 25;
            }
        }
        var notes = OmrScoreInterpreter.analyze(labels, gray, WIDTH, HEIGHT,
                List.of(new MeasureRegion(.05f, .95f, .25f, .8f)), gray).notes();
        assertEquals(1, notes.size());
        return notes.get(0).unbeamedDurationBeats();
    }
}
