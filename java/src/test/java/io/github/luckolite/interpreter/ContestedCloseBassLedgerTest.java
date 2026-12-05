// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class ContestedCloseBassLedgerTest {
    private static final int WIDTH = 400;
    private static final int HEIGHT = 280;

    @Test
    public void twoPrintedRulesAndAnAttachedShaftProveTheLowerStaff() throws Exception {
        checkOwner(true, 203, true);
    }

    @Test
    public void anIncidentalShortRuleAndTheShaftAreNotSufficient() throws Exception {
        checkOwner(false, 203, false);
    }

    @Test
    public void aShaftEndingAboveTheStaffDoesNotClaimTheBassNote() throws Exception {
        checkOwner(true, 141, false);
    }

    private static void checkOwner(boolean secondLedger, int shaftEnd, boolean lowerOwns)
            throws Exception {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        for (int y = 92; y <= 108; y++) {
            for (int x = 169; x <= 191; x++) {
                float dx = (x - 180) / 11f;
                float dy = (y - 100) / 8f;
                if (dx * dx + dy * dy <= 1) gray[y * WIDTH + x] = 0;
            }
        }
        rule(gray, 81); // Short ink near the competing treble ledger phase.
        rule(gray, 130);
        if (secondLedger) rule(gray, 111);
        for (int y = 100; y <= shaftEnd; y++)
            for (int x = 168; x <= 170; x++) gray[y * WIDTH + x] = 0;

        String enclosing = OmrScoreInterpreter.class.getName();
        Class<?> staffType = Class.forName(enclosing + "$Staff");
        Class<?> componentType = Class.forName(enclosing + "$Component");
        var staff = staffType.getDeclaredConstructor(float.class, float.class, float.class);
        staff.setAccessible(true);
        var upper = staff.newInstance(-45f, 27f, 18f);
        var lower = staff.newInstance(152f, 224f, 18f);
        var count = staffType.getDeclaredField("count");
        count.setAccessible(true);
        count.setInt(upper, 2);
        count.setInt(lower, 2);
        var index = staffType.getDeclaredField("index");
        index.setAccessible(true);
        index.setInt(lower, 1);
        var component = componentType.getDeclaredConstructor(
                int.class, int.class, int.class, int.class, int.class, float.class, float.class);
        component.setAccessible(true);
        var head = component.newInstance(145, 169, 191, 92, 108, 180f, 100f);
        var owner = OmrScoreInterpreter.class.getDeclaredMethod("printedLedgerOwner", byte[].class,
                int.class, int.class, List.class, componentType);
        owner.setAccessible(true);
        Object result = owner.invoke(null, gray, WIDTH, HEIGHT, List.of(upper, lower), head);
        if (lowerOwns) assertSame(lower, result);
        else assertNull(result);
    }

    private static void rule(byte[] gray, int y) {
        Arrays.fill(gray, y * WIDTH + 163, y * WIDTH + 197, (byte) 0);
    }
}
