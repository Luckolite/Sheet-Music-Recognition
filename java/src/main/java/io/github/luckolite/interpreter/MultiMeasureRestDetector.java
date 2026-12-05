// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
// Adapted from Music Sheets: standalone package and platform-independent diagnostics.
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;

/** Recognizes printed rest counts such as the 4 above a multi-measure rest. */
final class MultiMeasureRestDetector {
    private MultiMeasureRestDetector() {}

    record RestBarCandidate(int measureIndex, MeasureRegion region, int exactOpeningCount,
            PrintedCClef.Courtesy courtesyClef) {
        RestBarCandidate(int measureIndex, MeasureRegion region) {
            this(measureIndex, region, 0, null);
        }

        RestBarCandidate(int measureIndex, MeasureRegion region, int exactOpeningCount) {
            this(measureIndex, region, exactOpeningCount, null);
        }

        boolean compoundOpening() {
            return exactOpeningCount != 0;
        }
    }

    /** Shares the token-independent scan within the analysis of one unchanged page. */
    static final class PageScan {
        final byte[] labels, gray;
        final int width, height;
        final List<MeasureRegion> measures;
        private RestBarGeometry geometry;

        PageScan(byte[] labels, byte[] gray, int width, int height, List<MeasureRegion> measures) {
            this.labels = labels;
            this.gray = gray;
            this.width = width;
            this.height = height;
            this.measures = measures;
        }

        private RestBarGeometry geometry() {
            if (geometry == null) geometry = scanGeometry(labels, gray, width, height, measures);
            return geometry;
        }
    }

    private record RestBarGeometry(byte[] labels, int[] noteheadPixels,
            List<MeasureRegion> noteRegions, int noteFreeLimit) {}

    static List<MeasureNumberReconciler.NumberToken> detect(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<MeasureNumberReconciler.NumberToken> tokens) {
        return detect(labels, gray, width, height, measures, tokens, null);
    }

    static List<MeasureNumberReconciler.NumberToken> detect(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<MeasureNumberReconciler.NumberToken> tokens,
            RecognizedMultiRestOrigins origins) {
        var scan = MultiRestSourcePolicy.REUSE_PAGE_GEOMETRY
                ? new PageScan(labels, gray, width, height, measures) : null;
        return detectPage(labels, gray, width, height, measures, tokens, origins, scan);
    }

    static List<MeasureNumberReconciler.NumberToken> detect(
            PageScan scan, List<MeasureNumberReconciler.NumberToken> tokens,
            RecognizedMultiRestOrigins origins) {
        return detectPage(scan.labels, scan.gray, scan.width, scan.height, scan.measures, tokens, origins, scan);
    }

    private static List<MeasureNumberReconciler.NumberToken> detectPage(
            byte[] labels, byte[] gray, int width, int height, List<MeasureRegion> measures,
            List<MeasureNumberReconciler.NumberToken> tokens, RecognizedMultiRestOrigins origins,
            PageScan scan) {
        if (origins != null) origins.begin(labels, gray, width, height, measures);
        if (labels == null
                || gray == null
                || width <= 0
                || height <= 0
                || labels.length != width * height
                || gray.length != labels.length
                || measures == null
                || measures.isEmpty()
                || tokens == null) return List.of();
        List<RestBarCandidate> restBars =
                candidateRestBars(labels, gray, width, height, measures, tokens, scan);
        if (restBars.isEmpty()) return List.of();

        List<MeasureNumberReconciler.NumberToken> readings = new ArrayList<>(tokens);
        for (RestBarCandidate candidate : restBars) {
            var count = standaloneCount(gray, width, height, candidate, true);
            if (count != null
                    && MultiRestCountPlacement.aboveStaff(count, labels, gray, width, height, candidate.region())) {
                // OCR can invert a nine into six. Only the independently proved upper-bowl
                // glyph at the same location may replace that single-digit reading.
                if (count.value() == 9)
                    readings.removeIf(token -> token.value() == 6 && MultiRestCountPlacement.sameCountGlyph(token, count));
                // The centered printed count can disqualify a separate off-center OCR token.
                if (MultiRestCountPlacement.centeredCount(count, candidate.region()))
                    readings.removeIf(token -> token.value() >= 2 && token.value() <= 32
                            && token.value() != count.value()
                            && !MultiRestCountPlacement.centeredCount(token, candidate.region())
                            && (token.left() > count.right() || token.right() < count.left())
                            && containingRestBar(restBars, measures,
                                    (token.left() + token.right()) * .5f,
                                    (token.top() + token.bottom()) * .5f, null) == candidate.measureIndex()
                            && (!MultiRestSourcePolicy.REQUIRE_COUNT_INK || hasCountTextInk(token, gray, width, height)));
                readings.add(count);
            }
        }
        List<MeasureNumberReconciler.NumberToken> result = new ArrayList<>();
        boolean[] claimedMeasures = new boolean[measures.size()];
        for (MeasureNumberReconciler.NumberToken token : readings) {
            // Counts above multi-measure rests are normally 2-32. Larger values are overwhelmingly
            // likely to be a tempo, copyright year, or printed system number.
            if (token.value() < 2 || token.value() > 32) continue;
            float centerX = (token.left() + token.right()) * .5f;
            float centerY = (token.top() + token.bottom()) * .5f;
            RestBarCandidate[] matched = new RestBarCandidate[1];
            int measureIndex = containingRestBar(restBars, measures, centerX, centerY, matched);
            if (measureIndex < 0 || claimedMeasures[measureIndex]
                    || (MultiRestSourcePolicy.ALLOW_COMPOUND_NINE
                            ? matched[0].exactOpeningCount() != 0 && token.value() != matched[0].exactOpeningCount()
                            : matched[0].compoundOpening() && token.value() != 3)) continue;
            // The short-bar fallback can share an opening region with a meter. Its count must
            // be above that staff; preserve the existing caller-OCR contract for long bars.
            if (MultiRestBarGeometry.cappedRestWindow(gray, width, height, measures.get(measureIndex)) != null
                    && !MultiRestCountPlacement.aboveStaff(token, labels, gray, width, height, measures.get(measureIndex)))
                continue;
            claimedMeasures[measureIndex] = true;
            result.add(token);
            if (origins != null) origins.admitted(token, matched[0], measureIndex, readings);
        }
        return List.copyOf(result);
    }

