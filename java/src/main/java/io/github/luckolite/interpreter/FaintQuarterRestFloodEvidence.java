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

    /** Validate the staff raster and charge its rule census before allocating it. */
    static boolean admitStaffRules(
            byte[] raw, int width, int height, float top, float bottom, float gap, Budget budget) {
        if (raw == null
                || width <= 0
                || width > 8192
                || height <= 0
                || (long) width * height > 20_000_000
                || raw.length != (long) width * height
                || budget == null
                || !Float.isFinite(top)
                || !Float.isFinite(bottom)
                || !Float.isFinite(gap)
                || top < 0
                || bottom >= height
                || top >= bottom
                || gap < 4
                || gap > 64
                || Math.abs(bottom - top - 4 * gap) > gap * .3f) return false;
        int rows = 0;
        int radius = (int) Math.ceil(gap * .35f);
        for (int line = 0; line < 5; line++) {
            int center = Math.round(top + line * gap);
            rows +=
                    Math.max(
                            0,
                            Math.min(height - 1, center + radius)
                                    - Math.max(0, center - radius)
                                    + 1);
        }
        return budget.prepay(3L * rows * width + 64L * rows + 256, height + 256L);
    }

    /** Capture the actual dark-column producer's seed and its local row mask. */
    static Seed issueSeed(
            Scan scan, int left, int right, int scanTop, int scanBottom, boolean[] mask,
            int[] columns) {
        if (left < 0
                || right >= scan.width
                || left > right
                || scanTop < 0
                || scanBottom >= scan.rules.length
                || scanTop > scanBottom
                || mask == null
                || mask.length != scanBottom - scanTop + 1
                || columns == null
                || columns.length != scan.width) return null;
        if (!scan.budget.prepay(64L + right - left + 1 + mask.length, 96L + mask.length))
            return null;
        if (left > 0 && columns[left - 1] >= 2 || right + 1 < scan.width && columns[right + 1] >= 2)
            return null;
        for (int x = left; x <= right; x++)
            if (columns[x] < 2 || columns[x] > mask.length) return null;
        return new Seed(scan, left, right, scanTop, scanBottom, mask.clone());
    }

    /** Require bright paper on the crop perimeter outside the staff-rule rows. */
    static boolean hasPaperBoundary(Scan scan, int left, int right, int first, int last) {
        for (int y = first; y <= last; y++)
            if (!scan.rules[y]) {
                if ((scan.raw[y * scan.width + left] & 255) < 230 || (scan.raw[y * scan.width + right] & 255) < 230)
                    return false;
                if (y == first || y == last)
                    for (int x = left; x <= right; x++)
                        if ((scan.raw[y * scan.width + x] & 255) < 230) return false;
            }
        return true;
    }

    /** Require the closed component to still own enough of the original dark seed. */
    static Candidate confirmSeed(
            Scan scan, Seed seed, byte[] support, int left, int first, int w, int h,
            int x0, int x1, int y0, int y1, int seedLeft, int seedRight) {
        int seedPixels = 0, seedRows = 0;
        for (int y = y0; y <= y1; y++) {
            if (scan.rules[first + y]) continue;
            if (seed != null
                    && (first + y < seed.top
                            || first + y > seed.bottom
                            || seed.mask[first + y - seed.top])) continue;
            int row = 0;
            for (int x = Math.max(x0, seedLeft - left);
                    x <= Math.min(x1, seedRight - left);
                    x++) {
                if (support[y * w + x] == 2
                        && (scan.raw[(first + y) * scan.width + left + x] & 255) < 155) row++;
            }
            seedPixels += row;
            if (row >= 2) seedRows++;
        }
        if (seedPixels < 12 || seedRows < 3) return null;
        return new Candidate(scan, support, left, first, w, h, x0, x1, y0, y1);
    }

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
