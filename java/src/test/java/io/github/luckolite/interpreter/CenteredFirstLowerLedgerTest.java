// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public final class CenteredFirstLowerLedgerTest {
    private static final int W = 260, H = 220, X = 140, Y = 153, BOTTOM = 130, GAP = 16;

    @Test
    public void offsetStaffFrameCanRecognizeOneWingThroughTheOval() throws Exception {
        byte[] raw = ink(Y, true), gray = ink(Y + 1, true);
        assertTrue(proves(gray, raw));
        assertFalse(proves(gray, ink(Y, false)));
        assertFalse(proves(ink(Y, false), raw));
    }

    @Test
    public void spaceNoteAndDetachedDotsRetainTheirPitch() throws Exception {
        byte[] space = ink(Y - 9, true);
        assertFalse(proves(space, space.clone()));
        byte[] dot = ink(Y, false);
        for (int row = Y - 1; row <= Y + 1; row++) dot[row * W + X - 14] = 25;
        assertFalse(proves(dot, dot.clone()));
    }

    private static boolean proves(byte[] gray, byte[] raw) throws Exception {
        var owner = OmrScoreInterpreter.class;
        var component = Class.forName(owner.getName() + "$Component");
        var constructor = component.getDeclaredConstructors()[0];
        constructor.setAccessible(true);
        var head = constructor.newInstance(220, X - 9, X + 9, Y - 8, Y + 8, (float) X, (float) Y);
        var proof = owner.getDeclaredMethod("pairedCenteredFirstLowerLedger",
                byte[].class, byte[].class, int.class, int.class, component, float.class, float.class);
        proof.setAccessible(true);
        return (boolean) proof.invoke(null, gray, raw, W, H, head, (float) BOTTOM, (float) GAP);
    }

    private static byte[] ink(int line, boolean wing) {
        byte[] data = new byte[W * H];
        Arrays.fill(data, (byte) 244);
        for (int row = BOTTOM; row >= BOTTOM - 4 * GAP; row -= GAP) {
            for (int y = row - 1; y <= row + 1; y++)
                Arrays.fill(data, y * W + 22, y * W + 240, (byte) 32);
        }
        for (int y = Y - 8; y <= Y + 8; y++)
            for (int x = X - 9; x <= X + 9; x++)
                if (Math.hypot((x - X) / 10.0, (y - Y) / 8.8) < 1)
                    data[y * W + x] = 25;
        if (wing)
            for (int y = line - 1; y <= line + 1; y++)
                Arrays.fill(data, y * W + X - 16, y * W + X + 8, (byte) 29);
        return data;
    }
}
