// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class CompactCameraOpeningTest {
    private static final int WIDTH = 240, HEIGHT = 210, GAP = 5;
    private static final int JOIN = 55, UPPER = 65, LOWER = 115, METER = 82;

    @Test
    public void usesTheCompactTrebleAndPairedTimeSignatureTogether() throws Exception {
        assertTrue(opening(true, true, true, 250));
        assertTrue(opening(true, true, true, 219));
        assertFalse(opening(false, true, true, 250));
        assertFalse(opening(true, false, true, 250));
        assertFalse(opening(true, true, false, 250));
    }

    @Test
    public void recoversACompactLowerStaffOnlyWhenAllThreeWindowsKeepItsFiveRows() throws Exception {
        assertTrue(opening(true, true, true, 219, true, false));
        assertFalse(opening(true, true, true, 219, true, true));
        assertFalse(opening(true, false, true, 219, true, false));
    }

    @Test
    public void qualifiesTheFirstOfSeveralLocallyProvedCompactSystems() throws Exception {
        assertTrue(projectedSystems(true, true));
        assertFalse(projectedSystems(false, true));
        assertFalse(projectedSystems(true, false));
    }

    @Test
    public void registersOneProjectedRowOnlyForAnIndependentlyShapedFour() throws Exception {
        assertTrue(pairedWithShiftedDenominator(true));
        assertFalse(pairedWithShiftedDenominator(false));
    }

    private static boolean pairedWithShiftedDenominator(boolean denominator) throws Exception {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 219);
        registrationDigit(gray, UPPER);
        registrationDigit(gray, LOWER);
        registrationDigit(gray, LOWER + 2 * GAP);
        if (denominator) registrationDigit(gray, UPPER + 2 * GAP);
        var upper = new RawStaffLineDetector.StaffLines(new int[]{UPPER, UPPER + GAP,
                UPPER + 2 * GAP + 1, UPPER + 3 * GAP, UPPER + 4 * GAP}, GAP);
        var method = CameraPaperBoundary.class.getDeclaredMethod("compactPairedFours",
                byte[].class, int.class, RawStaffLineDetector.StaffLines.class, RawStaffLineDetector.StaffLines.class,
                int.class, float.class);
        method.setAccessible(true);
        return (boolean) method.invoke(null, gray, WIDTH, upper, staff(LOWER), METER, (float) GAP);
    }

    private static void registrationDigit(byte[] gray, int top) {
        String[] shape = {
            "    XXX   ", "   X XX   ", "  X  XX   ", "  X  XX   ", " X   XX   ",
            " XXXXXXX  ", " XXXXXXX  ", "    XXX   ", "    XXX   ", "    XXX   "
        };
        for (int y = 0; y < shape.length; y++)
            for (int x = 0; x < shape[y].length(); x++)
                if (shape[y].charAt(x) == 'X')
                    gray[(top + y) * WIDTH + Math.round(METER + (x - 4.5f) * GAP * .23f)] = 77;
    }

    private static boolean projectedSystems(boolean hasFourthDigit, boolean completeLocalRails) throws Exception {
        int width = 768, height = 994, upper = 135, lower = 185;
        byte[] gray = new byte[width * height];
        Arrays.fill(gray, (byte) 250);
        // Enough row ink for projection, and too short for the full-page staff threshold.
        for (int first : new int[] {upper, lower, 245, 295, 355, 405}) {
            for (int y = first; y <= first + 4 * GAP; y += GAP)
                Arrays.fill(gray, y * width + JOIN, y * width + JOIN + 176, (byte) 170);
        }
        for (int y = upper; y <= lower + 4 * GAP; y++)
            Arrays.fill(gray, y * width + JOIN, y * width + JOIN + 2, (byte) 65);
        for (int y = upper - 6; y <= upper + 27; y++) {
            int x = y < upper + 4 ? 71 : y < upper + 21 ? 70 : 68;
            Arrays.fill(gray, y * width + x, y * width + x + 4, (byte) 58);
        }
        for (int y = upper + 8; y <= upper + 17; y++)
            Arrays.fill(gray, y * width + 66, y * width + 75, (byte) 58);
        digit(gray, width, upper);
        digit(gray, width, upper + 2 * GAP);
        digit(gray, width, lower);
        if (hasFourthDigit) digit(gray, width, lower + 2 * GAP);
        if (!completeLocalRails)
            Arrays.fill(gray, (lower + 2 * GAP) * width + 157, (lower + 2 * GAP) * width + 188, (byte) 250);

        var frame = CameraPerspective.checkedCorners(new CameraPerspective.Point(0, 0),
                new CameraPerspective.Point(1, 0), new CameraPerspective.Point(1, 1), new CameraPerspective.Point(0, 1));
        var method = CameraPaperBoundary.class.getDeclaredMethod("hasPrintedOpening",
                CameraPerspective.class, byte[].class, int.class, int.class, int.class, boolean.class, boolean.class);
        method.setAccessible(true);
        return (boolean) method.invoke(null, frame, gray, width, height, 0, true, false);
    }

    private static boolean opening(boolean treble, boolean fourthDigit, boolean joined, int paper) throws Exception {
        return opening(treble, fourthDigit, joined, paper, false, false);
    }

    private static boolean opening(boolean treble, boolean fourthDigit, boolean joined, int paper,
            boolean lowerMissingFromPageScan, boolean interruptedLowerRail) throws Exception {
        byte[] gray = new byte[WIDTH * HEIGHT], ink = new byte[gray.length];
        Arrays.fill(gray, (byte) paper);
        for (int first : new int[]{UPPER, LOWER}) {
            for (int y = first; y <= first + 4 * GAP; y += GAP)
                row(gray, y, JOIN, 221, (int) (paper * .76));
            digit(gray, first);
            if (first == UPPER || fourthDigit) digit(gray, first + 2 * GAP);
        }
        if (joined)
            for (int y = UPPER; y <= LOWER + 4 * GAP; y++)
                row(gray, y, JOIN, JOIN + 2, 95);
        if (treble) {
            for (int y = UPPER - 6; y <= UPPER + 27; y++) {
                int x = y < UPPER + 4 ? 71 : y < UPPER + 21 ? 70 : 68;
                row(gray, y, x, x + 4, 67);
            }
            for (int y = UPPER + 8; y <= UPPER + 17; y++)
                row(gray, y, 66, 75, 67);
        }
        if (interruptedLowerRail) row(gray, LOWER + 2 * GAP, 157, 193, paper);
        for (int i = 0; i < gray.length; i++) ink[i] = (byte) ((gray[i] & 255) < paper * .86 ? 0 : 255);
        var method = CameraPaperBoundary.class.getDeclaredMethod("hasCompactGrandStaffOpening",
                byte[].class, byte[].class, int.class, int.class,
                RawStaffLineDetector.StaffLines.class, RawStaffLineDetector.StaffLines.class);
        method.setAccessible(true);
        return (boolean) method.invoke(null, gray, ink, WIDTH, HEIGHT, staff(UPPER),
                lowerMissingFromPageScan ? null : staff(LOWER));
    }

    private static RawStaffLineDetector.StaffLines staff(int first) {
        return new RawStaffLineDetector.StaffLines(new int[] {first, first + GAP, first + 2 * GAP,
                first + 3 * GAP, first + 4 * GAP}, GAP);
    }

    private static void digit(byte[] gray, int top) {
        digit(gray, WIDTH, top);
    }

    private static void digit(byte[] gray, int width, int top) {
        String[] shape = {
            "    XX    ", "    XX    ", "    XXX   ", "   XXXX   ", "   XXXX   ",
            "  XXXXXX  ", "  XXXXX   ", "   XXXX   ", "    XXX   ", "    XXX   "
        };
        for (int y = 0; y < shape.length; y++)
            for (int x = 0; x < shape[y].length(); x++)
                if (shape[y].charAt(x) == 'X')
                    gray[(top + y) * width + Math.round(METER + (x - 4.5f) * GAP * .23f)] = 77;
    }

    private static void row(byte[] gray, int y, int start, int end, int value) {
        Arrays.fill(gray, y * WIDTH + start, y * WIDTH + end, (byte) value);
    }
}
