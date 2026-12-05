// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class WideTerminalLedgerBeamTest {
    private static final int W = 420, H = 250, GAP = 18;
    private static final int LOW_X = 94, LOW_Y = 137, HIGH_X = 198, HIGH_Y = 81;
    private final byte[] labels = new byte[W * H];

    @Test
    public void readsTheOctaveEndpointOfAnOwnedWideBeam() throws Exception {
        byte[] gray = page();
        assertTrue(proves(gray, gray.clone()));
    }

    @Test
    public void requiresTheBeamInTheOriginalPlane() throws Exception {
        byte[] gray = page(), original = gray.clone();
        for (int y = 190; y <= 206; y++)
            Arrays.fill(original, y * W + 130, y * W + 145, (byte) 240);
        assertFalse(proves(gray, original));
    }

    private byte[] page() {
        byte[] gray = new byte[W * H];
        Arrays.fill(gray, (byte) 240);
        for (int x = LOW_X - 10; x <= HIGH_X - 10; x++) {
            int bottom = 197 + Math.round((x - LOW_X + 10) * 7f / (HIGH_X - LOW_X));
            for (int y = bottom - 7; y <= bottom; y++) {
                gray[y * W + x] = 25;
                labels[y * W + x] = OmrMeasurePostProcessor.SYMBOL;
            }
        }
        drawHead(gray, LOW_X, LOW_Y, 197);
        drawHead(gray, HIGH_X, HIGH_Y, 204);
        return gray;
    }

    private void drawHead(byte[] gray, int x, int y, int end) {
        for (int row = y; row <= end; row++) {
            int at = row * W + x - 10;
            gray[at] = gray[at + 1] = 24;
            if (labels[at] == 0) labels[at] = OmrMeasurePostProcessor.STEM_OR_REST;
            if (labels[at + 1] == 0) labels[at + 1] = OmrMeasurePostProcessor.STEM_OR_REST;
        }
        for (int dy = -8; dy <= 8; dy++)
            for (int dx = -10; dx <= 10; dx++)
                if (dx * dx * 64 + dy * dy * 100 <= 6400)
                    gray[(y + dy) * W + x + dx] = 25;
    }

    private boolean proves(byte[] gray, byte[] original) throws Exception {
        Class<?> decoder = OmrScoreInterpreter.class;
        var staffClass = Class.forName(decoder.getName() + "$Staff");
        var headClass = Class.forName(decoder.getName() + "$Component");
        var staffConstructor = staffClass.getDeclaredConstructor(float.class, float.class, float.class);
        staffConstructor.setAccessible(true);
        var staff = staffConstructor.newInstance(108f, 180f, (float) GAP);
        var constructor = headClass.getDeclaredConstructor(int.class, int.class, int.class,
                int.class, int.class, float.class, float.class);
        constructor.setAccessible(true);
        var low = constructor.newInstance(249, LOW_X - 10, LOW_X + 10, LOW_Y - 8, LOW_Y + 8,
                (float) LOW_X, (float) LOW_Y);
        var high = constructor.newInstance(249, HIGH_X - 10, HIGH_X + 10, HIGH_Y - 8, HIGH_Y + 8,
                (float) HIGH_X, (float) HIGH_Y);
        var method = decoder.getDeclaredMethod("inclinedLedgerSingleBeam", byte[].class, byte[].class,
                byte[].class, int.class, int.class, headClass, staffClass, staffClass,
                List.class, List.class, MeasureRegion.class);
        method.setAccessible(true);
        return (boolean) method.invoke(null, labels, gray, original, W, H, high, staff, staff,
                List.of(staff), List.of(low, high), new MeasureRegion(.1f, .66f, .25f, .87f));
    }
}
