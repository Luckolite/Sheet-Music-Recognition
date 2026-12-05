// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;

/** Six- and seven-string numeric tablature. Frets are absolute semitone offsets, never key-signature steps. */
public final class TablatureDecoder {
    public record Fret(
            float x,
            float y,
            int string,
            int fret,
            float duration,
            int beams,
            int dots,
            int marks,
            boolean tied,
            int tuplet,
            boolean wholeRestGlyph) {
        /** Legacy/manual duration values are literal until a glyph producer proves their source. */
        public Fret(
                float x,
                float y,
                int string,
                int fret,
                float duration,
                int beams,
                int dots,
                int marks,
                boolean tied,
                int tuplet) {
            this(x, y, string, fret, duration, beams, dots, marks, tied, tuplet, false);
        }

        public Fret {
            if (wholeRestGlyph && (fret != -2 || duration != 4))
                throw new IllegalArgumentException(
                        "Whole-rest glyph evidence requires the whole-rest base");
        }

        public Fret(
                float x,
                float y,
                int string,
                int fret,
                float duration,
                int beams,
                int dots,
                int marks,
                boolean tied) {
            this(x, y, string, fret, duration, beams, dots, marks, tied, 1);
        }

        public Fret(
                float x,
                float y,
                int string,
                int fret,
                float duration,
                int beams,
                int dots,
                int marks) {
            this(x, y, string, fret, duration, beams, dots, marks, false);
        }

        public Fret(float x, float y, int string, int fret) {
            this(x, y, string, fret, 0, 0, 0, 0);
        }
    }

    public record Staff(
            float top,
            float gap,
            float standardTop,
            List<Fret> frets,
            List<Float> bars,
            int stringCount,
            List<Integer> tuning) {
        public Staff(float top, float gap, float standardTop, List<Fret> frets, List<Float> bars) {
            this(top, gap, standardTop, frets, bars, 6, List.of());
        }

        public Staff {
            if (stringCount < 6 || stringCount > 7)
                throw new IllegalArgumentException("Expected six or seven tab strings");
            frets = List.copyOf(frets);
            bars = List.copyOf(bars);
            tuning = List.copyOf(tuning);
            if (!tuning.isEmpty() && tuning.size() != stringCount)
                throw new IllegalArgumentException("Tuning/string count mismatch");
        }

        public float bottom() {
            return top + (stringCount - 1) * gap;
        }

        public Staff withFrets(List<Fret> values) {
            return new Staff(top, gap, standardTop, values, bars, stringCount, tuning);
        }
    }

    private static final int[] STANDARD = {64, 59, 55, 50, 45, 40};

    private TablatureDecoder() {}

    public static List<Staff> detect(byte[] gray, int w, int h) {
        if (gray == null || w < 64 || h < 64 || gray.length != (long) w * h) return List.of();
        // Imported screenshots often use pale rules or enlarged string spacing.
        // Keep the darkest complete geometry first, then fill in missing systems.
        ArrayList<Staff> found;
        if (!TablaturePlatform.USE_OPTIMIZED_PATHS) found = new ArrayList<>();
        int[][] rowCounts = TablaturePlatform.countRowProjections(gray, w, h);
        int[] thresholds;
        HashMap<StaffBand, List<Float>> barlines;
        LineBands bands;
        if (TablaturePlatform.USE_OPTIMIZED_PATHS) {
            // Equal endpoint counts prove every threshold sees the same ink pixels.
            int stringRows = 0;
            for (int count : rowCounts[TablaturePlatform.ROW_THRESHOLDS[TablaturePlatform.ROW_THRESHOLDS.length - 1]])
                if (count > w * TablaturePlatform.LOW_COVERAGE && ++stringRows == 6) break;
            if (stringRows < 6) return List.of();
            thresholds = Arrays.equals(rowCounts[TablaturePlatform.ROW_THRESHOLDS[0]],
                    rowCounts[TablaturePlatform.ROW_THRESHOLDS[TablaturePlatform.ROW_THRESHOLDS.length - 1]])
                    ? TablaturePlatform.IDENTICAL_INK_THRESHOLD : TablaturePlatform.ROW_THRESHOLDS;
            found = new ArrayList<Staff>();
            barlines = new HashMap<StaffBand, List<Float>>();
            int maxBands = (h + 1) / 2;
            bands = new LineBands(new int[maxBands], new int[maxBands], new int[maxBands]);
        }
        for (float coverage : new float[] {.55f, .06f})
            for (int threshold : TablaturePlatform.USE_OPTIMIZED_PATHS ? thresholds : new int[] {180, 200, 220, 235, 245, 248})
                for (var staff : TablaturePlatform.USE_OPTIMIZED_PATHS
                        ? detectAtThreshold(gray, w, h, threshold, coverage, rowCounts[threshold], bands, barlines)
                        : detectAtThreshold(gray, w, h, threshold, coverage, rowCounts[threshold])) {
                    int match = -1;
                    for (int i = 0; i < found.size(); i++)
                        if (Math.abs(found.get(i).top - staff.top)
                                < Math.max(found.get(i).gap, staff.gap) * 3) {
                            match = i;
                            break;
                        }
                    if (match < 0) found.add(staff);
                    else {
                        var old = found.get(match);
                        var bars = new ArrayList<>(old.bars);
                        if (Math.abs(old.top - staff.top) < old.gap * .2f
                                && Math.abs(old.gap - staff.gap) < old.gap * .1f)
                            for (float bar : staff.bars)
                                if (bars.stream().noneMatch(x -> Math.abs(x - bar) < old.gap * .6f))
                                    bars.add(bar);
                        bars.sort(Float::compare);
                        found.set(
                                match,
                                new Staff(
                                        old.top,
                                        old.gap,
                                        old.standardTop,
                                        old.frets,
                                        List.copyOf(bars),
                                        old.stringCount,
                                        old.tuning));
                    }
                }
        if (found.isEmpty()) return List.of();
        var notationStaves = RawStaffLineDetector.detect(gray, w, h);
        found.removeIf(candidate -> isNotationRailAlias(candidate, notationStaves, gray, w, h));
        found.sort(Comparator.comparingDouble(Staff::top));
        var result = new ArrayList<Staff>();
        for (var staff : found) {
            float paired = staff.standardTop;
            // A lighter pass may see only five rules of another tablature system.
            // Such a partial row is not paired standard notation.
            if (paired >= 0)
                for (var previous : found)
                    if (previous.top < staff.top
                            && paired >= previous.top - previous.gap * .5f
                            && paired <= previous.bottom() + previous.gap * .5f) paired = -1;
            result.add(
                    new Staff(
                            staff.top,
                            staff.gap,
                            paired,
                            staff.frets,
                            staff.bars,
                            staff.stringCount,
                            staff.tuning));
        }
        return List.copyOf(result);
    }

