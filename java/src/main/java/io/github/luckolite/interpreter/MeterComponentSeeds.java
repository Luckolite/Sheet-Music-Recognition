// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;

/** Complete semantic components propose crops only; no numeral value or meter is inferred. */
final class MeterComponentSeeds {
    record Hint(int firstLine, float gap, float slope) {}

    enum OpeningEdgePhase { PROJECTED, LOCAL_RETRY }

    private record Body(int left, int right, int top, int bottom) {}

    private MeterComponentSeeds() {}

    static List<MeterChangeDetector.Crop> crops(
            byte[] labels, byte[] gray, int w, int h, List<Hint> hints) {
        if (labels == null
                || gray == null
                || w <= 0
                || h <= 0
                || labels.length != (long) w * h
                || gray.length != labels.length
                || hints == null
                || hints.isEmpty()) return List.of();
        var result = new ArrayList<MeterChangeDetector.Crop>();
        new PrintedInkComponents().scanSymbols(labels, w, h, (left, top, right, bottom, count) -> {
            if (left == 0 || right == w || top == 0 || bottom == h) return true;
            Body body = new Body(left, right - 1, top, bottom - 1);
            MeterChangeDetector.Crop agreed = null;
            boolean conflict = false;
            for (var hint : hints) {
                var crop = fromBody(labels, gray, w, h, body, hint);
                if (crop == null) continue;
                if (agreed != null
                        && (Math.abs(crop.firstLine() - agreed.firstLine()) > hint.gap() * .15f
                                || Math.abs(crop.gap() - agreed.gap()) > hint.gap() * .06f)) {
                    conflict = true;
                    break;
                }
                agreed = crop;
            }
            if (!conflict && agreed != null && !result.contains(agreed)) result.add(agreed);
            return true;
        });
        return List.copyOf(result);
    }

    /** Keep both digits of a stacked signature when the numerator has disconnected pieces. */
    static List<MeterChangeDetector.Crop> boundaryCrops(
            byte[] labels, byte[] gray, int width, int height,
            List<Hint> hints, List<MeasureRegion> measures, OpeningEdgePhase openingEdgePhase) {
        var crops = new ArrayList<MeterChangeDetector.Crop>();
        MeasureRegion previous = null;
        for (var measure : measures) {
            if (measure.equals(previous)) continue;
            boolean opening = previous == null;
            previous = measure;
            int edge = Math.round(measure.left() * width);
            for (var hint : hints) {
                float gap = hint.gap();
                int first = hint.firstLine() + Math.round(hint.slope() * (edge - width * .5f));
                float center = (first + 2 * gap) / height;
                if (center < measure.top() || center > measure.bottom()) continue;
                retainBoundaryBody(crops, labels, gray, width, height, edge, first, gap, true);
                if (opening) {
                    if (openingEdgePhase == OpeningEdgePhase.LOCAL_RETRY) {
                        int local = edge + Math.round(2.2f * gap);
                        int phase = localBoundaryPhase(
                                labels, gray, width, height, local, local, first, gap, 2f);
                        if (phase != first)
                            retainBoundaryBody(crops, labels, gray, width, height, edge, phase, gap, true);
                    }
                    int step = Math.max(1, Math.round(2 * gap));
                    for (int x = edge - 4 * step; x > edge - 21 * gap && x > 3 * gap; x -= step) {
                        int sample = x + Math.round(1.4f * gap);
                        int prefixPhase = localBoundaryPhase(
                                labels, gray, width, height, sample, sample, first, gap, 2f);
                        retainBoundaryBody(crops, labels, gray, width, height, x, prefixPhase, gap, true);
                    }
                }
            }
        }
        return crops;
    }

    static boolean hasStackAfterRule(
            byte[] labels, byte[] gray, int width, int height, int edge, int first, float gap) {
        var crops = new ArrayList<MeterChangeDetector.Crop>();
        retainBoundaryBody(crops, labels, gray, width, height, edge, first, gap, false);
        for (var crop : crops) {
            if (crop.left() > edge + gap * .25f && crop.left() < edge + gap * 1.5f
                    && crop.right() <= edge + gap * 3) return true;
        }
        return false;
    }

