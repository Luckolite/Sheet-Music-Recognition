// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import static io.github.luckolite.interpreter.ScoreExpressiveEvent.*;
import static io.github.luckolite.interpreter.ScorePlaybackDirection.Kind.REPEAT_END;
import static io.github.luckolite.interpreter.ScorePlaybackDirection.Kind.REPEAT_START;
import static org.junit.Assert.*;
import org.junit.Test;

public final class PrintedPassOctaveTest {
    private static final String SOURCE = "printed-second-pass-octave:v1";
    private static final String RESET = "printed-second-pass-octave-reset:v1";

    @Test
    public void onlyTheCompleteSecondVisitShiftsTheDelimitedPassage() {
        var route = ScoreNavigationPlan.create(5, List.of(
                new ScorePlaybackDirection(0, REPEAT_START), new ScorePlaybackDirection(3, REPEAT_END)),
                new ScoreMeterMap(4, List.of()));
        var visits = route.traversal().occurrences();
        assertEquals(List.of(0, 1, 2, 0, 1, 2, 3, 4), route.sourceMeasures());
        assertEquals(Map.of(visits.get(4).occurrenceId(), -12, visits.get(5).occurrenceId(), -12),
                PrintedPassOctave.occurrenceShifts(List.of(mark(3, "Play 8vb second time",
                        "Play as written first and second time")), route));
        assertTrue(PrintedPassOctave.occurrenceShifts(List.of(mark(4, "Play 8vb second time",
                "Play as written first and second time")), route).isEmpty());
        assertTrue(PrintedPassOctave.occurrenceShifts(List.of(mark(3, "Play 8vb second time",
                "Play as written")), route).isEmpty());
    }

    private static ScoreExpressiveEvent mark(int end, String word, String reset) {
        return new ScoreExpressiveEvent(SOURCE + ":0:1", Kind.UNRESOLVED_DIRECTION,
                Optional.of(new ScoreAnchor(1, 0)), Optional.of(new ScoreAnchor(end, 0)),
                Scope.UNRESOLVED, 0, 1, Optional.empty(), Strength.UNSPECIFIED, "",
                List.of(new Evidence(SOURCE, 0, .25f, 0, 1, word),
                        new Evidence(RESET, 0, .7f, 0, 1, reset)));
    }
}
