// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class PairedOpposedDownFlagTest {
    private static final int W = 150, H = 200;
    private static final NoteSlideDetector.Head HEAD = new NoteSlideDetector.Head(83, 76, 18, 1, 0);

    @Test
    public void returningFlagRequiresItsOwnShaftAndBothImagePlanes() {
        var printed = printed(true);
        assertTrue(DownFlagBranchOwnership.provesPairedTracedDownFlag(printed, printed.clone(), W, H, HEAD));
        var bare = printed(false);
        assertFalse(DownFlagBranchOwnership.provesPairedTracedDownFlag(printed, bare, W, H, HEAD));
        assertFalse(DownFlagBranchOwnership.provesPairedTracedDownFlag(bare, printed, W, H, HEAD));
        assertFalse(DownFlagBranchOwnership.provesPairedTracedDownFlag(bare, bare.clone(), W, H, HEAD));
    }

    private static byte[] printed(boolean flag) {
        byte[] image = new byte[W * H];
        Arrays.fill(image, (byte) 255);
        for (int y = 58; y <= 130; y += 18)
            Arrays.fill(image, y * W + 12, y * W + 136, (byte) 0);
        for (int y = 77; y <= 139; y++)
            Arrays.fill(image, y * W + 74, y * W + 77, (byte) 0);
        if (flag)
            for (int y = 91; y <= 127; y++) {
                int x = 75 + Math.round(14 * (float)Math.sin((y - 91) * Math.PI / 36));
                Arrays.fill(image, y * W + x - 1, y * W + x + 2, (byte) 0);
            }
        return image;
    }
}
