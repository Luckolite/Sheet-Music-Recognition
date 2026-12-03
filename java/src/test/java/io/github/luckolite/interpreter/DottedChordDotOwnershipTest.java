// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

/** Original round dot between staff rules beside a verified chord shaft. */
public class DottedChordDotOwnershipTest {
    private static final int W = 160, H = 132, X = 90, Y = 65, GAP = 20;
    private static final int SHAFT = 75;

    private static byte[] page(boolean dot, boolean independentInk) {
        var gray = new byte[W * H];
        Arrays.fill(gray, (byte) 255);
        for (int line : new int[]{54, 74})
            for (int y = line; y <= line + 2; y++)
                Arrays.fill(gray, y * W + 42, y * W + 126, (byte) 0);
        for (int y = 50; y <= 84; y++)
            Arrays.fill(gray, y * W + SHAFT - 1, y * W + SHAFT + 2, (byte) 0);
        if (dot)
            for (int y = -5; y <= 5; y++)
                for (int x = -5; x <= 5; x++)
                    if (x * x + y * y <= 25) gray[(Y + y) * W + X + x] = 0;
        if (independentInk)
            for (int y = 58; y <= 72; y++) gray[y * W + 80] = 0;
        return gray;
    }

    private static boolean claimsOnlyDot(byte[] gray) throws ReflectiveOperationException {
        Class<?> component = Arrays.stream(OmrScoreInterpreter.class.getDeclaredClasses())
                .filter(type -> type.getSimpleName().equals("Component")).findFirst().orElseThrow();
        var bounds = component.getDeclaredConstructor(
                int.class, int.class, int.class, int.class, int.class, float.class, float.class);
        bounds.setAccessible(true);
        var claim = bounds.newInstance(81, 76, 95, 52, 78, 85f, 65f);
        var dot = bounds.newInstance(81, 85, 95, 60, 70, 90f, 65f);
        var proof = OmrScoreInterpreter.class.getDeclaredMethod("accidentalReusesChordDot",
                byte[].class, int.class, int.class, component, component, int.class, float.class);
        proof.setAccessible(true);
        return (boolean) proof.invoke(null, gray, W, H, claim, dot, SHAFT, (float) GAP);
    }

    @Test
    public void ruledAccidentalWindowAddsNoInkBeyondTheProvedDot() throws Exception {
        assertTrue(claimsOnlyDot(page(true, false)));
    }

    @Test
    public void independentAccidentalStrokePreservesTheCompetingClaim() throws Exception {
        assertFalse(claimsOnlyDot(page(true, true)));
    }

    @Test
    public void missingDotCannotBorrowRuleOrStemInk() throws Exception {
        assertFalse(claimsOnlyDot(page(false, false)));
    }
}