    private static boolean hasCountTextInk(
            MeasureNumberReconciler.NumberToken token, byte[] gray, int width, int height) {
        int left = MultiRestBarGeometry.clamp(Math.round(token.left() * width), 0, width);
        int right = MultiRestBarGeometry.clamp(Math.round(token.right() * width), left, width);
        int top = MultiRestBarGeometry.clamp(Math.round(token.top() * height), 0, height);
        int bottom = MultiRestBarGeometry.clamp(Math.round(token.bottom() * height), top, height);
        int inkRows = 0;
        for (int y = top; y < bottom; y++) {
            for (int x = left; x < right; x++) {
                if ((gray[y * width + x] & 255) > 165) continue;
                if (++inkRows == 3) return true;
                break;
            }
        }
        return false;
    }

    /** Returns note-free windows containing the heavy bar used for a multi-rest. */
    static List<RestBarCandidate> candidateRestBars(
            byte[] labels, byte[] gray, int width, int height, List<MeasureRegion> measures) {
        if (MultiRestSourcePolicy.REUSE_PAGE_GEOMETRY)
            return candidateRestBars(new PageScan(labels, gray, width, height, measures));
        return candidateRestBars(labels, gray, width, height, measures, List.of(), null);
    }

    static List<RestBarCandidate> candidateRestBars(PageScan scan) {
        return candidateRestBars(scan.labels, scan.gray, scan.width, scan.height, scan.measures, List.of(), scan);
    }

    private static RestBarGeometry scanGeometry(byte[] labels, byte[] gray, int width, int height,
            List<MeasureRegion> measures) {
        if (labels == null
                || gray == null
                || width <= 0
                || height <= 0
                || labels.length != width * height
                || gray.length != labels.length
                || measures == null
                || measures.isEmpty()) return null;
        labels = PrintedRestBarHeads.withoutBars(labels, gray, width, height);
        int[] noteheadPixels = new int[measures.size()];
        List<MeasureRegion> noteRegions = new ArrayList<>();
        List<Integer> writtenCounts = new ArrayList<>();
        for (int index = 0; index < measures.size(); index++) {
            MeasureRegion parent = measures.get(index);
            float extent = parent.bottom() - parent.top();
            float top = Math.max(0, parent.top() - extent * .85f);
            float bottom = Math.min(1, parent.bottom() + extent * .85f);
            // Ledger heads belong to the written measure even when its region
            // contains only the staff. Stop at the gap to an adjacent staff.
            for (MeasureRegion other : measures) {
                if (other.right() <= parent.left() || other.left() >= parent.right()) continue;
                if (other.bottom() < parent.top())
                    top = Math.max(top, (other.bottom() + parent.top()) * .5f);
                if (other.top() > parent.bottom())
                    bottom = Math.min(bottom, (other.top() + parent.bottom()) * .5f);
            }
            MeasureRegion noteRegion =
                    new MeasureRegion(parent.left(), parent.right(), top, bottom);
            noteRegions.add(noteRegion);
            noteheadPixels[index] =
                    MultiRestCountPlacement.countLabel(labels, width, height, noteRegion, OmrMeasurePostProcessor.NOTEHEAD);
            if (noteheadPixels[index] > 0) writtenCounts.add(noteheadPixels[index]);
        }
        writtenCounts.sort(Integer::compare);
        int ordinaryWrittenInk =
                writtenCounts.isEmpty() ? 0 : writtenCounts.get(writtenCounts.size() / 2);
        int noteFreeLimit = Math.max(6, ordinaryWrittenInk / 14);
        return new RestBarGeometry(labels, noteheadPixels, noteRegions, noteFreeLimit);
    }