    /** Regularly spaced artwork can complete apparent tab rails across a real five-line staff. */
    private static boolean isNotationRailAlias(
            Staff proposal, List<RawStaffLineDetector.StaffLines> notation,
            byte[] gray, int width, int height) {
        float tolerance = proposal.gap() * .3f;
        for (var staff : notation) {
            if (Math.abs(staff.gap() - 2 * proposal.gap()) <= tolerance
                    && proposal.top() >= staff.top() - tolerance
                    && proposal.bottom() <= staff.bottom() + tolerance) {
                int outside = 0, aligned = 0;
                for (int row : staff.rows()) {
                    if (row < proposal.top() - tolerance || row > proposal.bottom() + tolerance) {
                        outside++;
                    } else {
                        int string = Math.round((row - proposal.top()) / proposal.gap());
                        if (Math.abs(row - proposal.top() - string * proposal.gap()) <= tolerance)
                            aligned++;
                    }
                }
                if (outside >= 2 || (outside == 1 && aligned == 4)) return true;
            }
            if (proposal.stringCount() == 6
                    && Math.abs(staff.gap() - proposal.gap()) <= proposal.gap() * .12f
                    && hasUnsupportedOutsideRail(proposal, staff, gray, width, height)) return true;
        }
        return false;
    }

    private static boolean hasUnsupportedOutsideRail(
            Staff tab, RawStaffLineDetector.StaffLines staff, byte[] gray, int width, int height) {
        int offset = Math.round((staff.top() - tab.top()) / tab.gap());
        if (offset != 0 && offset != 1) return false;
        float tolerance = tab.gap() * .17f;
        for (int i = 0; i < staff.rows().length; i++)
            if (Math.abs(staff.rows()[i] - tab.top() - (i + offset) * tab.gap()) > tolerance)
                return false;

        int supportRadius = Math.max(1, Math.min(2, Math.round(tab.gap() * .13f)));
        int paperRadius = Math.max(supportRadius + 2, Math.round(tab.gap() * .35f));
        int minFaint = width, minClear = width;
        for (int row : staff.rows()) {
            var support = contrastSupport(gray, width, height, row, supportRadius, paperRadius);
            minFaint = Math.min(minFaint, support.faint());
            minClear = Math.min(minClear, support.clear());
        }
        if (minClear < width / 3) return false;
        int outerRow = Math.round(offset == 0 ? tab.bottom() : tab.top());
        var outer = contrastSupport(gray, width, height, outerRow, supportRadius, paperRadius);
        return outer.faint() * 2 < minFaint && outer.clear() * 2 < minClear;
    }

    private record RailSupport(int faint, int clear) {}

    private static RailSupport contrastSupport(byte[] gray, int width, int height, int row,
            int supportRadius, int paperRadius) {
        if (row < paperRadius || row + paperRadius >= height) return new RailSupport(0, 0);
        int faint = 0, clear = 0;
        for (int x = 0; x < width; x++) {
            int rail = 255, above = 0, below = 0;
            for (int dy = -supportRadius; dy <= supportRadius; dy++)
                rail = Math.min(rail, gray[(row + dy) * width + x] & 255);
            for (int dy = supportRadius + 1; dy <= paperRadius; dy++) {
                above = Math.max(above, gray[(row - dy) * width + x] & 255);
                below = Math.max(below, gray[(row + dy) * width + x] & 255);
            }
            int contrast = Math.min(above, below) - rail;
            if (contrast >= 4) faint++;
            if (contrast >= 12) clear++;
        }
        return new RailSupport(faint, clear);
    }

    private record LineBands(int[] lines, int[] thickness, int[] strength) {}

    private record StaffBand(float top, float gap, int strings, int threshold) {}

    private static List<Staff> detectAtThreshold(
            byte[] gray, int w, int h, int threshold, float coverage, int[] rowCounts) {
        var lines = new ArrayList<Integer>();
        var thickness = new ArrayList<Integer>();
        var strength = new ArrayList<Integer>();
        int start = -1, peak = 0;
        for (int y = 0; y <= h; y++) {
            int ink = y < h ? rowCounts[y] : 0;
            if (ink > w * coverage) {
                if (start < 0) {
                    start = y;
                    peak = 0;
                }
                peak = Math.max(peak, ink);
            } else if (start >= 0) {
                if (y - start < Math.max(6, w / 120)) {
                    lines.add((start + y - 1) / 2);
                    thickness.add(y - start);
                    strength.add(peak);
                }
                start = -1;
            }
        }
        var result = new ArrayList<Staff>();
        for (int i = 0; i + 5 < lines.size(); i++) {
            float gap = (lines.get(i + 5) - lines.get(i)) / 5f;
            if (gap < 6 || gap > w * .15) continue;
            boolean regular = true;
            for (int n = 1; n < 6; n++)
                if (Math.abs(lines.get(i + n) - lines.get(i) - n * gap) > gap * .16f)
                    regular = false;
            int strings = 6;
            if (i + 6 < lines.size()
                    && Math.abs(lines.get(i + 6) - lines.get(i + 5) - gap) < gap * .16f)
                strings = 7;
            int minThickness = Integer.MAX_VALUE, maxThickness = 0, minInk = w, maxInk = 0;
            for (int n = 0; n < strings; n++) {
                minThickness = Math.min(minThickness, thickness.get(i + n));
                maxThickness = Math.max(maxThickness, thickness.get(i + n));
                minInk = Math.min(minInk, strength.get(i + n));
                maxInk = Math.max(maxInk, strength.get(i + n));
            }
            if (!regular || maxThickness > minThickness * 2 + 1 || minInk < maxInk * .55f) continue;
            // Interrupted fret rules retain matching horizontal extents. A shorter
            // beam below five notation rules cannot satisfy this enclosing geometry.
            int minLeft = w, maxLeft = 0, minRight = w, maxRight = 0;
            for (int n = 0; n < strings; n++) {
                int left = w, right = -1, y = lines.get(i + n);
                for (int x = 0; x < w; x++)
                    if ((gray[y * w + x] & 255) < threshold) {
                        left = Math.min(left, x);
                        right = x;
                    }
                minLeft = Math.min(minLeft, left);
                maxLeft = Math.max(maxLeft, left);
                minRight = Math.min(minRight, right);
                maxRight = Math.max(maxRight, right);
            }
            if ((minInk < maxInk * .88f || coverage < .5f)
                    && (maxLeft - minLeft > gap * .7f || maxRight - minRight > gap * .7f)
                    && !sameRailExtents(gray, w, threshold, lines, i, strings, gap)) continue;
            if (i > 0 && Math.abs(lines.get(i) - lines.get(i - 1) - gap) < gap * .16f) continue;
            if (i + strings < lines.size()
                    && Math.abs(lines.get(i + strings) - lines.get(i + strings - 1) - gap)
                            < gap * .16f) continue;
            float top = lines.get(i);
            List<Fret> frets = List.of();
            float standard = -1;
            if (i >= 5
                    && (result.isEmpty()
                            || lines.get(i - 1)
                                    > result.get(result.size() - 1).bottom()
                                            + result.get(result.size() - 1).gap)) {
                float sg = (lines.get(i - 1) - lines.get(i - 5)) / 4f;
                boolean five = sg >= 4 && top - lines.get(i - 1) < gap * 15;
                for (int n = 1; n < 5; n++)
                    if (Math.abs(lines.get(i - 5 + n) - lines.get(i - 5) - n * sg) > sg * .16f)
                        five = false;
                if (five) standard = lines.get(i - 5);
            }
            var bars = new ArrayList<Float>();
            int run = -1;
            for (int x = 0; x <= w; x++) {
                int ink = 0, total = 0;
                if (x < w)
                    for (int y = Math.round(top);
                            y < h && y <= Math.round(top + (strings - 1) * gap);
                            y++) {
                        total++;
                        if ((gray[y * w + x] & 255) < threshold) ink++;
                    }
                if (total > 0 && ink >= total * .98) {
                    if (run < 0) run = x;
                } else if (run >= 0) {
                    float center = (run + x - 1) * .5f;
                    int above = 0, below = 0, cx = Math.round(center);
                    for (int dy = 1; dy <= Math.round(gap * .4f); dy++) {
                        int a = Math.round(top) - dy,
                                b = Math.round(top + (strings - 1) * gap) + dy;
                        if (a >= 0 && (gray[a * w + cx] & 255) < threshold) above++;
                        if (b < h && (gray[b * w + cx] & 255) < threshold) below++;
                    }
                    // Stacked frets can form a nearly solid column, but protrude beyond both outer
                    // strings.
                    if (!(above > gap * .2f && below > gap * .2f)
                            && (bars.isEmpty() || center - bars.get(bars.size() - 1) > gap * .6f))
                        bars.add(center);
                    run = -1;
                }
            }
            // Pale rules interrupted by fret digits need enclosing vertical evidence.
            if ((minInk < maxInk * .88f || coverage < .5f) && bars.size() < 2) continue;
            result.add(
                    new Staff(
                            top,
                            gap,
                            standard,
                            List.copyOf(frets),
                            List.copyOf(bars),
                            strings,
                            List.of()));
            i += strings - 1;
        }
        return List.copyOf(result);
    }

