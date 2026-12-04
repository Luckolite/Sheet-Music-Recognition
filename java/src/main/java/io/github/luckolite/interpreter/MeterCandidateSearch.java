// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.MeterChangeDetector.Crop;
import io.github.luckolite.interpreter.MeterSignatureGeometry.SignatureStaff;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/** Shared numeric meter crop scan and its admission limit. */
final class MeterCandidateSearch {
    private MeterCandidateSearch() {}

    static List<Crop> candidates(
            byte[] labels, byte[] gray, int width, int height,
            Predicate<Crop> eligible, List<SignatureStaff> staffs,
            List<MeasureRegion> measures, Set<Crop> boundarySeeds) {
        List<Crop> result = new ArrayList<>();
        if (labels == null
                || gray == null
                || labels.length != width * height
                || gray.length != width * height) return result;
        if (staffs == null)
            staffs = MeterSignatureGeometry.signatureStaffs(labels, gray, width, height, RawStaffLineDetector.detect(gray, width, height));
        var windows = MeterSignatureGeometry.localWindows(gray, width, height, staffs);
        for (var window : windows) {
            var geometry = window.geometry();
            var staff = geometry.lines();
            float slope = geometry.slope();
            float gap = staff.gap();
            int top = Math.max(0, staff.top()), bottom = Math.min(height - 1, staff.bottom());
            int radius = Math.max(1, Math.round(gap * .12f));
            int gapPixels = Math.round(gap);
            int headTop = Math.max(0, top - gapPixels),
                    headBottom = Math.min(height - 1, bottom + gapPixels);
            int minimumHeads = Math.max(7, Math.round(gap * .48f));
            int firstHead = width, firstSemanticHead = width;
            for (int xx = 0; xx < width; xx++) {
                int heads = 0;
                for (int yy = headTop; yy <= headBottom; yy++) {
                    if (labels[yy * width + xx] == OmrMeasurePostProcessor.NOTEHEAD
                            && ++heads == minimumHeads) break;
                }
                if (heads >= minimumHeads) {
                    if (firstHead == width) firstHead = xx;
                    int key = 0;
                    float keyLimit = gap * gap * .35f;
                    int lastKeyColumn = Math.min(width - 1, xx + gapPixels);
                    for (int x = Math.max(0, xx - gapPixels);
                            x <= lastKeyColumn && key < keyLimit; x++) {
                        for (int y = headTop; y <= headBottom && key < keyLimit; y++) {
                            if (labels[y * width + x] == OmrMeasurePostProcessor.CLEF_OR_KEY) key++;
                        }
                    }
                    if (key < keyLimit) {
                        firstSemanticHead = xx;
                        break;
                    }
                }
            }
            int[] columnShift = new int[window.right() - window.left()];
            for (int x = window.left(); x < window.right(); x++)
                columnShift[x - window.left()] = Math.round(slope * (x - width * .5f));
            boolean[] railRows = new boolean[Math.max(0, bottom - top + 1)];
            for (int row : staff.rows()) {
                int from = Math.max(top, row - radius);
                int to = Math.min(bottom, row + radius);
                for (int y = from; y <= to; y++) railRows[y - top] = true;
            }
            int[] ink = new int[width];
            for (int y = top; y <= bottom; y++) {
                if (railRows[y - top]) continue;
                for (int x = window.left(); x < window.right(); x++) {
                    int yy = y + columnShift[x - window.left()];
                    if (yy >= 0 && yy < height && (gray[yy * width + x] & 255) < 155) ink[x]++;
                }
            }
            int maxBlank = Math.max(1, Math.round(gap * .22f));
            for (int x = window.left(); x < window.right(); x++) {
                if (ink[x] < 2) continue;
                int left = x, last = x, blanks = 0;
                for (; x < window.right(); x++) {
                    if (ink[x] >= 2) {
                        last = x;
                        blanks = 0;
                    } else if (++blanks > maxBlank) break;
                }
                int span = last - left + 1;
                // Misaligned or curved rules can join digits to neighboring ink.
                // Recover a bounded crop only from two aligned triangular counters;
                // the OCR and note-position checks still decide its meaning.
                if (span > gap * 3.2f) {
                    addCandidates(
                            result,
                            MeterSignatureGeometry.stackedSymbolMeterCrops(
                                    labels, width, height, left, last, top, bottom, gap, slope,
                                    false, true, gray),
                            eligible);

                    for (int xx = left; xx <= last; xx++) {
                        if (ink[xx] < gap * 1.4f) continue;
                        int shift = columnShift[xx - window.left()];
                        if (!OmrMeasurePostProcessor.stackedFourCounters(
                                gray, width, height, xx, top + shift, bottom + shift, gap))
                            continue;
                        int end = xx, counterRight = Math.min(last, xx + Math.round(gap * .8f));
                        for (int next = xx + 1; next <= counterRight; next++) {
                            int offset = columnShift[next - window.left()];
                            if (OmrMeasurePostProcessor.stackedFourCounters(
                                    gray, width, height, next, top + offset, bottom + offset, gap))
                                end = next;
                        }
                        int center = (xx + end) / 2,
                                localTop = top + Math.round(slope * (center - width * .5f));
                        int pad = Math.max(2, Math.round(gap * .18f));
                        addCandidate(
                                result,
                                new Crop(
                                        Math.max(0, Math.round(center - gap * 1.6f)),
                                        Math.max(0, localTop - pad),
                                        Math.min(width, Math.round(center + gap)),
                                        Math.min(height, localTop + bottom - top + pad + 1),
                                        localTop,
                                        gap),
                                eligible);
                        if (result.size() >= 48) return List.copyOf(result);
                        xx = end + gapPixels;
                    }
                    if (left < firstHead - gap * .35f)
                        addCandidates(
                                result,
                                MeterSignatureGeometry.stackedSymbolMeterCrops(
                                        labels,
                                        width,
                                        height,
                                        left,
                                        Math.min(
                                                last,
                                                firstHead - Math.max(1, Math.round(gap * .35f))),
                                        top,
                                        bottom,
                                        gap,
                                        slope,
                                        false),
                                eligible);
                    if (firstSemanticHead != firstHead && left < firstSemanticHead - gap * .35f)
                        for (var crop :
                                MeterSignatureGeometry.stackedSymbolMeterCrops(
                                        labels,
                                        width,
                                        height,
                                        left,
                                        Math.min(
                                                last,
                                                firstSemanticHead
                                                        - Math.max(1, Math.round(gap * .35f))),
                                        top,
                                        bottom,
                                        gap,
                                        slope,
                                        true))
                            if (!result.contains(crop)
                                    && MeterSignatureGeometry.pairedStackedSymbols(labels, width, height, crop)
                                    && eligible.test(crop)) result.add(crop);
                    if (result.size() >= 48) return List.copyOf(result.subList(0, 48));
                }
                if (span < gap * .5f || span > gap * 3.2f) continue;
                int key = 0,
                        head = 0,
                        upperHead = 0,
                        upper = 0,
                        lower = 0,
                        symbols = 0,
                        upperSymbols = 0,
                        lowerSymbols = 0;
                int[] stemRows = new int[span];
                long upperX = 0, lowerX = 0;
                int minY = height, maxY = 0;
                for (int y = top; y <= bottom; y++)
                    for (int xx = left; xx <= last; xx++) {
                        int yy = y + columnShift[xx - window.left()];
                        if (yy < 0 || yy >= height) continue;
                        byte label = labels[yy * width + xx];
                        if (label == OmrMeasurePostProcessor.CLEF_OR_KEY) key++;
                        if (label == OmrMeasurePostProcessor.NOTEHEAD) {
                            head++;
                            if (y < top + gap * 1.8f) upperHead++;
                        }
                        if (label == OmrMeasurePostProcessor.STEM_OR_REST) stemRows[xx - left]++;
                        if (label == OmrMeasurePostProcessor.SYMBOL) {
                            symbols++;
                            if (y < top + gap * 1.8f) upperSymbols++;
                            if (y > top + gap * 2.2f) lowerSymbols++;
                        }
                        if (!railRows[y - top] && (gray[yy * width + xx] & 255) < 155) {
                            minY = Math.min(minY, y);
                            maxY = Math.max(maxY, y);
                            if (y < top + gap * 1.8f) {
                                upper++;
                                upperX += xx - left;
                            }
                            if (y > top + gap * 2.2f) {
                                lower++;
                                lowerX += xx - left;
                            }
                        }
                    }
                // HOMR commonly leaves signature digits as background/rest and occasionally
                // labels a tiny part of an "8" as a head. Use raw stacked-glyph evidence; the
                // full-sized semantic head veto still excludes actual notes/chords.
                // A bottom 8 may be labelled as one or two noteheads while the
                // numerator remains ordinary meter ink. A complete preceding
                // barline allows OCR to judge this bounded signature crop.
                boolean lowerEightAfterBarline =
                        head > gap * gap * .20f
                                && upperHead < head * .1f
                                && MeterSignatureGeometry.completeBarlineBefore(
                                        gray, width, height, left, top, bottom, gap);
                if ((head > gap * gap * .20f && !lowerEightAfterBarline)
                        || upper < gap * 2
                        || lower < gap * 2
                        || maxY - minY + 1 < gap * 3.1f) continue;
                // Staggered key-signature flats form two apparent digits after staff removal.
                // Require both key evidence and staggered glyph centres; real stacked digits
                // can also be labelled as key ink, and must survive that model error.
                if (key > gap * gap * .5f
                        && key > symbols * 2
                        && Math.abs(upperX / (float) upper - lowerX / (float) lower) > gap * .5f)
                    continue;
                // A rhythmic slash has one stem through the whole staff, not two digits.
                // Require a visible slash label as well: a barline beside unknown-label
                // digits is not rhythmic slash notation.
                boolean continuousStem = false;
                if (symbols >= gap * 2 && Math.min(upperSymbols, lowerSymbols) < gap)
                    for (int count : stemRows)
                        if (count > (bottom - top + 1) * .75f) {
                            continuousStem = true;
                            break;
                        }
                if (continuousStem) continue;
                int pad = Math.max(2, Math.round(gap * .18f));
                int shiftLeft = Math.round(slope * (left - width * .5f));
                int shiftRight = Math.round(slope * (last - width * .5f));
                int firstLine =
                        staff.top() + Math.round(slope * ((left + last) * .5f - width * .5f));
                addCandidate(
                        result,
                        new Crop(
                                Math.max(0, left - pad),
                                Math.max(0, top + Math.min(shiftLeft, shiftRight) - pad),
                                Math.min(width, last + pad + 1),
                                Math.min(
                                        height, bottom + Math.max(shiftLeft, shiftRight) + pad + 1),
                                firstLine,
                                gap),
                        eligible);
                if (result.size() >= 48) return List.copyOf(result);
            }
        }
        // Component seeds do not inherit the global raw-projection grouping. The existing
        // owner predicate still runs BEFORE the unchanged bounded OCR crop budget.
        var hints = new ArrayList<MeterComponentSeeds.Hint>();
        for (var window : windows) {
            var geometry = window.geometry();
            var hint =
                    new MeterComponentSeeds.Hint(
                            geometry.lines().top(), geometry.lines().gap(), geometry.slope());
            if (!hints.contains(hint)) hints.add(hint);
        }
        for (var crop : MeterComponentSeeds.crops(labels, gray, width, height, hints)) {
            if (!result.contains(crop) && eligible.test(crop)) result.add(crop);
            if (result.size() >= 48) return List.copyOf(result.subList(0, 48));
        }
        for (var crop : MeterComponentSeeds.boundaryCrops(labels, gray, width, height, hints, measures,
                MeterCandidateSourcePolicy.RETAIN_LOCAL_BOUNDARY_SEEDS
                        ? MeterComponentSeeds.OpeningEdgePhase.LOCAL_RETRY
                        : MeterComponentSeeds.OpeningEdgePhase.PROJECTED)) {
            if (MeterCandidateSourcePolicy.RETAIN_LOCAL_BOUNDARY_SEEDS) {
                boolean seen = result.contains(crop);
                if (seen || eligible.test(crop)) {
                    if (!seen) result.add(crop);
                    if (boundarySeeds != null) boundarySeeds.add(crop);
                }
            } else if (!result.contains(crop) && eligible.test(crop)) {
                result.add(crop);
            }
            if (result.size() >= 48) return List.copyOf(result.subList(0, 48));
        }
        return List.copyOf(result);
    }

    static void addCandidate(
            List<Crop> result, Crop crop, Predicate<Crop> eligible) {
        if (eligible.test(crop)) result.add(crop);
    }

    private static void addCandidates(
            List<Crop> result, List<Crop> crops, Predicate<Crop> eligible) {
        for (var crop : crops) addCandidate(result, crop, eligible);
    }
}
