// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/** Raw, open-right C signs following a printed clef. Does not infer a tempo or beat unit. */
final class CommonTimeMeter {
    record Reading(MeterChangeDetector.Crop crop, int numerator, int denominator) {}

    static List<Reading> candidates(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            int firstLine,
            float gap,
            float slope) {
        return candidates(labels, gray, width, height, firstLine, gap, slope, 0, width);
    }

    static List<Reading> candidates(
            byte[] labels, byte[] gray, int width, int height, int firstLine, float gap,
            float slope, int from, int to) {
        if (labels == null
                || gray == null
                || labels.length != width * height
                || gray.length != width * height
                || gap < 6
                || !Float.isFinite(gap)
                || from < 0 || from >= to || to > width) return List.of();
        var found = new ArrayList<Reading>();
        int middle = Math.round(firstLine + 2 * gap);
        int radius = Math.max(1, Math.round(gap * .12f));
        int[] columns = new int[width];
        BitSet repeatColumns = null;
        int[] shifts = null;
        if (slope != 0) {
            shifts = new int[width];
            for (int x = 0; x < width; x++) shifts[x] = Math.round(slope * (x - width * .5f));
        }
        int firstRow = Math.round(middle - 1.65f * gap), lastRow = Math.round(middle + 1.65f * gap);
        if (shifts == null) {
            for (int y = Math.max(0, firstRow); y <= Math.min(height - 1, lastRow); y++) {
                if (rule(y, firstLine, gap, radius)) continue;
                for (int x = from, at = y * width + from; x < to; x++, at++)
                    if ((gray[at] & 255) < 155) columns[x]++;
            }
        } else {
            for (int y = firstRow; y <= lastRow; y++) {
                if (rule(y, firstLine, gap, radius)) continue;
                for (int x = from; x < to; x++) {
                    int yy = y + shifts[x];
                    if (yy >= 0 && yy < height && (gray[yy * width + x] & 255) < 155)
                        columns[x]++;
                }
            }
        }
        int maxBlank = Math.max(1, Math.round(gap * .20f));
        for (int x = from; x < to; x++) {
            if (columns[x] < 2) continue;
            int left = x, last = x, blanks = 0;
            for (; x < to; x++) {
                if (columns[x] >= 2) {
                    last = x;
                    blanks = 0;
                } else if (++blanks > maxBlank) break;
            }
            int span = last - left + 1;
            if ((from != 0 && left == from) || (to != width && last == to - 1)
                    || span < gap * .9f
                    || span > gap * 2.7f
                    || !precedingClef(labels, width, height, left, firstLine, gap, shifts)) continue;
            int meter = read(gray, width, height, left, last, firstLine, gap, slope);
            if (meter == 0) continue;
            if (meter == 2) {
                if (repeatColumns == null)
                    repeatColumns = PrintedRepeatGlyphs.provedColumns(
                            gray, width, height, firstLine, firstLine + 4 * gap, gap);
                if (cutSharesRepeatInk(repeatColumns, left, last, gap)) continue;
            }
            int localTop = firstLine + Math.round(slope * ((left + last) * .5f - width * .5f));
            int pad = Math.max(2, Math.round(gap * .2f));
            found.add(
                    new Reading(
                            new MeterChangeDetector.Crop(
                                    Math.max(0, left - pad),
                                    Math.max(0, localTop - pad),
                                    Math.min(width, last + pad + 1),
                                    Math.min(height, Math.round(localTop + gap * 4) + pad + 1),
                                    localTop,
                                    gap),
                            meter,
                            meter));
        }
        return List.copyOf(found);
    }

    /**
     * The dark core of an opening cut-C can keep its channel when a broad
     * grayscale threshold joins the cut to the blurred bowl.
     */
    static MeterChangeDetector.Crop darkOpeningCut(
            byte[] labels, byte[] gray, int width, int height, int top, float gap,
            int from, int to) {
        return darkOpeningSign(labels, gray, width, height, top, gap, from, to, 2);
    }

