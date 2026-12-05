// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReframedOpeningFiveSharpsTest {
    private static final int WIDTH = 430, HEIGHT = 555, GAP = 21, EDGE = 315;
    private static final int UPPER = 238, LOWER = 460;
    private static final int[] TREBLE = {8, 5, 9, 6, 3}, BASS = {6, 3, 7, 4, 8};
    private static final List<ReframedOpeningFiveSharps.Glyph> METER = List.of(
            meterBox(UPPER, 1), meterBox(UPPER, 3), meterBox(LOWER, 1), meterBox(LOWER, 3));

    @Test
    public void recoversBothSignaturesAfterRefittingTheFiveRules() {
        byte[] page = page(0);
        assertTrue(proves(page, page.clone(), METER));
    }

    @Test
    public void rejectsAnAbsentFifthSharpOnEitherPlane() {
        assertFalse(proves(page(0), page(1), METER));
    }

    @Test
    public void rejectsANaturalInPlaceOfTheFifthSharp() {
        byte[] page = page(2);
        assertFalse(proves(page, page.clone(), METER));
    }

    @Test
    public void rejectsASharpOnTheWrongStaffPitch() {
        byte[] page = page(3);
        assertFalse(proves(page, page.clone(), METER));
    }

    @Test
    public void requiresBothPrintedMeterCopies() {
        byte[] page = page(0);
        assertFalse(proves(page, page.clone(), METER.subList(0, 3)));
    }

    @Test
    public void aVisibleSixthSharpPreventsFiveSharpRecovery() {
        byte[] page = page(0);
        sharp(page, 314, Math.round(UPPER - 7 * GAP * .5f), false);
        assertFalse(proves(page, page.clone(), METER));
    }

    @Test
    public void refittingAtTheImageEdgeDoesNotSampleOffThePage() {
        byte[] page = new byte[WIDTH * HEIGHT];
        Arrays.fill(page, (byte) 246);
        assertNull(ReframedOpeningFiveSharps.frame(page, page, WIDTH, HEIGHT, EDGE, 98, 16));
    }

    private static boolean proves(byte[] gray, byte[] raw, List<ReframedOpeningFiveSharps.Glyph> meter) {
        return ReframedOpeningFiveSharps.proves(gray, raw, WIDTH, HEIGHT, EDGE,
                UPPER + GAP, LOWER + GAP, GAP, meter);
    }

    private static byte[] page(int damaged) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 246);
        for (int staff : new int[] {UPPER, LOWER})
            for (int line = 0; line < 5; line++)
                Arrays.fill(gray, (staff - line * GAP) * WIDTH + 159,
                        (staff - line * GAP) * WIDTH + 383, (byte) 149);
        for (int i = 0; i < TREBLE.length; i++) {
            sharp(gray, 219 + i * 19, Math.round(UPPER - TREBLE[i] * GAP * .5f), false);
            if (i != 4 || damaged != 1) {
                int y = Math.round(LOWER - BASS[i] * GAP * .5f);
                sharp(gray, 219 + i * 19, y + (i == 4 && damaged == 3 ? GAP : 0),
                        i == 4 && damaged == 2);
            }
        }
        for (int i = 0; i < METER.size(); i++) drawMeter(gray, METER.get(i), i % 2 == 0);
        return gray;
    }

    private static void sharp(byte[] gray, int x, int y, boolean natural) {
        int span = natural ? 5 : 8;
        for (int d = -span; d <= span; d++) {
            int shift = Math.round(d * .5f);
            for (int bar : new int[] {y - 8, y + 8})
                for (int thick = -1; thick <= 1; thick++)
                    gray[(bar - shift + thick) * WIDTH + x + d] = 50;
        }
        for (int dy = natural ? -25 : -15; dy <= (natural ? 10 : 23); dy++)
            gray[(y + dy) * WIDTH + x - 5] = 54;
        for (int dy = natural ? -9 : -25; dy <= (natural ? 23 : 14); dy++)
            gray[(y + dy) * WIDTH + x + 5] = 54;
    }

    private static ReframedOpeningFiveSharps.Glyph meterBox(int bottom, int phase) {
        int y = bottom - (4 - phase) * GAP;
        return new ReframedOpeningFiveSharps.Glyph(320, y - 16, 342, y + 16, 420);
    }

    private static void drawMeter(byte[] gray, ReframedOpeningFiveSharps.Glyph box, boolean upper) {
        for (int y = box.top(); y <= box.bottom(); y++)
            for (int x = box.left(); x <= box.right(); x++) {
                int row = y - box.top(), col = x - box.left();
                boolean paint = upper
                        ? row < 5 && col > 3 || row > 25 || col + row / 2 >= 19 && row < 23
                        : col >= 14 || row >= 17 && row <= 24 || col <= 6 && row <= 22;
                if (paint) gray[y * WIDTH + x] = 37;
            }
    }
}
