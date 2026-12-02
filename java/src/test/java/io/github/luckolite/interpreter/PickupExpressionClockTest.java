// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;
import java.util.Optional;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class PickupExpressionClockTest {
    private ScorePageInterpretation score(int measureNumber) {
        float position = .58f;
        var events = List.of(new ScoreExpressiveEvent("pickup-words",
                ScoreExpressiveEvent.Kind.UNRESOLVED_DIRECTION, Optional.empty(), Optional.empty(),
                ScoreExpressiveEvent.Scope.UNRESOLVED, 0, 2,
                Optional.of("expression-column:0:0:2:" + Float.floatToIntBits(position)),
                ScoreExpressiveEvent.Strength.UNSPECIFIED, "dolce",
                List.of(new ScoreExpressiveEvent.Evidence("printed-expression-word", 0, .15f, 0, 2, "dolce"))));
        return new ScorePageInterpretation(List.of(
                new MeasureRegion(.10f, .21f, .20f, .62f),
                new MeasureRegion(.22f, .51f, .20f, .62f),
                new MeasureRegion(.52f, .86f, .20f, .62f)),
                List.of(new ScoreNoteEvent(0, position, 4, 0, 2, .28f, false, 0, 0, 2, 1f)),
                measureNumber, List.of(), List.of(), List.of(new ScoreMeterChange(0, 3, 4)),
                List.of(new ScoreRestEvent(0, position, .50f, .02f, 1, 2, 1)), List.of(),
                List.of()).withExpressiveEvents(events);
    }

    @Test
    public void pickupWordsUseTheSameClockAsTheirPrintedAttack() {
        var pickup = score(1).withOpeningPickup(true);
        assertEquals(1, ScoreOpeningDuration.provedQuarterBeats(pickup, 3), 0);
        var words = ScoreExpressionDetector.resolve(pickup, 3).expressiveEvents().get(0);
        assertEquals(new ScoreAnchor(0, 0), words.start().orElseThrow());
    }

    @Test
    public void anInteriorBarKeepsTheNominalMeter() {
        var interior = score(5);
        assertTrue(Double.isNaN(ScoreOpeningDuration.provedQuarterBeats(interior, 3)));
        var words = ScoreExpressionDetector.resolve(interior, 3).expressiveEvents().get(0);
        assertTrue(words.start().orElseThrow().quarterBeatOffset() > 1);
    }
}
