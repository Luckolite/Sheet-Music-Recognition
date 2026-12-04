// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Shared closed staff rules and straight pitch evidence. */
final class StaffPitchRasterEvidence {
    private StaffPitchRasterEvidence() {}

    static boolean straightRules(
            byte[] gray, int width, int height, float bottom, float gap) {
        return straightRules(gray, width, height, bottom, gap, false);
    }

    static boolean straightRules(
            byte[] gray, int width, int height, float bottom, float gap, boolean throughout) {
        int radius = Math.max(2, Math.round(gap * .3f)),
                flank = Math.max(2, Math.round(gap * .32f));
        // Broad evidence from all five original rules outweighs a few narrow
        // strips where darker beams displace a faded outer rule. Do not require
        // complete semantic labels: curved scans can lose entire labelled rules.
        int first = Math.round(width * .1f), last = Math.round(width * .94f);
        int extent = last - first, samples = (extent + 1) / 2;
        if (samples < 24) return false;
        int regions = throughout ? 4 : 1;
        for (int line = 0; line < 5; line++) {
            int row = Math.round(bottom - line * gap);
            int top = Math.max(flank, row - radius), end = Math.min(height - 1 - flank, row + radius);
            if (top > end) return false;
            int center = Math.max(top, Math.min(row, end));
            int total = 0, start = 0;
            for (int region = 0; region < regions; region++) {
                // The original samples are spaced two pixels apart. Round each
                // quarter boundary up to the next sample on that same lattice.
                int stop = region + 1 == regions ? samples : (int) (((long) (region + 1) * extent + 7) / 8);
                int length = stop - start, count = 0;
                if (throughout && length < 6) return false;
                for (int index = start; index < stop;) {
                    int n = Math.min(32, stop - index), x = first + index * 2;
                    int columns = 2 * n - 1;
                    long sampled = 0x5555555555555555L >>> (64 - 2 * n);
                    // Sample the predicted rule first so a clear straight line needs one row.
                    long supported = sampled & PackedGrayInk.contrastMask(
                            gray, center * width + x, columns, flank * width, 205);
                    for (int y = top; y <= end && supported != sampled; y++)
                        if (y != center)
                            supported |= sampled & PackedGrayInk.contrastMask(
                                    gray, y * width + x, columns, flank * width, 205);
                    count += Long.bitCount(supported);
                    index += n;
                    if (!throughout && count >= samples * .8f) break;
                    if (count + (stop - index) < length * .8f) return false;
                }
                if (throughout && count < length * .8f) return false;
                total += count;
                start = stop;
            }
            if (total < samples * .8f) return false;
        }
        return true;
    }

    /** Recalibrate a straight semantic seed only when widely separated complete
     * printed groups agree on the same staff. Faded rules need contrast evidence,
     * not a darker global ink threshold. */
    static float[] straightPitch(
            byte[] labels, byte[] gray, int width, int height, float bottom, float gap) {
        if (labels == null || gray == null || gap < 3) return null;
        float[] broad = broadStraightPitch(gray, width, height, bottom, gap);
        if (broad != null) return broad;
        if (!straightRules(gray, width, height, bottom, gap)) return null;
        List<float[]> samples = new ArrayList<>();
        for (int i = 0; i < 13; i++) {
            float x = width * (.15f + i * .06f);
            float[] rules =
                    StaffPitchTrack.localRulesWithSlope(
                            labels,
                            gray,
                            width,
                            height,
                            x,
                            Math.round(x - gap * .6f),
                            Math.round(x + gap * .6f),
                            bottom,
                            gap,
                            0,
                            true);
            if (rules != null) samples.add(new float[] {x, rules[0], rules[1]});
        }
        if (samples.size() < 6
                || samples.get(samples.size() - 1)[0] - samples.get(0)[0] < width * .6f)
            return null;
        List<Float> bottoms = new ArrayList<>(), gaps = new ArrayList<>();
        for (float[] sample : samples) {
            bottoms.add(sample[1]);
            gaps.add(sample[2]);
        }
        float base = median(bottoms), spacing = median(gaps);
        for (float[] sample : samples)
            if (Math.abs(sample[1] - base) > gap * .16f
                    || Math.abs(sample[2] - spacing) > gap * .035f) return null;
        // Do not change staff phase or perturb an already accurate seed.
        if (Math.abs(base - bottom) > gap * .4f
                || Math.max(Math.abs(base - bottom), Math.abs(spacing - gap) * 8) < gap * .5f)
            return null;
        return new float[] {base, spacing};
    }

