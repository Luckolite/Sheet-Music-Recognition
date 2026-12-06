// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class FermataSourcePlaneTest {
    private static final int WIDTH = 500;
    private static final int HEIGHT = 400;
    private static final int CENTER_X = 250;
    private static final int CENTER_Y = 200;

    @Test
    public void weakUprightFermataUsesAlignedOriginal() {
        verifySourcePlane(false);
    }

    @Test
    public void weakInvertedFermataUsesAlignedOriginal() {
        verifySourcePlane(true);
    }

    private static void verifySourcePlane(boolean inverted) {
        byte[] labels = new byte[WIDTH * HEIGHT];
        byte[] blank = new byte[labels.length];
        Arrays.fill(blank, (byte) 255);
        byte[] raster = blank.clone();
        drawSoftFermata(raster, inverted);
        int noteY = CENTER_Y + (inverted ? -30 : 30);
        var note = new ScoreNoteEvent(
                0, .5f, 0, 0, 1, noteY / (float) HEIGHT, false, 1, 0, 2, 1f);
        var measure = new MeasureRegion(.1f, .9f, .1f, .9f);
        var score = new ScorePageInterpretation(
                List.of(measure), List.of(note), 1, List.of(), List.of(), List.of(), List.of());
        var staffs = List.of(new PlayingTechniqueDetector.Staff(noteY - 32, noteY + 32, 16, 0, 1));

        var source = ScoreFermataDetector.withFermatasFromSource(
                score, labels, blank, raster, WIDTH, HEIGHT, staffs, null);
        var preparedOnlyMark = ScoreFermataDetector.withFermatasFromSource(
                score, labels, raster, blank, WIDTH, HEIGHT, staffs, null);
        var preparedFallback = ScoreFermataDetector.withFermatasFromSource(
                score, labels, raster, null, WIDTH, HEIGHT, staffs, null);

        assertEquals(1, source.expressiveEvents().size());
        assertEquals(inverted ? "fermata inverted" : "fermata",
                source.expressiveEvents().getFirst().qualifierText());
        assertTrue(preparedOnlyMark.expressiveEvents().isEmpty());
        assertEquals(source.expressiveEvents(), preparedFallback.expressiveEvents());
    }

    private static void drawSoftFermata(byte[] raster, boolean inverted) {
        for (int dy = -2; dy <= 2; dy++)
            for (int dx = -3; dx <= 3; dx++)
                if (!(Math.abs(dx) == 3 && Math.abs(dy) == 2))
                    raster[(CENTER_Y + dy) * WIDTH + CENTER_X + dx] = (byte) 190;
        for (int dy = 0; dy < 2; dy++)
            for (int dx = -2; dx < 2; dx++)
                raster[(CENTER_Y + dy) * WIDTH + CENTER_X + dx] = (byte) 140;
        for (int dx = -12; dx <= 12; dx++) {
            int rise = (int) Math.round(3 + 10 * Math.sqrt(1 - dx * dx / 144.0));
            int y = CENTER_Y + (inverted ? rise : -rise);
            raster[y * WIDTH + CENTER_X + dx] = (byte) 145;
            raster[(inverted ? y - 1 : y + 1) * WIDTH + CENTER_X + dx] = (byte) 145;
        }
    }
}