    static MeterChangeDetector.Crop darkOpeningSign(
            byte[] labels, byte[] gray, int width, int height, int top, float gap,
            int from, int to, int expected) {
        int coreLimit = 115;
        int mid = Math.round(top + 2 * gap);
        int rail = Math.max(1, Math.round(gap * .12f));
        int[] columns = new int[to - from];
        for (int y = Math.max(0, Math.round(mid - gap * 1.65f));
                y <= Math.min(height - 1, Math.round(mid + gap * 1.65f)); y++) {
            if (rule(y, top, gap, rail)) continue;
            for (int x = from; x < to; x++) {
                int pos = y * width + x;
                if (labels[pos] == OmrMeasurePostProcessor.SYMBOL && (gray[pos] & 255) < coreLimit)
                    columns[x - from]++;
            }
        }
        int maxBlank = Math.max(1, Math.round(gap * (expected == 4 ? .47f : .22f)));
        int minInk = Math.max(3, Math.round(gap * .18f));
        MeterChangeDetector.Crop found = null;
        for (int x = from; x < to; x++) {
            if (columns[x - from] < minInk) continue;
            int left = x, right = x;
            while (++x < to && x - right <= maxBlank + 1)
                if (columns[x - from] >= minInk) right = x;
            if (x < to && columns[x - from] >= minInk) x--;
            int span = right - left + 1;
            if (left <= from || right >= to - 1 || span < gap * 1.1f || span > gap * 2.1f
                    || !precedingClef(labels, width, height, left, top, gap, null)) continue;
            var crop = darkCutCrop(gray, width, height, left, right, top, gap, coreLimit, expected);
            if (crop == null) continue;
            if (found != null) return null;
            found = crop;
        }
        if (found == null || expected == 2 && cutSharesRepeatInk(
                PrintedRepeatGlyphs.provedColumns(gray, width, height, top, top + 4 * gap, gap),
                found.left(), found.right() - 1, gap)) return null;
        return found;
    }

    private static MeterChangeDetector.Crop darkCutCrop(
            byte[] gray, int width, int height, int left, int right, int top, float gap, int limit, int expected) {
        int border = Math.round(gap) + 2;
        int x0 = Math.max(0, left - border), x1 = Math.min(width, right + border + 1);
        int y0 = Math.max(0, top - border), y1 = Math.min(height, Math.round(top + 5 * gap) + border);
        int w = x1 - x0, h = y1 - y0;
        var core = new byte[w * h];
        for (int y = y0; y < y1; y++)
            for (int x = x0; x < x1; x++)
                core[(y - y0) * w + x - x0] = (byte) ((gray[y * width + x] & 255) < limit ? 0 : 255);
        int fit = Math.max(1, Math.round(gap * .18f));
        int pad = Math.max(2, Math.round(gap * .20f));
        for (int dy = -fit; dy <= fit; dy++)
            for (int l = left - 1; l <= left; l++)
                for (int r = right; r >= right - pad; r--)
                    if (read(core, w, h, l - x0, r - x0, top + dy - y0, gap, 0) == expected
                            && (expected == 2 || openChannel(core, w, h, l - x0, right - x0,
                                    top + dy - y0 + 2 * gap, gap, top + dy - y0, 0))) {
                        var crop = new MeterChangeDetector.Crop(
                                Math.max(0, left - pad), Math.max(0, top + dy - pad),
                                Math.min(width, right + pad + 1),
                                Math.min(height, Math.round(top + dy + gap * 4) + pad + 1),
                                top + dy, gap);
                        return expected == 2 && hasCenteredSharp(gray, width, height, crop) ? null : crop;
                    }
        return null;
    }