    private static List<RestBarCandidate> candidateRestBars(
            byte[] labels, byte[] gray, int width, int height, List<MeasureRegion> measures,
            List<MeasureNumberReconciler.NumberToken> tokens, PageScan scan) {
        RestBarGeometry geometry;
        int[] noteheadPixels;
        List<MeasureRegion> noteRegions;
        int noteFreeLimit;
        if (MultiRestSourcePolicy.REUSE_PAGE_GEOMETRY) {
            geometry = scan.geometry();
            if (geometry == null) return List.of();
            labels = geometry.labels();
            noteheadPixels = geometry.noteheadPixels();
            noteRegions = geometry.noteRegions();
            noteFreeLimit = geometry.noteFreeLimit();
        } else {
            // Keep the one-shot scan inline and avoid building an intermediate cache record.
            if (labels == null
                    || gray == null
                    || width <= 0
                    || height <= 0
                    || labels.length != width * height
                    || gray.length != labels.length
                    || measures == null
                    || measures.isEmpty()) return List.of();
            labels = PrintedRestBarHeads.withoutBars(labels, gray, width, height);
            noteheadPixels = new int[measures.size()];
            noteRegions = new ArrayList<>();
            List<Integer> writtenCounts = new ArrayList<>();
            for (int index = 0; index < measures.size(); index++) {
                MeasureRegion parent = measures.get(index);
                float extent = parent.bottom() - parent.top();
                float top = Math.max(0, parent.top() - extent * .85f);
                float bottom = Math.min(1, parent.bottom() + extent * .85f);
                // Ledger heads belong to the written measure even when its region
                // contains only the staff. Stop at the gap to an adjacent staff.
                for (MeasureRegion other : measures) {
                    if (other.right() <= parent.left() || other.left() >= parent.right()) continue;
                    if (other.bottom() < parent.top())
                        top = Math.max(top, (other.bottom() + parent.top()) * .5f);
                    if (other.top() > parent.bottom())
                        bottom = Math.min(bottom, (other.top() + parent.bottom()) * .5f);
                }
                MeasureRegion noteRegion =
                        new MeasureRegion(parent.left(), parent.right(), top, bottom);
                noteRegions.add(noteRegion);
                noteheadPixels[index] =
                        MultiRestCountPlacement.countLabel(labels, width, height, noteRegion, OmrMeasurePostProcessor.NOTEHEAD);
                if (noteheadPixels[index] > 0) writtenCounts.add(noteheadPixels[index]);
            }
            writtenCounts.sort(Integer::compare);
            int ordinaryWrittenInk =
                    writtenCounts.isEmpty() ? 0 : writtenCounts.get(writtenCounts.size() / 2);
            noteFreeLimit = Math.max(6, ordinaryWrittenInk / 14);
        }
        List<RestBarCandidate> result = new ArrayList<>();
        OmrScoreInterpreter.RestLedgerEvidence ledgerEvidence = null;
        List<RawStaffLineDetector.StaffLines> rawStaffs = null;
        measuresLoop:
        for (int index = 0; index < measures.size(); index++) {
            MeasureRegion parent = measures.get(index);
            boolean wideRestRegion = (parent.right() - parent.left()) * width
                    >= (parent.bottom() - parent.top()) * height * (12f / 8.2f);
            for (var count : tokens) {
                if (index == 0 && (count.value() == 3 && MultiRestBarGeometry.compoundOpening(gray, width, height, parent, count)
                        || MultiRestSourcePolicy.ALLOW_COMPOUND_NINE && count.value() == 9
                                && compoundNineOpening(labels, gray, width, height, parent, count))) {
                    result.add(new RestBarCandidate(index, parent,
                            MultiRestSourcePolicy.ALLOW_COMPOUND_NINE ? count.value() : 3));
                    continue measuresLoop;
                }
                boolean blockCount = count.value() == 2 || count.value() == 4;
                if (count.value() < 2 || count.value() > 32 || !MultiRestCountPlacement.centeredCount(count, parent)
                        || (!blockCount && !wideRestRegion)) continue;
                if (rawStaffs == null) rawStaffs = RawStaffLineDetector.detect(gray, width, height);
                boolean blockRest = blockCount && MultiRestBarGeometry.printedBlockRest(labels, gray, width, height, parent,
                        noteRegions.get(index), noteheadPixels[index], noteFreeLimit, count, rawStaffs);
                int barHeads = !blockRest && wideRestRegion
                        ? MultiRestBarGeometry.wideCappedRestHeads(labels, gray, width, height, parent, count, rawStaffs)
                        : -1;
                // This block may dominate the page's ordinary-label estimate. Do not
                // let its own mislabeled ink raise the noise allowance outside the rest.
                boolean wideRest = barHeads >= 0
                        && noteheadPixels[index] - barHeads
                                - MultiRestCountPlacement.countGlyphHeads(count, labels, width, height, noteRegions.get(index))
                                <= (barHeads > 0 ? 6 : noteFreeLimit);
                if (blockRest || wideRest) {
                    result.add(new RestBarCandidate(index, parent));
                    continue measuresLoop;
                }
            }
            // Segmentation can classify a printed rest count as a notehead. Exclude
            // only that verified glyph above the staff, never other heads in the measure.
            MeasureNumberReconciler.NumberToken countGlyph = null;
            if (noteheadPixels[index] > noteFreeLimit
                    && hasThickHorizontalBar(gray, width, height, parent)) {
                MeasureNumberReconciler.NumberToken count =
                        standaloneCount(
                                gray, width, height, new RestBarCandidate(index, parent), true);
                if (count != null && MultiRestCountPlacement.aboveStaff(count, labels, gray, width, height, parent))
                    countGlyph = count;
                // The shape-only fallback reads single digits. A complete OCR
                // count can also explain mislabeled ink above a multi-rest,
                // but never an actual note elsewhere in the bar.
                for (var token : tokens)
                    if (token.value() >= 2
                            && token.value() <= 32
                            && token.left() >= parent.left()
                            && token.right() <= parent.right()
                            && MultiRestCountPlacement.aboveStaff(token, labels, gray, width, height, parent)
                            && (countGlyph == null
                                    || MultiRestCountPlacement.countGlyphHeads(
                                                    token,
                                                    labels,
                                                    width,
                                                    height,
                                                    noteRegions.get(index))
                                            > MultiRestCountPlacement.countGlyphHeads(
                                                    countGlyph,
                                                    labels,
                                                    width,
                                                    height,
                                                    noteRegions.get(index)))) countGlyph = token;
            }
            // A real multi-measure rest owns an otherwise note-free visual measure. Looking only
            // at the sliding window is not enough: an ordinary written measure can contain a
            // long beam or staff-line segment in one locally empty window, and a nearby time
            // signature/OCR digit then expands that measure several times. Require the complete
            // parent measure to be note-free before treating any local heavy bar as a rest.
            int unsupportedLedgerHeads = 0;
            if (countGlyph != null) {
                if (ledgerEvidence == null)
                    ledgerEvidence =
                            new OmrScoreInterpreter.RestLedgerEvidence(
                                    labels, gray, width, height, measures);
                unsupportedLedgerHeads =
                        ledgerEvidence.unsupportedHeads(parent, noteRegions.get(index), countGlyph,
                                hasCenteredCappedRest(gray, width, height, parent, countGlyph));
            }
            if (noteheadPixels[index]
                            - unsupportedLedgerHeads
                            - MultiRestCountPlacement.countGlyphHeads(
                                    countGlyph, labels, width, height, noteRegions.get(index))
                    > noteFreeLimit) {
                if (index > 0 && index == measures.size() - 1) {
                    var clef = countGlyph == null ? null : terminalRestClef(labels, gray, width, height, parent,
                            noteRegions.get(index), noteheadPixels[index], countGlyph);
                    // The short window can land on the clef strokes and exclude the true digit.
                    // Retry the complete bar only with independent proof of the capped rest and clef.
                    if (clef == null && hasThickHorizontalBar(gray, width, height, parent)) {
                        var fullCount = standaloneCountInWindow(gray, width, height, parent, true);
                        if (fullCount != null && !fullCount.equals(countGlyph))
                            clef = terminalRestClef(labels, gray, width, height, parent,
                                    noteRegions.get(index), noteheadPixels[index], fullCount);
                    }
                    if (clef != null) {
                        result.add(new RestBarCandidate(index, parent, 0, clef));
                        continue;
                    }
                }
                var possibleCounts = MultiRestCountPlacement.nearbyRestCounts(parent, tokens);
                if (possibleCounts.size() < 2
                        || !hasThickHorizontalBar(gray, width, height, parent)) continue;
                if (rawStaffs == null) rawStaffs = RawStaffLineDetector.detect(gray, width, height);
                var shared = MultiRestBarGeometry.sharedStaffRest(labels, gray, width, height, parent, noteRegions.get(index),
                        noteheadPixels[index], noteFreeLimit, possibleCounts, rawStaffs);
                if (shared != null) result.add(new RestBarCandidate(index, shared));
                continue;
            }
            int parentLeft = MultiRestBarGeometry.clamp(Math.round(parent.left() * width), 0, width - 1);
            int parentRight = MultiRestBarGeometry.clamp(Math.round(parent.right() * width), parentLeft, width - 1);
            int parentTop = MultiRestBarGeometry.clamp(Math.round(parent.top() * height), 0, height - 1);
            int parentBottom = MultiRestBarGeometry.clamp(Math.round(parent.bottom() * height), parentTop, height - 1);
            int parentWidth = parentRight - parentLeft + 1;
            int parentHeight = parentBottom - parentTop + 1;
            int windowWidth = Math.min(parentWidth, Math.max(48, Math.round(parentHeight * 2.4f)));
            int step = Math.max(1, windowWidth / 2);
            for (int windowLeft = parentLeft; windowLeft <= parentRight; windowLeft += step) {
                int windowRight = Math.min(parentRight, windowLeft + windowWidth - 1);
                if (windowRight - windowLeft + 1 < Math.min(60, windowWidth)) break;
                MeasureRegion window =
                        new MeasureRegion(
                                windowLeft / (float) width,
                                windowRight / (float) width,
                                parent.top(),
                                parent.bottom());
                int localHeads =
                        MultiRestCountPlacement.countLabel(labels, width, height, window, OmrMeasurePostProcessor.NOTEHEAD)
                                - MultiRestCountPlacement.countGlyphHeads(countGlyph, labels, width, height, window);
                if (localHeads <= noteFreeLimit
                        && hasThickHorizontalBar(gray, width, height, window)) {
                    MeasureRegion capped = MultiRestBarGeometry.cappedRestWindow(gray, width, height, window);
                    if (MultiRestSourcePolicy.EXCLUDE_TERMINAL_HARMONIC
                            && capped != null && index > 0 && index == measures.size() - 1
                            && MultiRestSourcePolicy.terminalHarmonicQuarter(
                                    gray, width, height, measures.get(index - 1), parent,
                                    (capped.left() + capped.right()) * width * .5f))
                        continue;
                    addOrMerge(
                            result, new RestBarCandidate(index, capped != null ? capped : window));
                }
                if (windowRight == parentRight) break;
                if (windowLeft + windowWidth > parentRight)
                    windowLeft = Math.max(windowLeft, parentRight - windowWidth - step);
            }
        }
        return List.copyOf(result);
    }