    private static boolean sameRailExtents(byte[] gray, int width, int threshold,
            List<Integer> lines, int first, int count, float gap) {
        int minLeft = width, maxLeft = 0, minRight = width, maxRight = 0;
        int bridge = Math.round(gap * 1.8f);
        for (int n = 0; n < count; n++) {
            int row = lines.get(first + n) * width;
            int left = -1, previous = -1, support = 0;
            int bestLeft = -1, bestRight = -1, bestSupport = 0;
            for (int x = 0; x < width; x++) {
                if ((gray[row + x] & 255) >= threshold) continue;
                if (previous < 0 || x - previous > bridge) {
                    left = x;
                    support = 0;
                }
                previous = x;
                if (++support > bestSupport) {
                    bestLeft = left;
                    bestRight = x;
                    bestSupport = support;
                }
            }
            if (bestSupport < gap * 8) return false;
            minLeft = Math.min(minLeft, bestLeft);
            maxLeft = Math.max(maxLeft, bestLeft);
            minRight = Math.min(minRight, bestRight);
            maxRight = Math.max(maxRight, bestRight);
        }
        return maxLeft - minLeft <= gap * .7f && maxRight - minRight <= gap * .7f;
    }

    public record Word(String text, float left, float top, float right, float bottom) {
        public Word {
            Objects.requireNonNull(text);
            if (!Float.isFinite(left)
                    || !Float.isFinite(top)
                    || !Float.isFinite(right)
                    || !Float.isFinite(bottom)
                    || left < 0
                    || top < 0
                    || right > 1
                    || bottom > 1
                    || left >= right
                    || top >= bottom) throw new IllegalArgumentException("Invalid tab OCR box");
        }
    }

    private static List<Staff> detectAtThreshold(
            byte[] gray, int w, int h, int threshold, float coverage, int[] rowCounts, LineBands bands,
            Map<StaffBand, List<Float>> barlines) {
        int[] lines = bands.lines(), thickness = bands.thickness(), strength = bands.strength();
        int lineCount = 0, start = -1, peak = 0;
        float minInkForLine = w * coverage;
        int maxLineThickness = Math.max(6, w / 120);
        for (int y = 0; y <= h; y++) {
            int ink = y < h ? rowCounts[y] : 0;
            if (ink > minInkForLine) {
                if (start < 0) {
                    start = y;
                    peak = 0;
                }
                peak = Math.max(peak, ink);
            } else if (start >= 0) {
                if (y - start < maxLineThickness) {
                    lines[lineCount] = (start + y - 1) / 2;
                    thickness[lineCount] = y - start;
                    strength[lineCount++] = peak;
                }
                start = -1;
            }
        }
        if (lineCount < 6) return List.of();
        var result = new ArrayList<Staff>();
        for (int i = 0; i + 5 < lineCount; i++) {
            float gap = (lines[i + 5] - lines[i]) / 5f;
            if (gap < 6 || gap > w * .15) continue;
            boolean regular = true;
            for (int n = 1; n < 6; n++)
                if (Math.abs(lines[i + n] - lines[i] - n * gap) > gap * .16f)
                    regular = false;
            int strings = 6;
            if (i + 6 < lineCount
                    && Math.abs(lines[i + 6] - lines[i + 5] - gap) < gap * .16f)
                strings = 7;
            int minThickness = Integer.MAX_VALUE, maxThickness = 0, minInk = w, maxInk = 0;
            for (int n = 0; n < strings; n++) {
                minThickness = Math.min(minThickness, thickness[i + n]);
                maxThickness = Math.max(maxThickness, thickness[i + n]);
                minInk = Math.min(minInk, strength[i + n]);
                maxInk = Math.max(maxInk, strength[i + n]);
            }
            if (!regular || maxThickness > minThickness * 2 + 1 || minInk < maxInk * .55f) continue;
            if (i > 0 && Math.abs(lines[i] - lines[i - 1] - gap) < gap * .16f) continue;
            if (i + strings < lineCount
                    && Math.abs(lines[i + strings] - lines[i + strings - 1] - gap)
                            < gap * .16f) continue;
            boolean interrupted = minInk < maxInk * .88f || coverage < .5f;
            // Interrupted rules need matching extents and enclosing barlines.
            if (interrupted && !matchingExtents(gray, w, threshold, lines, i, strings, gap))
                continue;
            float top = lines[i];
            List<Fret> frets = List.of();
            float standard = -1;
            if (i >= 5
                    && (result.isEmpty()
                            || lines[i - 1]
                                    > result.get(result.size() - 1).bottom()
                                            + result.get(result.size() - 1).gap)) {
                float sg = (lines[i - 1] - lines[i - 5]) / 4f;
                boolean five = sg >= 4 && top - lines[i - 1] < gap * 15;
                for (int n = 1; n < 5; n++)
                    if (Math.abs(lines[i - 5 + n] - lines[i - 5] - n * sg) > sg * .16f)
                        five = false;
                if (five) standard = lines[i - 5];
            }
            // The two coverage passes can propose the same staff at this ink threshold.
            var band = new StaffBand(top, gap, strings, threshold);
            var bars = barlines.computeIfAbsent(band, key -> findBarlines(gray, w, h, key));
            // Pale rules interrupted by fret digits need enclosing vertical evidence.
            if (interrupted && bars.size() < 2) continue;
            result.add(
                    new Staff(
                            top,
                            gap,
                            standard,
                            List.copyOf(frets),
                            bars,
                            strings,
                            List.of()));
            i += strings - 1;
        }
        return List.copyOf(result);
    }

