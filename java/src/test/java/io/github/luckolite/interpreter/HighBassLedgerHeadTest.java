// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class HighBassLedgerHeadTest {
    private static final int WIDTH = 214, HEIGHT = 205, X = 90, TOP = 130, GAP = 17;

    @Test
    public void fourthLedgerThroughTheOvalReadsAsTheLine() throws Exception {
        byte[] ink = page(62, true, true);
        assertEquals(16, pitch(ink, ink.clone(), 62));
    }

    @Test
    public void intactTrioAndNoFourthLedgerReadAsTheSpace() throws Exception {
        byte[] ink = page(68, false, true);
        assertEquals(15, pitch(ink, ink.clone(), 68));
    }

    @Test
    public void missingOriginalThirdLedgerCannotBeFilledFromThePreparedPlane() throws Exception {
        byte[] prepared = page(68, false, true);
        byte[] original = prepared.clone();
        for (int y = 78; y <= 80; y++)
            Arrays.fill(original, y * WIDTH + X - 18, y * WIDTH + X + 19, (byte) 255);
        assertEquals(0, pitch(prepared, original, 68));
    }

    @Test
    public void onePlaneFourthLedgerDoesNotAuthorizeTheSpace() throws Exception {
        assertEquals(0, pitch(page(68, false, true), page(68, true, true), 68));
    }

    @Test
    public void printedShaftMustReachTheBassStaff() throws Exception {
        assertEquals(0, pitch(page(68, false, true), page(68, false, false), 68));
    }

    @Test
    public void thirdLedgerThroughTheOvalReadsAsTheBassLine() throws Exception {
        byte[] ink = page(79, false, true);
        assertEquals(14, pitch(ink, ink.clone(), 79));
        assertEquals(0, pitch(page(84, false, true), page(84, false, true), 84));
    }

    @Test
    public void thirdBassLedgerRequiresItsOwnShaftAndPrintedWing() throws Exception {
        byte[] prepared = page(79, false, true);
        byte[] original = prepared.clone();
        for (int y = 78; y <= 80; y++) {
            Arrays.fill(original, y * WIDTH + X - 17, y * WIDTH + X - 10, (byte) 255);
            Arrays.fill(original, y * WIDTH + X + 11, y * WIDTH + X + 18, (byte) 255);
        }
        assertEquals(0, pitch(prepared, original, 79));
        assertEquals(0, pitch(prepared, page(79, false, false), 79));
    }

    private static byte[] page(int centerY, boolean fourth, boolean fullShaft) {
        byte[] ink = new byte[WIDTH * HEIGHT];
        Arrays.fill(ink, (byte) 255);
        for (int y = centerY - 8; y <= centerY + 8; y++)
            for (int x = X - 10; x <= X + 10; x++)
                if ((y - centerY) * (y - centerY) * 100 + (x - X) * (x - X) * 64 <= 6400)
                    ink[y * WIDTH + x] = 0;
        for (int lane = 1; lane <= (fourth ? 4 : 3); lane++) {
            int row = TOP - lane * GAP;
            for (int y = row - 1; y <= row + 1; y++)
                Arrays.fill(ink, y * WIDTH + X - 16, y * WIDTH + X + 17, (byte) 0);
        }
        for (int y = centerY; y <= (fullShaft ? 181 : 116); y++)
            Arrays.fill(ink, y * WIDTH + X - 10, y * WIDTH + X - 7, (byte) 0);
        return ink;
    }

    private static int pitch(byte[] gray, byte[] original, int centerY) throws Exception {
        Class<?> component = Arrays.stream(OmrScoreInterpreter.class.getDeclaredClasses())
                .filter(type -> type.getSimpleName().equals("Component")).findFirst().orElseThrow();
        var bounds = component.getDeclaredConstructor(
                int.class, int.class, int.class, int.class, int.class, float.class, float.class);
        bounds.setAccessible(true);
        Object head = bounds.newInstance(275, X - 10, X + 10, centerY - 8, centerY + 8,
                (float) X, (float) centerY);
        var method = OmrScoreInterpreter.class.getDeclaredMethod("highBassLedgerStep", byte[].class,
                byte[].class, int.class, int.class, component, float.class, float.class);
        method.setAccessible(true);
        return (int) method.invoke(null, gray, original, WIDTH, HEIGHT, head, (float) TOP, (float) GAP);
    }
}
