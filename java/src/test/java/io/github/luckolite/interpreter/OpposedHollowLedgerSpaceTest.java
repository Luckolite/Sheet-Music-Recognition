// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

/** Opposed stems and one short ledger establish a displaced bass unison. */
public final class OpposedHollowLedgerSpaceTest {
    private static final int WIDTH = 430, HEIGHT = 300;
    private static final int BOTTOM = 250, GAP = 20;
    private static final int MOVING_X = 180, MOVING_Y = 140;
    private static final int HELD_X = 205, HELD_Y = 135;

    @Test
    public void independentOpposedHeadsShareTheFirstLedgerSpace() throws Exception {
        assertTrue(provesSpace(draw(240, 27), draw(253, 14), true));
    }

    @Test
    public void aSecondLedgerWingInEitherPlanePreservesTheLinePitch() throws Exception {
        byte[] original = draw(240, 27), prepared = draw(253, 14);
        for (byte[] plane : new byte[][] {original, prepared}) {
            byte[] withWing = plane.clone();
            rectangle(withWing, 216, 129, 228, 132, 30);
            assertFalse(provesSpace(plane == original ? withWing : original,
                    plane == prepared ? withWing : prepared, true));
        }
    }

    @Test
    public void aMissingRimOrMovingPeerCannotProveOpposedUnison() throws Exception {
        byte[] original = draw(240, 27), prepared = draw(253, 14);
        assertFalse(provesSpace(original, prepared, false));
        for (byte[] plane : new byte[][] {original, prepared}) {
            byte[] withoutRim = plane.clone();
            rectangle(withoutRim, 202, 123, 217, 130, plane == original ? 240 : 253);
            assertFalse(provesSpace(plane == original ? withoutRim : original,
                    plane == prepared ? withoutRim : prepared, true));
        }
    }

    private static boolean provesSpace(byte[] original, byte[] prepared, boolean movingPeer)
            throws Exception {
        var component = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var constructor = component.getDeclaredConstructor(int.class, int.class, int.class,
                int.class, int.class, float.class, float.class);
        constructor.setAccessible(true);
        var held = constructor.newInstance(195, HELD_X - 10, HELD_X + 10,
                HELD_Y - 8, HELD_Y + 8, (float) HELD_X, (float) HELD_Y);
        var moving = constructor.newInstance(270, MOVING_X - 10, MOVING_X + 10,
                MOVING_Y - 8, MOVING_Y + 8, (float) MOVING_X, (float) MOVING_Y);
        var proof = OmrScoreInterpreter.class.getDeclaredMethod("pairedOpposedLedgerSpace",
                byte[].class, byte[].class, int.class, int.class, component, List.class,
                float.class, float.class);
        proof.setAccessible(true);
        return (Boolean) proof.invoke(null, prepared, original, WIDTH, HEIGHT, held,
                movingPeer ? List.of(moving, held) : List.of(held), (float) BOTTOM, (float) GAP);
    }

    private static byte[] draw(int paper, int tone) {
        byte[] image = new byte[WIDTH * HEIGHT];
        Arrays.fill(image, (byte) paper);
        for (int y = BOTTOM - 4 * GAP; y <= BOTTOM; y += GAP)
            rectangle(image, 95, y - 1, 340, y + 2, tone);
        rectangle(image, 166, 149, 223, 152, tone);
        oval(image, MOVING_X, MOVING_Y, 11, 8, tone);
        oval(image, HELD_X, HELD_Y, 11, 9, tone);
        oval(image, HELD_X, HELD_Y, 7, 5, paper);
        rectangle(image, 188, 93, 191, MOVING_Y + 1, tone);
        rectangle(image, 195, HELD_Y, 198, 221, tone);
        return image;
    }

    private static void oval(byte[] ink, int centerX, int centerY, int rx, int ry, int tone) {
        for (int dy = -ry; dy <= ry; dy++) {
            for (int dx = -rx; dx <= rx; dx++) {
                if (dx * dx * ry * ry + dy * dy * rx * rx <= rx * rx * ry * ry)
                    ink[(centerY + dy) * WIDTH + centerX + dx] = (byte) tone;
            }
        }
    }

    private static void rectangle(byte[] ink, int left, int top, int right, int bottom, int tone) {
        for (int y = top; y < bottom; y++)
            Arrays.fill(ink, y * WIDTH + left, y * WIDTH + right, (byte) tone);
    }
}
