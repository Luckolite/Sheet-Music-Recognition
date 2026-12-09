// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class ClosedEighthChordRailTest {
    private static final int W = 410, H = 340, LEFT = 28, RIGHT = 382;
    private static final int[] XS = {63, 119, 175, 231, 287, 343};

    @Test
    public void sixColumnsReplaceTheirFragmentWithoutInventingABassClock() {
        var input = score();
        var ink = ink();
        var result = RestLedEighthChords.capture(input, ink, ink.clone(), W, H, 0);
        var group = result.beamSource().resolve().groups().get(0);
        assertEquals(1, result.beamSource().groups().size());
        assertTrue(RestLedEighthChords.closedRail(group.source()));
        assertEquals(List.of(1, 1, 1, 1, 1), group.source().bridges());
        assertEquals(List.of(List.of(0, 1), List.of(2, 3), List.of(4, 5), List.of(6, 7),
                List.of(8, 9), List.of(10, 11)), group.columns().stream().map(c -> c.owners()).toList());
        assertEquals(input.notes(), result.notes());
        assertTrue(RestLedEighthChords.onsets(result).isEmpty());
    }

    @Test
    public void eitherMissingBridgeOrTerminalShaftLeavesTheOriginalFragment() {
        var input = score();
        var ink = ink();
        var broken = ink.clone();
        box(broken, 190, 176, 217, 190, 255);
        assertSame(input, RestLedEighthChords.capture(input, ink, broken, W, H, 0));
        assertSame(input, RestLedEighthChords.capture(input, broken, ink, W, H, 0));
        var detached = ink.clone();
        box(detached, 331, 151, 336, 176, 255);
        assertSame(input, RestLedEighthChords.capture(input, ink, detached, W, H, 0));
        assertSame(input, RestLedEighthChords.capture(input, detached, ink, W, H, 0));
    }

    private static ScorePageInterpretation score() {
        var notes = new ArrayList<ScoreNoteEvent>();
        for (int i = 0; i < XS.length; i++) {
            int low = i + 1 == XS.length ? 149 : 121;
            notes.add(note(XS[i], low - 40, 9, i == 0, -1));
            notes.add(note(XS[i], low, 5, false, i + 1 == XS.length ? 0 : -1));
        }
        var region = new MeasureRegion(LEFT / (float) W, RIGHT / (float) W, .17f, .91f);
        var group = new ScoreBeamSource.Group("printed-beam:0:1",
                List.of(new ScoreBeamSource.Column(List.of(new ScoreBeamSource.Anchor(0, 1))),
                        new ScoreBeamSource.Column(List.of(new ScoreBeamSource.Anchor(0, 2),
                                new ScoreBeamSource.Anchor(0, 3)))), List.of(1), List.of());
        return new ScorePageInterpretation(List.of(region), notes).withBeamSource(
                ScoreBeamSource.capture(0, notes.size(), List.of(group), List.of()));
    }

    private static ScoreNoteEvent note(int x, int y, int step, boolean tied, int stem) {
        return new ScoreNoteEvent(0, (x - LEFT) / (float) (RIGHT - LEFT),
                step, 0, 2, y / (float) H, tied, 0, 1, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0)
                .withClef(ScoreNoteEvent.CLEF_TREBLE).withStemDirection(stem);
    }

    private static byte[] ink() {
        byte[] ink = new byte[W * H];
        Arrays.fill(ink, (byte) 255);
        for (int i = 0; i < XS.length; i++) {
            int x = XS[i], low = i + 1 == XS.length ? 149 : 121;
            box(ink, x - 10, low - 40, x - 8, 187, 0);
            box(ink, x - 8, low - 45, x + 8, low - 35, 0);
            if (i + 1 == XS.length) {
                for (int dx = -11; dx <= 11; dx++) {
                    for (int dy = -11; dy <= 11; dy++) {
                        double tilted = dy + .4 * dx;
                        if (dx * dx / 121.0 + tilted * tilted / 49.0 <= 1)
                            ink[(low + dy) * W + x + dx] = 0;
                    }
                }
            } else box(ink, x - 8, low - 5, x + 8, low + 5, 0);
        }
        box(ink, XS[0] - 10, 179, XS[5] - 8, 187, 0);
        return ink;
    }

    private static void box(byte[] ink, int left, int top, int right, int bottom, int tone) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(ink, y * W + left, y * W + right + 1, (byte) tone);
    }
}
