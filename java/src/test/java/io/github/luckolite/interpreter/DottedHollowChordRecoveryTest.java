// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

/** Original sheared oval engraving, ruled staves and a shared downstem. */
public class DottedHollowChordRecoveryTest {
    private static final int W = 520, H = 360, GAP = 20, X = 226;
    private static final int[] BODIES = {210, 250, 270};
    private static final List<MeasureRegion> MEASURES = List.of(
            new MeasureRegion(186f / W, 430f / W, 45f / H, 333f / H));

    private static byte[] page(byte[] labels, boolean filled, boolean lastDot) {
        var gray = new byte[W * H];
        Arrays.fill(gray, (byte) 255);
        for (int top : new int[] {70, 200})
            for (int line = 0; line < 5; line++)
                for (int x = 31; x <= 472; x++)
                    ink(labels, gray, x, top + line * GAP, 4);
        for (int y = BODIES[0]; y <= 325; y++)
            for (int x = X - 14; x <= X - 12; x++)
                ink(labels, gray, x, y, 1);
        for (int i = 0; i < BODIES.length; i++) {
            int y = BODIES[i];
            for (int dy = -17; dy <= 17; dy++)
                for (int dx = -17; dx <= 17; dx++) {
                    double u = dx / 14.4, v = (dy + .48 * dx) / 9.8;
                    double rad = u * u + v * v;
                    if (rad <= 1.05 && (filled || rad >= .45))
                        ink(labels, gray, X + dx, y + dy, 5);
                }
            if (i != BODIES.length - 1 || lastDot)
                for (int dy = -5; dy <= 5; dy++)
                    for (int dx = -5; dx <= 5; dx++)
                        if (dx * dx + dy * dy <= 25)
                            ink(labels, gray, X + 30 + dx, y + dy, 5);
        }
        return gray;
    }

    private static void ink(byte[] labels, byte[] gray, int x, int y, int kind) {
        gray[y * W + x] = 0;
        if (labels != null) labels[y * W + x] = (byte) kind;
    }

    private static List<ScoreNoteEvent> dottedBassHalves(boolean filled, boolean missingSourceDot) {
        var labels = new byte[W * H];
        var gray = page(labels, filled, true);
        var source = missingSourceDot ? page(null, filled, false) : gray.clone();
        var score = OmrScoreInterpreter.analyzePage(labels, gray, W, H, MEASURES, source, List.of()).score();
        return score.notes().stream()
                .filter(n -> n.staffIndex() == 1 && n.augmentationDots() == 1
                        && n.unbeamedDurationBeats() == 2f).toList();
    }

    @Test
    public void readsThreeIndependentHollowBodiesOnOneStem() {
        var notes = dottedBassHalves(false, false);
        assertEquals(List.of(1, 3, 7), notes.stream().map(ScoreNoteEvent::staffStep).sorted().toList());
        assertTrue(notes.stream().allMatch(n -> n.stemDirection() == -1));
    }

    @Test
    public void filledBodiesCannotBorrowDottedHalfRhythm() {
        assertTrue(dottedBassHalves(true, false).isEmpty());
    }

    @Test
    public void oneSourceDotCannotBeInvented() {
        assertTrue(dottedBassHalves(false, true).isEmpty());
    }
}