    private static void retainBoundaryBody(
            List<MeterChangeDetector.Crop> crops, byte[] labels, byte[] gray, int width,
            int height, int edge, int first, float gap, boolean retryOcr) {
        int left = Math.max(0, Math.round(edge - gap * 1.65f));
        int right = Math.min(width - 1, Math.round(edge + gap * 3.5f));
        int top = Math.max(0, Math.round(first - gap * .7f));
        int bottom = Math.min(height - 1, Math.round(first + gap * 4.65f));
        int[] projection = new int[Math.max(0, right - left + 1)];
        int firstInk = -1, lastInk = -1, upper = 0, lower = 0;
        int sumUpper = 0, sumLower = 0, topInk = height, bottomInk = -1;
        for (int x = left; x <= right + Math.round(gap); x++) {
            int hi = 0, lo = 0, mint = height, maxb = -1;
            if (x <= right)
                for (int y = top; y <= bottom; y++) {
                    int pixel = y * width + x;
                    float row = (y - first) / gap;
                    if (labels[pixel] != OmrMeasurePostProcessor.SYMBOL
                            || (gray[pixel] & 255) >= 192
                            || Math.abs(row - Math.round(row)) <= .12f) continue;
                    if (row < 2) hi++;
                    else lo++;
                    mint = Math.min(mint, y);
                    maxb = Math.max(maxb, y);
                }
            if (x <= right) projection[x - left] = hi + lo;
            if (hi + lo >= gap * .2f) {
                if (firstInk < 0) firstInk = x;
                lastInk = x;
                upper += hi;
                lower += lo;
                sumUpper += hi * x;
                sumLower += lo * x;
                topInk = Math.min(topInk, mint);
                bottomInk = Math.max(bottomInk, maxb);
                continue;
            }
            if (firstInk < 0 || x - lastInk <= gap * .45f - 1) continue;
            int span = lastInk - firstInk + 1;
            if (span >= gap * .75f && span <= gap * 3.25f
                    && bottomInk - topInk >= gap * 2.9f
                    && upper >= gap * gap * .45f && lower >= gap * gap * .45f
                    && Math.abs(sumUpper / (float) upper - sumLower / (float) lower) <= gap * .8f) {
                int pad = Math.max(2, Math.round(gap * .17f));
                int localFirst = localBoundaryPhase(
                        labels, gray, width, height, firstInk, lastInk, first, gap, .85f);
                // In wide bodies, shed only the sparse fringe ahead of the first digit.
                int cropLeft = firstInk - pad;
                if (span >= gap * 2.58f) {
                    int fringe = Math.round(gap * .14f);
                    int retained = firstInk;
                    while (retained < firstInk + fringe
                            && projection[retained - left] <= gap * .36f) retained++;
                    if (retained == firstInk + fringe) cropLeft = retained;
                }
                int footer = Math.round(localFirst + 4 * gap) + Math.round(gap * .4f);
                if (retryOcr) footer = Math.max(footer, bottomInk + 1);
                var crop = new MeterChangeDetector.Crop(
                        Math.max(0, cropLeft),
                        Math.max(0, localFirst - Math.round(gap * .35f)),
                        Math.min(width, lastInk + pad + 1),
                        Math.min(height, footer),
                        localFirst, gap);
                if (topInk >= localFirst - gap * .65f && topInk <= localFirst + gap * .7f
                        && bottomInk >= localFirst + gap * 3.2f
                        && bottomInk <= localFirst + gap * (retryOcr ? 4.8f : 4.65f)) {
                    if (!crops.contains(crop)) crops.add(crop);
                    // A narrow stack may read more reliably without its light left fringe.
                    if (retryOcr && span <= gap * 1.2f && firstInk > crop.left()) {
                        var tight = new MeterChangeDetector.Crop(
                                firstInk, crop.top(), Math.min(width, crop.right() + 1),
                                crop.bottom(), localFirst, gap);
                        if (!crops.contains(tight)) crops.add(tight);
                    }
                }
            }
            firstInk = lastInk = -1;
            upper = lower = sumUpper = sumLower = 0;
            topInk = height;
            bottomInk = -1;
        }
    }