    private static List<Float> findBarlines(byte[] gray, int w, int h, StaffBand band) {
        float top = band.top(), gap = band.gap();
        int strings = band.strings(), threshold = band.threshold();
        var bars = new ArrayList<Float>();
        int firstRow = Math.round(top);
        int lastRow = Math.round(top + (strings - 1) * gap);
        int rowEnd = Math.min(h, lastRow + 1);
        int total = rowEnd - firstRow;
        int[] columnInk = new int[w];
        for (int y = firstRow; y < rowEnd; y++) {
            int offset = y * w;
            for (int x = 0; x < w; x++)
                if ((gray[offset + x] & 255) < threshold) columnInk[x]++;
        }
        int run = -1;
        for (int x = 0; x <= w; x++) {
            if (x < w && columnInk[x] >= total * .98) {
                if (run < 0) run = x;
            } else if (run >= 0) {
                float center = (run + x - 1) * .5f;
                int above = 0, below = 0, cx = Math.round(center);
                for (int dy = 1; dy <= Math.round(gap * .4f); dy++) {
                    int a = firstRow - dy, b = lastRow + dy;
                    if (a >= 0 && (gray[a * w + cx] & 255) < threshold) above++;
                    if (b < h && (gray[b * w + cx] & 255) < threshold) below++;
                }
                // Stacked frets can form a nearly solid column, but protrude beyond both outer
                // strings.
                if (!(above > gap * .2f && below > gap * .2f)
                        && (bars.isEmpty() || center - bars.get(bars.size() - 1) > gap * .6f))
                    bars.add(center);
                run = -1;
            }
        }
        return List.copyOf(bars);
    }

    private static boolean matchingExtents(
            byte[] gray, int w, int threshold, int[] lines, int first, int strings,
            float gap) {
        int minLeft = w, maxLeft = 0, minRight = w, maxRight = 0;
        for (int n = 0; n < strings; n++) {
            int offset = lines[first + n] * w;
            int left = 0, right = w - 1;
            while (left < w && (gray[offset + left] & 255) >= threshold) left++;
            while (right >= left && (gray[offset + right] & 255) >= threshold) right--;
            minLeft = Math.min(minLeft, left);
            maxLeft = Math.max(maxLeft, left);
            minRight = Math.min(minRight, right);
            maxRight = Math.max(maxRight, right);
        }
        return maxLeft - minLeft <= gap * .7f && maxRight - minRight <= gap * .7f
                || sameRailExtents(gray, w, threshold, lines, first, strings, gap);
    }

    private static boolean sameRailExtents(byte[] gray, int width, int threshold,
            int[] lines, int first, int count, float gap) {
        int minLeft = width, maxLeft = 0, minRight = width, maxRight = 0;
        int bridge = Math.round(gap * 1.8f);
        for (int n = 0; n < count; n++) {
            int row = lines[first + n] * width;
            int left = -1, previous = -1, support = 0;
            int bestLeft = -1, bestRight = -1, bestSupport = 0;
            for (int x = 0; x < width; x++) {
                if ((gray[row + x] & 255) >= threshold) continue;
                if (previous < 0 || x - previous > bridge) {
                    left = x;
                    support = 0;
                }
                previous = x;
                if (++support > bestSupport) {
                    bestLeft = left;
                    bestRight = x;
                    bestSupport = support;
                }
            }
            if (bestSupport < gap * 8) return false;
            minLeft = Math.min(minLeft, bestLeft);
            maxLeft = Math.max(maxLeft, bestLeft);
            minRight = Math.min(minRight, bestRight);
            maxRight = Math.max(maxRight, bestRight);
        }
        return maxLeft - minLeft <= gap * .7f && maxRight - minRight <= gap * .7f;
    }

    /** Page OCR can collapse a long run of dashes and frets to one numeral. */
    private static boolean collapsedFretWord(Staff staff, Word word, int width, int height) {
        float y = (word.top + word.bottom) * .5f * height;
        return staff.standardTop < 0
                && staff.bars.isEmpty()
                && y >= staff.top - staff.gap * .47f
                && y <= staff.bottom() + staff.gap * .47f
                && (word.right - word.left) * width > staff.gap * 2.25f
                && word.text.strip().matches("[0-9]{1,2}|[xX]");
    }

