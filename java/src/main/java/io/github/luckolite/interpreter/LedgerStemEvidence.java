// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static io.github.luckolite.interpreter.OmrMeasurePostProcessor.NOTEHEAD;
import static io.github.luckolite.interpreter.OmrMeasurePostProcessor.countLabel;

/** Distinguishes a high-ledger downstem from a printed barline. */
final class LedgerStemEvidence {
    private LedgerStemEvidence() {}

    /** A high ledger head may own a narrow leaning shaft all the way to a broad beam. */
    static boolean leaningLedgerBeamStem(
            byte[] labels, byte[] gray, int width, int height, int column, float top, float gap) {
        return leaningLedgerBeamStem(labels, gray, width, height, column, top, gap, false);
    }

    static boolean leaningLedgerBeamStem(
            byte[] labels, byte[] gray, int width, int height, int column, float top, float gap,
            boolean stackedBeam) {
        if (labels == null || gray == null || gap < 8 || gap > 38) return false;
        int first = Math.round(top - gap * 3.95f), last = Math.round(top - gap * 1.65f);
        int bottom = Math.round(top + gap * 4), middle = Math.round(top + gap * 2);
        int cap = Math.round(bottom + gap * .85f), radius = Math.max(1, Math.round(gap * .20f));
        int reach = Math.round(gap * 1.10f), headHalf = Math.max(2, Math.round(gap * .25f));
        int margin = Math.round(gap * 2.2f);
        if (first <= headHalf || cap >= height || column <= margin || column + margin >= width)
            return false;
        for (int origin = column - radius; origin <= column + radius; origin++) {
            for (int angle = -2; angle <= 2; angle++) {
                float lean = angle * .04f;
                int foot = stackedBeam
                        ? stackedLedgerBeamFoot(gray, width, origin, middle, bottom, cap, gap, reach, lean)
                        : ledgerBeamFoot(gray, width, origin, middle, bottom, cap, reach, lean);
                if (foot < 0) continue;
                for (int y = first; y <= last; y++) {
                    int shaft = Math.round(origin + lean * (y - middle));
                    int at = y * width + shaft;
                    if ((gray[at] & 255) >= 175 || labels[at] != NOTEHEAD
                            && labels[at + 1] != NOTEHEAD && labels[at + 2] != NOTEHEAD) continue;
                    int owned = countLabel(labels, width, height, NOTEHEAD,
                            shaft, shaft + reach, y - headHalf, y + headHalf);
                    if (owned < gap * gap * .30f) continue;
                    if (ledgerShaftConnects(gray, width, origin, middle, y + headHalf,
                            foot, gap, lean, stackedBeam)) return true;
                }
            }
        }
        return false;
    }

    private static boolean ledgerShaftConnects(
            byte[] gray, int width, int origin, int middle, int start, int foot,
            float gap, float lean, boolean stackedBeam) {
        int ink = 0, uncovered = 0, interruptions = 0;
        int maxGap = stackedBeam ? Math.max(2, Math.round(gap * .55f)) : 2;
        int maxBracketedGap = stackedBeam ? Math.round(gap * .80f) : maxGap;
        boolean usedBracketedGap = false;
        for (int row = start; row <= foot; row++) {
            int x = Math.round(origin + lean * (row - middle));
            int pixel = row * width + x;
            if ((gray[pixel] & 255) < 175 || (gray[pixel - 1] & 255) < 165
                    || (gray[pixel + 1] & 255) < 165) {
                // Faded portions end on independently dark ledger lines or at the beam.
                if (uncovered > 2 && (++interruptions > 3
                        || !shaftMeetsHorizontalInk(gray, width, x, row, foot, gap))) return false;
                if (uncovered > maxGap) {
                    // A single long interruption needs independent ledger ink on both ends.
                    int before = row - uncovered - 3;
                    int beforeX = Math.round(origin + lean * (before - middle));
                    if (usedBracketedGap || before < start
                            || !shaftMeetsHorizontalInk(gray, width, beforeX, before, foot, gap)) return false;
                    usedBracketedGap = true;
                }
                ink++;
                uncovered = 0;
            } else if (++uncovered > maxBracketedGap) return false;
        }
        return uncovered <= 2 && ink >= (foot - start + 1) * (stackedBeam ? .80f : .94f);
    }