    /** Dense beams may block the small probes while each printed rule remains
     * visible across most of the page. Keep the established phase and require
     * all five thin, straight rules before correcting accumulated ledger error. */
    static float[] broadStraightPitch(byte[] gray, int width, int height, float bottom, float gap) {
        return broadStraightPitch(gray, width, height, bottom, gap, true);
    }

    static float[] broadStraightPitch(
            byte[] gray, int width, int height, float bottom, float gap, boolean correctionOnly) {
        return broadStraightPitch(gray, width, height, bottom, gap, correctionOnly, null);
    }

    // A caller probing several hints can reuse the row counts for one unchanged crop.
    // Zero denotes an unscanned row. A known count is stored as count + 1.
    static float[] broadStraightPitch(
            byte[] gray, int width, int height, float bottom, float gap, boolean correctionOnly,
            int[] rowCounts) {
        return broadStraightPitch(gray, width, height, bottom, gap, correctionOnly, rowCounts, 169, 20);
    }

    static float[] broadStraightPitch(
            byte[] gray, int width, int height, float bottom, float gap, boolean correctionOnly,
            int[] rowCounts, int darkestAllowedCenter, int minimumContrast) {
        if (gray == null || gap < 8) return null;
        float[] rows = new float[5];
        int flank = Math.max(2, Math.round(gap * .3f));
        int flankStride = flank * width;
        int radius = Math.max(2, Math.round(gap * .35f));
        int[] support = null;
        for (int line = 0; line < 5; line++) {
            int center = Math.round(bottom - line * gap),
                    first = center - radius,
                    last = center + radius;
            if (first < flank || last >= height - flank) return null;
            if (support == null) support = new int[last - first + 1];
            int peak = 0, at = 0;
            for (int y = first; y <= last; y++) {
                int count = rowCounts == null ? -1 : rowCounts[y] - 1;
                if (count < 0) {
                    count = 0;
                    int rowStart = y * width;
                    for (int pixel = rowStart; pixel < rowStart + width; pixel++) {
                        int ink = gray[pixel] & 255;
                        if (ink <= darkestAllowedCenter
                                && (gray[pixel - flankStride] & 255) > ink + minimumContrast
                                && (gray[pixel + flankStride] & 255) > ink + minimumContrast) count++;
                    }
                    if (rowCounts != null) rowCounts[y] = count + 1;
                }
                support[y - first] = count;
                if (count > peak) {
                    peak = count;
                    at = y - first;
                }
            }
            if (peak < width * .55f) return null;
            int lo = at, hi = at;
            while (lo > 0 && support[lo - 1] >= peak * .85f) lo--;
            while (hi + 1 < support.length && support[hi + 1] >= peak * .85f) hi++;
            if (hi - lo > Math.max(2, gap * .25f)) return null;
            double weight = 0, total = 0;
            for (int i = lo; i <= hi; i++) {
                weight += support[i];
                total += (first + i) * (double) support[i];
            }
            rows[line] = (float) (total / weight);
        }
        float spacing = (rows[0] - rows[4]) / 4;
        if (correctionOnly && Math.abs(spacing - gap) < gap * .035f
                || Math.abs(spacing - gap) > gap * .08f
                || Math.abs(rows[0] - bottom) > gap * .3f) return null;
        for (int i = 1; i < 5; i++)
            if (Math.abs(rows[i] - (rows[0] - spacing * i)) > gap * .12f) return null;
        return new float[] {rows[0], spacing};
    }