    /** OCR boxes are normalized page coordinates. Unknown glyphs never become open strings. */
    public static List<Staff> withWords(List<Staff> staffs, List<Word> words, int w, int h) {
        if (TablaturePlatform.USE_OPTIMIZED_PATHS) {
            if (staffs.isEmpty()) return List.of();
        }
        // Remove a collapsed row read before overlapping words are deduplicated.
        words = words.stream()
                .filter(word -> staffs.stream().noneMatch(staff -> collapsedFretWord(staff, word, w, h)))
                .toList();
        words = TabTextSource.joinDigits(staffs, words, w, h);
        var result = new ArrayList<Staff>();
        for (Staff staff : staffs) {
            var frets = new ArrayList<Fret>();
            float normalHeight = 0;
            if (TablaturePlatform.USE_OPTIMIZED_PATHS) {
                float firstFretRow = staff.top - staff.gap * .4f;
                float lastFretRow = staff.bottom() + staff.gap * .4f;
                for (var word : words) {
                    float center = (word.top + word.bottom) * .5f * h;
                    float height = (word.bottom - word.top) * h;
                    if (center >= firstFretRow && center <= lastFretRow
                            && height < staff.gap * 1.1f && TablaturePlatform.PLAIN_FRET.matcher(word.text).matches())
                        normalHeight = Math.max(normalHeight, height);
                }
            } else {
                for (var word : words)
                    if (word.text.matches("[0-9]{1,2}|[xX]")
                            && (word.top + word.bottom) * .5f * h >= staff.top - staff.gap * .4f
                            && (word.top + word.bottom) * .5f * h <= staff.bottom() + staff.gap * .4f
                            && (word.bottom - word.top) * h < staff.gap * 1.1f)
                        normalHeight = Math.max(normalHeight, (word.bottom - word.top) * h);
            }
            for (Word word : words) {
                float y = (word.top + word.bottom) * .5f * h;
                int string = Math.round((y - staff.top) / staff.gap);
                if (string < 0
                        || string >= staff.stringCount
                        || Math.abs(y - staff.top - string * staff.gap) > staff.gap * .47f)
                    continue;
                // Digits printed above the first rule can label measures even when OCR touches the rail.
                if (string == 0 && y < staff.top - staff.gap * .33f
                        && word.bottom * h <= staff.top + staff.gap * .08f
                        && word.text.matches("[0-9]{1,2}")) continue;
                for (var f :
                        TabNotation.parse(
                                word.text,
                                word.left * w,
                                word.right * w,
                                staff.top + string * staff.gap,
                                string)) {
                    boolean onBar = false;
                    for (float bar : staff.bars)
                        if (Math.abs(bar - f.x) < staff.gap * .25f) onBar = true;
                    if (onBar) continue;
                    if ((word.bottom - word.top) * h < staff.gap * .72f
                            && (word.bottom - word.top) * h < normalHeight * .8f
                            && f.fret >= 0)
                        f =
                                new Fret(
                                        f.x,
                                        f.y,
                                        f.string,
                                        f.fret,
                                        f.duration,
                                        f.beams,
                                        f.dots,
                                        f.marks | NoteOrnament.GRACE,
                                        f.tied,
                                        f.tuplet);
                    int old = -1;
                    for (int i = 0; i < frets.size(); i++)
                        if (frets.get(i).string == string
                                && Math.abs(frets.get(i).x - f.x) < staff.gap * .3f) {
                            old = i;
                            break;
                        }
                    if (old < 0) frets.add(f);
                    else if (f.marks != 0 && frets.get(old).marks == 0) frets.set(old, f);
                }
            }
            frets.sort(Comparator.comparingDouble(Fret::x));
            result.add(staff.withFrets(frets));
        }
        return TabNotation.rhythmWords(
                TabTuning.apply(List.copyOf(result), words, w, h), words, w, h);
    }

    /** Rule geometry proposes TAB; decoded content or independent structure confirms suppression. */
    private static List<Staff> confirmedForNotationSuppression(List<Staff> tabs) {
        return tabs.stream()
                .filter(tab -> !tab.frets.isEmpty() || !tab.bars.isEmpty() || !tab.tuning.isEmpty())
                .toList();
    }

    public static byte[] withoutTabs(
            byte[] pixels, int w, int h, List<Staff> tabs, boolean grayscale) {
        // A neighboring standard staff cannot distinguish empty TAB rules from piano beam rails.
        tabs = confirmedForNotationSuppression(tabs);
        if (tabs.isEmpty()) return pixels;
        byte[] result = pixels.clone();
        if (TablaturePlatform.USE_OPTIMIZED_PATHS) {
            for (Staff tab : tabs) {
                int first = Math.max(0, Math.round(tab.top - tab.gap * .65f));
                int last = Math.min(h - 1, Math.round(tab.bottom() + tab.gap * .65f));
                if (first <= last)
                    Arrays.fill(result, first * w, (last + 1) * w, (byte) (grayscale ? 255 : 0));
            }
        } else {
            for (Staff tab : tabs)
                for (int y = Math.max(0, Math.round(tab.top - tab.gap * .65f));
                        y <= Math.min(h - 1, Math.round(tab.bottom() + tab.gap * .65f));
                        y++) Arrays.fill(result, y * w, (y + 1) * w, (byte) (grayscale ? 255 : 0));
        }
        return result;
    }

    public static int midi(int string, int fret, int[] tuning, int capo) {
        if ((tuning.length != 6 && tuning.length != 7)
                || string < 0
                || string >= tuning.length
                || fret < 0
                || fret > 36
                || capo < 0
                || capo > 12) throw new IllegalArgumentException("Invalid tab tuning/fret/capo");
        int result = tuning[string] + fret + capo;
        if (result < 0 || result > 127)
            throw new IllegalArgumentException("Tab pitch outside MIDI range");
        return result;
    }

    public static List<MeasureRegion> reconcileMeasures(
            List<MeasureRegion> input, List<Staff> tabs, int w, int h) {
        tabs = confirmedForNotationSuppression(tabs);
        if (tabs.isEmpty()) return input;
        var measures = new ArrayList<>(input);
        for (Staff tab : tabs) {
            if (tab.standardTop < 0 || tab.bars.size() < 2) continue;
            var old = new ArrayList<MeasureRegion>();
            for (var m : measures)
                if (tab.standardTop / h >= m.top() - tab.gap / h * 2
                        && tab.standardTop / h <= m.bottom()
                        && m.bottom() * h < tab.top) old.add(m);
            if (old.isEmpty()) continue;
            float left = old.stream().map(MeasureRegion::left).min(Float::compare).orElse(0f),
                    right = old.stream().map(MeasureRegion::right).max(Float::compare).orElse(1f);
            var cuts = new ArrayList<Float>();
            cuts.add(left);
            for (float x : tab.bars)
                if (x / w > left + tab.gap / w * 2 && x / w < right - tab.gap / w * 2)
                    cuts.add(x / w);
            cuts.add(right);
            int insertion = measures.indexOf(old.get(0));
            measures.removeAll(old);
            for (int i = 0; i + 1 < cuts.size(); i++)
                measures.add(
                        insertion++,
                        new MeasureRegion(
                                cuts.get(i),
                                cuts.get(i + 1),
                                old.get(0).top(),
                                old.get(0).bottom()));
        }
        return List.copyOf(measures);
    }

    public static ScorePageInterpretation apply(
            ScorePageInterpretation score, List<Staff> tabs, int w, int h) {
        return apply(score, tabs, w, h, null, 0);
    }