    /** A complete staff rule immediately after a long printed H-rest ends the rest's bar. */
    static boolean afterWideRestBar(
            byte[] gray, int width, int height, int x, int[] rows, float gap, float shift) {
        if (gray == null || gap < 7 || gap > 36) return false;
        int start = x - Math.round(gap * 2.1f);
        int middle = Math.round(rows[2] + shift);
        if (start < 0 || x >= width) return false;
        var ink = MultiRestBarGeometry.inkBand(gray, width, height, start, middle);
        if (ink == null || ink.thickness() < gap * .35f || ink.thickness() > gap * .9f) return false;
        int top = Math.max(0, Math.round(rows[0] + shift));
        int bottom = Math.min(height - 1, Math.round(rows[4] + shift));
        if (bottom - top < 3.6f * gap) return false;
        int hits = 0;
        for (int y = top; y <= bottom; y++)
            if ((gray[y * width + x] & 255) <= 150) hits++;
        if (hits < (bottom - top + 1) * .95f) return false;
        int near = MultiRestBarGeometry.walkRestBar(gray, width, height, start, ink.center(), x - 1, 1, gap);
        if (near < 0 || x - near < gap * .35f || x - near > gap * 1.8f) return false;
        int far = MultiRestBarGeometry.walkRestBar(gray, width, height, start, ink.center(),
                Math.max(0, x - Math.round(36 * gap)), -1, gap);
        return far >= 0 && near - far >= 9 * gap;
    }

