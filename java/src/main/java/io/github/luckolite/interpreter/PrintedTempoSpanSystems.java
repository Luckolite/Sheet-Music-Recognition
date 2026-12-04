// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;

import static io.github.luckolite.interpreter.PrintedTempoSpans.PACKS_LAST_COLUMNS;

/** Printed system bands and their last timed columns. */
final class PrintedTempoSpanSystems {
    static void project(
            ScorePageInterpretation score, float gy,
            ArrayList<PrintedDashSpan.SystemBand> systems, int[] row) {
        for (int i = 0; i < score.measures().size(); i++) {
            var m = score.measures().get(i);
            if (systems.isEmpty()
                    || Math.abs(m.top() - systems.get(systems.size() - 1).top()) > gy * 2)
                systems.add(
                        new PrintedDashSpan.SystemBand(
                                m.left(), m.right(), m.top(), m.bottom(), Float.NaN));
            else {
                var s = systems.remove(systems.size() - 1);
                systems.add(
                        new PrintedDashSpan.SystemBand(
                                Math.min(s.left(), m.left()),
                                Math.max(s.right(), m.right()),
                                Math.min(s.top(), m.top()),
                                Math.max(s.bottom(), m.bottom()),
                                s.lastColumn()));
            }
            row[i] = systems.size() - 1;
        }
        if (PACKS_LAST_COLUMNS) {
            float[] lastColumns = new float[systems.size()];
            Arrays.fill(lastColumns, Float.NaN);
            for (var n : score.notes()) {
                var m = score.measures().get(n.measureIndex());
                int at = row[n.measureIndex()];
                float x = m.left() + n.positionInMeasure() * (m.right() - m.left());
                float prior = lastColumns[at];
                lastColumns[at] = Float.isFinite(prior) ? Math.max(prior, x) : x;
            }
            for (int i = 0; i < systems.size(); i++) {
                var system = systems.get(i);
                systems.set(i, new PrintedDashSpan.SystemBand(system.left(), system.right(),
                        system.top(), system.bottom(), lastColumns[i]));
            }
        } else {
            for (var n : score.notes()) {
                var m = score.measures().get(n.measureIndex());
                int at = row[n.measureIndex()];
                var s = systems.get(at);
                float x = m.left() + n.positionInMeasure() * (m.right() - m.left());
                systems.set(
                        at,
                        new PrintedDashSpan.SystemBand(
                                s.left(),
                                s.right(),
                                s.top(),
                                s.bottom(),
                                Float.isFinite(s.lastColumn()) ? Math.max(s.lastColumn(), x) : x));
            }
        }
    }
}
