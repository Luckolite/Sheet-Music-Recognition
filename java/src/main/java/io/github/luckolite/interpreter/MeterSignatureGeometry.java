// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.MeterChangeDetector.Crop;
import java.util.ArrayList;
import java.util.List;

/** Staff-local crop geometry and printed evidence for meter signatures. */
final class MeterSignatureGeometry {
    private MeterSignatureGeometry() {}

    record SignatureStaff(RawStaffLineDetector.StaffLines lines, float slope) {}

    record MeterWindow(SignatureStaff geometry, int left, int right) {}


    static List<MeterWindow> localWindows(
            byte[] gray, int width, int height, List<SignatureStaff> staffs) {
        var out = new ArrayList<MeterWindow>();
        for (var g : staffs) out.add(new MeterWindow(g, 0, width));
        for (var g : staffs)
            for (var w :
                    LocalMeterStaffWindows.detect(
                            gray, width, height, g.lines().rows(), g.lines().gap(), g.slope())) {
                int[] rows = g.lines().rows().clone();
                for (int i = 0; i < 5; i++) rows[i] += w.shift();
                out.add(
                        new MeterWindow(
                                new SignatureStaff(
                                        new RawStaffLineDetector.StaffLines(rows, g.lines().gap()),
                                        g.slope()),
                                w.left(),
                                w.right()));
            }
        return out;
    }

    static boolean completeBarlineBefore(
            byte[] gray, int width, int height, int left, int top, int bottom, float gap) {
        int first = Math.max(0, top), last = Math.min(height - 1, bottom);
        int total = Math.max(0, last - first + 1);
        if (total < gap * 3.8f) return false;
        int allowedLight = total - (int) Math.ceil(total * .94f);
        for (int x = Math.max(0, Math.round(left - gap * 3f)); x < left - gap * .5f; x++) {
            int light = 0;
            for (int y = first, pixel = first * width + x; y <= last; y++, pixel += width) {
                if ((gray[pixel] & 255) >= 155 && ++light > allowedLight) break;
            }
            if (light <= allowedLight) return true;
        }
        return false;
    }

    /** Recover stacked meter digits when a clef or nearby stem joins their ink projection.
     * The note-position and OCR checks still decide whether a crop is a signature. */
    static boolean pairedStackedSymbols(byte[] labels, int width, int height, Crop crop) {
        int gap = Math.round(crop.gap()),
                shift = gap * 2,
                upper = 0,
                lower = 0,
                shared = 0,
                combined = 0;
        int margin = Math.max(1, Math.round(crop.gap() * .12f));
        for (int y = crop.firstLine() + 3; y < crop.firstLine() + shift - 3; y++) {
            if (y < 0 || y + shift >= height) continue;
            if (Math.abs(y - crop.firstLine() - gap) <= margin) continue;
            for (int x = crop.left(); x < crop.right(); x++) {
                boolean a = labels[y * width + x] == OmrMeasurePostProcessor.SYMBOL;
                boolean b = labels[(y + shift) * width + x] == OmrMeasurePostProcessor.SYMBOL;
                if (a) upper++;
                if (b) lower++;
                if (a && b) shared++;
                if (a || b) combined++;
            }
        }
        return Math.min(upper, lower) >= crop.gap() * crop.gap() * .8f
                && combined > 0
                && shared >= combined * .38f;
    }

    static List<Crop> stackedSymbolMeterCrops(
            byte[] labels,
            int width,
            int height,
            int left,
            int right,
            int top,
            int bottom,
            float gap,
            float slope,
            boolean tolerateGlyphHead) {
        return stackedSymbolMeterCrops(
                labels,
                width,
                height,
                left,
                right,
                top,
                bottom,
                gap,
                slope,
                tolerateGlyphHead,
                false,
                null);
    }