    private record RestPlate(int left, int right, boolean whole) {}

    /** A detached 9 may count two two-space blocks followed by a hanging whole rest. */
    private static boolean compoundNineOpening(
            byte[] labels, byte[] gray, int width, int height, MeasureRegion region,
            MeasureNumberReconciler.NumberToken count) {
        if (!MultiRestCountPlacement.centeredCount(count, region)) return false;
        float gap = (region.bottom() - region.top()) * height / 8.2f;
        int left = Math.round(region.left() * width), right = Math.round(region.right() * width);
        int center = Math.round((count.left() + count.right()) * .5f * width);
        if (gap < 8 || gap > 30 || right - left > gap * 9
                || (count.right() - count.left()) * width > gap * 3.3f
                || (count.bottom() - count.top()) * height < gap * 1.3f) return false;
        float hint = region.bottom() * height - 2.1f * gap;
        var rules = PrintedDirectionStaff.printedRules(gray, width, height, center - gap, hint, gap);
        if (rules == null || Math.abs(rules[1] - gap) > gap * .12f) return false;
        gap = rules[1];
        int first = Math.round(rules[0] - 4 * gap);
        if (first - count.bottom() * height > gap
                || !MultiRestCountPlacement.countAboveRule(count, labels, gray, width, height, first)) return false;
        int top = Math.round(first + gap * 1.18f), bottom = Math.round(first + gap * 2.82f);
        List<RestPlate> plates = new ArrayList<>();
        int start = -1, kind = 0;
        for (int x = left; x <= right; x++) {
            int shape = 0;
            if (MultiRestBarGeometry.solidRestColumn(gray, width, x, top, bottom)) shape = 1;
            else {
                var ink = MultiRestBarGeometry.inkBand(gray, width, height, x, top);
                if (ink != null && Math.abs(ink.top() - first - gap) <= gap * .16f
                        && ink.thickness() >= gap * .30f && ink.thickness() <= gap * .83f)
                    shape = 2;
            }
            if (shape == kind) continue;
            if (kind != 0) plates.add(new RestPlate(start, x - 1, kind == 2));
            if (plates.size() > 3) return false;
            start = x;
            kind = shape;
        }
        if (kind != 0 || plates.size() != 3) return false;
        var firstBlock = plates.get(0);
        var secondBlock = plates.get(1);
        var whole = plates.get(2);
        int wholeWidth = whole.right - whole.left + 1;
        if (firstBlock.whole || secondBlock.whole || !whole.whole
                || !MultiRestBarGeometry.restPlateWidth(firstBlock.left, firstBlock.right, gap)
                || !MultiRestBarGeometry.restPlateWidth(secondBlock.left, secondBlock.right, gap)
                || wholeWidth < gap * .9f || wholeWidth > gap * 1.85f
                || Math.abs(center - (firstBlock.left + whole.right) * .5f) > gap * .6f)
            return false;
        for (int i = 1; i < plates.size(); i++) {
            int space = plates.get(i).left - plates.get(i - 1).right;
            if (space < gap * .3f || space > gap * 1.5f) return false;
        }
        // Every non-rail mark in the rest's staff spaces must belong to one of the three plates.
        for (int space = 0; space < 4; space++)
            for (int y = Math.round(first + (space + .23f) * gap);
                    y <= Math.round(first + (space + .77f) * gap); y++)
                for (int x = left; x <= right; x++) {
                    if ((gray[y * width + x] & 255) >= 130) continue;
                    boolean owned = false;
                    for (var plate : plates)
                        if (x >= plate.left - 1 && x <= plate.right + 1
                                && (plate.whole
                                        ? space == 1 && y <= first + gap * 1.72f
                                        : space == 1 || space == 2)) {
                            owned = true;
                            break;
                        }
                    if (!owned) return false;
                }
        return true;
    }