    private static int localBoundaryPhase(
            byte[] labels, byte[] gray, int width, int height,
            int left, int right, int first, float gap, float search) {
        int reach = Math.round(gap * .8f);
        int limit = Math.round(gap * search);
        if (left < reach || right + reach >= width || first - limit - 1 < 0
                || Math.round(first + limit + 4 * gap) + 1 >= height) return first;
        if (limit <= 0) return first;
        int start = first - limit;
        int[] support = new int[Math.round(first + limit + 4 * gap) - start + 1];
        int best = first, most = 0;
        for (int phase = start; phase <= first + limit; phase++) {
            int total = 0;
            boolean complete = true;
            for (int k = 0; k < 5; k++) {
                int center = Math.round(phase + k * gap);
                int index = center - start;
                int count = support[index] - 1;
                if (count < 0) {
                    count = 0;
                    for (int x = left - reach; x <= right + reach; x++) {
                        if (x >= left - 1 && x <= right + 1) {
                            x = right + 1;
                            continue;
                        }
                        for (int y = center - 1; y <= center + 1; y++) {
                            int pixel = y * width + x;
                            if (labels[pixel] == OmrMeasurePostProcessor.STAFF
                                    && (gray[pixel] & 255) < 195) {
                                count++;
                                break;
                            }
                        }
                    }
                    support[index] = count + 1;
                }
                if (count < reach) {
                    complete = false;
                    break;
                }
                total += count;
            }
            if (complete && (total > most
                    || total == most && Math.abs(phase - first) < Math.abs(best - first))) {
                best = phase;
                most = total;
            }
        }
        return best;
    }

    private static MeterChangeDetector.Crop fromBody(
            byte[] labels, byte[] gray, int w, int h, Body body, Hint hint) {
        float gap = hint.gap();
        if (!Float.isFinite(gap + hint.slope()) || gap < 6 || gap > Math.min(w, h) / 8f)
            return null;
        int span = body.right - body.left + 1, height = body.bottom - body.top + 1;
        // The SAME existing projection size bounds, now applied to a complete component.
        if (span < gap * .5f || span > gap * 3.2f || height < gap * 3.1f) return null;
        float center = (body.left + body.right) * .5f;
        int expected = hint.firstLine() + Math.round(hint.slope() * (center - w * .5f));
        if (Math.abs((body.top + body.bottom) * .5f - (expected + 2 * gap)) > gap * .75f)
            return null;
        var a =
                PrintedDirectionStaff.printedRules(
                        gray, w, h, body.left - gap, expected + 4 * gap, gap);
        var b =
                PrintedDirectionStaff.printedRules(
                        gray, w, h, body.right + gap, expected + 4 * gap, gap);
        // A broad witness remains mandatory; a missing broad side is NOT accepted alone.
        if (a == null && b == null) return null;
        if (a != null
                && b != null
                && (Math.abs((a[0] - 4 * a[1]) - (b[0] - 4 * b[1])) > gap * .15f
                        || Math.abs(a[1] - b[1]) > gap * .06f)) return null;
        float rawFirst =
                a == null
                        ? b[0] - 4 * b[1]
                        : b == null
                                ? a[0] - 4 * a[1]
                                : ((a[0] - 4 * a[1]) + (b[0] - 4 * b[1])) * .5f;
        int first = Math.round(rawFirst);
        float localGap = a == null ? b[1] : b == null ? a[1] : (a[1] + b[1]) * .5f;
        if (Math.abs(first - expected) > gap * .75f || Math.abs(localGap - gap) > gap * .12f)
            return null;
        if ((a == null || b == null) && !completeNearFlanks(gray, w, h, body, rawFirst, localGap))
            return null;
        int pad = Math.max(2, Math.round(localGap * .18f));
        int left = body.left - pad, right = body.right + pad + 1;
        int top = first - pad, bottom = Math.round(first + 4 * localGap) + pad + 1;
        if (left < 0
                || right > w
                || top < 0
                || bottom > h
                || body.top < top
                || body.bottom >= bottom) return null;
        var crop = new MeterChangeDetector.Crop(left, top, right, bottom, first, localGap);
        if (!stackedRawBody(labels, gray, w, body, crop)) return null;
        if (MeterHeaderInkGuard.owns(crop, labels, gray, w, h)) return null;
        return crop;
    }

    /** Two disjoint local strips corroborate the surviving broad physical-staff witness. */
    private static boolean completeNearFlanks(
            byte[] gray, int w, int h, Body body, float first, float gap) {
        int near = Math.max(1, (int) Math.ceil(gap * .25f));
        int reach = (int) Math.floor(gap);
        if (reach - near + 1 < 8)
            return false; // Existing strict-rule witness minimum sample count.
        return completeStrip(gray, w, h, body.left - reach, body.left - near, first, gap)
                && completeStrip(gray, w, h, body.right + near, body.right + reach, first, gap);
    }