    static List<Crop> stackedSymbolMeterCrops(
            byte[] labels,
            int width,
            int height,
            int left,
            int right,
            int top,
            int bottom,
            float gap,
            float slope,
            boolean tolerateGlyphHead,
            boolean internal,
            byte[] gray) {
        var result = new ArrayList<Crop>();
        int start = -1, last = -1, blanks = 0;
        int minSymbol = Math.max(3, Math.round(gap * .25f));
        int maximumBlanks = internal ? Math.max(2, Math.round(gap * .3f)) : 2;
        float upperLimit = top + gap * 1.8f, lowerLimit = top + gap * 2.2f;
        for (int x = left; x <= right + maximumBlanks + 1; x++) {
            boolean paired = false;
            if (x <= right) {
                int shift = Math.round(slope * (x - width * .5f));
                int first = Math.max(top, -shift), end = Math.min(bottom, height - 1 - shift);
                int upper = 0, lower = 0;
                for (int y = first, at = (first + shift) * width + x;
                        y <= end && y < upperLimit && upper < minSymbol; y++, at += width) {
                    if (labels[at] == OmrMeasurePostProcessor.SYMBOL) upper++;
                }
                if (upper >= minSymbol) {
                    for (int y = end, at = (end + shift) * width + x;
                            y >= first && y > lowerLimit && lower < minSymbol; y--, at -= width) {
                        if (labels[at] == OmrMeasurePostProcessor.SYMBOL) lower++;
                    }
                    paired = lower >= minSymbol;
                }
            }
            if (paired) {
                if (start < 0) start = x;
                last = x;
                blanks = 0;
            } else if (start >= 0 && ++blanks > maximumBlanks) {
                int glyphWidth = last - start + 1;
                if (glyphWidth >= gap * .55f && glyphWidth <= gap * 2.6f) {
                    int head = 0, middleHead = 0, header = 0, upperHead = 0;
                    for (int xx = start; xx <= last; xx++) {
                        int shift = Math.round(slope * (xx - width * .5f));
                        for (int y = Math.max(top, -shift); y <= Math.min(bottom, height - 1 - shift); y++) {
                            if (labels[(y + shift) * width + xx] != OmrMeasurePostProcessor.NOTEHEAD)
                                continue;
                            head++;
                            if (y < upperLimit) upperHead++;
                            if (Math.abs(y - top - gap * 2) < gap * .4f) middleHead++;
                        }
                    }
                    if (!internal) {
                        for (int xx = Math.max(0, start - Math.round(gap * 6));
                                xx < start - Math.round(gap * .5f);
                                xx++) {
                            int shift = Math.round(slope * (xx - width * .5f));
                            for (int y = Math.max(top, -shift);
                                    y <= Math.min(bottom, height - 1 - shift); y++) {
                                if (labels[(y + shift) * width + xx] == OmrMeasurePostProcessor.CLEF_OR_KEY)
                                    header++;
                            }
                        }
                    }
                    boolean smallGlyphFragment =
                            tolerateGlyphHead
                                    && head < gap * gap * .2f
                                    && middleHead < gap * gap * .05f;
                    boolean barline =
                            internal
                                    && completeBarlineBefore(
                                            gray, width, height, start, top, bottom, gap);
                    if ((head < gap * gap * .12f
                                    || smallGlyphFragment
                                    || barline && upperHead < head * .1f)
                            && (internal ? barline : header >= gap * gap * .35f)) {
                        int cropLeft = start, cropRight = last;
                        if (internal && barline) {
                            for (int xx = Math.max(left, Math.round(start - gap * .8f));
                                    xx <= Math.min(right, Math.round(last + gap * .8f));
                                    xx++) {
                                int count = 0;
                                for (int y = top; y <= bottom; y++) {
                                    int yy = y + Math.round(slope * (xx - width * .5f));
                                    if (yy >= 0
                                            && yy < height
                                            && labels[yy * width + xx]
                                                    == OmrMeasurePostProcessor.SYMBOL) count++;
                                }
                                if (count >= gap * .5f) {
                                    cropLeft = Math.min(cropLeft, xx);
                                    cropRight = Math.max(cropRight, xx);
                                }
                            }
                            if (cropRight - cropLeft + 1 > gap * 3.2f) {
                                start = -1;
                                last = -1;
                                blanks = 0;
                                continue;
                            }
                        }
                        int center = (cropLeft + cropRight) / 2,
                                pad = Math.max(2, Math.round(gap * .2f));
                        int localTop = top + Math.round(slope * (center - width * .5f));
                        result.add(
                                new Crop(
                                        Math.max(0, cropLeft - pad),
                                        Math.max(0, localTop - pad),
                                        Math.min(width, cropRight + pad + 1),
                                        Math.min(height, localTop + bottom - top + pad + 1),
                                        localTop,
                                        gap));
                    }
                }
                start = -1;
                last = -1;
                blanks = 0;
            }
        }
        return result;
    }

