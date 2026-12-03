// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.*;

import java.util.Arrays;
import org.junit.Test;

public class EngravedTwoFourTest {
    private static final int W = 176, H = 180, TOP = 48, GAP = 20, X = 80;
    private static final MeterChangeDetector.Crop CROP =
            new MeterChangeDetector.Crop(60, TOP - 4, 100, TOP + 4 * GAP + 4, TOP, GAP);
    private final byte[] labels = new byte[W * H], gray = new byte[W * H];

    private void span(int y, int left, int right) {
        Arrays.fill(gray, (TOP + y) * W + left, (TOP + y) * W + right, (byte) 0);
        Arrays.fill(labels, (TOP + y) * W + left, (TOP + y) * W + right, OmrMeasurePostProcessor.SYMBOL);
    }

    private void draw() {
        Arrays.fill(gray, (byte) 255);
        for (int y = 3; y <= 17; y++) {
            span(y, 69, 77);
            span(y, 83, 92);
        }
        for (int y = 23; y <= 27; y++) span(y, 83 - (y - 23) / 2, 89 - (y - 23) / 2);
        for (int y = 29; y <= 37; y++) span(y, 70 - (y - 29) / 2, 93);
        for (int y = 43; y <= 57; y++) span(y, 80 - (y - 43) / 3, 91 - (y - 43) / 3);
        for (int y = 65; y <= 70; y++) {
            span(y, 68, 73);
            span(y, 78, 92);
        }
        for (int y = 71; y <= 74; y++) span(y, 67, 92);
        for (int y = 75; y <= 77; y++) span(y, 80, 92);
        for (int y = 0; y <= 80; y += 20)
            for (int x = 12; x < W - 12; x++) {
                int at = (TOP + y) * W + x;
                if (labels[at] != OmrMeasurePostProcessor.SYMBOL)
                    labels[at] = OmrMeasurePostProcessor.STAFF;
                gray[at] = 0;
            }
    }

    private boolean proves() {
        return MeterChangeDetector.engravedTwoOverFour(labels, gray, W, H, CROP);
    }

    @Test public void acceptsAnObliqueFourAndABulbToppedTwo() {
        draw();
        assertTrue(proves());
    }

    @Test public void anObliqueStrokeWithoutTheCounterIsAmbiguous() {
        draw();
        for (int y = 65; y <= 70; y++) span(y, 73, 78);
        assertFalse(proves());
    }

    @Test public void aBrightGapCannotSupplyTheFourCrossbar() {
        draw();
        for (int y = 71; y <= 74; y++)
            Arrays.fill(gray, (TOP + y) * W + 74, (TOP + y) * W + 76, (byte) 255);
        assertFalse(proves());
    }

    @Test public void anUnrelatedUpperFootCannotSubstituteForTheTwo() {
        draw();
        for (int y = 23; y <= 27; y++) span(y, 69, 83);
        assertFalse(proves());
    }
    private void drawDetachedEngraving() {
        Arrays.fill(gray, (byte) 255);
        for (int y = 11; y <= 17; y++) {
            span(y, 71, 78);
            span(y, 84, 92);
        }
        for (int y = 24; y <= 28; y++) span(y, 77, 82);
        for (int y = 32; y <= 37; y++) span(y, 71, 91);
        for (int y = 47; y <= 51; y++) span(y, 75, 80);
        for (int y = 63; y <= 65; y++) span(y, 81, 89);
        for (int y = 67; y <= 70; y++) span(y, 69, 91);
        for (int y = 72; y <= 76; y++) span(y, 81, 90);
    }

    @Test public void readsTheDetachedFootAndLeftCappedFour() {
        drawDetachedEngraving();
        assertTrue(MeterChangeDetector.detachedEngravedTwoFour(labels, gray, W, H, CROP));
    }

    @Test public void twoBulbsAndFootWithoutALeftwardWaistDoNotMakeTheTwo() {
        drawDetachedEngraving();
        for (int y = 24; y <= 28; y++) {
            Arrays.fill(gray, (TOP + y) * W + 77, (TOP + y) * W + 82, (byte) 255);
            span(y, 84, 89);
        }
        assertFalse(MeterChangeDetector.detachedEngravedTwoFour(labels, gray, W, H, CROP));
    }

    @Test public void aRightShaftWithoutIndependentSymbolOwnershipDoesNotMakeTheFour() {
        drawDetachedEngraving();
        Arrays.fill(labels, (TOP + 43) * W, (TOP + 80) * W, OmrMeasurePostProcessor.NOTEHEAD);
        assertFalse(MeterChangeDetector.detachedEngravedTwoFour(labels, gray, W, H, CROP));
    }

}
