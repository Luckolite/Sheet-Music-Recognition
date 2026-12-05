// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DetachedRisingSlurTest {
    private static final int W = 192, H = 160, X = 72, TIP = 52;
    private static final float GAP = 16f;

    private byte[] page(float slope) {
        byte[] gray = new byte[W * H];
        Arrays.fill(gray, (byte) 228);
        for (int row = TIP + 7; row < H; row += 16)
            Arrays.fill(gray, row * W + 8, row * W + W - 8, (byte) 135);
        for (int row = TIP; row <= TIP + 57; row++) gray[row * W + X] = 30;
        for (int dx = 6; dx < 30; dx++) {
            int y = TIP + 14 - Math.round((dx - 6) * slope);
            for (int dy = 0; dy < 4; dy++) gray[(y + dy) * W + X + dx] = 45;
        }
        return gray;
    }

    private boolean proves(byte[] gray) {
        return DetachedRisingSlur.proves(gray, W, H, X, TIP, GAP);
    }

    @Test public void provesTheDetachedArcOnShadedPaperAndPreservesInkAttachedToTheStem() {
        assertTrue(provesInShadow(page(.92f)));
        assertFalse(provesInShadow(page(.17f)));
        assertFalse(provesInShadow(page(-.3f)));

        byte[] rooted = page(.92f);
        for (int y = TIP; y < TIP + 4; y++)
            Arrays.fill(rooted, y * W + X, y * W + X + 9, (byte) 40);
        assertFalse(provesInShadow(rooted));
    }

    private boolean provesInShadow(byte[] gray) {
        for (int i = 0; i < gray.length; i++)
            gray[i] = (byte) Math.round((gray[i] & 255) * .4f + 36);
        return DetachedRisingSlur.provesInShadow(gray, W, H, X, TIP, GAP);
    }

    @Test public void acceptsDetachedRisingArcThroughStaffRule() {
        assertTrue(proves(page(.92f)));
    }

    @Test public void preservesRootedSteepRightBeam() {
        byte[] gray = page(.92f);
        for (int y = TIP; y < TIP + 4; y++)
            Arrays.fill(gray, y * W + X, y * W + X + 9, (byte) 40);
        assertFalse(proves(gray));
    }

    @Test public void preservesRootToLeftWithIndependentCurveOnRight() {
        byte[] gray = page(.92f);
        for (int y = TIP; y < TIP + 4; y++)
            Arrays.fill(gray, y * W + X - 9, y * W + X + 1, (byte) 40);
        assertFalse(proves(gray));
    }

    @Test public void preservesShallowFadedBeam() {
        assertFalse(proves(page(.17f)));
    }

    @Test public void preservesDescendingFlag() {
        assertFalse(proves(page(-.3f)));
    }

    @Test public void keepsAFlagWhenAnIndependentRisingSlurAlsoFits() throws Exception {
        byte[] gray = page(.92f);
        int headY = TIP + 56;
        for (int y = headY - 6; y <= headY + 6; y++)
            Arrays.fill(gray, y * W + X - 16, y * W + X + 1, (byte) 40);
        assertTrue(slurOwnsSingleBeam(gray, headY));

        // The shoulder begins below the tip and widens before curving away.
        for (int dy = 0; dy < 11; dy++) {
            int left = dy < 8 ? 0 : Math.min(4, Math.round((dy - 5) * .53f));
            int right = Math.min(10, Math.round(dy * .55f) + 4);
            int root = (TIP + 6 + dy) * W + X;
            Arrays.fill(gray, root + left, root + right + 1, (byte) 35);
        }
        assertTrue(proves(gray));
        assertFalse(slurOwnsSingleBeam(gray, headY));
    }

    private boolean slurOwnsSingleBeam(byte[] gray, int headY) throws Exception {
        Class<?> head = Class.forName("io.github.luckolite.interpreter.OmrScoreInterpreter$Component");
        var constructor = head.getDeclaredConstructor(int.class, int.class, int.class, int.class,
                int.class, float.class, float.class);
        constructor.setAccessible(true);
        var component = constructor.newInstance(145, X - 16, X, headY - 6, headY + 6,
                X - 7f, (float) headY);
        var method = OmrScoreInterpreter.class.getDeclaredMethod("slurOwnsSingleBeam",
                byte[].class, byte[].class, byte[].class, int.class, int.class, head, float.class);
        method.setAccessible(true);
        return (boolean) method.invoke(null, new byte[W * H], gray, gray.clone(), W, H, component, GAP);
    }
}