    private static boolean shaftMeetsHorizontalInk(
            byte[] gray, int width, int x, int row, int foot, float gap) {
        int reach = Math.round(gap * .52f);
        for (int y = row; y <= Math.min(foot, row + 2); y++) {
            int at = y * width + x, left = 0, right = 0;
            for (int dx = 1; dx <= reach; dx++) {
                if ((gray[at - dx] & 255) < 175) left++;
                if ((gray[at + dx] & 255) < 175) right++;
            }
            if (Math.min(left, right) >= reach * .5f) return true;
        }
        return false;
    }

    /** A ledger shaft can enter a close beam stack before crossing the last staff rail. */
    private static int stackedLedgerBeamFoot(
            byte[] gray, int width, int origin, int middle, int bottom, int cap,
            float gap, int reach, float lean) {
        int minimum = Math.max(3, Math.round(gap * .27f)), maximum = Math.round(gap * .85f);
        int previous = -1, previousEnd = -1, start = -1;
        for (int y = Math.max(0, Math.round(bottom - gap * .90f)); y <= cap + 1; y++) {
            if (y <= cap && wideLedgerBeamRow(gray, width, origin, middle, y, reach, lean)) {
                if (start < 0) start = y;
                continue;
            }
            if (start < 0) continue;
            int thickness = y - start;
            if (thickness >= minimum && thickness <= maximum) {
                if (previous >= 0 && start - previousEnd >= 2 && start - previousEnd <= gap * .55f)
                    return previous;
                previous = start;
                previousEnd = y - 1;
            }
            start = -1;
        }
        return -1;
    }

    private static boolean wideLedgerBeamRow(
            byte[] gray, int width, int origin, int middle, int y, int reach, float lean) {
        int center = y * width + Math.round(origin + lean * (y - middle));
        if ((gray[center] & 255) >= 155) return false;
        int ink = 0;
        for (int dx = -reach; dx <= reach; dx++)
            if ((gray[center + dx] & 255) < 155) ink++;
        return ink >= (2 * reach + 1) * .82f;
    }

    private static int ledgerBeamFoot(
            byte[] gray, int width, int origin, int middle, int bottom, int cap, int reach, float lean) {
        for (int y = bottom + 2; y <= cap; y++) {
            if (wideLedgerBeamRow(gray, width, origin, middle, y, reach, lean)) return y;
        }
        return -1;
    }

    static boolean interruptedLedgerDownstem(byte[] labels, byte[] gray, int width, int height,
            int column, float top, float gap) {
        int first = Math.round(top - gap * 2.9f), last = Math.round(top - gap * 1.45f);
        int through = Math.round(top + gap * .34f), reach = Math.round(gap * 1.45f);
        int halo = Math.max(2, Math.round(gap * .18f));
        int halfHead = Math.round(gap * .28f), minHead = Math.round(gap * gap * .30f);
        int minInk = Math.round(gap * .42f), minShaft = Math.round(gap * .75f);
        if (labels == null || gray == null || labels.length != (long) width * height
                || gray.length != labels.length || !Float.isFinite(gap + top) || gap < 8 || gap > 38
                || first < halfHead || through >= height || column <= halo + 1
                || column + halo + reach >= width) return false;
        for (int x = column - halo; x <= column + halo; x++)
            for (int y = first; y <= last; y++) {
                int at = y * width + x;
                if ((gray[at] & 255) >= 165
                        || labels[at] != NOTEHEAD && labels[at + 1] != NOTEHEAD
                                && labels[at + 2] != NOTEHEAD) continue;
                int headInk = 0;
                for (int row = y - halfHead; row <= y + halfHead; row++)
                    for (int xx = x; xx <= x + reach; xx++) {
                        int pixel = row * width + xx;
                        if (labels[pixel] == NOTEHEAD && (gray[pixel] & 255) < 165) headInk++;
                    }
                if (headInk < minHead) continue;
                int paper = 0, ink = 0, interruptions = 0;
                for (int row = y; row <= through; row++) {
                    if ((gray[row * width + x] & 255) >= 165) {
                        paper++;
                        continue;
                    }
                    if (paper > 2) {
                        if (paper > gap * .53f || ink < minInk || interruptions != 0) {
                            interruptions = -1;
                            break;
                        }
                        interruptions++;
                        ink = 0;
                    }
                    paper = 0;
                    ink++;
                }
                if (interruptions == 1 && paper <= 1 && ink >= minShaft) return true;
            }
        return false;
    }
}
