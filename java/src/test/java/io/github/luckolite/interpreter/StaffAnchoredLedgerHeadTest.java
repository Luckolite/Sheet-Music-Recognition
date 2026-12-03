// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class StaffAnchoredLedgerHeadTest {
    private static final int WIDTH = 166, HEIGHT = 212, STEM = 64;
    private static final int LEFT = 64, RIGHT = 82, TOP = 45, BOTTOM = 62;

    @Test
    public void shortLedgerRulesAndFadedShaftOwnTheHead() throws Exception {
        Page page = new Page();
        assertTrue(page.proves());
    }

    @Test
    public void attachedShaftWithoutTheOuterLedgerCannotOwnTheHead() throws Exception {
        Page page = new Page();
        page.erase(60, 61, 88, 63);
        assertFalse(page.proves());
    }

    @Test
    public void modelShaftCannotInventMissingSourceInk() throws Exception {
        Page page = new Page();
        for (int y = 87; y <= 113; y++)
            Arrays.fill(page.original, y * WIDTH + STEM - 2, y * WIDTH + STEM + 3, (byte) 232);
        assertFalse(page.proves());
    }

    @Test
    public void longRuleCannotSubstituteForAShortLedger() throws Exception {
        Page page = new Page();
        page.draw(9, 61, WIDTH - 10, 63, 55);
        assertFalse(page.proves());
    }

    private static final class Page {
        final byte[] labels = new byte[WIDTH * HEIGHT];
        final byte[] gray = new byte[WIDTH * HEIGHT];
        final byte[] original = new byte[WIDTH * HEIGHT];

        Page() {
            Arrays.fill(gray, (byte) 250);
            Arrays.fill(original, (byte) 232);
            draw(59, 61, 87, 63, 55);
            draw(59, 79, 87, 81, 62);
            draw(STEM, 54, STEM + 1, 132, 84);
            for (int y = 54; y <= 132; y++) {
                labels[y * WIDTH + STEM] = OmrMeasurePostProcessor.STEM_OR_REST;
                if (y % 15 < 5) {
                    gray[y * WIDTH + STEM] = (byte) 208;
                    original[y * WIDTH + STEM] = (byte) 204;
                    gray[y * WIDTH + STEM + 1] = (byte) 211;
                    original[y * WIDTH + STEM + 1] = (byte) 207;
                }
            }
            for (int y = TOP; y <= BOTTOM; y++) {
                for (int x = LEFT; x <= RIGHT; x++) {
                    if (Math.pow((x - 73) / 9.5, 2) + Math.pow((y - 53) / 8.7, 2) < 1)
                        draw(x, y, x, y, 18);
                }
            }
        }

        void draw(int left, int top, int right, int bottom, int value) {
            for (int y = top; y <= bottom; y++) {
                Arrays.fill(gray, y * WIDTH + left, y * WIDTH + right + 1, (byte) value);
                Arrays.fill(original, y * WIDTH + left, y * WIDTH + right + 1, (byte) value);
            }
        }

        void erase(int left, int top, int right, int bottom) {
            draw(left, top, right, bottom, 250);
        }

        boolean proves() throws Exception {
            Class<?> interpreter = OmrScoreInterpreter.class;
            Class<?> component = nested(interpreter, "Component"), staffClass = nested(interpreter, "Staff");
            var c = component.getDeclaredConstructors()[0];
            c.setAccessible(true);
            Object head = c.newInstance(260, LEFT, RIGHT, TOP, BOTTOM, 73f, 53f);
            var staffConstructor = staffClass.getDeclaredConstructor(float.class, float.class, float.class);
            staffConstructor.setAccessible(true);
            Object staff = staffConstructor.newInstance(98f, 170f, 18f);
            var count = staffClass.getDeclaredField("count");
            count.setAccessible(true);
            count.setInt(staff, 2);
            var method = interpreter.getDeclaredMethod("fixedPhaseUpperLedgerShaft",
                    byte[].class, byte[].class, byte[].class, int.class, int.class, component, staffClass, staffClass);
            method.setAccessible(true);
            return (boolean) method.invoke(null, labels, gray, original, WIDTH, HEIGHT, head, staff, staff);
        }
    }

    private static Class<?> nested(Class<?> outer, String name) {
        return Arrays.stream(outer.getDeclaredClasses()).filter(type -> type.getSimpleName().equals(name))
                .findFirst().orElseThrow();
    }
}