    private static boolean hasCenteredCappedRest(
            byte[] gray, int width, int height, MeasureRegion parent,
            MeasureNumberReconciler.NumberToken count) {
        if (!MultiRestCountPlacement.centeredCount(count, parent)) return false;
        var rest = MultiRestBarGeometry.cappedRestWindow(gray, width, height, parent);
        return rest != null && MultiRestCountPlacement.centeredCount(count, rest);
    }

    private static PrintedCClef.Courtesy terminalRestClef(
            byte[] labels, byte[] gray, int width, int height, MeasureRegion parent,
            MeasureRegion noteRegion, int heads, MeasureNumberReconciler.NumberToken count) {
        float gap = (parent.bottom() - parent.top()) * height / 8.2f;
        int left = Math.round(parent.left() * width), right = Math.round(parent.right() * width);
        float countX = (count.left() + count.right()) * width * .5f;
        if (count.value() != 2 || gap < 8 || gap > 31 || !MultiRestCountPlacement.centeredCount(count, parent)
                || right - left < gap * 4.4f || right - left > gap * 9f) return null;
        var rails = PrintedDirectionStaff.printedRules(gray, width, height, countX,
                parent.bottom() * height - gap * 2.1f, gap);
        if (rails == null) return null;
        gap = rails[1];
        float bottom = rails[0];
        int top = Math.round(bottom - gap * 4);
        if (!MultiRestCountPlacement.countAboveRule(count, labels, gray, width, height, top)
                || top - count.bottom() * height > gap) return null;
        int center = Math.round(countX), row = Math.round(bottom - gap * 2);
        var ink = MultiRestBarGeometry.inkBand(gray, width, height, center, row);
        if (ink == null || ink.thickness() < gap * .35f || ink.thickness() > gap * 1.05f) return null;
        int a = MultiRestBarGeometry.walkRestBar(gray, width, height, center, ink.center(), left, -1, gap);
        int b = MultiRestBarGeometry.walkRestBar(gray, width, height, center, ink.center(), right, 1, gap);
        if (a < 0 || b < 0 || b - a < gap * 1.75f || b - a > gap * 3.8f
                || Math.abs((a + b) * .5f - countX) > gap * .48f) return null;
        var clef = PrintedCClef.findCourtesy(gray, width, height,
                Math.round(b + gap * .55f), Math.round(right - gap * 1.55f), bottom, gap);
        if (clef == null || !rightOfCourtesyClef(gray, width, top, Math.round(bottom), right, clef))
            return null;
        int numeral = MultiRestCountPlacement.countGlyphHeads(count, labels, width, height, noteRegion);
        int explained = 0, dark = 0;
        int topBound = Math.max(0, Math.round(clef.y() - clef.gap() * 1.7f));
        int bottomBound = Math.min(height - 1, Math.round(clef.y() + clef.gap() * 1.7f));
        for (int y = topBound; y <= bottomBound; y++)
            for (int x = Math.round(clef.x()); x <= right; x++)
                if (clef.ownsBowl(x, y) && labels[y * width + x] == OmrMeasurePostProcessor.NOTEHEAD) {
                    explained++;
                    if ((gray[y * width + x] & 255) < 165) dark++;
                }
        return explained > 0 && explained + numeral == heads && dark >= explained * .55f
                ? clef : null;
    }