    public static ScorePageInterpretation apply(
            ScorePageInterpretation score, List<Staff> tabs, int w, int h, int[] tuning, int capo) {
        tabs = confirmedForNotationSuppression(tabs);
        if (tabs.isEmpty()) return score;

        for (var tab : tabs)
            for (var fret : tab.frets)
                if (fret.fret < -2 || fret.string < 0 || fret.string >= tab.stringCount)
                    throw new IllegalArgumentException("Invalid tab token/string");
        if (tuning != null)
            for (int string = 0; string < tuning.length; string++) midi(string, 0, tuning, capo);
        // OCR measure numbers can create empty standard measures after the six
        // tab rules have been masked. They carry no musical events and must not
        // veto the frets. Preserve real notation, rests and paired staff timing.
        if (!score.measures().isEmpty()
                && score.notes().isEmpty()
                && score.rests().isEmpty()
                && score.expressiveEvents().isEmpty()
                && score.playbackDirections().isEmpty()
                && score.slurSource().spans().isEmpty()
                && tabs.stream().allMatch(t -> t.standardTop < 0))
            score =
                    new ScorePageInterpretation(
                            List.of(),
                            List.of(),
                            score.firstMeasureNumber(),
                            score.keyChanges(),
                            score.tempoChanges(),
                            score.meterChanges(),
                            List.of(),
                            score.techniqueChanges(),
                            score.dynamicChanges()).withBeamSource(score.beamSource().edited(List.of()));
        var notes = new ArrayList<>(score.notes());
        var measures = new ArrayList<>(score.measures());
        var rests = new ArrayList<>(score.rests());
        for (Staff tab : tabs) {
            if (tab.standardTop < 0) {
                // A simple tab without written rhythm has pitches but no provable durations.
                // Preserve unknown duration so callers can identify estimated playback.
                if (!score.measures().isEmpty() || tab.frets.isEmpty()) continue;
                var bars = new ArrayList<>(tab.bars);
                if (bars.size() < 2) {
                    bars.clear();
                    bars.add(tab.frets.get(0).x - tab.gap);
                    bars.add(tab.frets.get(tab.frets.size() - 1).x + tab.gap);
                } else {
                    if (tab.frets.get(0).x < bars.get(0)) bars.add(0, tab.frets.get(0).x - tab.gap);
                    if (tab.frets.get(tab.frets.size() - 1).x > bars.get(bars.size() - 1))
                        bars.add(tab.frets.get(tab.frets.size() - 1).x + tab.gap);
                }
                for (int bi = 0; bi + 1 < bars.size(); bi++) {
                    float left = bars.get(bi), right = bars.get(bi + 1);
                    if (right - left < tab.gap * 2) continue;
                    int bar = measures.size();
                    measures.add(
                            new MeasureRegion(
                                    Math.max(0, left / w),
                                    Math.min(1, right / w),
                                    Math.max(0, (tab.top - tab.gap) / h),
                                    Math.min(1, (tab.bottom() + tab.gap) / h)));
                    for (Fret f : tab.frets)
                        if (f.x > left && f.x < right) {
                            float position = (f.x - left) / (right - left);
                            if (f.fret == -2) {
                                rests.add(
                                        fullMeasureRest(tab, f, left, right)
                                                ? ScoreRestEvent.fullMeasure(
                                                        bar, position, f.y / h, tab.gap / h, 0, 1)
                                                : new ScoreRestEvent(
                                                        bar,
                                                        position,
                                                        f.y / h,
                                                        tab.gap / h,
                                                        0,
                                                        1,
                                                        f.duration
                                                                * (f.dots == 0
                                                                        ? 1
                                                                        : f.dots == 1
                                                                                ? 1.5f
                                                                                : 1.75f)
                                                                * switch (f.tuplet) {
                                                                    case 3 -> 2.0 / 3;
                                                                    case 5 -> 4.0 / 5;
                                                                    case 6 -> 4.0 / 6;
                                                                    case 7 -> 4.0 / 7;
                                                                    default -> 1;
                                                                }));
                                continue;
                            }
                            int marks = f.marks;
                            if (f.fret == -1)
                                marks =
                                        (marks & ~TabEffect.ALL)
                                                | TabEffect.encode(TabEffect.DEAD, 0);

                            var n =
                                    new ScoreNoteEvent(
                                                    bar,
                                                    position,
                                                    0,
                                                    0,
                                                    1,
                                                    f.y / h,
                                                    f.tied,
                                                    f.dots,
                                                    f.beams,
                                                    0,
                                                    f.duration,
                                                    f.tuplet)
                                            .withArticulations(marks);

                            if (f.fret == -1) notes.add(n.withKind(ScoreNoteEvent.Kind.UNPITCHED));
                            else
                                notes.add(
                                        pitched(n, soundingPitch(f, tabTuning(tab, tuning), capo)));
                        }
                }
                continue;
            }
            var indices = new ArrayList<Integer>();
            int down = 0, same = 0;
            for (int i = 0; i < score.notes().size(); i++) {
                var n = score.notes().get(i);
                if (n.kind() != ScoreNoteEvent.Kind.PITCHED) continue;
                var m = score.measures().get(n.measureIndex());
                if (tab.standardTop / h < m.top() - tab.gap / h * 2
                        || tab.standardTop / h > m.bottom()
                        || m.bottom() * h >= tab.top + tab.gap) continue;
                indices.add(i);
                float x = (m.left() + n.positionInMeasure() * (m.right() - m.left())) * w;
                int printed = printedMidi(n, score);
                boolean lowerMatch = false, sameMatch = false;
                for (Fret f : tab.frets)
                    if (f.fret >= 0 && Math.abs(f.x - x) < tab.gap * .65f) {
                        int sounding = soundingPitch(f, tabTuning(tab, tuning), capo);
                        lowerMatch |= printed - sounding == 12;
                        sameMatch |= printed == sounding;
                    }
                if (lowerMatch) down++;
                if (sameMatch) same++;
            }
            // Paired notation owns rhythm and note count. Require repeated cross-notation
            // agreement before resolving the guitar's commonly omitted octave transposition.
            if (down >= 3 && down > same)
                for (int index : indices) {
                    var n = score.notes().get(index);
                    notes.set(index, n.withOctaveShift(Math.max(-2, n.octaveShift() - 1)));
                }
        }
        // Attach standalone rests to the neighboring onset, preserving silent time in the clock.
        for (var r : rests)
            if (!r.isFullMeasure() && r.measureIndex() >= score.measures().size()) {
                float previous = -1, next = 2;
                for (var n : notes)
                    if (n.measureIndex() == r.measureIndex()) {
                        if (n.positionInMeasure() < r.positionInMeasure())
                            previous = Math.max(previous, n.positionInMeasure());
                        else next = Math.min(next, n.positionInMeasure());
                    }
                for (int i = 0; i < notes.size(); i++) {
                    var n = notes.get(i);
                    if (n.measureIndex() != r.measureIndex()) continue;
                    if (previous >= 0 && Math.abs(n.positionInMeasure() - previous) < .015f)
                        notes.set(i, withRestAfter(n, (float) r.durationBeats()));
                    else if (previous < 0 && Math.abs(n.positionInMeasure() - next) < .015f)
                        notes.set(
                                i,
                                n.withLeadingRest(
                                        n.leadingRestBeats() + (float) r.durationBeats()));
                }
            }
        // Only attach effects to a paired note when both its position and sounding pitch agree.
        for (var tab : tabs)
            if (tab.standardTop >= 0)
                for (var f : tab.frets)
                    if (f.fret >= 0 && f.marks != 0) {
                        for (int i = 0; i < notes.size(); i++) {
                            var n = notes.get(i);
                            if (n.kind() != ScoreNoteEvent.Kind.PITCHED) continue;
                            var m = measures.get(n.measureIndex());
                            if (tab.standardTop / h < m.top() - tab.gap / h * 2
                                    || tab.standardTop / h > m.bottom()
                                    || m.bottom() * h >= tab.top) continue;
                            float x =
                                    (m.left() + n.positionInMeasure() * (m.right() - m.left())) * w;
                            if (Math.abs(x - f.x) < tab.gap * .65f
                                    && printedMidi(n, score)
                                            == soundingPitch(f, tabTuning(tab, tuning), capo))
                                notes.set(
                                        i,
                                        n.withArticulations(
                                                (n.articulations() & ~TabEffect.ALL) | f.marks));
                        }
                    }
        var handled = new HashSet<String>();
        for (Staff tab : tabs)
            if (tab.standardTop >= 0)
                for (Fret fret : tab.frets)
                    if (fret.fret == -1) {
                        if (tab.frets.stream()
                                .anyMatch(
                                        f ->
                                                f.fret >= 0
                                                        && Math.abs(f.x - fret.x) < tab.gap * .65f))
                            continue;
                        if (tab.frets.stream()
                                        .filter(
                                                f ->
                                                        f.fret == -1
                                                                && Math.abs(f.x - fret.x)
                                                                        < tab.gap * .65f)
                                        .map(Fret::string)
                                        .distinct()
                                        .count()
                                < 3) continue;
                        ScoreNoteEvent target = null;
                        float closest = tab.gap * .65f;
                        for (var n : notes) {
                            var m = measures.get(n.measureIndex());
                            if (tab.standardTop / h < m.top() - tab.gap / h * 2
                                    || tab.standardTop / h > m.bottom()
                                    || m.bottom() * h >= tab.top) continue;
                            float dx =
                                    Math.abs(
                                            (m.left()
                                                                    + n.positionInMeasure()
                                                                            * (m.right()
                                                                                    - m.left()))
                                                            * w
                                                    - fret.x);
                            if (dx < closest) {
                                closest = dx;
                                target = n;
                            }
                        }
                        if (target == null) continue;
                        var m = measures.get(target.measureIndex());
                        float tolerance = tab.gap * .65f / ((m.right() - m.left()) * w);
                        String key =
                                target.measureIndex()
                                        + ":"
                                        + Math.round(target.positionInMeasure() * 1000);
                        if (!handled.add(key)) continue;

                        final int bar = target.measureIndex();
                        final float position = target.positionInMeasure();

                        final int staff = target.staffIndex(), staffCount = target.staffCount();

                        for (int i = 0; i < notes.size(); i++) {
                            var n = notes.get(i);
                            if (n.measureIndex() != bar
                                    || n.staffIndex() != staff
                                    || n.staffCount() != staffCount
                                    || Math.abs(n.positionInMeasure() - position) >= tolerance)
                                continue;

                            var mute = n;
                            if ((fret.marks & TabFretRaster.VERIFIED_PAIRED_MUTE) != 0) {
                                // A recovered mute can't inherit a pitch-only octave shift.
                                mute = mute.withOctaveShift(0);
                                if (fret.beams == 1) mute = mute.withBeamAndStem(1, n.stemDirection());
                            }
                            notes.set(
                                    i,
                                    mute.withKind(ScoreNoteEvent.Kind.UNPITCHED)
                                            .withArticulations(
                                                    (n.articulations() & ~TabEffect.ALL)
                                                            | TabEffect.encode(TabEffect.DEAD, 0)));
                        }
                    }
        var noteOrder =
                Comparator.comparingInt(ScoreNoteEvent::measureIndex)
                        .thenComparingDouble(ScoreNoteEvent::positionInMeasure)
                        .thenComparingInt(ScoreNoteEvent::staffStep);
        // Sets preserve a slot; appended fret-only notes have no prior printed owner.
        final int retainedCount = score.notes().size();
        var sourceOwners = TablaturePlatform.USE_OPTIMIZED_PATHS
                ? java.util.stream.IntStream.range(0, notes.size())
                        .boxed()
                        .sorted((a, b) -> noteOrder.compare(notes.get(a), notes.get(b)))
                        .map(index -> index < retainedCount ? index : -1)
                        .toList()
                : java.util.stream.IntStream.range(0, notes.size())
                        .boxed()
                        .sorted((a, b) -> noteOrder.compare(notes.get(a), notes.get(b)))
                        .map(index -> index < retainedCount ? index : -1)
                        .collect(java.util.stream.Collectors.toList());
        notes.sort(noteOrder);
        return new ScorePageInterpretation(
                        measures,
                        notes,
                        score.firstMeasureNumber(),
                        score.keyChanges(),
                        score.tempoChanges(),
                        score.meterChanges(),
                        rests,
                        score.techniqueChanges(),
                        score.dynamicChanges(),
                        score.playbackDirections(),
                        score.expressiveEvents(),
                        score.slurSource().edited(sourceOwners),
                        score.openingPickup()
                                && !measures.isEmpty()
                                && !score.measures().isEmpty()
                                && measures.get(0).equals(score.measures().get(0)),
                        score.tremoloSource().edited(sourceOwners)).withBeamSource(score.beamSource().edited(sourceOwners))
                .carryMultiRestGroupsFrom(score);
    }

