// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import org.junit.Test;

public final class WhitenedArtworkGeometryTest {
    private static final int WIDTH = 640;
    private static final int HEIGHT = 840;
    private static final int GAP = 12;

    @Test
    public void whiteningCannotAdmitExteriorTextureWithoutPrintedRules() {
        var fixture = new Fixture();
        fixture.exteriorTexture(false);
        var baseline = NativeDecoderStages.geometry(fixture.labels, fixture.prepared, WIDTH, HEIGHT);
        assertEquals(10, baseline.measures().size());
        var result = NativeDecoderStages.geometry(
                fixture.labels, fixture.prepared, fixture.original, WIDTH, HEIGHT, null, null);
        assertEquals(9, result.measures().size());
    }

    @Test
    public void weakExteriorSystemWithSourceRulesIsRetained() {
        var fixture = new Fixture();
        fixture.exteriorTexture(true);
        var result = NativeDecoderStages.geometry(
                fixture.labels, fixture.prepared, fixture.original, WIDTH, HEIGHT, null, null);
        assertEquals(10, result.measures().size());
    }

    private static final class Fixture {
        final byte[] labels = new byte[WIDTH * HEIGHT];
        final byte[] original = new byte[labels.length];
        final byte[] prepared = new byte[labels.length];

        Fixture() {
            Arrays.fill(original, (byte) 188);
            Arrays.fill(prepared, (byte) 240);
            for (int top : new int[] {100, 275, 450}) {
                staff(original, top);
                staff(prepared, top);
                for (int x : new int[] {64, 224, 384, 570}) {
                    rule(original, top, x);
                    rule(prepared, top, x);
                }
            }
        }

        void staff(byte[] gray, int top) {
            staff(gray, top, 64, 571);
        }

        void staff(byte[] gray, int top, int left, int right) {
            for (int line = 0; line < 5; line++) {
                int row = (top + line * GAP) * WIDTH;
                int begin = row + left;
                int end = row + right;
                Arrays.fill(gray, begin, end, (byte) 26);
                Arrays.fill(labels, begin, end, OmrMeasurePostProcessor.STAFF);
            }
        }

        void rule(byte[] gray, int top, int x) {
            for (int y = top; y <= top + 4 * GAP; y++) {
                int at = y * WIDTH + x;
                Arrays.fill(gray, at - 1, at + 2, (byte) 30);
                Arrays.fill(labels, at - 1, at + 2, OmrMeasurePostProcessor.SYMBOL);
            }
        }

        void exteriorTexture(boolean genuine) {
            int top = 640;
            for (int y = top - GAP; y <= top + 5 * GAP; y++) {
                for (int x = 42; x <= 600; x++) {
                    original[y * WIDTH + x] = (byte) (102 + (x / 36 + y / 15) % 3 * 31);
                }
            }
            for (int line = 0; line < 5; line++) {
                int row = (top + line * GAP) * WIDTH;
                for (int dy = -2; dy <= 2; dy++) {
                    int offset = row + dy * WIDTH;
                    Arrays.fill(labels, offset + 64, offset + 571, OmrMeasurePostProcessor.STAFF);
                }
                if (genuine) Arrays.fill(original, row + 64, row + 571, (byte) 24);
                for (int x = 64; x < 571; x++) {
                    if (x % 35 < 22 || line <= 2) prepared[row + x] = (byte) 122;
                }
            }
            for (int x : new int[] {64, 570}) {
                rule(prepared, top, x);
                if (genuine) rule(original, top, x);
            }
        }

    }
}