    /** Keep every maximal raw run/column; never choose an alternative convenient phase. */
    private static boolean completeStrip(
            byte[] gray, int w, int h, int left, int right, float first, float gap) {
        int band = Math.max(1, Math.round(gap * .2f));
        int flank = Math.max(2, Math.round(gap * .3f));
        if (left < 0 || right >= w || left > right) return false;
        int[] previousTop = new int[5], previousBottom = new int[5];
        for (int x = left; x <= right; x++) {
            int lastBottom = -1;
            for (int k = 0; k < 5; k++) {
                int center = Math.round(first + k * gap), lo = center - band, hi = center + band;
                if (lo < 1 || hi >= h - 1) return false;
                int start = -1, end = -1;
                for (int y = lo; y <= hi; y++) {
                    if ((gray[y * w + x] & 255) >= 170) continue;
                    int a = y, b = y;
                    while (a > 0 && (gray[(a - 1) * w + x] & 255) < 170) a--;
                    while (b + 1 < h && (gray[(b + 1) * w + x] & 255) < 170) b++;
                    // A merged vertical object, another run or a clipped path is UNKNOWN.
                    if (a < lo || b > hi || start >= 0) return false;
                    start = a;
                    end = b;
                    y = b;
                }
                if (start < 0 || start <= lastBottom) return false;
                int midpoint = Math.round((start + end) * .5f), tone = 255;
                for (int y = start; y <= end; y++) tone = Math.min(tone, gray[y * w + x] & 255);
                if (midpoint - flank < 0
                        || midpoint + flank >= h
                        || (gray[(midpoint - flank) * w + x] & 255) <= tone + 20
                        || (gray[(midpoint + flank) * w + x] & 255) <= tone + 20) return false;
                if (x > left && (start > previousBottom[k] + 1 || end < previousTop[k] - 1))
                    return false;
                previousTop[k] = start;
                previousBottom[k] = end;
                lastBottom = end;
            }
        }
        return true;
    }

    /** Preserve existing two-half raw support, full-sized head, key and rhythmic-stem exclusions. */
    private static boolean stackedRawBody(
            byte[] labels, byte[] gray, int w, Body body, MeterChangeDetector.Crop crop) {
        float gap = crop.gap();
        int first = crop.firstLine();
        int radius = Math.max(1, Math.round(gap * .12f));
        int upper = 0,
                lower = 0,
                head = 0,
                key = 0,
                symbols = 0,
                us = 0,
                ls = 0,
                minY = Integer.MAX_VALUE,
                maxY = -1;
        long upperX = 0, lowerX = 0;
        int[] stems = new int[body.right - body.left + 1];
        for (int y = crop.top(); y < crop.bottom(); y++)
            for (int x = body.left; x <= body.right; x++) {
                byte label = labels[y * w + x];
                if (label == OmrMeasurePostProcessor.NOTEHEAD) head++;
                if (label == OmrMeasurePostProcessor.CLEF_OR_KEY) key++;
                if (label == OmrMeasurePostProcessor.STEM_OR_REST) stems[x - body.left]++;
                if (label == OmrMeasurePostProcessor.SYMBOL) {
                    symbols++;
                    if (y < first + gap * 1.8f) us++;
                    if (y > first + gap * 2.2f) ls++;
                }
                boolean rule = false;
                for (int k = 0; k < 5; k++)
                    if (Math.abs(y - (first + k * gap)) <= radius) rule = true;
                if (rule || (gray[y * w + x] & 255) >= 155) continue;
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
                if (y < first + gap * 1.8f) {
                    upper++;
                    upperX += x - body.left;
                }
                if (y > first + gap * 2.2f) {
                    lower++;
                    lowerX += x - body.left;
                }
            }
        if (head > gap * gap * .20f
                || upper < gap * 2
                || lower < gap * 2
                || maxY - minY + 1 < gap * 3.1f) return false;
        if (key > gap * gap * .5f
                && key > symbols * 2
                && Math.abs(upperX / (float) upper - lowerX / (float) lower) > gap * .5f)
            return false;
        if (symbols >= gap * 2 && Math.min(us, ls) < gap)
            for (int count : stems) if (count > (4 * gap + 1) * .75f) return false;
        return true;
    }
}
