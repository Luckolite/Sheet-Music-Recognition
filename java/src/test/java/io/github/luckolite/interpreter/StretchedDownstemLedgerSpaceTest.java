// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class StretchedDownstemLedgerSpaceTest {
    private static final int WIDTH = 340;
    private static final int HEIGHT = 230;

    @Test
    public void displacedFirstLedgerNeedsBothWingsAndOwnedDownstem() throws Exception {
        Class<?> component = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var constructor = component.getDeclaredConstructors()[0];
        constructor.setAccessible(true);
        Object head = constructor.newInstance(310, 150, 170, 145, 165, 160f, 155f);
        var proof = OmrScoreInterpreter.class.getDeclaredMethod("downstemFirstLedgerProof",
                byte[].class, byte[].class, int.class, int.class, component, float.class, float.class);
        proof.setAccessible(true);
        byte[] raw = engraving(226, 115);
        byte[] prepared = engraving(248, 70);
        assertNotNull(proof.invoke(null, prepared, raw, WIDTH, HEIGHT, head, 118f, 18f));

        byte[] missingWing = raw.clone();
        fill(missingWing, 141, 150, 136, 142, 226);
        assertNull(proof.invoke(null, prepared, missingWing, WIDTH, HEIGHT, head, 118f, 18f));

        byte[] centeredSecond = prepared.clone();
        fill(centeredSecond, 139, 182, 154, 157, 70);
        assertNull(proof.invoke(null, centeredSecond, raw, WIDTH, HEIGHT, head, 118f, 18f));

        byte[] missingStem = raw.clone();
        fill(missingStem, 144, 156, 166, 208, 226);
        assertNull(proof.invoke(null, prepared, missingStem, WIDTH, HEIGHT, head, 118f, 18f));
    }

    private static byte[] engraving(int paper, int ink) {
        byte[] plane = new byte[WIDTH * HEIGHT];
        Arrays.fill(plane, (byte) paper);
        fill(plane, 32, 304, 117, 120, ink);
        fill(plane, 141, 181, 138, 141, ink);
        for (int y = 145; y <= 165; y++) {
            for (int x = 150; x <= 170; x++) {
                double dy = (y - 155) / 10.5;
                double dx = (x - 160 + .24 * (y - 155)) / 10.5;
                if (dx * dx + dy * dy <= 1) plane[y * WIDTH + x] = (byte) ink;
            }
        }
        fill(plane, 150, 153, 158, 204, ink);
        return plane;
    }

    private static void fill(byte[] plane, int left, int right, int top, int bottom, int value) {
        for (int y = top; y < bottom; y++)
            Arrays.fill(plane, y * WIDTH + left, y * WIDTH + right, (byte) value);
    }
}
