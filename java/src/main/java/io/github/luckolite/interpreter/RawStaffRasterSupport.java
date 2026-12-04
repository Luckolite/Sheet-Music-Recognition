// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.RawStaffLineDetector.StaffLines;
import java.util.List;

import static io.github.luckolite.interpreter.RawStaffLineDetector.BRIGHT_LOW_BITS;
import static io.github.luckolite.interpreter.RawStaffLineDetector.BYTE_HIGH_BITS;
import static io.github.luckolite.interpreter.RawStaffLineDetector.DARK;

/** Raw raster support for thin and isolated staff rails. */
final class RawStaffRasterSupport {
    private RawStaffRasterSupport() {}

    static long darkLanes(long word) {
        // Set each high bit before subtracting so no byte can borrow from its neighbor.
        return ~(((word | BYTE_HIGH_BITS) - BRIGHT_LOW_BITS) & word) & BYTE_HIGH_BITS;
    }

    /** Count supported columns in an eight-column window around a predicted rule. */
    static int darkColumns(byte[] gray, int at, int stride, int rows) {
        long ink = 0;
        for (int i = 0; i < rows && ink != BYTE_HIGH_BITS; i++, at += stride)
            ink |= RawStaffLineDetector.darkPixels(gray, at);
        return Long.bitCount(ink);
    }

    /** A dark peak bounded by paper on both sides belongs to the measured thin band. */
    static boolean peakHasThinSupport(byte[] gray, int width, int peak, int above, int below,
            float required) {
        int hits = 0, x = 0;
        for (; x <= width - Long.BYTES; x += Long.BYTES) {
            long dark = RawStaffLineDetector.darkPixels(gray, peak + x);
            if (above >= 0) dark &= ~RawStaffLineDetector.darkPixels(gray, above + x);
            if (below >= 0) dark &= ~RawStaffLineDetector.darkPixels(gray, below + x);
            hits += Long.bitCount(dark);
            if (hits >= required) return true;
            if (hits + (width - x - Long.BYTES) < required) return false;
        }
        for (; x < width; x++)
            if ((gray[peak + x] & 255) <= DARK
                    && (above < 0 || (gray[above + x] & 255) > DARK)
                    && (below < 0 || (gray[below + x] & 255) > DARK)) hits++;
        return hits >= required;
    }

    /** Count pixels in short vertical runs, clipping each run at the strip boundaries. */
    static int[] thinRowStrength(byte[] gray, int offset, int stride, int width, int height,
            int maximumThickness) {
        int[] strength = new int[height];
        long[] ink = new long[height];
        int x = 0;
        for (; x <= width - Long.BYTES; x += Long.BYTES) {
            for (int y = 0, at = offset + x; y < height; y++, at += stride)
                ink[y] = RawStaffLineDetector.darkPixels(gray, at);
            long thick = 0;
            for (int y = 0; y < height; y++) {
                long row = ink[y];
                thick &= row;
                if (y < height - maximumThickness) {
                    long continuing = row & ~thick;
                    for (int i = 1; continuing != 0 && i <= maximumThickness; i++)
                        continuing &= ink[y + i];
                    thick |= continuing;
                }
                strength[y] += Long.bitCount(row & ~thick);
            }
        }
        for (; x < width; x++) {
            int start = 0;
            for (int y = 0; y <= height; y++) {
                if (y < height && (gray[offset + y * stride + x] & 255) <= DARK) continue;
                if (y - start <= maximumThickness)
                    for (int row = start; row < y; row++) strength[row]++;
                start = y + 1;
            }
        }
        return strength;
    }

    static boolean corroboratedLargerStaff(
            StaffLines staff, List<StaffLines> candidates, float median, byte[] gray, int width) {
        if (staff.gap() <= median * 1.47f || !widePrintedStaff(staff, gray, width)) return false;
        for (StaffLines peer : candidates) {
            if (peer == staff || peer.gap() <= median * 1.47f
                    || Math.abs(peer.gap() - staff.gap()) > staff.gap() * .10f) continue;
            float separation = Math.max(peer.top() - staff.bottom(), staff.top() - peer.bottom());
            if (separation > staff.gap() * 4 && widePrintedStaff(peer, gray, width)) return true;
        }
        return false;
    }

    private static boolean widePrintedStaff(StaffLines staff, byte[] gray, int width) {
        int scanWidth = width / 4;
        int minimum = Math.round(scanWidth * .80f);
        for (int row : staff.rows()) {
            int left = row * width + width / 8;
            int right = row * width + width * 5 / 8;
            if (RawStaffLineDetector.countDarkRow(gray, left, scanWidth) < minimum
                    || RawStaffLineDetector.countDarkRow(gray, right, scanWidth) < minimum) return false;
        }
        return true;
    }

