// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class GrandStaffDottedDyadPairTest {
    private static final int W = 420, H = 470;
    private static final int[] X = {110, 190, 252, 315};

    @Test
    public void theSharedShaftAndBackwardHookResolveOnlyThreeUpperDurations() {
        var before = score();
        byte[] ink = raster();
        var after = ClosedDottedSixteenths.restoreGrandStaffDottedDyadPair(before, ink, ink, W, H);
        for (int i = 0; i < before.notes().size(); i++) {
            var old = before.notes().get(i);
            var now = after.notes().get(i);
            if (i == 2) assertEquals(.75, ScoreNoteTiming.writtenDurationBeats(now), 1.e-8);
            else if (i == 4 || i == 5) assertEquals(.25, ScoreNoteTiming.writtenDurationBeats(now), 1.e-8);
            else assertEquals(old, now);
        }
    }

    @Test
    public void aBrokenSourceHookOrMissingPrintedDotLeavesRhythmAlone() {
        var before = score();
        byte[] ink = raster();
        byte[] broken = ink.clone();
        rect(broken, 227, 197, 237, 207, 255);
        assertSame(before, ClosedDottedSixteenths.restoreGrandStaffDottedDyadPair(before, ink, broken, W, H));
        byte[] thirtySecond = ink.clone();
        rect(thirtySecond, 228, 183, 244, 189, 0);
        assertSame(before, ClosedDottedSixteenths.restoreGrandStaffDottedDyadPair(
                before, thirtySecond, thirtySecond, W, H));
        byte[] missing = ink.clone();
        rect(missing, 203, 99, 215, 112, 255);
        assertSame(before, ClosedDottedSixteenths.restoreGrandStaffDottedDyadPair(before, missing, ink, W, H));
    }

    private static ScorePageInterpretation score() {
        var notes = new ArrayList<ScoreNoteEvent>();
        for (int i = 0; i < X.length; i++) {
            notes.add(head(X[i], 110, 12, 0, i == 2 ? 1 : 0, i == 1 ? 1 : 0));
            notes.add(head(X[i], 157, 7, 0, i == 1 || i == 2 ? 1 : 0, i == 1 ? 1 : 0));
        }
        notes.add(head(110, 339, 3, 1, 0, 0));
        notes.add(head(188, 315, 7, 1, 0, 0));
        return new ScorePageInterpretation(List.of(new MeasureRegion(60f / W, 360f / W,
                61f / H, 403f / H)), notes);
    }

    private static ScoreNoteEvent head(int x, int y, int pitch, int staff, int beams, int dots) {
        return new ScoreNoteEvent(0, (x - 60) / 300f, pitch, staff, 2, y / (float) H,
                false, dots, beams, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, beams == 0 ? 1 : 0,
                1, 0, 0, staff == 0 ? 30 : 18, false, 0, false, 0, 0, 1, staff == 0 ? -1 : 1,
                ScoreNoteEvent.Kind.PITCHED, ScoreNoteEvent.VisualSize.FULL);
    }

    private static byte[] raster() {
        byte[] ink = new byte[W * H];
        Arrays.fill(ink, (byte) 255);
        for (int x : X) {
            rect(ink, x - 9, 105, x + 9, 115, 0);
            rect(ink, x - 9, 152, x + 9, 162, 0);
            rect(ink, x - 11, 110, x - 8, x == 190 || x == 252 ? 220 : 224, 0);
        }
        rect(ink, 179, 214, 244, 220, 0);
        rect(ink, 228, 200, 244, 206, 0);
        for (int dy = -3; dy <= 3; dy++)
            for (int dx = -3; dx <= 3; dx++)
                if (dx * dx + dy * dy <= 10) {
                    rect(ink, 209 + dx, 106 + dy, 209 + dx, 106 + dy, 0);
                    rect(ink, 209 + dx, 153 + dy, 209 + dx, 153 + dy, 0);
                }
        return ink;
    }

    private static void rect(byte[] ink, int left, int top, int right, int bottom, int tone) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(ink, y * W + left, y * W + right + 1, (byte) tone);
    }
}
