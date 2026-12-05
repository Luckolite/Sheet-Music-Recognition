// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.Test;
import static org.junit.Assert.*;

public class PrintedMovementHeadingTest {
    private static final int WIDTH = 900, HEIGHT = 1100, TOP = 400;
    private static final PlayingTechniqueDetector.Staff STAFF =
            new PlayingTechniqueDetector.Staff(TOP, TOP + 64, 16, 0, 1);
    private static final ScoreExpressiveEvent TEMPO = new ScoreExpressiveEvent(
            "printed-sectional-tempo:0", ScoreExpressiveEvent.Kind.TEMPO_MARKING,
            Optional.of(new ScoreAnchor(0, 0)), Optional.empty(), ScoreExpressiveEvent.Scope.SCORE,
            0, 1, Optional.empty(), ScoreExpressiveEvent.Strength.UNSPECIFIED, "",
            List.of(new ScoreExpressiveEvent.Evidence("printed-expression-word", 0, .2f, 0, 1, "Allegro")));

    @Test
    public void isolatedSerifAndPeriodShareTheOpeningClock() {
        byte[] gray = figure(437, true, true);
        var events = events(gray, List.of(TEMPO));
        assertEquals(2, events.size());
        var heading = events.get(0);
        assertEquals(TEMPO.start(), heading.start());
        assertEquals(TEMPO, events.get(1));
        assertEquals("I.", heading.evidence().get(0).printedText());
        PrintedMovementHeading.addOpeningOrdinal(events, List.of(STAFF), gray, WIDTH, HEIGHT);
        assertEquals(2, events.size());
    }

    @Test
    public void nearbyTypeOrPartialLetterCannotClaimTheHeading() {
        assertEquals(List.of(TEMPO), events(figure(360, true, true), List.of(TEMPO)));
        assertEquals(List.of(TEMPO), events(figure(437, false, true), List.of(TEMPO)));
        assertEquals(List.of(TEMPO), events(figure(437, true, false), List.of(TEMPO)));
        var additionalStem = figure(437, true, true);
        rectangle(additionalStem, 459, 206, 464, 243);
        assertEquals(List.of(TEMPO), events(additionalStem, List.of(TEMPO)));
        assertTrue(events(figure(437, true, true), List.of()).isEmpty());
    }

    private static byte[] figure(int x, boolean lowerSerif, boolean dot) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        rectangle(gray, x + 5, 205, x + 11, 244);
        rectangle(gray, x, 205, x + 16, 208);
        if (lowerSerif) rectangle(gray, x, 241, x + 16, 244);
        if (dot) rectangle(gray, x + 23, 239, x + 28, 244);
        return gray;
    }

    private static void rectangle(byte[] ink, int left, int top, int right, int bottom) {
        for (int y = top; y < bottom; y++) Arrays.fill(ink, y * WIDTH + left, y * WIDTH + right, (byte) 0);
    }

    private static List<ScoreExpressiveEvent> events(byte[] gray, List<ScoreExpressiveEvent> input) {
        var events = new ArrayList<>(input);
        PrintedMovementHeading.addOpeningOrdinal(events, List.of(STAFF), gray, WIDTH, HEIGHT);
        return events;
    }
}
