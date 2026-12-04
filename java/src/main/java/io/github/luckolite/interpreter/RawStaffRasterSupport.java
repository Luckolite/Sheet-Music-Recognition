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
}