    /** A dark, sloping cut-C may crowd its channel immediately before an opening count bar. */
    static boolean countedOpeningCut(byte[] labels, byte[] gray, byte[] source, int width, int height,
            MeasureRegion opening, ScoreRestEvent rest) {
        if (labels == null || gray == null || source == null || gray == source
                || labels.length != (long) width * height || gray.length != labels.length
                || source.length != labels.length) return false;
        float scale = rest.pageHeight() * height;
        if (!Float.isFinite(scale) || scale < 7 || scale > 24) return false;
        int edge = Math.round(opening.left() * width);
        int anchor = Math.round(edge + scale * .25f), far = Math.round(edge + scale * 3.7f);
        float restX = (opening.left() + (opening.right() - opening.left()) * rest.positionInMeasure()) * width;
        if (far >= restX - scale || edge < scale * 6 || far + 3 * scale >= width) return false;
        float restY = rest.pageY() * height;
        var a = PrintedDirectionStaff.printedRules(gray, width, height, anchor, restY + scale * 1.7f, scale);
        var b = PrintedDirectionStaff.printedRules(source, width, height, anchor, restY + scale * 1.7f, scale);
        var c = PrintedDirectionStaff.printedRules(gray, width, height, far, restY + scale * 1.85f, scale);
        var d = PrintedDirectionStaff.printedRules(source, width, height, far, restY + scale * 1.85f, scale);
        if (!sameCutRails(a, b, scale) || !sameCutRails(c, d, scale)
                || Math.abs(a[1] - c[1]) > scale * .10f || Math.abs(b[1] - d[1]) > scale * .10f)
            return false;
        float slope = (c[0] + d[0] - a[0] - b[0]) / (2 * (far - anchor));
        if (Math.abs(slope) < .025f || Math.abs(slope) > .15f
                || Math.abs(c[0] - a[0] - d[0] + b[0]) > scale * .15f) return false;
        float gap = Math.round(a[1] + b[1] + c[1] + d[1]) * .25f;
        int firstLine = Math.round((a[0] + b[0]) * .5f - 4 * gap);
        if (!precedingClef(labels, width, height, edge, firstLine, gap, null)) return false;
        int left = Math.round(edge - 1.75f * gap), top = Math.round(firstLine - 2.5f * gap);
        int w = Math.round(gap * 6.6f), h = Math.round(gap * 8);
        if (left < 2 || top < 2 || left + w + 2 >= width || top + h + 2 >= height) return false;
        int fromY = Math.round(firstLine + .4f * gap), toY = Math.round(firstLine + 3.9f * gap);
        int normalLimit = ShadedInkWindow.limit(gray, width, height, edge, fromY, far, toY, 145) - 40;
        int sourceLimit = ShadedInkWindow.limit(source, width, height, edge, fromY, far, toY, 145) - 40;
        int mid = Math.round(firstLine + 2 * gap);
        for (float lean : new float[]{0, -slope, -2 * slope, -3 * slope}) {
            byte[] normal = cutCore(gray, width, height, left, top, w, h, slope, lean, anchor, mid, normalLimit);
            byte[] original = cutCore(source, width, height, left, top, w, h, slope, lean, anchor, mid, sourceLimit);
            for (int first = firstLine - top - 1; first <= firstLine - top + 1; first++)
                for (int l = edge - left; l <= edge - left + .95f * gap; l++)
                    for (int r = Math.round(edge - left + 2 * gap); r <= edge - left + 2.85f * gap; r++)
                        if (readTerminalCut(normal, w, h, l, r, first, gap)
                                && readTerminalCut(original, w, h, l, r, first, gap)) return true;
        }
        return false;
    }

    private static boolean sameCutRails(float[] a, float[] b, float scale) {
        return a != null && b != null && Math.abs(a[0] - b[0]) <= scale * .18f
                && Math.abs(a[1] - b[1]) <= scale * .10f;
    }

    private static byte[] cutCore(byte[] gray, int width, int height, int left, int top,
            int w, int h, float slope, float lean, int anchor, int mid, int limit) {
        var core = new byte[w * h];
        for (int y = 0; y < h; y++) {
            int sway = Math.round(lean * (top + y - mid));
            for (int x = 0; x < w; x++) {
                int xx = left + x + sway, yy = top + y + Math.round(slope * (xx - anchor));
                core[y * w + x] = (byte) (xx >= 0 && xx < width && yy >= 0 && yy < height
                        && (gray[yy * width + xx] & 255) < limit ? 0 : 255);
            }
        }
        return core;
    }

