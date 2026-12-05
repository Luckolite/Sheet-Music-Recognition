// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class PlainQuarterShaftInkTest {
    private static final int WIDTH = 120, HEIGHT = 110, X = 55;

    @Test
    public void slurArmBelowBareTipCannotSupplyAFlag() {
        byte[] gray = new byte[WIDTH * HEIGHT], labels = new byte[gray.length];
        Arrays.fill(gray, (byte) 232);
        assertFalse(PlainQuarterShaftInk.slurBelowTip(labels, gray, WIDTH, HEIGHT, X, 30, 75, 16));
        for (int y = 61; y <= 64; y++)
            Arrays.fill(gray, y * WIDTH + X + 4, y * WIDTH + X + 13, (byte) 100);
        assertTrue(PlainQuarterShaftInk.slurBelowTip(labels, gray, WIDTH, HEIGHT, X, 30, 75, 16));
        gray[36 * WIDTH + X + 5] = 100;
        assertFalse(PlainQuarterShaftInk.slurBelowTip(labels, gray, WIDTH, HEIGHT, X, 30, 75, 16));
    }

    @Test
    public void acceptsTwoStaffCrossingsButKeepsTheDarkBranch() {
        byte[] gray = new byte[WIDTH * HEIGHT], labels = new byte[gray.length];
        Arrays.fill(gray, (byte) 230);
        for (int y : new int[] {33, 34, 49, 50})
            Arrays.fill(gray, y * WIDTH + 15, y * WIDTH + 95, (byte) 141);
        for (int y = 31; y < 87; y++)
            Arrays.fill(gray, y * WIDTH + X - 1, y * WIDTH + X + 2, (byte) 40);

        assertTrue(PlainQuarterShaftInk.clear(labels, gray, WIDTH, HEIGHT, X, 32, -1, 16));
        for (int y = 41; y <= 44; y++)
            Arrays.fill(gray, y * WIDTH + X, y * WIDTH + X + 16, (byte) 88);
        assertFalse(PlainQuarterShaftInk.clear(labels, gray, WIDTH, HEIGHT, X, 32, -1, 16));
    }

    @Test
    public void aNarrowFlagCanPassTheBroadTestButStillOwnsItsShaft() throws Exception {
        byte[] gray = new byte[WIDTH * HEIGHT], labels = new byte[gray.length];
        Arrays.fill(gray, (byte) 255);
        for (int y : new int[] {35, 49})
            Arrays.fill(gray, y * WIDTH + 10, y * WIDTH + 110, (byte) 125);
        for (int y = 22; y < 76; y++)
            Arrays.fill(gray, y * WIDTH + 69, y * WIDTH + 72, (byte) 36);
        for (int y = 67; y <= 81; y++)
            for (int x = 51; x <= 70; x++) {
                double dx = (x - 61) / 10.0, dy = (y - 74) / 7.6;
                if (dx * dx + dy * dy <= 1) gray[y * WIDTH + x] = 30;
            }
        assertTrue(bare(labels, gray, gray.clone()));

        byte[] flagged = gray.clone();
        for (int y = 23; y <= 54; y++) {
            int x = 70 + (int) Math.round(11 * Math.sin(Math.PI * (y - 22) / 34));
            Arrays.fill(flagged, y * WIDTH + x, y * WIDTH + x + 2, (byte) 36);
        }
        assertTrue(PlainQuarterShaftInk.clear(labels, flagged, WIDTH, HEIGHT, 70, 22, -1, 14));
        assertFalse(bare(labels, flagged, flagged.clone()));
    }

    private static boolean bare(byte[] labels, byte[] prepared, byte[] original) throws Exception {
        var type = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var ctor = type.getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        var head = ctor.newInstance(210, 51, 71, 67, 81, 61f, 74f);
        var proof = OmrScoreInterpreter.class.getDeclaredMethod("barePrintedQuarterShaft",
                byte[].class, byte[].class, byte[].class, int.class, int.class, type, float.class, float.class);
        proof.setAccessible(true);
        return (boolean) proof.invoke(null, labels, prepared, original, WIDTH, HEIGHT, head, 14f, 99f);
    }

    @Test
    public void aRecognizedBeamAcrossAStaffRuleStillOwnsItsShaft() {
        byte[] gray = new byte[WIDTH * HEIGHT], labels = new byte[gray.length];
        Arrays.fill(gray, (byte) 232);
        for (int y : new int[] {33, 34, 49, 50}) {
            Arrays.fill(gray, y * WIDTH + 15, y * WIDTH + 95, (byte) 138);
            Arrays.fill(labels, y * WIDTH + X, y * WIDTH + X + 26, OmrMeasurePostProcessor.SYMBOL);
        }

        assertFalse(PlainQuarterShaftInk.clear(labels, gray, WIDTH, HEIGHT, X, 32, -1, 16));
    }
}
