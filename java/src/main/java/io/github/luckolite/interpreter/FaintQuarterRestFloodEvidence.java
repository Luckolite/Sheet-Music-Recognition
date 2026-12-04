// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.FaintQuarterRestInk.Budget;
import io.github.luckolite.interpreter.FaintQuarterRestInk.Refusal;
import io.github.luckolite.interpreter.FaintQuarterRestInk.Scan;
import java.util.Arrays;

/** Keeps the issued seed and verified pixels from a faint rest flood. */
final class FaintQuarterRestFloodEvidence {
    private FaintQuarterRestFloodEvidence() {}

    static final class Seed {
        final Scan scan;
        final int left, right, top, bottom;
        final boolean[] mask;

        boolean belongsTo(Scan expected, Budget meter) {
            FaintQuarterRestBudgetOps.charge(meter, 1, 0);
            return scan == expected && scan.budget == meter;
        }

        int bandTop(Budget meter) {
            FaintQuarterRestBudgetOps.charge(meter, 1, 0);
            if (scan.budget != meter) throw new Refusal();
            return top;
        }

        boolean[] narrowRows(Budget meter) {
            if (scan.budget != meter) throw new Refusal();
            FaintQuarterRestBudgetOps.charge(meter, 1L + mask.length, 32L + 8L * mask.length);
            boolean[] rows = mask.clone();
            FaintQuarterRestBudgetOps.charge(meter, 1, 0);
            for (int i = 0; i < rows.length; i++) {
                FaintQuarterRestBudgetOps.charge(meter, 1, 0);
                float nearest = scan.top + Math.round((top + i - scan.top) / scan.gap) * scan.gap;
                rows[i] &= Math.abs(top + i - nearest) <= scan.gap * .2f;
            }
            return rows;
        }

        Seed(Scan scan, int left, int right, int top, int bottom, boolean[] mask) {
            this.scan = scan;
            this.left = left;
            this.right = right;
            this.top = top;
            this.bottom = bottom;
            this.mask = mask;
        }
    }

    /** Shape-classification material only. Physical frame, rest and rivals remain caller gates. */
    static final class Candidate {
        private final Scan scan;
        private final byte[] support;
        final int left, top, width, height, x0, x1, y0, y1;

        Candidate(
                Scan scan,
                byte[] support,
                int left,
                int top,
                int width,
                int height,
                int x0,
                int x1,
                int y0,
                int y1) {
            this.scan = scan;
            this.support = support;
            this.left = left;
            this.top = top;
            this.width = width;
            this.height = height;
            this.x0 = x0;
            this.x1 = x1;
            this.y0 = y0;
            this.y1 = y1;
        }

        byte[] classificationCopy() {
            if (!scan.budget.prepay(2L * support.length + 16, support.length + 32L)) return null;
            byte[] copy = new byte[support.length];
            Arrays.fill(copy, (byte) 255);
            for (int at = 0; at < support.length; at++) if (support[at] == 2) copy[at] = (byte) 169;
            return copy;
        }

        // Private caller material: copy the SAME raw view and alter only witnessed pixels.
        byte[] promotedView() {
            if (!scan.budget.prepay(
                    scan.raw.length + 2L * support.length + 32, scan.raw.length + 32L)) return null;
            byte[] copy = scan.raw.clone();
            for (int y = 0; y < height; y++)
                for (int x = 0; x < width; x++)
                    if (support[y * width + x] == 2) {
                        int at = (top + y) * scan.width + left + x;
                        if ((copy[at] & 255) >= 170) copy[at] = (byte) 169;
                    }
            return copy;
        }

        boolean[] ruleRowsCopy() {
            if (!scan.budget.prepay(height + 16L, height + 32L)) return null;
            return Arrays.copyOfRange(scan.rules, top, top + height);
        }
    }
}
