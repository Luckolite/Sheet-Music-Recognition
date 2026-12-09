// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class SharpClippedByPrecedingLedgerTest {
    private static final int W = 210, H = 230, G = 17;

    @Test
    public void printedSharpKeepsItsBeamedOwnerBesideTheEarlierHead() throws Exception {
        var plate = new Plate();
        assertTrue(plate.proves(plate.gray.clone(), true, false));
        assertFalse(plate.proves(plate.gray.clone(), false, false));
        assertFalse(plate.proves(plate.gray.clone(), true, true));
    }

    @Test
    public void onePrintedBarAndAnOlderNoteheadCannotProduceASharp() throws Exception {
        var plate = new Plate();
        byte[] source = plate.gray.clone();
        for (int y = 163; y <= 172; y++)
            Arrays.fill(source, y * W + 115, y * W + 127, (byte) 246);
        assertFalse(plate.proves(source, true, false));
    }

    private static final class Plate {
        final byte[] gray = new byte[W * H];
        final byte[] labels = new byte[W * H];

        Plate() {
            Arrays.fill(gray, (byte) 246);
            for (int y = 136; y <= 148; y++)
                for (int x = 107; x <= 125; x++)
                    if (Math.hypot((x - 116) / 9.0, (y - 142) / 6.8) < 1) ink(x, y, 2);
            for (int x = 102; x <= 134; x++) ink(x, 145, 4);
            for (int y = 153; y <= 177; y++)
                for (int x = 115; x <= 116; x++) ink(x, y, 3);
            for (int y = 146; y <= 171; y++)
                for (int x = 123; x <= 124; x++) ink(x, y, 3);
            for (int x = 116; x <= 127; x++) {
                int slope = (x - 116) / 5;
                for (int y = 153 - slope; y <= 158 - slope; y++) ink(x, y, 3);
                for (int y = 162 - slope; y <= 167 - slope; y++) ink(x, y, 3);
            }
        }

        void ink(int x, int y, int label) {
            gray[y * W + x] = 35;
            labels[y * W + x] = (byte) label;
        }

        boolean proves(byte[] source, boolean previous, boolean competitor) throws Exception {
            var owner = OmrScoreInterpreter.class;
            var component = Class.forName(owner.getName() + "$Component");
            var ctor = component.getDeclaredConstructors()[0];
            ctor.setAccessible(true);
            var body = ctor.newInstance(210, 115, 127, 146, 177, 120.65f, 160.42f);
            var head = ctor.newInstance(250, 128, 147, 146, 166, 137f, 155f);
            var earlier = ctor.newInstance(250, 106, 125, 136, 155, 116f, 145f);
            var rival = ctor.newInstance(220, 126, 144, 148, 165, 135f, 156f);
            var proof = owner.getDeclaredMethod("sharpClippedByPrecedingLedger",
                    byte[].class, byte[].class, byte[].class, int.class, int.class,
                    component, List.class, List.class, float.class);
            proof.setAccessible(true);
            var heads = competitor ? List.of(earlier, head, rival) : previous ? List.of(earlier, head) : List.of(head);
            return proof.invoke(null, labels, gray, source, W, H, head, heads, List.of(body), (float) G) != null;
        }
    }
}
