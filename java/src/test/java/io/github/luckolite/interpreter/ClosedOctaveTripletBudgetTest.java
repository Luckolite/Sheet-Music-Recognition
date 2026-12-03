// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import org.junit.Test;
import static org.junit.Assert.assertTrue;

public final class ClosedOctaveTripletBudgetTest {
    @Test
    public void aRefusedFrameLeavesTheOptionalShaftUnconfirmed() {
        var budget = new PrintedBeamShafts.Budget(63);
        assertTrue(ClosedOctaveTripletBars.contrastShaft(
                new byte[256 * 256], 256, 256, 128, 128, 16, budget).isEmpty());
        assertTrue(budget.refused());
    }
}
