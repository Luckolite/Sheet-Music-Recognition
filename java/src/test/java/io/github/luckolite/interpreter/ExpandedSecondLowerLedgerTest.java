// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class ExpandedSecondLowerLedgerTest {
    private static final int WIDTH = 150, HEIGHT = 180, CY = 130;
    private static final float BOTTOM = 80, GAP = 20;

    @Test
    public void recognizesOvalOnSecondLedgerWithExpandedSpacing() throws Exception {
        byte[] decoder = page(104, CY), source = page(104, CY + 1);
        assertTrue(proves(decoder, source));
    }

    @Test
    public void preservesSpaceWhenThereIsNoLedgerThroughTheOval() throws Exception {
        byte[] source = page(104, 120);
        assertFalse(proves(source, source));
    }

    @Test
    public void ignoresBeamAndRequiresTheOriginalInk() throws Exception {
        byte[] decoder = page(104, CY), source = page(104, CY + 6);
        assertFalse(proves(decoder, source));
        line(decoder, 24, 126, CY);
        assertFalse(proves(decoder, decoder));
    }

    @Test
    public void interveningPrintedLedgerProtectsTheThirdLine() throws Exception {
        byte[] page = page(103, CY);
        line(page, 54, 96, 116);
        assertFalse(proves(page, page));
    }

    @Test
    public void shortenedInnerWingNeedsTheSameCompleteRuleInOriginalInk() throws Exception {
        byte[] source = page(104, CY);
        byte[] shortened = source.clone();
        for (int y = 103; y <= 105; y++)
            Arrays.fill(shortened, y * WIDTH + 54, y * WIDTH + 64, (byte) 255);
        assertTrue(proves(shortened, source));
        assertFalse(proves(shortened, shortened));

        byte[] displaced = page(109, CY);
        assertFalse(proves(shortened, displaced));
    }

    @Test
    public void barlineDoesNotPreventRecognitionWhenTheShortInnerRowMeetsItsNeighbor() throws Exception {
        byte[] decoder = page(104, CY), source = page(103, CY + 1);
        line(decoder, 23, 59, 104);
        line(source, 23, 59, 103);
        barline(decoder);
        barline(source);
        assertTrue(proves(decoder, source));

        byte[] withoutBarline = page(103, CY + 1);
        line(withoutBarline, 23, 59, 103);
        assertFalse(proves(decoder, withoutBarline));

        byte[] withoutInner = page(103, CY + 1);
        for (int y = 102; y <= 104; y++)
            Arrays.fill(withoutInner, y * WIDTH + 60, y * WIDTH + 88, (byte) 255);
        line(withoutInner, 23, 59, 103);
        barline(withoutInner);
        assertFalse(proves(decoder, withoutInner));
    }

    private static void barline(byte[] page) {
        for (int y = 53; y <= 158; y++) page[y * WIDTH + 88] = 35;
    }

    private static boolean proves(byte[] decoder, byte[] source) throws Exception {
        Class<?> component = Arrays.stream(OmrScoreInterpreter.class.getDeclaredClasses())
                .filter(type -> type.getSimpleName().equals("Component")).findFirst().orElseThrow();
        var constructor = component.getDeclaredConstructors()[0];
        constructor.setAccessible(true);
        var head = constructor.newInstance(270, 65, 85, CY - 9, CY + 9, 75f, (float) CY);
        var method = OmrScoreInterpreter.class.getDeclaredMethod("expandedSecondLowerLedger",
                byte[].class, byte[].class, int.class, int.class, component, float.class, float.class, int.class);
        method.setAccessible(true);
        return (boolean) method.invoke(null, decoder, source, WIDTH, HEIGHT, head, BOTTOM, GAP, -5);
    }

    private static byte[] page(int inner, int outer) {
        byte[] page = new byte[WIDTH * HEIGHT];
        Arrays.fill(page, (byte) 255);
        line(page, 54, 96, inner);
        line(page, 54, 96, outer);
        for (int y = CY - 9; y <= CY + 9; y++) {
            for (int x = 65; x <= 85; x++) {
                if (Math.pow((x - 75) / 10.5, 2) + Math.pow((y - CY) / 9.2, 2) <= 1)
                    page[y * WIDTH + x] = 15;
            }
        }
        return page;
    }

    private static void line(byte[] page, int left, int right, int row) {
        for (int y = row - 1; y <= row + 1; y++)
            Arrays.fill(page, y * WIDTH + left, y * WIDTH + right + 1, (byte) 35);
    }
}