    private static boolean rightOfCourtesyClef(
            byte[] gray, int width, int top, int bottom, int right, PrintedCClef.Courtesy clef) {
        int from = Math.round(clef.x() + clef.gap() * 2.16f);
        int to = Math.min(width - 2, Math.round(right + clef.gap() * .8f));
        for (int x = from; x <= to; x++) {
            int dark = 0;
            for (int y = top; y <= bottom; y++)
                if ((gray[y * width + x] & 255) < 150) dark++;
            if (dark >= (bottom - top + 1) * .84f) return true;
        }
        return false;
    }

    static List<Integer> candidateMeasureIndexes(
            byte[] labels, byte[] gray, int width, int height, List<MeasureRegion> measures) {
        List<Integer> result = new ArrayList<>();
        for (RestBarCandidate candidate : candidateRestBars(labels, gray, width, height, measures))
            if (!result.contains(candidate.measureIndex)) result.add(candidate.measureIndex);
        return List.copyOf(result);
    }

    /**
     * ML Kit commonly ignores an isolated one-character OCR crop. Recognize only the distinctive
     * printed 2/3/4/6/7/8/9 shapes above a heavy bar, including mislabeled count ink.
     */
    static MeasureNumberReconciler.NumberToken standaloneCount(
            byte[] gray, int width, int height, RestBarCandidate candidate) {
        return standaloneCount(gray, width, height, candidate, false);
    }

    private static MeasureNumberReconciler.NumberToken standaloneCount(
            byte[] gray, int width, int height, RestBarCandidate candidate, boolean contrastRetry) {
        if (gray == null || gray.length != width * height || candidate == null) return null;
        MeasureRegion region = candidate.region;
        if (candidate.courtesyClef() == null) {
            MeasureRegion capped = MultiRestBarGeometry.cappedRestWindow(gray, width, height, region);
            if (capped != null) region = capped;
        }
        return standaloneCountInWindow(gray, width, height, region, contrastRetry);
    }

    private static MeasureNumberReconciler.NumberToken standaloneCountInWindow(
            byte[] gray, int width, int height, MeasureRegion region, boolean contrastRetry) {
        int regionTop = MultiRestBarGeometry.clamp(Math.round(region.top() * height), 0, height - 1);
        int regionBottom = MultiRestBarGeometry.clamp(Math.round(region.bottom() * height), regionTop, height - 1);
        int regionHeight = regionBottom - regionTop + 1;
        int left = MultiRestBarGeometry.clamp(Math.round(region.left() * width), 0, width - 1);
        int right = MultiRestBarGeometry.clamp(Math.round(region.right() * width), left, width - 1);
        int top = MultiRestBarGeometry.clamp(Math.round(regionTop - regionHeight * .95f), 0, height - 1);
        int bottom = MultiRestBarGeometry.clamp(Math.round(regionTop + regionHeight * .30f), top, height - 1);
        int localWidth = right - left + 1, localHeight = bottom - top + 1;
        var result = MultiRestCountGlyphs.scanCount(gray, width, height, regionHeight, left, right, top, bottom);
        if (result != null || !contrastRetry || !hasThickHorizontalBar(gray, width, height, region))
            return result;
        // A fixed cutoff can flood the bowls on gray paper. Retry only the
        // already-proven heavy rest bar with unchanged shape and isolation tests.
        int[] histogram = new int[256];
        int count = 0;
        for (int y = top; y <= bottom; y++)
            for (int x = left; x <= right; x++) {
                histogram[gray[y * width + x] & 255]++;
                count++;
            }
        int paper = 0, seen = histogram[0];
        while (paper < 255 && seen < count * .85f) seen += histogram[++paper];
        if (paper < 100 || paper >= 200) return null;
        int shift = 200 - paper;
        byte[] contrasted = new byte[localWidth * localHeight];
        for (int y = 0; y < localHeight; y++)
            for (int x = 0; x < localWidth; x++)
                contrasted[y * localWidth + x] =
                        (byte) Math.min(255, (gray[(top + y) * width + left + x] & 255) + shift);
        result =
                MultiRestCountGlyphs.scanCount(
                        contrasted,
                        localWidth,
                        localHeight,
                        regionHeight,
                        0,
                        localWidth - 1,
                        0,
                        localHeight - 1);
        return result == null
                ? null
                : new MeasureNumberReconciler.NumberToken(
                        result.value(),
                        (left + result.left() * localWidth) / width,
                        (top + result.top() * localHeight) / height,
                        (left + result.right() * localWidth) / width,
                        (top + result.bottom() * localHeight) / height);
    }

