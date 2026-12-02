// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class PrintedStaffExtentTest {
    static final int W = 600, H = 200;
    static final float GAP = 10;

    byte[] page(boolean textured, int start, int value, boolean curved) {
        byte[] g = new byte[W * H];
        Arrays.fill(g, (byte) 255);
        if (textured)
            for (int y = 40; y < 130; y++)
                for (int x = 20; x < 170; x++)
                    g[y * W + x] =
                            (byte) Math.round(205 + 20 * Math.sin(x / 3.) + 10 * Math.cos(y / 30.));
        for (int x = start; x < 580; x++)
            for (int line = 0; line < 5; line++) {
                int y = Math.round(60 + line * GAP + (curved ? x * .04f : 0));
                g[y * W + x] = (byte) value;
            }
        return g;
    }

    int left(byte[] g, boolean curved) {
        return PrintedStaffExtent.left(
                g, null, W, H, 20, 580, 580, GAP, (line, x) -> 60 + line * GAP + (curved ? x * .04f : 0));
    }

    @Test
    public void unsupportedTexturedMarginIsTrimmed() {
        assertEquals(180, left(page(true, 200, 20, false), false));
    }

    @Test
    public void faintRulesAcrossMarginArePreserved() {
        assertEquals(20, left(page(false, 20, 245, false), false));
    }

    @Test
    public void blankMissingRulesAreNotTextureProof() {
        assertEquals(20, left(page(false, 200, 20, false), false));
    }

    @Test
    public void curvedFaintRulesArePreserved() {
        assertEquals(20, left(page(false, 20, 245, true), true));
    }

    @Test
    public void missingRasterPreservesExtent() {
        assertEquals(20, left(null, false));
    }

    byte[] mirror(byte[] a) {
        if (a == null) return null;
        byte[] b = new byte[a.length];
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) b[y * W + W - 1 - x] = a[y * W + x];
        return b;
    }

    int right(byte[] g, boolean curved) {
        return PrintedStaffExtent.right(
                mirror(g),
                W,
                H,
                W - 1 - 580,
                W - 1 - 20,
                GAP,
                (line, x) -> 60 + line * GAP + (curved ? (W - 1 - x) * .04f : 0));
    }

    @Test
    public void rightTexturedMarginIsTrimmed() {
        assertEquals(W - 1 - 180, right(page(true, 200, 20, false), false));
    }

    @Test
    public void rightFaintRulesArePreserved() {
        assertEquals(W - 1 - 20, right(page(false, 20, 245, false), false));
    }

    @Test
    public void rightBlankMissingRulesPreserved() {
        assertEquals(W - 1 - 20, right(page(false, 200, 20, false), false));
    }

    @Test
    public void rightCurvedFaintRulesPreserved() {
        assertEquals(W - 1 - 20, right(page(false, 20, 245, true), true));
    }

    @Test
    public void rightMissingRasterPreserved() {
        assertEquals(W - 1 - 20, right(null, false));
    }

    private static final int SCAN_WIDTH = 560, SCAN_HEIGHT = 160, SCAN_LEFT = 25, SCAN_OPENING = 141, SCAN_GAP = 12;
    private static final int SCAN_TOP = 55;
    private static final PrintedStaffExtent.Rule SCAN_RULE = (line, x) -> SCAN_TOP + line * SCAN_GAP;

    @Test
    public void trimsDisconnectedExteriorBeforePrintedStaffAndClef() {
        var raster = new Raster();
        assertEquals(SCAN_OPENING - 3, raster.edge(300));
    }

    @Test
    public void keepsExistingBoundaryAndEarlierNotation() {
        var raster = new Raster();
        assertEquals(SCAN_LEFT, raster.edge(113));
        raster.addInk(SCAN_TOP + 5, SCAN_TOP + 10, SCAN_LEFT + 11, SCAN_LEFT + 20, OmrMeasurePostProcessor.NOTEHEAD);
        assertEquals(SCAN_LEFT, raster.edge(300));
    }

    @Test
    public void keepsLongUnlabeledRuleThroughMargin() {
        var raster = new Raster();
        raster.addInk(SCAN_TOP + SCAN_GAP, SCAN_TOP + SCAN_GAP + 1, SCAN_LEFT + 13, SCAN_OPENING, (byte) 0);
        assertEquals(SCAN_LEFT, raster.edge(300));
    }

    private static final class Raster {
        final byte[] gray = new byte[SCAN_WIDTH * SCAN_HEIGHT];
        final byte[] labels = new byte[gray.length];

        Raster() {
            Arrays.fill(gray, (byte) 248);
            addInk(SCAN_TOP - 10, SCAN_TOP + SCAN_GAP * 4 + 12, SCAN_LEFT, SCAN_LEFT + 11, OmrMeasurePostProcessor.SYMBOL);
            for (int line = 0; line < 5; line++) {
                int row = SCAN_TOP + line * SCAN_GAP;
                addInk(row, row + 1, SCAN_OPENING, SCAN_WIDTH - 10, OmrMeasurePostProcessor.STAFF);
            }
            addInk(SCAN_TOP - 8, SCAN_TOP + SCAN_GAP * 4 + 8, SCAN_OPENING + 12, SCAN_OPENING + 19,
                    OmrMeasurePostProcessor.CLEF_OR_KEY);
        }

        void addInk(int top, int bottom, int left, int right, byte label) {
            for (int y = top; y < bottom; y++) {
                Arrays.fill(gray, y * SCAN_WIDTH + left, y * SCAN_WIDTH + right, (byte) 40);
                Arrays.fill(labels, y * SCAN_WIDTH + left, y * SCAN_WIDTH + right, label);
            }
        }

        int edge(int firstBoundary) {
            return PrintedStaffExtent.left(gray, labels, SCAN_WIDTH, SCAN_HEIGHT, SCAN_LEFT, SCAN_WIDTH - 10,
                    firstBoundary, SCAN_GAP, SCAN_RULE);
        }
    }
}