    /** Distinguish model-owned key ink from a separate printed meter sign. */
    static boolean keyOwnsCut(byte[] labels, byte[] gray, int width, int height,
            MeterChangeDetector.Crop crop) {
        float gap = crop.gap();
        int base = crop.firstLine(), radius = Math.max(1, Math.round(gap * .14f));
        int dark = 0, key = 0;
        for (int y = Math.max(0, Math.round(base + .35f * gap));
                y < Math.min(height, Math.round(base + 3.65f * gap)); y++) {
            if (rule(y, base, gap, radius)) continue;
            int row = y * width;
            for (int x = crop.left(); x < crop.right(); x++) {
                if ((gray[row + x] & 255) >= 155) continue;
                dark++;
                if (labels[row + x] == OmrMeasurePostProcessor.CLEF_OR_KEY) key++;
            }
        }
        return key >= gap * gap * .5f && key >= dark * .90f;
    }

    /** A key flat's upper spine and lower bowl can supply both shoulders of an apparent C. */
    static boolean keyFlatOwnsCommon(byte[] labels, byte[] gray, int width, int height,
            MeterChangeDetector.Crop crop) {
        float gap = crop.gap();
        int firstLine = crop.firstLine();
        int radius = Math.max(1, Math.round(gap * .20f));
        int start = Math.max(crop.top(), Math.round(firstLine + 1.4f * gap));
        int left = crop.right(), right = crop.left() - 1, top = crop.bottom(), bottom = start - 1;
        int key = 0, other = 0;
        for (int y = start; y < crop.bottom(); y++) {
            boolean staffRule = rule(y, firstLine, gap, radius);
            for (int x = crop.left(); x < crop.right(); x++) {
                int pixel = y * width + x;
                if ((gray[pixel] & 255) >= 155) continue;
                if (labels[pixel] == OmrMeasurePostProcessor.CLEF_OR_KEY) {
                    left = Math.min(left, x);
                    right = Math.max(right, x);
                    top = Math.min(top, y);
                    bottom = Math.max(bottom, y);
                    key++;
                } else if (!staffRule && labels[pixel] != OmrMeasurePostProcessor.STAFF) {
                    other++;
                }
            }
        }
        return key >= gap * gap * .5f && other <= key * .2f && right - left + 1 <= gap * 1.2f
                && PrintedFlatGlyph.matches(gray, width, height, left, top, right, bottom, gap);
    }

    /** Prove the two shafts and crossbars of a sharp inside the cut-time crop. */
    static boolean hasCenteredSharp(byte[] gray, int width, int height, MeterChangeDetector.Crop crop) {
        float gap = crop.gap();
        int center = (crop.left() + crop.right() - 1) / 2;
        int reach = Math.round(gap * .18f), radius = Math.round(gap * .55f);
        for (int step = 2; step <= 6; step++) {
            float y = crop.firstLine() + step * gap * .5f;
            for (int x = center - reach; x <= center + reach; x++) {
                if (OmrScoreInterpreter.provesBoundedSharpInk(gray, width, height, x, y, gap,
                        Math.max(crop.left(), x - radius), Math.min(crop.right() - 1, x + radius)))
                    return true;
            }
        }
        return false;
    }

    /** An independently proved repeat can supply the apparent cut and both shoulders. */
    private static boolean cutSharesRepeatInk(BitSet columns, int left, int right, float gap) {
        int needed = Math.max(2, Math.round(gap * .22f));
        for (int column = columns.nextSetBit(left); column >= 0 && column <= right;
                column = columns.nextSetBit(column + 1))
            if (--needed == 0) return true;
        return false;
    }

    /** Read a bounded system header when ink joins a sign to neighboring components. */
    static int readHeader(
            byte[] labels, byte[] gray, int width, int height, int header, int top, float gap) {
        int start = Math.max(0, header - Math.round(gap * 2));
        int limit = Math.min(width - 1, header + Math.round(gap * 4));
        int glyph = -1, meter = 0;
        for (int left = start; left < limit; left++) {
            if (!precedingClef(labels, width, height, left, top, gap, null)) continue;
            int min = left + Math.round(gap * .9f);
            int max = Math.min(limit, left + Math.round(gap * 2.5f));
            for (int right = min; right <= max; right++) {
                int reading = read(gray, width, height, left, right, top, gap, 0);
                if (reading == 0) continue;
                int center = (left + right) / 2;
                if (meter != 0 && (meter != reading || Math.abs(center - glyph) > gap * .55f))
                    return 0;
                if (meter == 0) glyph = center;
                meter = reading;
            }
        }
        return meter;
    }
    /** 4 means C, 2 means C with a central continuous cut; zero is not proven. */
    static int read(
            byte[] gray,
            int width,
            int height,
            int left,
            int right,
            int firstLine,
            float gap,
            float slope) {
        return read(gray, width, height, left, right, firstLine, gap, slope, false);
    }