    /** Kept as a narrow compatibility seam for the original four-shape regression tests. */
    static MeasureNumberReconciler.NumberToken standaloneFour(
            byte[] gray, int width, int height, RestBarCandidate candidate) {
        MeasureNumberReconciler.NumberToken token = standaloneCount(gray, width, height, candidate);
        return token != null && token.value() == 4 ? token : null;
    }

    private static void addOrMerge(List<RestBarCandidate> result, RestBarCandidate candidate) {
        for (int index = 0; index < result.size(); index++) {
            RestBarCandidate existing = result.get(index);
            if (existing.measureIndex != candidate.measureIndex) continue;
            float overlap =
                    Math.min(existing.region.right(), candidate.region.right())
                            - Math.max(existing.region.left(), candidate.region.left());
            float narrower =
                    Math.min(
                            existing.region.right() - existing.region.left(),
                            candidate.region.right() - candidate.region.left());
            if (overlap < narrower * .35f) continue;
            result.set(
                    index,
                    new RestBarCandidate(
                            candidate.measureIndex,
                            new MeasureRegion(
                                    Math.min(existing.region.left(), candidate.region.left()),
                                    Math.max(existing.region.right(), candidate.region.right()),
                                    candidate.region.top(),
                                    candidate.region.bottom())));
            return;
        }
        result.add(candidate);
    }

    private static int containingRestBar(
            List<RestBarCandidate> candidates,
            List<MeasureRegion> measures,
            float x,
            float y,
            RestBarCandidate[] matched) {
        for (RestBarCandidate candidate : candidates) {
            MeasureRegion region = candidate.region;
            float regionHeight = region.bottom() - region.top();
            float countTop = region.top() - regionHeight * .95f;
            // A rest's count window stops in the gap to the preceding row.
            // Otherwise a low tuplet number on that row can claim this rest.
            MeasureRegion parent = measures.get(candidate.measureIndex);
            for (MeasureRegion other : measures)
                if (x >= other.left() && x <= other.right() && other.bottom() < parent.top())
                    countTop = Math.max(countTop, (other.bottom() + parent.top()) * .5f);
            if (x >= region.left()
                    && x <= region.right()
                    && y >= countTop
                    && y <= region.bottom()) {
                if (matched != null) matched[0] = candidate;
                return candidate.measureIndex;
            }
        }
        return -1;
    }

    /** Staff lines are long but thin. A multi-rest's centered bar stays dark for several rows. */
    static boolean hasFullWidthRestBar(byte[] gray, int width, int height, MeasureRegion region) {
        return gray != null && gray.length == (long) width * height
                && hasThickHorizontalBar(gray, width, height, region, .80f, false);
    }

    static boolean hasThickHorizontalBar(byte[] gray, int width, int height, MeasureRegion region) {
        return hasThickHorizontalBar(gray, width, height, region, .34f, true);
    }

    private static boolean hasThickHorizontalBar(
            byte[] gray, int width, int height, MeasureRegion region, float coverage, boolean allowShortCappedRest) {
        int left = MultiRestBarGeometry.clamp(Math.round(region.left() * width), 0, width - 1);
        int right = MultiRestBarGeometry.clamp(Math.round(region.right() * width), left, width - 1);
        int top = MultiRestBarGeometry.clamp(Math.round(region.top() * height), 0, height - 1);
        int bottom = MultiRestBarGeometry.clamp(Math.round(region.bottom() * height), top, height - 1);
        int regionWidth = right - left + 1, regionHeight = bottom - top + 1;
        if (regionWidth < 12 || regionHeight < 8) return false;
        int requiredRun = Math.max(8, Math.round(regionWidth * coverage));
        int requiredThickness = Math.max(3, Math.min(7, Math.round(regionHeight * .035f)));
        int searchTop = top + Math.round(regionHeight * .18f);
        int searchBottom = bottom - Math.round(regionHeight * .12f);
        int consecutive = 0;
        for (int y = searchTop; y <= searchBottom; y++) {
            int current = 0, paleGap = 0;
            int row = y * width;
            boolean qualifies = false;
            for (int at = row + left, end = row + right; at <= end; at++) {
                if ((gray[at] & 255) <= 150) {
                    current += paleGap + 1;
                    paleGap = 0;
                    if (current >= requiredRun) {
                        qualifies = true;
                        break;
                    }
                } else if (current > 0 && paleGap < 1) {
                    paleGap++;
                } else {
                    current = 0;
                    paleGap = 0;
                }
            }
            consecutive = qualifies ? consecutive + 1 : 0;
            if (consecutive >= requiredThickness) return true;
            if (consecutive + searchBottom - y < requiredThickness) break;
        }
        return allowShortCappedRest && MultiRestBarGeometry.cappedRestWindow(gray, width, height, region) != null;
    }

}