    /** Whole-measure meaning needs glyph identity, real enclosing bars and a complete silent voice. */
    static boolean fullMeasureRest(Staff tab, Fret rest, float left, float right) {
        if (tab.standardTop >= 0
                || !rest.wholeRestGlyph
                || rest.duration != 4
                || rest.dots != 0
                || rest.beams != 0
                || rest.tied
                || rest.tuplet != 1
                || rest.marks != 0
                || !Float.isFinite(tab.gap)
                || tab.gap <= 0
                || right - left < tab.gap * 2
                || !tab.bars.contains(left)
                || !tab.bars.contains(right)
                || Math.abs(rest.x - (left + right) * .5f)
                        > Math.min((right - left) * .08f, tab.gap * .6f)) return false;
        var sounding = new ArrayList<Fret>();
        for (var f : tab.frets)
            if (f != rest && f.x > left && f.x < right) {
                if (f.fret == -2)
                    return false; // Several written rests do not prove one full-bar voice.
                sounding.add(f);
            }
        if (sounding.isEmpty()) return true;
        // A separate external rest lane and an explicitly rhythmic simultaneous attack
        // prove independent voices. Unknown or serial tab rhythms remain literal.
        if (rest.y >= tab.top - tab.gap * .6f && rest.y <= tab.bottom() + tab.gap * .6f)
            return false;
        boolean simultaneous = false;
        for (var f : sounding) {
            if (f.fret < -1
                    || f.duration <= 0 && f.beams <= 0
                    || (f.marks & NoteOrnament.GRACE) != 0
                    || Math.abs(rest.y - f.y) < tab.gap * 1.5f) return false;
            simultaneous |= Math.abs(rest.x - f.x) < tab.gap * .4f;
        }
        return simultaneous;
    }