    static boolean readTerminalCut(
            byte[] gray, int width, int height, int left, int right, int firstLine, float gap) {
        return read(gray, width, height, left, right, firstLine, gap, 0, true) == 2;
    }

    private static int read(
            byte[] gray, int width, int height, int left, int right, int firstLine, float gap,
            float slope, boolean terminal) {
        if (gray == null
                || gray.length != width * height
                || gap < 6
                || right <= left
                || left < 0
                || right >= width) return 0;
        if (sharpInk(gray, width, height, left, right, firstLine, gap, slope)) return 0;
        float mid = firstLine + 2 * gap;
        int span = right - left + 1;
        int radius = Math.max(1, Math.round(gap * .12f));
        int top = height, bottom = -1, heads = 0;
        for (int y = Math.round(mid - gap * 1.65f); y <= Math.round(mid + gap * 1.65f); y++) {
            if (rule(y, firstLine, gap, radius)) continue;
            for (int x = left; x <= right; x++)
                if (ink(gray, width, height, x, y, slope)) {
                    top = Math.min(top, y);
                    bottom = Math.max(bottom, y);
                    heads++;
                }
        }
        if (top > mid - gap * .75f
                || bottom < mid + gap * .75f
                || bottom - top > gap * 3.25f
                || heads < gap * gap * .35f) return 0;
        // The right opening must be genuinely empty; a whole note or 0 is closed here.
        int open = 0, total = 0;
        for (int y = Math.round(mid - gap * .30f); y <= Math.round(mid + gap * .30f); y++) {
            if (rule(y, firstLine, gap, radius)) continue;
            for (int x = Math.round(left + span * .72f); x <= right; x++) {
                total++;
                if (ink(gray, width, height, x, y, slope)) open++;
            }
        }
        if (total == 0
                || open > total * .16f
                        && !openChannel(
                                gray, width, height, left, right, mid, gap, firstLine, slope))
            return 0;
        // Both right terminals and both left shoulders must be present, not a 3 or rest.
        // Pixel counts are integral: retain the whole-pixel portion of the scaled minimum.
        if (count(
                                gray,
                                width,
                                height,
                                left + span * .55f,
                                right,
                                mid - gap * 1.35f,
                                mid - gap * .35f,
                                firstLine,
                                gap,
                                slope)
                        < Math.floor(gap * .65f)
                || count(
                                gray,
                                width,
                                height,
                                left + span * .55f,
                                right,
                                mid + gap * .35f,
                                mid + gap * 1.35f,
                                firstLine,
                                gap,
                                slope)
                        < Math.floor(gap * .65f)
                || count(
                                gray,
                                width,
                                height,
                                left,
                                left + span * .35f,
                                mid - gap * .75f,
                                mid - gap * .18f,
                                firstLine,
                                gap,
                                slope)
                        < Math.floor(gap * .65f)
                || count(
                                gray,
                                width,
                                height,
                                left,
                                left + span * .35f,
                                mid + gap * .18f,
                                mid + gap * .75f,
                                firstLine,
                                gap,
                                slope)
                        < Math.floor(gap * .65f)) return 0;
        // The C's left arc crosses the middle while its interior remains open.
        if (count(
                        gray,
                        width,
                        height,
                        left,
                        left + span * .35f,
                        mid - gap * .30f,
                        mid + gap * .30f,
                        firstLine,
                        gap,
                        slope)
                < gap * .35f) return 0;
        boolean cut = false;
        for (int x = Math.round(left + span * .32f); x <= Math.round(left + span * .68f); x++) {
            int present = 0, rows = 0;
            for (int y = Math.round(mid - gap * 1.15f); y <= Math.round(mid + gap * 1.15f); y++) {
                if (rule(y, firstLine, gap, radius)) continue;
                rows++;
                if (ink(gray, width, height, x, y, slope)) present++;
            }
            if (rows > 0
                    && present >= rows * .90f
                    && separatedCut(gray, width, height, left, x, mid, gap, slope, firstLine, terminal)) {
                cut = true;
                break;
            }
        }
        // A bold solid patch cannot be a C; allow only a narrow cut in the interior.
        int cavity =
                count(
                        gray,
                        width,
                        height,
                        left + span * .36f,
                        left + span * .70f,
                        mid - gap * .55f,
                        mid + gap * .55f,
                        firstLine,
                        gap,
                        slope);
        if (cavity > gap * gap * (cut ? .30f : .09f)) return 0;
        return cut ? 2 : 4;
    }

