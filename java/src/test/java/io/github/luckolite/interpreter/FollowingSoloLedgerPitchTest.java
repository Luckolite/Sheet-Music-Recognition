// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public final class FollowingSoloLedgerPitchTest {
    private static final int W = 420, H = 360, GAP = 16, X = 200, Y = 189;
    private static final int UPPER = 114, LOWER = 309;

    @Test
    public void followsThreePrintedLedgersIntoTheNextSystem() throws Exception {
        byte[] gray = page();
        assertEquals(15, prove(gray, gray.clone()));
    }

    @Test
    public void requiresEveryLedgerInTheOriginal() throws Exception {
        byte[] gray = page(), original = gray.clone();
        Arrays.fill(original, 213 * W + X - 17, 213 * W + X - 11, (byte) 255);
        Arrays.fill(original, 213 * W + X + 11, 213 * W + X + 18, (byte) 255);
        assertEquals(0, prove(gray, original));
    }

    @Test
    public void requiresTheShaftToReachTheFollowingSystem() throws Exception {
        byte[] gray = page(), original = gray.clone();
        for (int y = 260; y <= 276; y++) {
            if (y == 261) continue;
            Arrays.fill(original, y * W + X - 11, y * W + X - 7, (byte) 255);
        }
        assertEquals(0, prove(gray, original));
    }

    private static byte[] page() {
        byte[] gray = new byte[W * H];
        Arrays.fill(gray, (byte) 242);
        for (int bottom : new int[] {UPPER, LOWER})
            for (int i = 0; i < 5; i++)
                Arrays.fill(gray, (bottom - i * GAP) * W + 8, (bottom - i * GAP + 1) * W - 8, (byte) 24);
        for (int i = 5; i <= 7; i++) {
            int row = (LOWER - i * GAP) * W;
            Arrays.fill(gray, row + X - 17, row + X + 18, (byte) 24);
        }
        for (int y = Y - 8; y <= Y + 8; y++)
            for (int x = X - 10; x <= X + 10; x++) {
                int dx = x - X, dy = y - Y;
                if (dx * dx * 64 + dy * dy * 100 <= 6400) gray[y * W + x] = 24;
            }
        for (int y = Y; y <= 277; y++)
            Arrays.fill(gray, y * W + X - 10, y * W + X - 8, (byte) 24);
        return gray;
    }

    private static int prove(byte[] gray, byte[] original) throws Exception {
        Class<?> host = OmrScoreInterpreter.class;
        Class<?> head = Class.forName(host.getName() + "$Component");
        Class<?> staff = Class.forName(host.getName() + "$Staff");
        var component = head.getDeclaredConstructor(int.class, int.class, int.class, int.class,
                int.class, float.class, float.class);
        component.setAccessible(true);
        var lineSystem = staff.getDeclaredConstructor(float.class, float.class, float.class);
        lineSystem.setAccessible(true);
        var upper = lineSystem.newInstance((float) (UPPER - 4 * GAP), (float) UPPER, (float) GAP);
        var lower = lineSystem.newInstance((float) (LOWER - 4 * GAP), (float) LOWER, (float) GAP);
        var read = host.getDeclaredMethod("followingSoloLedgerStep", byte[].class, byte[].class,
                byte[].class, int.class, int.class, head, staff, staff);
        read.setAccessible(true);
        var note = component.newInstance(250, X - 10, X + 10, Y - 8, Y + 8, (float) X, (float) Y);
        return (int) read.invoke(null, new byte[W * H], gray, original, W, H, note, upper, lower);
    }
}
