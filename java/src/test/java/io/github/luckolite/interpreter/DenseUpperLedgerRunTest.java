// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class DenseUpperLedgerRunTest {
    private static final int WIDTH = 280, HEIGHT = 235, GAP = 20, BOTTOM = 145, PAD = 24;

    @Test
    public void completeFourRailRunOwnsItsDisplacedHighHead() throws Exception {
        Page page = new Page();
        assertEquals(13, page.read());
    }

    @Test
    public void removingOneRailOnEitherSideCannotProveTheFourthBeam() throws Exception {
        Page left = new Page();
        left.erase(112, 166, 125, 174);
        assertEquals(0, left.read());
        Page right = new Page();
        right.erase(133, 166, 142, 174);
        assertEquals(0, right.read());
    }

    @Test
    public void ledgerWingAndShaftAttachmentMustSurviveInOriginalInk() throws Exception {
        Page ledger = new Page();
        ledger.erase(119, 21, 125, 29);
        ledger.erase(145, 21, 151, 29);
        assertEquals(0, ledger.read());
        Page shaft = new Page();
        shaft.erase(123, 117, 130, 135);
        assertEquals(0, shaft.read());
    }

    private static final class Page {
        final byte[] labels = new byte[WIDTH * HEIGHT];
        final byte[] prepared = new byte[WIDTH * HEIGHT];
        final byte[] source = new byte[WIDTH * HEIGHT];

        Page() {
            Arrays.fill(prepared, (byte) 255);
            Arrays.fill(source, (byte) 232);
            for (int y = BOTTOM - 4 * GAP; y <= BOTTOM; y += GAP)
                for (int x = 12; x < WIDTH - 12; x++) ink(x, y, 4);
            head(115, 25);
            head(135, 15);
            head(155, 25);
            for (int y = 136; y < 185; y += 15)
                for (int row = y; row < y + 9; row++)
                    for (int x = 107; x <= 149; x++) ink(x, row, 5);
        }

        private void head(int center, int y) {
            for (int row : new int[]{25, 45})
                for (int yy = row - 1; yy <= row + 1; yy++)
                    for (int x = center - 15; x <= center + 15; x++) ink(x, yy, 5);
            for (int yy = y; yy <= 139; yy++) {
                ink(center - 8, yy, 1);
                ink(center - 7, yy, 1);
            }
            for (int dy = -9; dy <= 9; dy++)
                for (int dx = -10; dx <= 10; dx++) {
                    float tilt = dy + .4f * dx;
                    if (dx * dx / 89f + tilt * tilt / 72f <= 1f) ink(center + dx, y + dy, 2);
                }
        }

        private void ink(int x, int y, int label) {
            int at = (y + PAD) * WIDTH + x;
            labels[at] = (byte) label;
            prepared[at] = 10;
            source[at] = 96;
        }

        void erase(int left, int top, int right, int bottom) {
            for (int y = top; y <= bottom; y++)
                Arrays.fill(source, (y + PAD) * WIDTH + left, (y + PAD) * WIDTH + right + 1, (byte) 232);
        }

        int read() throws Exception {
            Class<?> component = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
            var constructor = component.getDeclaredConstructors()[0];
            constructor.setAccessible(true);
            var left = constructor.newInstance(205, 107, 123, 18 + PAD, 32 + PAD, 115f, 25f + PAD);
            var middle = constructor.newInstance(205, 127, 143, 8 + PAD, 22 + PAD, 135f, 15f + PAD);
            var right = constructor.newInstance(205, 147, 163, 18 + PAD, 32 + PAD, 155f, 25f + PAD);
            var staff = new OmrScoreInterpreter.Staff(65 + PAD, BOTTOM + PAD, GAP);
            staff.count = 2;
            Method proof = OmrScoreInterpreter.class.getDeclaredMethod(
                    "denseUpperLedgerRun", byte[].class, byte[].class, byte[].class, int.class, int.class,
                    component, OmrScoreInterpreter.Staff.class, OmrScoreInterpreter.Staff.class, List.class);
            proof.setAccessible(true);
            return (int) proof.invoke(null, labels, prepared, source, WIDTH, HEIGHT, middle, staff, staff,
                    List.of(left, middle, right));
        }
    }
}