    static boolean supportedOnBothSides(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            float x,
            int headLeft,
            int headRight,
            float base,
            float gap,
            float slope,
            int left,
            int right,
            int exclusion,
            int band,
            int flank,
            boolean occluded,
            int inkThreshold) {
        int covered = 0;
        int flankOffset = flank * width, lastFlankRow = height - 1 - flank;
        int thick = Math.max(2, Math.round(gap * .25f));
        boolean horizontal = slope == 0f && Float.isFinite(x);
        for (int side = 0; side < 2; side++) {
            int first = Math.max(0, side == 0 ? left : headRight + exclusion + 1);
            int last = Math.min(width - 1, side == 0 ? headLeft - exclusion - 1 : right);
            int samples = last - first + 1;
            if (samples < 8) return false;
            float requiredInk = samples * .5f, requiredLabels = samples * .35f;
            float requiredThick = samples * .6f;
            for (int line = 0; line < 5; line++) {
                int inkColumns = 0, labelColumns = 0;
                float lineCenter = base - line * gap;
                int fixedCenter = Math.round(lineCenter);
                int fixedRow = fixedCenter * width;
                boolean probeCenter = horizontal && band >= 0
                        && fixedCenter >= flank && fixedCenter <= lastFlankRow;
                for (int xx = first; xx <= last; xx++) {
                    int remaining = last - xx + 1;
                    if (labelColumns + remaining < requiredLabels
                            || ((!occluded || covered > 0)
                                    && inkColumns + remaining < requiredInk)) return false;
                    // Once a quorum is met, only the remaining kind of evidence matters.
                    boolean ink = inkColumns >= requiredInk, label = labelColumns >= requiredLabels;
                    int center = horizontal ? fixedCenter : Math.round(lineCenter + (xx - x) * slope);
                    int start = Math.max(flank, center - band);
                    int end = Math.min(lastFlankRow, center + band);
                    if (probeCenter) {
                        int pixel = fixedRow + xx;
                        if (!ink) ink = isContrastedStaffPixel(gray, pixel, flankOffset, inkThreshold);
                        if (!label) label = labels[pixel] == 4;
                    }
                    if (!ink || !label) {
                        for (int yy = start, pixel = start * width + xx;
                                yy <= end; yy++, pixel += width) {
                            if (!ink) ink = isContrastedStaffPixel(gray, pixel, flankOffset, inkThreshold);
                            if (!label && labels[pixel] == 4) label = true;
                            if (ink && label) break;
                        }
                    }
                    if (ink) inkColumns++;
                    if (label) labelColumns++;
                    if (labelColumns >= requiredLabels && inkColumns >= requiredInk) break;
                }
                if (labelColumns < requiredLabels) return false;
                if (inkColumns >= requiredInk) continue;
                // Thick ink is only a fallback for one occluded staff side.
                if (!occluded || ++covered > 1) return false;
                int thickColumns = 0, thickOffset = thick * width;
                for (int xx = first; xx <= last && thickColumns < requiredThick; xx++) {
                    int center = Math.round(lineCenter + (xx - x) * slope);
                    int start = Math.max(thick, center - band);
                    int end = Math.min(height - 1 - thick, center + band);
                    for (int yy = start, pixel = start * width + xx;
                            yy <= end; yy++, pixel += width) {
                        if ((gray[pixel] & 255) < 140
                                && ((gray[pixel - thickOffset] & 255) < 140
                                        || (gray[pixel + thickOffset] & 255) < 140)) {
                            thickColumns++;
                            break;
                        }
                    }
                }
                if (thickColumns < requiredThick) return false;
            }
        }
        return true;
    }

