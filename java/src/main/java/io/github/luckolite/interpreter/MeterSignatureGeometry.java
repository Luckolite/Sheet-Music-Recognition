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
        float slope = StaffLabelProjection.estimateStaffSlope(labels, width, height);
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

    /** A sampled rule can round to either row of its stroke on a shaded opening header. */
    static boolean openingCutAtAdjacentRailPhase(
            byte[] labels, byte[] gray, int width, int height,
            List<MeasureRegion> measures, List<ScoreNoteEvent> notes, List<SignatureStaff> staffs) {
        var opening = measures.get(0);
        for (var geometry : staffs) {
            var staff = geometry.lines();
            float center = staff.center() / height;
            if (center < opening.top() || center > opening.bottom()) continue;
            for (var crop : shiftedOpeningCutCrops(labels, gray, width, height, geometry, opening.left()))
                if (MeterChangeDetector.followingMeasure(crop, width, height, measures) == 0
                        && MeterChangeDetector.precedesNotes(crop, labels, gray, width, height, 0, measures, notes))
                    return true;
        }
        return false;
    }

    private static List<Crop> shiftedOpeningCutCrops(
            byte[] labels, byte[] gray, int width, int height, SignatureStaff geometry, float openingLeft) {
        var staff = geometry.lines();
        float gap = staff.gap(), slope = geometry.slope();
        int left = Math.max(0, Math.round(openingLeft * width - 18 * gap));
        int right = Math.min(width, Math.round(openingLeft * width + 2 * gap));
        int shiftAtCenter = Math.round(slope * ((left + right - width) * .5f));
        int staffTop = staff.top() + shiftAtCenter;
        int pad = Math.round(gap * 1.5f + Math.abs(slope) * (right - left) * .5f);
        int top = Math.max(0, staffTop - pad);
        int bottom = Math.min(height, staff.bottom() + shiftAtCenter + pad + 1);
        int cropWidth = right - left, cropHeight = bottom - top;
        if (cropWidth <= 0 || cropHeight <= 0 || (long) cropWidth * cropHeight > 65_536)
            return List.of();
        byte[] cropLabels = new byte[cropWidth * cropHeight], cropGray = new byte[cropLabels.length];
        int[] histogram = new int[256];
        for (int y = 0; y < cropHeight; y++) {
            int from = (top + y) * width + left, to = y * cropWidth;
            System.arraycopy(labels, from, cropLabels, to, cropWidth);
            System.arraycopy(gray, from, cropGray, to, cropWidth);
            for (int x = to; x < to + cropWidth; x++) histogram[cropGray[x] & 255]++;
        }
        int level = 0, count = 0;
        while (level < 255 && (count += histogram[level]) < cropGray.length * .85f) level++;
        // Lift only the bounded header's paper. Preserve the original page for note ownership.
        if (level >= 180 && level <= 243) {
            int lift = 255 - level;
            for (int i = 0; i < cropGray.length; i++)
                cropGray[i] = (byte) Math.min(255, (cropGray[i] & 255) + lift);
        }
        var result = new ArrayList<Crop>();
        for (int shift : new int[] {0, -1, 1})
            for (var reading : CommonTimeMeter.candidates(cropLabels, cropGray, cropWidth, cropHeight,
                    staffTop - top + shift, gap - shift * .25f, slope))
                if (reading.numerator() == 2 && reading.denominator() == 2) {
                    var crop = reading.crop();
                    result.add(new Crop(left + crop.left(), top + crop.top(), left + crop.right(),
                            top + crop.bottom(), top + crop.firstLine(), crop.gap()));
                }
        return result;
    }

    /** A new clef and meter can restart the staff after an inline double bar and blank strip. */
    static List<Crop> restartedStaffCrops(
            byte[] labels, byte[] gray, int width, int height,
            List<MeasureRegion> measures, List<ScoreNoteEvent> notes) {
        var first = new float[measures.size()];
        java.util.Arrays.fill(first, Float.POSITIVE_INFINITY);
        for (var note : notes) {
            int i = note.measureIndex();
            if (i < 0 || i >= measures.size() || note.kind() != ScoreNoteEvent.Kind.PITCHED) continue;
            var bar = measures.get(i);
            float x = (bar.left() + note.positionInMeasure() * (bar.right() - bar.left())) * width;
            first[i] = Math.min(first[i], x);
        }
        var found = new ArrayList<Crop>();
        for (int i = 1; i < measures.size(); i++) {
            var bar = measures.get(i);
            var prior = measures.get(i - 1);
            float left = bar.left() * width;
            float priorEdge = prior.right() * width;
            float gap = (bar.bottom() - bar.top()) * height / 8.2f;
            if (gap < 10 || gap > 26 || Math.abs(bar.top() - prior.top()) * height > .35f * gap
                    || first[i] - left < 14 * gap || first[i] - left > 25 * gap
                    || left - priorEdge < .65f * gap || left - priorEdge > 1.6f * gap) continue;
            float hint = bar.bottom() * height - 2.1f * gap;
            var reopened = PrintedDirectionStaff.printedRules(
                    gray, width, height, first[i] - 3.4f * gap, hint, gap);
            var closed = PrintedDirectionStaff.printedRules(
                    gray, width, height, priorEdge - 2.55f * gap, hint, gap);
            if (reopened == null || closed == null || Math.abs(reopened[0] - closed[0]) > .4f * gap)
                continue;
            var oldStaff = new PlayingTechniqueDetector.Staff(
                    closed[0] - 4 * closed[1], closed[0], closed[1], 0, 1);
            int edge = PrintedCadenceDurations.boundaryColumn(
                    gray, width, oldStaff, priorEdge + .35f * gap, false, true);
            if (edge < 0 || !missingStaffBand(gray, width, height, edge, oldStaff)) continue;
            int start = Math.max(0, Math.round(first[i] - 4.6f * gap));
            int end = Math.min(width - 1, Math.round(first[i] - 1.6f * gap));
            int top = Math.round(reopened[0] - 4 * reopened[1]);
            int bottom = Math.round(reopened[0]);
            for (var glyph : stackedSymbolMeterCrops(
                    labels, width, height, start, end, top, bottom, reopened[1], 0, true)) {
                // Restore the clipped left shoulder of the upper numeral from the same glyph strip.
                var crop = new Crop(Math.max(start, glyph.left() - Math.round(.55f * gap)),
                        glyph.top(), glyph.right(), glyph.bottom(), glyph.firstLine(), glyph.gap());
                var meter = MeterFontMatcher.readCrop(gray, width, height, crop);
                if (meter.text().equals("2/4") && meter.topScore() >= .85f && meter.bottomScore() >= .85f)
                    found.add(crop);
            }
        }
        return found;
    }

    private static boolean missingStaffBand(
            byte[] gray, int width, int height, int doubleRule, PlayingTechniqueDetector.Staff staff) {
        int first = doubleRule + Math.round(staff.gap() * 1.2f);
        int last = Math.min(width - 1, doubleRule + Math.round(staff.gap() * 3.8f));
        if (first >= last || staff.top() < 1 || staff.bottom() >= height - 1) return false;
        int top = Math.round(staff.top()), bottom = Math.round(staff.bottom());
        int clear = 0;
        for (int x = first; x <= last; x++) {
            // Exercise numbers can occupy the central spaces. Neither outer staff rule
            // continues across the gap before the new clef.
            boolean outer = false;
            for (int dy = -1; dy <= 1; dy++) {
                if ((gray[(top + dy) * width + x] & 255) < 155
                        || (gray[(bottom + dy) * width + x] & 255) < 155) {
                    outer = true;
                    break;
                }
            }
            if (!outer) clear++;
        }
        return clear >= (last - first + 1) * .90f;
    }

    /** Confirm the candidate crop overlaps an independently labeled notehead. */
    static boolean noteheadInk(
            byte[] labels,
            byte[] gray,
            int width,
            MeterChangeDetector.Crop crop,
            float x,
            float y) {
        int radiusX = Math.round(crop.gap() * .5f), radiusY = Math.round(crop.gap() * .4f);
        int ink = 0;
        for (int yy = Math.max(crop.top(), Math.round(y) - radiusY);
                yy < Math.min(crop.bottom(), Math.round(y) + radiusY + 1); yy++) {
            for (int xx = Math.max(crop.left(), Math.round(x) - radiusX);
                    xx < Math.min(crop.right(), Math.round(x) + radiusX + 1); xx++) {
                int at = yy * width + xx;
                if (labels[at] == OmrMeasurePostProcessor.NOTEHEAD && (gray[at] & 255) < 160) ink++;
            }
        }
        return ink >= Math.max(3, Math.round(crop.gap() * .35f));
    }

    private record Stroke(int left,int right) {}

    static List<MeterChangeDetector.Crop> supplement(
            List<MeterChangeDetector.Crop> existing, byte[] labels, byte[] gray, int width, int height,
            List<MeasureRegion> measures, List<ScoreNoteEvent> notes,
            List<RawStaffLineDetector.StaffLines> rawStaffs, TrimMode mode) {
        if (gray == null || labels == null || gray.length != (long) width * height
                || labels.length != gray.length || measures.size() < 2 || notes.isEmpty())
            return existing;
        var result = new ArrayList<>(existing);
        if (result.size() >= 48) return List.copyOf(result);
        var first = new ScoreNoteEvent[measures.size()];
        for (var note : notes) {
            int bar = note.measureIndex();
            if (bar <= 0 || bar >= first.length || note.kind() != ScoreNoteEvent.Kind.PITCHED) continue;
            if (first[bar] == null || note.positionInMeasure() < first[bar].positionInMeasure())
                first[bar] = note;
        }
        var staffs = rawStaffs;
        for (int i = 1; i < measures.size() && result.size() < 48; i++) {
            var note = first[i];
            if (note == null || note.staffStep() < -2 || note.staffStep() > 10) continue;
            var prior = measures.get(i - 1);
            var bar = measures.get(i);
            float left = bar.left() * width, right = prior.right() * width;
            float barHeight = (bar.bottom() - bar.top()) * height;
            if (left < right || left - right > barHeight * .24f
                    || Math.abs(bar.top() - prior.top()) * height > barHeight * .12f) continue;
            float attack = left + note.positionInMeasure() * (bar.right() * width - left);
            if (attack - left < barHeight * .30f || attack - left > barHeight * .80f) continue;
            if (staffs == null) staffs = RawStaffLineDetector.detect(gray, width, height);
            float boundary = (left + right) * .5f;
            for (var track : staffs) {
                float gap = track.gap();
                float bottomHint = note.pageY() * height + note.staffStep() * gap * .5f;
                if (Math.abs(bottomHint - track.bottom()) > gap * 1.7f
                        || attack - left < gap * 3.1f) continue;
                var rails = DottedDyadMeasureSeparator.localRails(gray, width, height,
                        Math.round(boundary - gap * .85f), bottomHint, gap);
                if (rails == null) continue;
                gap = rails[1];
                int top = Math.round(rails[0] - gap * 4);
                int cropRight = Math.round(Math.min(left + gap * 2.45f, attack - gap));
                var seed = new MeterChangeDetector.Crop(
                        Math.max(0, Math.round(boundary - gap * .44f)),
                        Math.max(0, Math.round(top - gap * .4f)), cropRight,
                        Math.min(height, Math.round(rails[0] + gap * .4f)), top, gap);
                var crop = trim(seed, gray, width, height, left, mode);
                if (crop == seed
                        || overlapsRetained(crop, result)
                        || !hasStackedSymbols(crop, labels, width)
                        || MeterChangeDetector.followingMeasure(crop, width, height, measures) != i
                        || !MeterChangeDetector.precedesNotes(
                                crop, labels, gray, width, height, i, measures, notes))
                    continue;
                result.add(crop);
                break;
            }
        }
        return List.copyOf(result);
    }

    private static boolean overlapsRetained(
            MeterChangeDetector.Crop crop, List<MeterChangeDetector.Crop> retained) {
        for (var other : retained)
            if (Math.abs(other.firstLine() - crop.firstLine()) < crop.gap()
                    && other.left() < crop.right() && other.right() > crop.left()) return true;
        return false;
    }

    private static boolean hasStackedSymbols(MeterChangeDetector.Crop crop, byte[] labels, int width) {
        int min = Math.max(5, Math.round(crop.gap() * crop.gap() * .24f));
        int middle = Math.round(crop.firstLine() + crop.gap() * 2);
        return hasSymbols(crop, labels, width, crop.top(), Math.min(middle, crop.bottom()), min)
                && hasSymbols(crop, labels, width, Math.max(middle, crop.top()), crop.bottom(), min);
    }

    private static boolean hasSymbols(
            MeterChangeDetector.Crop crop, byte[] labels, int width, int top, int bottom, int min) {
        for (int y = top; y < bottom; y++) {
            int row = y * width;
            for (int x = crop.left(); x < crop.right(); x++)
                if (labels[row + x] == OmrMeasurePostProcessor.SYMBOL && --min == 0) return true;
        }
        return false;
    }

    enum TrimMode {
        STRICT_PAIR, CONNECTED_PAIR, CONNECTED_RULE
    }

    static MeterChangeDetector.Crop trim(MeterChangeDetector.Crop crop, byte[] gray,
            int width, int height, float ownerLeft, TrimMode mode) {
        if (gray==null || gray.length!=(long)width*height || !Float.isFinite(ownerLeft)
                || crop==null || crop.gap()<8 || crop.gap()>32
                || crop.left()<0 || crop.right()>width || crop.top()<0 || crop.bottom()>height)
            return crop;
        if (ownerLeft<crop.left() || ownerLeft>crop.right()) return crop;
        var trimmed = trimRules(crop, gray, width, height, ownerLeft, mode);
        if (trimmed != crop) return trimmed;

        // A wide crop can begin in verified paper before both bars. Discard only
        // that paper, and require the same complete pair past the shorter prefix.
        int left = crop.left() + Math.round(crop.gap() * .42f);
        if (left >= ownerLeft || left >= crop.right()) return crop;
        for (int x = crop.left(); x < left; x++)
            if (!paperBetweenRules(gray, width, height, x, crop.firstLine(), crop.gap())) return crop;
        var narrowed = new MeterChangeDetector.Crop(
                left, crop.top(), crop.right(), crop.bottom(), crop.firstLine(), crop.gap());
        var recovered = trimRules(narrowed, gray, width, height, ownerLeft,
                mode == TrimMode.STRICT_PAIR ? mode : TrimMode.CONNECTED_PAIR);
        return recovered == narrowed ? crop : recovered;
    }

    private static MeterChangeDetector.Crop trimRules(
            MeterChangeDetector.Crop crop, byte[] gray, int width, int height,
            float ownerLeft, TrimMode mode) {
        float gap=crop.gap();
        int end=Math.min(crop.right()-Math.round(1.3f*gap),
                Math.min(crop.left()+Math.round(gap*1.28f),Math.round(ownerLeft+gap*.3f)));
        if (end<=crop.left()) return crop;
        int maxSingleWidth = Math.max(2, Math.round(gap * .34f));
        int maxPairedWidth = Math.max(2, Math.round(gap * .43f));
        Stroke first=null,second=null;
        for (int x=crop.left();x<end;) {
            if (!spansStaff(gray,width,height,x,crop.firstLine(),gap)) {
                x++;
                continue;
            }
            int left=x;
            do { x++; }
            while (x<end && spansStaff(gray,width,height,x,crop.firstLine(),gap));
            if (x>=end || x-left<2 || x-left>maxPairedWidth) return crop;
            var stroke=new Stroke(left,x);
            if(first==null) first=stroke;
            else if(second==null) second=stroke;
            else return crop;
            x++; // This column already failed the staff-span check.
        }
        if (first == null || first.left - crop.left() > gap * .42f) return crop;
        int boundary;
        if (second == null) {
            if (mode != TrimMode.CONNECTED_RULE) return crop;
            float distance = ownerLeft - first.right;
            if (first.right - first.left > maxSingleWidth
                    || distance < gap * .24f || distance > gap * .76f) return crop;
            boundary = first.right;
        } else {
            if (second.left - first.right < 2
                    || second.left - first.right > gap * .43f
                    || second.right - first.left > gap * .93f) return crop;
            if ((first.right - first.left > maxSingleWidth
                            || second.right - second.left > maxSingleWidth)
                    && (extendsBeyondStaff(gray, width, height, crop, first)
                            || extendsBeyondStaff(gray, width, height, crop, second))) return crop;
            boundary = second.right;
        }
        if (boundary + 2 >= crop.right()) return crop;
        // A separating paper column is evidence that this is a rule and not a numeral stroke.
        if (!paperBetweenRules(gray, width, height, boundary, crop.firstLine(), gap)) {
            if (paperBetweenRules(gray, width, height, boundary + 1, crop.firstLine(), gap)
                    && paperBetweenRules(gray, width, height, boundary + 2, crop.firstLine(), gap)) {
                boundary++;
            } else if (mode != TrimMode.STRICT_PAIR && second != null) {
                boundary = pairedRuleFringe(gray, width, height, crop, boundary);
            } else return crop;
        } else if (!paperBetweenRules(gray, width, height, boundary + 1, crop.firstLine(), gap)) {
            if (mode == TrimMode.STRICT_PAIR || second == null) return crop;
            boundary = pairedRuleFringe(gray, width, height, crop, boundary);
        }
        if (boundary < 0) return crop;
        return new MeterChangeDetector.Crop(
                boundary, crop.top(), crop.right(), crop.bottom(), crop.firstLine(), gap);
    }

    private static int pairedRuleFringe(
            byte[] gray, int width, int height, MeterChangeDetector.Crop crop, int start) {
        float gap = crop.gap();
        int top = crop.firstLine();
        if (DottedDyadMeasureSeparator.continuesBeyondStaff(
                gray, width, height, start - 1, top, Math.round(top + 4 * gap), gap)) return -1;
        int last = Math.min(crop.right() - 3, start + Math.round(gap * .24f));
        int previous = Integer.MAX_VALUE;
        for (int x = start; x <= last; x++) {
            if (paperBetweenRules(gray, width, height, x, top, gap)
                    && paperBetweenRules(gray, width, height, x + 1, top, gap)) return x;
            int samples = 0;
            for (int space = 0; space < 4; space++) {
                int first = Math.round(top + (space + .22f) * gap);
                int end = Math.round(top + (space + .80f) * gap);
                if (first < 1 || end >= height - 1) return -1;
                for (int y = first; y <= end; y++) {
                    if ((gray[y * width + x] & 255) >= 155) continue;
                    if ((gray[(y - 1) * width + x - 1] & 255) >= 155
                            && (gray[y * width + x - 1] & 255) >= 155
                            && (gray[(y + 1) * width + x - 1] & 255) >= 155) return -1;
                    samples++;
                }
            }
            if (samples == 0 || samples >= previous) return -1;
            previous = samples;
        }
        return -1;
    }

    private static boolean extendsBeyondStaff(
            byte[] gray, int width, int height, MeterChangeDetector.Crop crop, Stroke stroke) {
        int middle = (stroke.left + stroke.right) / 2;
        return DottedDyadMeasureSeparator.continuesBeyondStaff(
                gray, width, height, middle, crop.firstLine(),
                Math.round(crop.firstLine() + 4 * crop.gap()), crop.gap());
    }

    private static boolean spansStaff(byte[] gray,int width,int height,int x,int top,float gap) {
        for (int space=0;space<4;space++) {
            int first=Math.round(top+(space+.22f)*gap);
            int last=Math.round(top+(space+.80f)*gap);
            if (first<0 || last>=height) return false;
            int rows = last - first + 1;
            int lightLimit = rows - (int) Math.ceil(rows * .86f);
            int light = 0;
            for (int y = first, at = first * width + x; y <= last; y++, at += width)
                if ((gray[at] & 255) >= 155 && ++light > lightLimit) return false;
        }
        return true;
    }

    private static boolean paperBetweenRules(byte[] gray,int width,int height,int x,int top,float gap) {
        if (x<0 || x>=width) return false;
        int ink=0,checked=0;
        for(int space=0;space<4;space++) {
            int first=Math.round(top+(space+.22f)*gap);
            int last=Math.round(top+(space+.80f)*gap);
            if (first<0 || last>=height) return false;
            for (int y=first;y<=last;y++) {
                checked++;
                if ((gray[y*width+x]&255)<155) ink++;
            }
        }
        return ink<=checked*.10f;
    }
}
