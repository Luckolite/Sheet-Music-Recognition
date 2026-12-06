// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class AttackBoundCrescendoTest {
    private static final int WIDTH = 450, HEIGHT = 405;
    private static final int OPENING_ATTACK = 108, CLOSING_ATTACK = 375;
    private static final int LEFT = 118, RIGHT = 364, TIP = 223;
    private static final PlayingTechniqueDetector.Staff UPPER =
            new PlayingTechniqueDetector.Staff(50, 122, 18, 0, 2);
    private static final PlayingTechniqueDetector.Staff LOWER =
            new PlayingTechniqueDetector.Staff(305, 377, 18, 1, 2);

    @Test
    public void bothPlanesProveTheJoinedTipAndOpenJaw() {
        assertTrue(detected(raster(false, 85), raster(false, 148)));
    }

    @Test
    public void aMissingArmInEitherPlaneRejectsTheWedge() {
        assertFalse(detected(raster(false, 85), raster(true, 148)));
        assertFalse(detected(raster(true, 85), raster(false, 148)));
    }

    private static boolean detected(byte[] prepared, byte[] original) {
        return ShadedHairpinFragments.provesAttackBoundCrescendo(
                prepared, original, WIDTH, HEIGHT, UPPER, LOWER, OPENING_ATTACK, CLOSING_ATTACK);
    }

    private static byte[] raster(boolean missingArm, int core) {
        byte[] image = new byte[WIDTH * HEIGHT];
        Arrays.fill(image, (byte) 233);
        for (int x = LEFT; x <= RIGHT; x++) {
            float phase = (x - LEFT) / (float) (RIGHT - LEFT);
            int top = Math.round(TIP - 11 * phase), bottom = Math.round(TIP + 17 * phase);
            draw(image, x, top, core);
            if (!missingArm || phase < .18f) draw(image, x, bottom, core);
        }
        return image;
    }

    private static void draw(byte[] image, int x, int y, int core) {
        image[y * WIDTH + x] = (byte) core;
        image[(y - 1) * WIDTH + x] = (byte) (core + 20);
        image[(y + 1) * WIDTH + x] = (byte) (core + 20);
    }
}
