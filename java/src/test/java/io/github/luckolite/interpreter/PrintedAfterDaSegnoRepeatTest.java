// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;
import java.util.Optional;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class PrintedAfterDaSegnoRepeatTest {
    @Test
    public void onlyMarkedRepeatRunsAfterTheReturnEvenAtFine() {
        var marks = marks(ScorePlaybackDirection.Kind.DAL_SEGNO_AL_FINE,
                "Repeat 2nd time only (after D.S. al Fine)", true);
        var plan = ScoreNavigationPlan.create(16, marks);
        assertEquals(List.of(0, 1, 2, 3, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15,
                6, 7, 8, 9, 10, 11, 8, 9, 10, 11), plan.sourceMeasures());
        assertTrue(plan.traversal().diagnostics().isEmpty());
        assertEquals(1, plan.traversal().occurrences().get(10).repeatPasses().get("section").intValue());
    }

    @Test
    public void anotherReturnDoesNotActivateTheMarkedRepeat() {
        var plan = ScoreNavigationPlan.create(16, marks(ScorePlaybackDirection.Kind.DA_CAPO_AL_FINE,
                "Repeat 2nd time only (after D.S. al Fine)", true));
        assertEquals(List.of(0, 1, 2, 3, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15,
                0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11), plan.sourceMeasures());
    }

    @Test
    public void unrelatedOrUnprovedTextDoesNotReinterpretOrdinaryRepeats() {
        var normal = List.of(0, 1, 2, 3, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 8, 9, 10, 11, 12, 13,
                14, 15, 6, 7, 8, 9, 10, 11);
        for (var marks : List.of(
                marks(ScorePlaybackDirection.Kind.DAL_SEGNO_AL_FINE, "2nd time only", true),
                marks(ScorePlaybackDirection.Kind.DAL_SEGNO_AL_FINE,
                        "Repeat 2nd time only (after D.S. al Fine)", false)))
            assertEquals(normal, ScoreNavigationPlan.create(16, marks).sourceMeasures());
    }

    private static List<ScorePlaybackDirection> marks(
            ScorePlaybackDirection.Kind jump, String text, boolean proved) {
        var evidence = new ScoreExpressiveEvent.Evidence(proved
                ? "printed-repeat-end:v1:after-ds-only:0:12" : "unrelated-source",
                0, .5f, 0, 1, text);
        return List.of(
                direction(2, ScorePlaybackDirection.Kind.REPEAT_START, "ordinary", List.of()),
                direction(4, ScorePlaybackDirection.Kind.REPEAT_END, "ordinary", List.of()),
                new ScorePlaybackDirection(6, ScorePlaybackDirection.Kind.SEGNO),
                direction(8, ScorePlaybackDirection.Kind.REPEAT_START, "section", List.of()),
                direction(12, ScorePlaybackDirection.Kind.REPEAT_END, "section", List.of(evidence)),
                new ScorePlaybackDirection(12, ScorePlaybackDirection.Kind.FINE),
                new ScorePlaybackDirection(16, jump));
    }

    private static ScorePlaybackDirection direction(int boundary, ScorePlaybackDirection.Kind kind,
            String group, List<ScoreExpressiveEvent.Evidence> evidence) {
        return new ScorePlaybackDirection(boundary, kind,
                new ScorePlaybackDirection.Details(0, group + ":" + boundary, "", "", group, 2,
                        List.of(), Optional.empty(), ScorePlaybackDirection.AfterJumpRepeats.DEFAULT,
                        "", evidence));
    }
}