    /** Faded rules can retain semantic staff evidence while falling below the raw ink cutoff. */
    static List<SignatureStaff> signatureStaffs(
            byte[] labels, byte[] gray, int width, int height,
            List<RawStaffLineDetector.StaffLines> rawStaffs) {
        var staffs = new ArrayList<SignatureStaff>();
        for (var raw : rawStaffs)
            staffs.add(new SignatureStaff(raw, 0));
        float slope = OmrMeasurePostProcessor.estimateStaffSlope(labels, width, height);
        int[] strength = new int[height];
        float halfWidth = width * .5f;
        float[] offsets = new float[width];
        int[] shifts = slope == 0 ? null : new int[width];
        if (shifts != null) {
            for (int x = 0; x < width; x++) {
                offsets[x] = slope * (x - halfWidth);
                shifts[x] = Math.round(offsets[x]);
            }
        }
        for (int y = 0, pageRow = 0; y < height; y++, pageRow += width) {
            for (int x = 0; x < width; x++) {
                if (labels[pageRow + x] != OmrMeasurePostProcessor.STAFF) continue;
                int row = Math.round(y - offsets[x]);
                if (row >= 0 && row < height) strength[row]++;
            }
        }
        for (var candidate :
                RawStaffLineDetector.detectFromStrength(
                        strength, Math.max(10, width / 80), height)) {
            int match = -1;
            float distance = Float.POSITIVE_INFINITY;
            for (int index = 0; index < staffs.size(); index++) {
                var existing = staffs.get(index).lines();
                float delta = Math.abs(existing.center() - candidate.center());
                if (delta < Math.max(existing.gap(), candidate.gap()) * 2 && delta < distance) {
                    match = index;
                    distance = delta;
                }
            }
            if (match >= 0 && Math.abs(slope) * width < candidate.gap()) continue;
            int support = printedStaffSupport(gray, width, height, candidate, shifts);
            if (support == 0) continue;
            if (match < 0) {
                staffs.add(new SignatureStaff(candidate, slope));
            } else {
                var existing = staffs.get(match);
                // A horizontal projection can select the wrong rail phase on a slanted scan.
                // Use one frame for that staff, and require substantially stronger printed rails.
                if (support > printedStaffSupport(gray, width, height, existing.lines(),
                        existing.slope() == 0 ? null : shifts) + width * .6f)
                    staffs.set(match, new SignatureStaff(candidate, slope));
            }
        }
        staffs.sort(java.util.Comparator.comparingInt(item -> item.lines().top()));
        return List.copyOf(staffs);
    }

    /** Require long thin printed rules; model labels alone cannot turn text or artwork into a staff. */
    private static int printedStaffSupport(
            byte[] gray,
            int width,
            int height,
            RawStaffLineDetector.StaffLines staff,
            int[] shifts) {
        int radius = Math.max(1, Math.round(staff.gap() * .15f));
        int flank = Math.max(2, Math.round(staff.gap() * .35f)), supported = 0;
        int supportBottom = height - 1 - flank,
                minimumSupport = Math.max(24, Math.round(width * .2f));
        int total = 0;
        int flankStride = flank * width;
        int remaining = staff.rows().length;
        for (int row : staff.rows()) {
            int hits = 0;
            for (int x = 0; x < width; x++) {
                int center = shifts == null ? row : row + shifts[x];
                int first = Math.max(flank, center - radius);
                int last = Math.min(supportBottom, center + radius);
                if (first > last) continue;
                for (int at = first * width + x, end = last * width + x;
                        at <= end; at += width) {
                    int ink = gray[at] & 255;
                    if (ink <= 225
                            && (gray[at - flankStride] & 255) >= ink + 12
                            && (gray[at + flankStride] & 255) >= ink + 12) {
                        hits++;
                        break;
                    }
                }
            }
            if (hits >= minimumSupport) {
                supported++;
                total += hits;
            }
            if (supported + --remaining < 3) return 0;
        }
        return supported >= 3 ? total : 0;
    }

    /** An opening cue can precede the first playable bar after a printed repeat. */
    static boolean printedOpeningPrefix(
            Crop crop, byte[] labels, byte[] gray, int width, int height, MeasureRegion opening) {
        if (labels == null || gray == null || labels.length != gray.length
                || gray.length != (long) width * height) return false;
        int from = Math.max(0, Math.round(crop.left() - crop.gap() * 7));
        int top = Math.max(0, Math.round(crop.firstLine() - crop.gap()));
        int bottom = Math.min(height - 1, Math.round(crop.firstLine() + 5 * crop.gap()));
        int header = 0;
        for (int y = top; y <= bottom; y++)
            for (int x = from; x < crop.left(); x++)
                if (labels[y * width + x] == OmrMeasurePostProcessor.CLEF_OR_KEY
                        && (gray[y * width + x] & 255) < 180) header++;
        if (header < crop.gap() * crop.gap()) return false;
        var repeat = PrintedRepeatGlyphs.provedColumns(
                gray, width, height, crop.firstLine(), Math.round(crop.firstLine() + 4 * crop.gap()),
                crop.gap());
        int column = repeat.nextSetBit(crop.right());
        return column >= 0 && column < opening.left() * width;
    }

    /** A pair of chord heads and their shared stem can resemble an open C. */
    static boolean overlapsRecognizedNote(
            Crop crop,
            int width,
            int height,
            int measure,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes) {
        MeasureRegion region = measures.get(measure);
        for (var note : notes) {
            if (note.measureIndex() != measure) continue;
            float y = note.pageY() * height;
            if (y < crop.top() - crop.gap() * .2f || y > crop.bottom() + crop.gap() * .2f) continue;
            float x =
                    (region.left() + note.positionInMeasure() * (region.right() - region.left()))
                            * width;
            if (x >= crop.left() - crop.gap() * .2f && x <= crop.right() + crop.gap() * .2f)
                return true;
        }
        return false;
    }
}
