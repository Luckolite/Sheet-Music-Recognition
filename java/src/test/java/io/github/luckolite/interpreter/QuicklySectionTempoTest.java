// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static io.github.luckolite.interpreter.ScoreExpressiveEvent.*;
import static org.junit.Assert.*;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.Test;

public final class QuicklySectionTempoTest {
    private static final ScoreMeterMap METER = new ScoreMeterMap(3, List.of());
    private static final ScoreExpressivePerformance.Policy POLICY =
            ScoreExpressivePerformance.Policy.preview();

    @Test
    public void exactSectionCaptionEndsTheRitardandoAndBecomesTheNextReference() {
        var parsed = ExpressiveDirectionText.parse("Quickly.");
        assertEquals(1, parsed.size());
        assertEquals("quickly", parsed.get(0).qualifierText());
        assertEquals(Kind.A_TEMPO, parsed.get(0).kind());
        var rit = mark("first-rit", Kind.RITARDANDO, 0, 2, "", "rit.");
        var faster = mark("faster", Kind.A_TEMPO, 1, 0, "quickly", "Quickly.");
        var later = mark("later-rit", Kind.RITARDANDO, 2, 0, "", "rit.");
        var restore = mark("return", Kind.A_TEMPO, 3, 0, "", "a tempo");
        var result = resolve(List.of(), rit, faster, later, restore);
        assertTrue(result.diagnostics().isEmpty());
        assertEquals(72 / POLICY.pocoRatio(), tempoAt(result, 3), 1e-9);
        assertEquals(72 / POLICY.pocoRatio(), tempoAt(result, 9), 1e-9);
        assertEquals(68.4, result.timeline().tempoSegments().stream()
                .filter(s -> s.endBeat() == 3).findFirst().orElseThrow().endBpm(), 1e-9);
    }

    @Test
    public void numericTempoAndIndependentPrintStayAuthoritative() {
        var faster = mark("faster", Kind.A_TEMPO, 1, 0, "quickly", "Quickly");
        var explicit = resolve(List.of(new ScoreTempoChange(1, 0, 91)), faster);
        assertEquals(91, tempoAt(explicit, 3), 0);
        assertTrue(ExpressiveDirectionText.parse("Put the folder away quickly").isEmpty());
        var forged = mark("other", Kind.A_TEMPO, 1, 0, "quickly", "Slowly");
        var rejected = resolve(List.of(), forged);
        assertEquals(72, tempoAt(rejected, 3), 0);
        assertFalse(rejected.diagnostics().isEmpty());
    }

    private static ScoreExpressiveEvent mark(String id, Kind kind, int bar, double beat,
            String qualifier, String text) {
        return new ScoreExpressiveEvent(id, kind, Optional.of(new ScoreAnchor(bar, beat)),
                Optional.empty(), Scope.SCORE, 0, 1, Optional.empty(), Strength.UNSPECIFIED,
                qualifier, List.of(new Evidence("synthetic-section", 0, .5f, 0, 1, text)));
    }

    private static ScoreExpressivePerformance.Result resolve(
            List<ScoreTempoChange> tempos, ScoreExpressiveEvent... marks) {
        return ScoreExpressivePerformance.resolve(72, METER, 4, tempos, List.of(marks),
                List.of(), Map.of(), POLICY);
    }

    private static double tempoAt(ScoreExpressivePerformance.Result plan, double beat) {
        return plan.timeline().tempoSegments().stream()
                .filter(s -> s.startBeat() <= beat && s.endBeat() > beat)
                .findFirst().orElseThrow().startBpm();
    }
}