    /** Two long shafts crossed by two overhanging bars belong to a sharp, not a cut-C. */
    private static boolean sharpInk(
            byte[] gray,
            int width,
            int height,
            int left,
            int right,
            int firstLine,
            float gap,
            float slope) {
        int span = right - left + 1;
        if (span < gap * .65f || span > gap * 1.75f) return false;
        int radius = Math.max(1, Math.round(gap * .12f));
        int lo = Math.round(firstLine - gap), hi = Math.round(firstLine + gap * 5);
        int slant = Math.round(gap * .65f);
        int maskTop = Math.min(lo, height) - slant - 1;
        int maskBottom = hi + slant + 1;
        boolean[] staffRows = new boolean[maskBottom - maskTop + 1];
        int[] clearRows = new int[staffRows.length + 1];
        for (int row = 0; row < staffRows.length; row++) {
            staffRows[row] = sharpStaffRule(
                    gray, width, height, left, right, row + maskTop, firstLine, gap, radius, slope);
            clearRows[row + 1] = clearRows[row] + (staffRows[row] ? 0 : 1);
        }
        int[] tops = new int[span], bottoms = new int[span];
        java.util.Arrays.fill(tops, height);
        java.util.Arrays.fill(bottoms, -1);
        int[] deskew = new int[span];
        for (int x = left; x <= right; x++) {
            int shift = Math.round(slope * (x - width * .5f));
            deskew[x - left] = shift;
            int hits = 0;
            for (int y = lo; y <= hi; y++) {
                if (staffRows[y - maskTop] || !inkAt(gray, width, height, x, y + shift)) continue;
                tops[x - left] = Math.min(tops[x - left], y);
                bottoms[x - left] = Math.max(bottoms[x - left], y);
                hits++;
            }
            int top = tops[x - left], bottom = bottoms[x - left];
            if (bottom < 0 || bottom - top < gap * 2.1f
                    || hits < (clearRows[bottom - maskTop + 1] - clearRows[top - maskTop]) * .85f) {
                tops[x - left] = height;
                bottoms[x - left] = -1;
            }
        }
        int wing = Math.max(2, Math.round(gap * .12f));
        int join = Math.max(2, (int) Math.ceil(gap * .4f));
        float[] centers = null;
        int slantCount = 2 * slant + 1;
        long offsetCells = (long) slantCount * span;
        long fitCells = (long) slantCount * staffRows.length;
        int[] rowOffsets = null;
        long[] fits = null;
        for (int a = left + wing; a <= right - wing; a++) {
            if (bottoms[a - left] < 0) continue;
            for (int b = a + Math.max(2, Math.round(gap * .25f));
                    b <= right - wing && b - a <= gap * .85f;
                    b++) {
                if (bottoms[b - left] < 0
                        || Math.abs(tops[a - left] - tops[b - left]) > gap * .45f
                        || Math.abs(bottoms[a - left] - bottoms[b - left]) > gap * .45f) continue;
                int top = Math.max(tops[a - left], tops[b - left]);
                int bottom = Math.min(bottoms[a - left], bottoms[b - left]);
                if (bottom - top < gap * 1.9f) continue;
                if (rowOffsets == null && offsetCells <= 65_536) {
                    rowOffsets = new int[(int) offsetCells];
                    for (int angle = 0; angle < slantCount; angle++) {
                        int dy = angle - slant;
                        for (int column = 0; column < span; column++)
                            rowOffsets[angle * span + column] =
                                    Math.round(dy * column / (float) (span - 1));
                    }
                }
                if (fits == null && fitCells <= 65_536) fits = new long[(int) fitCells];
                int bandStart = top, bandEnd = top - 1, n = 0;
                for (int y = top; y <= bottom; y++) {
                    boolean crossed = false;
                    for (int angle = 0; angle < slantCount; angle++) {
                        int fitIndex = fits == null ? 0 : (y - maskTop) * slantCount + angle;
                        long edges = fits == null ? 0 : fits[fitIndex];
                        if (edges == 0) {
                            int dy = angle - slant;
                            int offset = rowOffsets == null ? 0 : angle * span;
                            int hits = 0, total = 0, firstDark = -1, lastDark = -1;
                            for (int column = 0; column < span; column++) {
                                int rowOffset = rowOffsets == null
                                        ? Math.round(dy * column / (float) (span - 1))
                                        : rowOffsets[offset + column];
                                int yy = y + rowOffset;
                                int row = yy - maskTop;
                                if (staffRows[row]) continue;
                                total++;
                                int x = left + column;
                                int physicalY = yy + deskew[column];
                                boolean dark = inkAt(gray, width, height, x, physicalY)
                                        || !staffRows[row - 1]
                                                && inkAt(gray, width, height, x, physicalY - 1)
                                        || !staffRows[row + 1]
                                                && inkAt(gray, width, height, x, physicalY + 1);
                                if (dark) {
                                    if (hits++ == 0) firstDark = x;
                                    lastDark = x;
                                }
                            }
                            // A fit is independent of the spine pair until its two wings are checked.
                            edges = total >= Math.max(6, span * .35f) && hits >= total * .86f
                                    ? (((long) firstDark + 1) << 32) | lastDark
                                    : -1;
                            if (fits != null) fits[fitIndex] = edges;
                        }
                        if (edges > 0 && (edges >>> 32) - 1 < a && (int) edges > b) {
                            crossed = true;
                            break;
                        }
                    }
                    if (!crossed) continue;
                    // A nearby fit belongs to the same band only if every intervening row was masked.
                    if (bandEnd >= bandStart && y - bandEnd <= join
                            && clearRows[y - maskTop] == clearRows[bandEnd - maskTop + 1]) {
                        bandEnd = y;
                        continue;
                    }
                    if (bandEnd >= bandStart) {
                        float center = (bandStart + bandEnd) * .5f;
                        if (matchesBandCenter(centers, n, center, gap)) return true;
                        if (centers == null) centers = new float[hi - Math.min(lo, height) + 1];
                        centers[n++] = center;
                    }
                    bandStart = y;
                    bandEnd = y;
                }
                if (bandEnd >= bandStart
                        && matchesBandCenter(centers, n, (bandStart + bandEnd) * .5f, gap)) return true;
            }
        }
        return false;
    }

