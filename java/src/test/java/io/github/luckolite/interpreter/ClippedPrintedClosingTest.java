// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class ClippedPrintedClosingTest {
    static final int W = 1100, H = 360, GAP = 16, CLIP = 905, CLOSING = 1000;

    private static int top(int x) {
        return 112 + Math.round((x - W * .5f) * .035f);
    }

    private record Fixture(byte[] labels, byte[] source, List<MeasureRegion> bars) {}

    private static Fixture printedTail() {
        byte[] raw = new byte[W * H], labels = new byte[W * H];
        Arrays.fill(raw, (byte) 255);
        for (int x = 100; x <= CLOSING; x++) {
            for (int line = 0; line < 5; line++) {
                int y = top(x) + line * GAP;
                raw[y * W + x] = raw[(y + 1) * W + x] = 0;
                labels[y * W + x] = labels[(y + 1) * W + x] = OmrMeasurePostProcessor.STAFF;
            }
        }
        for (int x : new int[]{100, 370, 650, CLOSING}) {
            for (int y = top(x); y <= top(x) + 4 * GAP; y++) {
                raw[y * W + x] = raw[y * W + x + 1] = 0;
                labels[y * W + x] = labels[y * W + x + 1] = OmrMeasurePostProcessor.STEM_OR_REST;
            }
        }
        for (int x : new int[]{180, 435, 723, 862, 953}) {
            int y = top(x) + 4 * GAP - 8;
            for (int dy = -5; dy <= 5; dy++)
                for (int dx = -11; dx <= 11; dx++)
                    if (dx * dx * 25 + dy * dy * 121 <= 3025) {
                        int at = (y + dy) * W + x + dx;
                        raw[at] = 0;
                        labels[at] = OmrMeasurePostProcessor.NOTEHEAD;
                    }
        }
        return new Fixture(labels, raw, OmrMeasurePostProcessor.process(labels, raw, W, H));
    }

    private static List<MeasureRegion> clipped(Fixture f, boolean matchingNeighbors) {
        var copy = new ArrayList<>(f.bars);
        int index = copy.size() - 1;
        var last = copy.get(index);
        copy.set(index, new MeasureRegion(last.left(), CLIP / (float) W, last.top(), last.bottom()));
        if (!matchingNeighbors) {
            var previous = copy.get(index - 1);
            copy.set(index - 1, new MeasureRegion(previous.left() + 2f * GAP / W, previous.right(),
                    previous.top(), previous.bottom()));
        }
        return copy;
    }

    @Test
    public void restoresOnlyTheClosingEdgeWhenTheTwoRastersAgree() {
        var fixture = printedTail();
        var clipped = clipped(fixture, true);
        var repaired = PrintedStaffExtent.restoreClippedClosing(clipped, fixture.labels,
                fixture.source.clone(), fixture.source, W, H);
        int last = repaired.size() - 1;
        assertEquals(clipped.subList(0, last), repaired.subList(0, last));
        assertEquals(fixture.bars.get(last), repaired.get(last));
    }

    @Test
    public void requiresStableNeighborBoundariesAndAClosingRuleInBothPlanes() {
        var fixture = printedTail();
        var clipped = clipped(fixture, true);
        byte[] prepared = fixture.source.clone();
        for (int y = 0; y < H; y++) {
            prepared[y * W + CLOSING] = prepared[y * W + CLOSING + 1] = (byte) 255;
        }
        assertEquals(clipped, PrintedStaffExtent.restoreClippedClosing(clipped, fixture.labels,
                prepared, fixture.source, W, H));
        var mismatched = clipped(fixture, false);
        assertEquals(mismatched, PrintedStaffExtent.restoreClippedClosing(mismatched, fixture.labels,
                fixture.source.clone(), fixture.source, W, H));
    }
}