    static int stripLeft(int width, int stripWidth, int strip) {
        return Math.max(0, Math.min(width - stripWidth,
                Math.round(width * (.15f + strip * .06f) - stripWidth * .5f)));
    }

    static void copyStrip(byte[] gray, int width, int first, int last, int left,
                                  byte[] local, int stripWidth) {
        for (int y = first; y < last; y++)
            System.arraycopy(gray, y * width + left, local, (y - first) * stripWidth, stripWidth);
    }

    static long contrastedLanes(long center, long above, long below) {
        // The spare high byte prevents borrows between four independent samples.
        long samples = 0x00ff00ff00ff00ffL, high = 0x8000800080008000L;
        long ink = center & samples;
        long needed = ink + 0x000c000c000c000cL;
        return high & (0x80e180e180e180e1L - ink)
                & (((above & samples) | high) - needed)
                & (((below & samples) | high) - needed);
    }

    static boolean isContrastedStaffPixel(byte[] gray, int pixel, int flank, int threshold) {
        int value = gray[pixel] & 255;
        return value <= threshold && (gray[pixel - flank] & 255) >= value + 12
                && (gray[pixel + flank] & 255) >= value + 12;
    }

    static float median(List<Float> values) {
        float[] sorted = new float[values.size()];
        for (int i = 0; i < sorted.length; i++) sorted[i] = values.get(i);
        Arrays.sort(sorted);
        return sorted[sorted.length / 2];
    }

    static boolean printedRuleOnBothSides(
            byte[] gray,
            int width,
            int height,
            float x,
            int headLeft,
            int headRight,
            float row,
            float slope,
            int left,
            int right,
            int exclusion,
            int band,
            int flank,
            int inkThreshold) {
        int flankOffset;
        if (StaffRasterSourcePolicy.SHORT_CIRCUIT_RULE_PROOFS) flankOffset = flank * width;
        for (int side = 0; side < 2; side++) {
            if (StaffRasterSourcePolicy.SHORT_CIRCUIT_RULE_PROOFS) {
                int first = Math.max(0, side == 0 ? left : headRight + exclusion + 1);
                int last = Math.min(width - 1, side == 0 ? headLeft - exclusion - 1 : right);
                int samples = last - first + 1;
                if (samples < 8) return false;
                float required = samples * .6f;
                int supported = 0;
                for (int xx = first; xx <= last && supported < required; xx++) {
                    if (supported + last - xx + 1 < required) return false;
                    int center = Math.round(row + (xx - x) * slope);
                    int start = Math.max(flank, center - band);
                    int end = Math.min(height - 1 - flank, center + band);
                    for (int y = start, pixel = start * width + xx; y <= end; y++, pixel += width) {
                        int value = gray[pixel] & 255;
                        if (value <= inkThreshold
                                && (gray[pixel - flankOffset] & 255) >= value + 12
                                && (gray[pixel + flankOffset] & 255) >= value + 12) {
                            supported++;
                            break;
                        }
                    }
                }
                if (supported < required) return false;
            } else {
                int first = side == 0 ? left : headRight + exclusion + 1,
                        last = side == 0 ? headLeft - exclusion - 1 : right;
                int samples = 0, supported = 0;
                for (int xx = first; xx <= last; xx++) {
                    if (xx < 0 || xx >= width) continue;
                    samples++;
                    boolean ink = false;
                    int center = Math.round(row + (xx - x) * slope);
                    for (int y = Math.max(flank, center - band);
                            y <= Math.min(height - 1 - flank, center + band);
                            y++) {
                        int value = gray[y * width + xx] & 255;
                        if (value <= inkThreshold
                                && (gray[(y - flank) * width + xx] & 255) >= value + 12
                                && (gray[(y + flank) * width + xx] & 255) >= value + 12) {
                            ink = true;
                            break;
                        }
                    }
                    if (ink) supported++;
                }
                if (samples < 8 || supported < samples * .6f) return false;
            }
        }
        return true;
    }
}