    private static boolean inkAt(byte[] gray, int width, int height, int x, int y) {
        return y >= 0 && y < height && (gray[y * width + x] & 255) < 155;
    }

    private static boolean matchesBandCenter(float[] centers, int count, float center, float gap) {
        for (int i = 0; i < count; i++) {
            float separation = center - centers[i];
            // Both fitted centers can shift by one antialiased edge pixel.
            if (separation >= gap * .5f && separation <= gap * 1.4f + 2) return true;
        }
        return false;
    }

    /** Remove only staff ink witnessed outside the accidental, retaining its crossbars. */
    private static boolean sharpStaffRule(
            byte[] gray,
            int width,
            int height,
            int left,
            int right,
            int y,
            int firstLine,
            float gap,
            int radius,
            float slope) {
        if (!rule(y, firstLine, gap, radius)) return false;
        int a = Math.round(left - gap), b = Math.round(right + gap);
        if (a < 0 || b >= width) return true;
        return ink(gray, width, height, a, y, slope) && ink(gray, width, height, b, y, slope);
    }

    /** A cut-C has a separate left bowl, white channel, and vertical cut in both halves.
     * A quarter rest's zig-zag spine and lower hook cannot provide that topology. */
    private static boolean separatedCut(
            byte[] gray,
            int width,
            int height,
            int left,
            int cut,
            float mid,
            float gap,
            float slope,
            int firstLine, boolean terminal) {
        int[] supported = new int[2], total = new int[2];
        int radius = Math.max(1, Math.round(gap * .12f));
        int channelEnd = cut - Math.max(1, Math.round(gap * .10f));
        for (int y = Math.round(mid - gap * .7f); y <= Math.round(mid + gap * .7f); y++) {
            if (rule(y, firstLine, gap, radius)) continue;
            int half = y < mid ? 0 : 1;
            total[half]++;
            if (!ink(gray, width, height, cut, y, slope)) continue;
            boolean bowl = false;
            for (int x = left; x < channelEnd; x++) {
                if (ink(gray, width, height, x, y, slope)) {
                    bowl = true;
                } else if (bowl) {
                    supported[half]++;
                    break;
                }
            }
        }
        // A compact courtesy cut can touch the inside of both bowls away from the middle.
        // Near an isolated terminal double rule, require distinct openings on both halves.
        if (terminal && supported[0] >= gap * .15f && supported[1] >= gap * .15f
                && supported[0] + supported[1] >= gap * .42f) return true;
        return total[0] > 0
                && total[1] > 0
                && supported[0] >= total[0] * .65f
                && supported[1] >= total[1] * .65f;
    }