    static boolean fullMeasureRest(Staff tab, Fret rest) {
        for (int i = 0; i + 1 < tab.bars.size(); i++) {
            float left = tab.bars.get(i), right = tab.bars.get(i + 1);
            if (rest.x > left && rest.x < right) return fullMeasureRest(tab, rest, left, right);
        }
        return false;
    }

    static int[] tabTuning(Staff staff, int[] supplied) {
        if (supplied != null) {
            if (supplied.length != staff.stringCount)
                throw new IllegalArgumentException("Tuning/string count mismatch");
            return supplied;
        }
        if (!staff.tuning.isEmpty())
            return staff.tuning.stream().mapToInt(Integer::intValue).toArray();
        return staff.stringCount == 7 ? new int[] {64, 59, 55, 50, 45, 40, 35} : STANDARD;
    }

    private static int soundingPitch(Fret f, int[] tuning, int capo) {

        if (f.fret < 0)
            throw new IllegalArgumentException("Unpitched tab token has no sounding pitch");
        return TabEffect.kind(f.marks) == TabEffect.HARMONIC
                ? tuning[f.string] + capo + TabEffect.harmonicOffset(f.fret)
                : midi(f.string, f.fret, tuning, capo);
    }

    private static ScoreNoteEvent withRestAfter(ScoreNoteEvent n, float beats) {
        return new ScoreNoteEvent(
                        n.measureIndex(),
                        n.positionInMeasure(),
                        n.staffStep(),
                        n.staffIndex(),
                        n.staffCount(),
                        n.pageY(),
                        n.tiedFromPrevious(),
                        n.augmentationDots(),
                        n.beamCount(),
                        n.writtenAccidental(),
                        n.unbeamedDurationBeats(),
                        n.tupletDivisor(),
                        n.followingRestBeats() + beats,
                        n.articulations(),
                        n.clefBottomDiatonic(),
                        n.crossStaffBeam(),
                        n.leadingRestBeats(),
                        n.compactOpening(),
                        n.octaveShift(),
                        n.boundaryTies(),
                        n.tupletNormalNotes())
                .withStemDirection(n.stemDirection())
                .withKind(n.kind())
                .withVisualSize(n.visualSize());
    }

    static int printedMidi(ScoreNoteEvent n, ScorePageInterpretation score) {
        if (TablaturePlatform.USE_OPTIMIZED_PATHS) {
            if (n.kind() != ScoreNoteEvent.Kind.PITCHED)
                throw new IllegalStateException("Unpitched note has no MIDI pitch");
            int clef = n.clefBottomDiatonic();
            if (clef == ScoreNoteEvent.CLEF_UNKNOWN) clef = ScoreNoteEvent.CLEF_TREBLE;
            int pitch = clef + n.staffStep(),
                    letter = Math.floorMod(pitch, 7),
                    acc = n.writtenAccidental();
            if (acc == ScoreNoteEvent.ACCIDENTAL_FROM_KEY) {
                int key = 0;
                for (var k : score.keyChanges())
                    if (k.measureIndex() <= n.measureIndex()) key = k.fifths();
                acc = 0;
                int[] order =
                        key >= 0 ? new int[] {3, 0, 4, 1, 5, 2, 6} : new int[] {6, 2, 5, 1, 4, 0, 3};
                for (int i = 0; i < Math.abs(key); i++) if (order[i] == letter) acc = key > 0 ? 1 : -1;
            }
            return (Math.floorDiv(pitch, 7) + 1 + n.octaveShift()) * 12
                    + new int[] {0, 2, 4, 5, 7, 9, 11}[letter]
                    + ScoreNoteEvent.accidentalSemitones(acc);
        } else {
            return printedMidi(n, score.keyChanges());
        }
    }

    static int printedMidi(ScoreNoteEvent n, List<ScoreKeyChange> keyChanges) {

        if (n.kind() != ScoreNoteEvent.Kind.PITCHED)
            throw new IllegalStateException("Unpitched note has no MIDI pitch");
        int clef = n.clefBottomDiatonic();
        if (clef == ScoreNoteEvent.CLEF_UNKNOWN) clef = ScoreNoteEvent.CLEF_TREBLE;
        int pitch = clef + n.staffStep(),
                letter = Math.floorMod(pitch, 7),
                acc = n.writtenAccidental();
        if (acc == ScoreNoteEvent.ACCIDENTAL_FROM_KEY) {
            int key = 0;
            for (var k : keyChanges)
                if (k.measureIndex() <= n.measureIndex()) key = k.fifths();
            acc = 0;
            int[] order =
                    key >= 0 ? new int[] {3, 0, 4, 1, 5, 2, 6} : new int[] {6, 2, 5, 1, 4, 0, 3};
            for (int i = 0; i < Math.abs(key); i++) if (order[i] == letter) acc = key > 0 ? 1 : -1;
        }
        return (Math.floorDiv(pitch, 7) + 1 + n.octaveShift()) * 12
                + new int[] {0, 2, 4, 5, 7, 9, 11}[letter]
                + ScoreNoteEvent.accidentalSemitones(acc);
    }

    private static ScoreNoteEvent pitched(ScoreNoteEvent n, int midi) {
        int pc = midi % 12;
        int[] letters = {0, 0, 1, 1, 2, 3, 3, 4, 4, 5, 5, 6},
                acc = {0, 1, 0, 1, 0, 0, 1, 0, 1, 0, 1, 0};
        int step = (midi / 12 - 1) * 7 + letters[pc] - ScoreNoteEvent.CLEF_TREBLE;
        return new ScoreNoteEvent(
                        n.measureIndex(),
                        n.positionInMeasure(),
                        step,
                        n.staffIndex(),
                        n.staffCount(),
                        n.pageY(),
                        n.tiedFromPrevious(),
                        n.augmentationDots(),
                        n.beamCount(),
                        acc[pc],
                        n.unbeamedDurationBeats(),
                        n.tupletDivisor(),
                        n.followingRestBeats(),
                        n.articulations(),
                        ScoreNoteEvent.CLEF_TREBLE,
                        n.crossStaffBeam(),
                        n.leadingRestBeats(),
                        n.compactOpening(),
                        0)
                .withVisualSize(n.visualSize())
                .withStemDirection(n.stemDirection())
                .withTupletRatio(n.tupletDivisor(), n.tupletNormalNotes());
    }
}
