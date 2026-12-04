// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.DenseTieArcContinuity.StraightRows;

/** Continuity and gap limits for a qualified tie arc. */
final class DenseTieArcProof {
    private DenseTieArcProof() {}

    static boolean proved(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            int left,
            int right,
            float centerY,
            float gap,
            int side,
            float offset,
            float bend,
            boolean flat,
            int inkLimit,
            boolean contrast,
            StraightRows straightRows,
            int[] contrastOffsets) {
        if (left < 0
                || right >= width
                || right <= left
                || gap < 2
                || gray == null
                || labels == null
                || gray.length != (long) width * height
                || labels.length != gray.length) return false;
        int radius = Math.max(1, Math.round(gap * .1f));
        int top = Math.max(0, (int) Math.floor(centerY - gap * 3.3f - radius));
        int bottom = Math.min(height - 1, (int) Math.ceil(centerY + gap * 3.3f + radius));
        if (bottom < top) return false;
        int count = bottom - top + 1, rise = Math.max(1, (int) Math.ceil(gap * .1f) + 1);
        boolean[] densePrevious, denseSkipped, denseNext, denseNextSkipped;
        int[] sparsePrevious, sparseSkipped, sparseNext;
        int previousSize, skippedSize;
        if (DenseTieArcContinuity.SPARSE_FRONTIERS) {
            int capacity = (int) Math.min(count, 2L * radius + 1);
            // Only the populated prefix is read. Sizes start at zero for each arc search.
            straightRows.ensureFrontiers(capacity);
            sparsePrevious = straightRows.previousFrontier;
            sparseSkipped = straightRows.skippedFrontier;
            sparseNext = straightRows.nextFrontier;
            previousSize = 0;
            skippedSize = 0;
        } else {
            densePrevious = new boolean[count];
            denseSkipped = new boolean[count];
            denseNext = new boolean[count];
            denseNextSkipped = new boolean[count];
        }
        int covered = 0;
        int span = right - left + 1;
        int edgeSlack = Math.min(Math.round(gap * 1.4f), (int) Math.floor(span * .15f));
        boolean started = false;
        boolean previousConnected;
        int strokeReach;
        float maximumThickness;
        if (DenseTieArcContinuity.SPARSE_FRONTIERS) {
            previousConnected = false;
            strokeReach = Math.max(2, Math.round(gap * .4f));
            maximumThickness = gap * .6f;
        }
        for (int x = left; x <= right; x++) {
            int nextSize, previousCursor, skippedCursor;
            if (DenseTieArcContinuity.SPARSE_FRONTIERS) {
                nextSize = 0;
                previousCursor = 0;
                skippedCursor = 0;
            } else {
                java.util.Arrays.fill(denseNext, false);
                java.util.Arrays.fill(denseNextSkipped, false);
            }
            float t = (x - left) / (float) (right - left);
            float profile = flat
                    ? (DenseTieArcContinuity.SPARSE_FRONTIERS ? straightRows.flatColumn(x, left, right) : DenseTieArcProfile.flatProfile(t))
                    : 4 * t * (1 - t);
            int requestedY = Math.round(centerY + side * gap * (offset + bend * profile));
            boolean connected, canSkip;
            if (!DenseTieArcContinuity.SPARSE_FRONTIERS) {
                connected = false;
                canSkip = false;
            }
            for (int y = Math.max(top, requestedY - radius);
                    y <= Math.min(bottom, requestedY + radius);
                    y++) {
                int at = y * width + x, shade = gray[at] & 255;
                if (shade > inkLimit || labels[at] == OmrMeasurePostProcessor.NOTEHEAD) continue;
                if (contrast && shade > 125) {
                    int paper = 0;
                    for (int distance : contrastOffsets) {
                        if (y >= distance)
                            paper = Math.max(paper, gray[(y - distance) * width + x] & 255);
                        if (y + distance < height)
                            paper = Math.max(paper, gray[(y + distance) * width + x] & 255);
                        if (DenseTieArcContinuity.SPARSE_FRONTIERS && paper >= shade + 20) break;
                    }
                    if (paper < shade + 20) continue;
                }
                // A staff crossing may be obscured only by real raw ink at this column.
                // Outside a rule, thick vertical objects cannot supply the curve corridor.
                if (DenseTieArcContinuity.SPARSE_FRONTIERS) {
                    if (!straightRows.contains(y)
                            && Float.isNaN(straightRows.strokeCenter(at, y, height, strokeReach, maximumThickness)))
                        continue;
                    // Both frontiers and candidate rows are ordered, so cursors only advance.
                    while (previousCursor < previousSize && sparsePrevious[previousCursor] < y - rise)
                        previousCursor++;
                    while (skippedCursor < skippedSize && sparseSkipped[skippedCursor] < y - rise * 2)
                        skippedCursor++;
                    if (!started
                            || (previousCursor < previousSize && sparsePrevious[previousCursor] <= y + rise)
                            || (skippedCursor < skippedSize && sparseSkipped[skippedCursor] <= y + rise * 2))
                        sparseNext[nextSize++] = y;
                } else {
                    if (!straightRows.test(y)) {
                        int reach = Math.max(2, Math.round(gap * .4f));
                        if (Float.isNaN(strokeCenter(
                                gray, width, height, x, y, inkLimit, reach, gap * .6f))) continue;
                    }
                    int index = y - top;
                    if (!started
                            || reaches(densePrevious, index, rise)
                            || reaches(denseSkipped, index, rise * 2)) {
                        denseNext[index] = true;
                        connected = true;
                    }
                }
            }
            // One column of missing raster ink is tolerated; two consecutive empty
            // columns cannot inherit a frontier. No semantic label invents pixels.
            if (DenseTieArcContinuity.SPARSE_FRONTIERS) {
                connected = nextSize != 0;
            } else {
                for (int i = 0; i < count; i++) {
                    denseNextSkipped[i] = densePrevious[i];
                    canSkip |= densePrevious[i];
                }
            }
            if (!connected && !(DenseTieArcContinuity.SPARSE_FRONTIERS ? previousConnected : canSkip)) {
                if (!started) {
                    if (x - left >= edgeSlack) return false;
                    continue;
                }
                // The existing head-clearance proofs allow detached printed ends.
                // Trim only the bounded outer shoulder; never restart after an interior gap.
                return right - x <= edgeSlack && covered >= span * .8f;
            }
            started |= connected;
            if (connected) covered++;
            if (DenseTieArcContinuity.SPARSE_FRONTIERS) {
                previousConnected = connected;
                int[] reusable = sparseSkipped;
                sparseSkipped = sparsePrevious;
                skippedSize = previousSize;
                sparsePrevious = sparseNext;
                previousSize = nextSize;
                sparseNext = reusable;
            } else {
                boolean[] swap = densePrevious;
                densePrevious = denseNext;
                denseNext = swap;
                swap = denseSkipped;
                denseSkipped = denseNextSkipped;
                denseNextSkipped = swap;
            }
        }
        return covered >= (right - left + 1) * .8f;
    }

    private static boolean reaches(boolean[] frontier, int index, int radius) {
        for (int i = Math.max(0, index - radius);
                i <= Math.min(frontier.length - 1, index + radius);
                i++) if (frontier[i]) return true;
        return false;
    }

    static float strokeCenter(byte[] gray, int width, int height, int x, int y,
            int inkLimit, int reach, float maximumThickness) {
        int top = y, bottom = y, first = Math.max(0, y - reach), last = Math.min(height - 1, y + reach);
        while (top > first && (gray[(top - 1) * width + x] & 255) <= inkLimit) {
            top--;
            if (y - top > maximumThickness) return Float.NaN;
        }
        while (bottom < last && (gray[(bottom + 1) * width + x] & 255) <= inkLimit) {
            bottom++;
            if (bottom - top > maximumThickness) return Float.NaN;
        }
        return (top + bottom) * .5f;
    }
}