    private static boolean precedingClef(
            byte[] labels, int width, int height, int left, int firstLine, float gap, int[] shifts) {
        int rowCount = 0, pixels = 0;
        float neededRows = gap * 3.2f, neededPixels = gap * gap;
        int lo = Math.max(0, Math.round(left - gap * 13));
        int hi = Math.max(0, Math.round(left - gap * .45f));
        for (int y = Math.round(firstLine - gap); y <= Math.round(firstLine + gap * 5); y++) {
            boolean row = false;
            for (int x = lo; x < hi; x++) {
                int yy = y + (shifts == null ? 0 : shifts[x]);
                if (yy >= 0
                        && yy < height
                        && labels[yy * width + x] == OmrMeasurePostProcessor.CLEF_OR_KEY) {
                    row = true;
                    if (pixels < neededPixels) pixels++;
                    if (pixels >= neededPixels) break;
                }
            }
            if (row) rowCount++;
            if (rowCount >= neededRows && pixels >= neededPixels) return true;
        }
        return rowCount >= neededRows && pixels >= neededPixels;
    }

    /** A circular upper terminal may enter the central window while a lower channel stays open. */
    private static boolean openChannel(
            byte[] gray,
            int width,
            int height,
            int left,
            int right,
            float mid,
            float gap,
            int firstLine,
            float slope) {
        int radius = Math.max(1, Math.round(gap * .12f));
        int x0 = Math.round(left + (right - left + 1) * .72f),
                needed = Math.max(2, (int) Math.ceil(gap * .12f));
        int clear = 0;
        float maxDark = (right - x0 + 1) * .16f;
        for (int y = Math.round(mid - gap * .30f); y <= Math.round(mid + gap * .30f); y++) {
            if (rule(y, firstLine, gap, radius)) continue;
            int dark = 0;
            for (int x = x0; x <= right; x++)
                if (ink(gray, width, height, x, y, slope) && ++dark > maxDark) break;
            if (dark <= maxDark) {
                if (++clear >= needed) return true;
            } else clear = 0;
        }
        return false;
    }

    private static int count(
            byte[] gray,
            int width,
            int height,
            float left,
            float right,
            float top,
            float bottom,
            int firstLine,
            float gap,
            float slope) {
        int n = 0, radius = Math.max(1, Math.round(gap * .12f));
        for (int y = Math.round(top); y <= Math.round(bottom); y++) {
            if (rule(y, firstLine, gap, radius)) continue;
            for (int x = Math.max(0, Math.round(left));
                    x <= Math.min(width - 1, Math.round(right));
                    x++) if (ink(gray, width, height, x, y, slope)) n++;
        }
        return n;
    }

    private static boolean rule(int y, int firstLine, float gap, int radius) {
        // Center the mask on the same discrete row used by the raster.
        for (int i = 0; i < 5; i++)
            if (Math.abs(y - Math.round(firstLine + i * gap)) <= radius) return true;
        return false;
    }

    private static boolean ink(byte[] gray, int width, int height, int x, int y, float slope) {
        int yy = y + Math.round(slope * (x - width * .5f));
        return x >= 0 && x < width && inkAt(gray, width, height, x, yy);
    }
}
