// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import org.junit.Test;
import static org.junit.Assert.*;

/** Original diagonal cross whose accidental mask also contains a short ledger extension. */
public class LedgerTouchingDoubleSharpTest extends TouchingChordAccidentalTest {
    void drawing(boolean incomplete) {
        head(237, 136);
        for (int y = 0; y < 18; y++)
            for (int x = 0; x < 18; x++)
                if ((Math.abs(x - y) <= 4 || Math.abs(x + y - 17) <= 4) && !(incomplete && y > 11))
                    rect(204 + x, 127 + y, 204 + x, 127 + y, y >= 7 && y <= 9 && x < 8 ? 1 : 5);
        rect(220, 143, 233, 144, 5);
    }

    @Test
    public void fullCrossSurvivesLedgerExtendingIntoHeadColumn() {
        drawing(false);
        var n = notes();
        assertEquals(1, n.size());
        assertEquals(ScoreNoteEvent.ACCIDENTAL_DOUBLE_SHARP, accidental(n, 136));
    }

    @Test
    public void ledgerCannotSupplyMissingCrossArms() {
        drawing(true);
        assertNotEquals(ScoreNoteEvent.ACCIDENTAL_DOUBLE_SHARP, accidental(notes(), 136));
    }

    @Test
    public void pairedCoreCanReclaimAJoinedLedgerMask() throws Exception {
        drawing(false);
        byte[] source = gray.clone();
        assertNotNull(recoverJoinedLedger(source));
        // Erase the upper-left arm from the source without changing the prepared input.
        for (int y = 125; y <= 133; y++)
            java.util.Arrays.fill(source, y * W + 200, y * W + 213, (byte) 255);
        assertNull(recoverJoinedLedger(source));
    }

    private Object recoverJoinedLedger(byte[] source) throws Exception {
        String owner = OmrScoreInterpreter.class.getName();
        var component = Class.forName(owner + "$Component");
        var seedType = Class.forName(owner + "$AccidentalCandidate");
        var body = component.getDeclaredConstructors()[0];
        body.setAccessible(true);
        var candidate = seedType.getDeclaredConstructors()[0];
        candidate.setAccessible(true);
        var head = body.newInstance(230, 230, 244, 132, 140, 237f, 136f);
        var cross = body.newInstance(220, 204, 228, 127, 145, 216f, 136f);
        var seed = candidate.newInstance(cross, (byte) 0);
        var shape = OmrScoreInterpreter.class.getDeclaredMethod("isolatedWrittenDoubleSharp",
                byte[].class, byte[].class, byte[].class, int.class, int.class,
                java.util.List.class, component, java.util.List.class, float.class, boolean.class);
        shape.setAccessible(true);
        return shape.invoke(null, labels, gray, source, W, H,
                java.util.List.of(seed), head, java.util.List.of(head), (float) G, true);
    }

    @Test
    public void ledgerRecoveryPreservesSourceArrays() {
        drawing(false);
        var l = labels.clone();
        var g = gray.clone();
        notes();
        assertArrayEquals(l, labels);
        assertArrayEquals(g, gray);
    }
}
