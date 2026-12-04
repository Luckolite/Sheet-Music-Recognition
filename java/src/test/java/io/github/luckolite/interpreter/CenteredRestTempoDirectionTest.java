// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public final class CenteredRestTempoDirectionTest {
    private static final int WIDTH = 500, HEIGHT = 260;
    private static final MeasureRegion BAR = new MeasureRegion(.40f, .78f, .35f, .70f);
    private static final PlayingTechniqueDetector.Staff STAFF =
            new PlayingTechniqueDetector.Staff(100, 164, 16, 0, 1);
    private static final ScoreRestEvent WHOLE = new ScoreRestEvent(0, .5f, .49f, .03f, 0, 1, 4);
    private static final PlayingTechniqueDetector.Word POCO =
            new PlayingTechniqueDetector.Word("poco rall.", .388f, .66f, .57f, .75f);

    private static ScorePageInterpretation page(List<ScoreRestEvent> rests) {
        return new ScorePageInterpretation(List.of(BAR), List.of(), 1,
                List.of(), List.of(), List.of(new ScoreMeterChange(0, 3, 4)),
                rests, List.of(), List.of());
    }

    private static byte[] raster(boolean leftBar) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        for (int y = 100; y <= 164; y += 16)
            Arrays.fill(gray, y * WIDTH + 20, y * WIDTH + 480, (byte) 0);
        if (leftBar)
            for (int y = 100; y <= 164; y++) gray[y * WIDTH + 190] = 0;
        for (int y = 117; y <= 123; y++)
            Arrays.fill(gray, y * WIDTH + 282, y * WIDTH + 307, (byte) 0);
        return gray;
    }

    @Test
    public void provesAQualifiedCaptionAndItsWholeBarStart() {
        var score = ScoreExpressionDetector.apply(
                page(List.of(WHOLE)), List.of(POCO), List.of(STAFF), raster(true), WIDTH, HEIGHT);
        var event = score.expressiveEvents().get(0);
        assertEquals(1, score.expressiveEvents().size());
        assertEquals(ScoreExpressiveEvent.Kind.RALLENTANDO, event.kind());
        assertEquals(ScoreExpressiveEvent.Strength.POCO, event.strength());
        assertEquals(0, event.start().orElseThrow().measureIndex());
        assertEquals(0.0, event.start().orElseThrow().quarterBeatOffset(), .00001);
    }

    @Test
    public void rejectsADirectionBeforeTheMeasuredRailAndAnAmbiguousRestClock() {
        assertNull(PrintedRestDirection.find(page(List.of(WHOLE)), List.of(STAFF), POCO,
                raster(false), WIDTH, HEIGHT));
        var other = new ScoreRestEvent(0, .72f, .53f, .03f, 0, 1, 1);
        var score = page(List.of(WHOLE, other));
        assertNull(PrintedRestDirection.find(score, List.of(STAFF), POCO, raster(true), WIDTH, HEIGHT));
        assertTrue(Double.isNaN(PrintedRestDirection.onset(score, 0, 0, 1, .5f, 3)));
    }
}