    /** Distributed local variation supplies positive image-texture evidence, not just missing rules. */
    static boolean hasBackgroundTexture(
            StaffLines staff, byte[] gray, int width, int height) {
        int size = Math.max(4, Math.round(staff.gap()));
        if (StaffRasterSourcePolicy.SHORT_CIRCUIT_RULE_PROOFS) {
            int top = Math.max(0, staff.top()), lastY = Math.min(staff.bottom(), height - size);
            if (top > lastY || size > width) return false;
            int stride = size <= width / 2 ? size * 2 : width;
            int total = (1 + (lastY - top) / size) * (1 + (width - size) / stride);
            int required = Math.max(16, (int) Math.ceil(total * .2));
            if (total < required) return false;
            int count = size * size, remaining = total, textured = 0;
            for (int y = top; y <= lastY; y += size)
                for (int x = 0; x <= width - size; x += stride) {
                    long sum = 0, squares = 0;
                    for (int yy = y; yy < y + size; yy++) {
                        int start = yy * width + x;
                        for (int p = start, end = start + size; p < end; p++) {
                            int value = gray[p] & 255;
                            sum += value;
                            squares += (long) value * value;
                        }
                    }
                    double mean = sum / (double) count;
                    if (squares / (double) count - mean * mean > 25 && ++textured >= required)
                        return true;
                    if (textured + --remaining < required) return false;
                }
            return false;
        } else {
            int total = 0, textured = 0;
            for (int y = Math.max(0, staff.top()); y <= staff.bottom() && y + size <= height; y += size)
                for (int x = 0; x + size <= width; x += size * 2) {
                    long sum = 0, squares = 0;
                    int count = size * size;
                    for (int yy = y; yy < y + size; yy++)
                        for (int xx = x; xx < x + size; xx++) {
                            int value = gray[yy * width + xx] & 255;
                            sum += value;
                            squares += (long) value * value;
                        }
                    double mean = sum / (double) count;
                    if (squares / (double) count - mean * mean > 25) textured++;
                    total++;
                }
            return textured >= 16 && textured >= total * .2;
        }
    }

    /** Parallel local contrast preserves faint or short rules without treating unrelated texture as a staff. */
    static boolean hasLocalContrastedRule(
            StaffLines staff, byte[] gray, int width, int height) {
        int radius = Math.max(1, Math.round(staff.gap() * .35f)),
                flank = Math.max(2, Math.round(staff.gap() * .35f));
        if (StaffRasterSourcePolicy.SHORT_CIRCUIT_RULE_PROOFS) {
            int[] rows = staff.rows();
            int[] starts = new int[rows.length], ends = new int[rows.length];
            for (int i = 0; i < rows.length; i++) {
                starts[i] = Math.max(flank, rows[i] - radius);
                ends[i] = Math.min(height - flank - 1, rows[i] + radius);
            }
            int minimumCount = Math.max(24, Math.round(staff.gap() * 4));
            int minimumRunThree = Math.max(12, Math.round(staff.gap() * 8));
            int minimumRunFour = Math.max(12, Math.round(staff.gap() * 3));
            int countThree = 0, runThree = 0, countFour = 0, runFour = 0;
            boolean hasRunThree = false, hasRunFour = false;
            for (int x = 0; x < width; x++) {
                int hits = 0;
                for (int i = 0; i < rows.length && hits + rows.length - i >= 3; i++) {
                    for (int y = starts[i]; y <= ends[i]; y++) {
                        int value = gray[y * width + x] & 255;
                        if ((gray[(y - flank) * width + x] & 255) >= value + 4
                                && (gray[(y + flank) * width + x] & 255) >= value + 4) {
                            hits++;
                            break;
                        }
                    }
                }
                if (hits >= 3) {
                    countThree++;
                    if (++runThree >= minimumRunThree) hasRunThree = true;
                    if (countThree >= minimumCount && hasRunThree) return true;
                } else runThree = 0;
                if (hits >= 4) {
                    countFour++;
                    if (++runFour >= minimumRunFour) hasRunFour = true;
                    if (countFour >= minimumCount && hasRunFour) return true;
                } else runFour = 0;
            }
            return false;
        } else {
            int[] hits = new int[width];
            for (int row : staff.rows())
                for (int x = 0; x < width; x++) {
                    for (int y = Math.max(flank, row - radius);
                            y <= Math.min(height - flank - 1, row + radius);
                            y++) {
                        int value = gray[y * width + x] & 255;
                        if ((gray[(y - flank) * width + x] & 255) >= value + 4
                                && (gray[(y + flank) * width + x] & 255) >= value + 4) {
                            hits[x]++;
                            break;
                        }
                    }
                }
            for (int minimum : new int[] {3, 4}) {
                int count = 0, run = 0, longest = 0;
                for (int n : hits)
                    if (n >= minimum) {
                        count++;
                        longest = Math.max(longest, ++run);
                    } else run = 0;
                if (count >= Math.max(24, Math.round(staff.gap() * 4))
                        && longest >= Math.max(12, Math.round(staff.gap() * (minimum == 3 ? 8 : 3))))
                    return true;
            }
            return false;
        }
    }

    /** The snapped deskew can move a continuous thin rule between adjacent rows. */
    static boolean steppedPrintedRule(byte[] gray, int width, int height, int center,
            int flank, int minimum, int minimumRun) {
        if (center <= flank || center >= height - flank - 1) return false;
        int above = flank * width;
        int run = 0;
        boolean continuous = false;
        int first = (center - 1) * width, last = first + 2 * width;
        for (int x = 0; x < width; x++) {
            boolean supported = false;
            for (int at = first + x; at <= last + x; at += width) {
                int ink = gray[at] & 255;
                if (ink <= DARK && (gray[at - above] & 255) >= ink + 12
                        && (gray[at + above] & 255) >= ink + 12) {
                    supported = true;
                    break;
                }
            }
            if (supported) {
                minimum--;
                if (++run >= minimumRun) continuous = true;
                if (minimum <= 0 && continuous) return true;
            } else run = 0;
        }
        return false;
    }
}
