// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BassLedgerQuarterTieTest {
    private static final int WIDTH = 230, HEIGHT = 165, NOTE_Y = 98;
    private static final float GAP = 22f;
    private final byte[] original = new byte[WIDTH * HEIGHT];

    public BassLedgerQuarterTieTest() {
        Arrays.fill(original, (byte) 232);
    }

    @Test
    public void shortReturningUpperArcHasSourceEvidence() throws Exception {
        draw(60, 106, true, 0f, 1f);
        assertTrue(check("closedLedgerTie", 60, 106, original));
    }

    @Test
    public void darkUpperInkWithoutOriginalCurvatureDoesNotCarry() throws Exception {
        draw(60, 106, true, 0f, 1f);
        byte[] bare = original.clone();
        Arrays.fill(bare, (byte) 232);
        assertFalse(check("closedLedgerTie", 60, 106, bare));
        Arrays.fill(original, (byte) 232);
        for (int x = 62; x <= 103; x++) ink(x, NOTE_Y - 25);
        assertFalse(check("closedLedgerTie", 60, 106, original));
    }

    @Test
    public void lowerArcReturnsAboveTheNextStaffRule() throws Exception {
        lowerRule();
        draw(55, 150, false, .16f, .82f);
        assertTrue(check("spacedBassChordTie", 55, 150, original));
    }

    @Test
    public void staffRuleAndIncompleteLowerArcDoNotTie() throws Exception {
        lowerRule();
        assertFalse(check("spacedBassChordTie", 55, 150, original));
        draw(55, 150, false, .16f, .61f);
        assertFalse(check("spacedBassChordTie", 55, 150, original));
    }

    private void draw(int start, int end, boolean above, float from, float to) {
        for (int x = Math.round(start + from * (end - start)); x <= Math.round(start + to * (end - start)); x++) {
            float p = (x - start) / (float) (end - start);
            float bend = 4 * p * (1 - p);
            int y = Math.round(NOTE_Y + GAP * (above ? -.88f - .32f * bend : .10f + .53f * bend));
            ink(x, y);
        }
    }

    private void lowerRule() {
        for (int x = 0; x < WIDTH; x++) ink(x, NOTE_Y + Math.round(GAP));
    }

    private void ink(int x, int y) {
        original[y * WIDTH + x] = 116;
        original[(y + 1) * WIDTH + x] = (byte) 154;
    }

    private boolean check(String method, int left, int right, byte[] raw) throws Exception {
        var ink = OmrScoreInterpreter.class;
        var head = Class.forName(ink.getName() + "$Component");
        var constructor = head.getDeclaredConstructors()[0];
        constructor.setAccessible(true);
        var first = constructor.newInstance(300, left - 10, left + 10, NOTE_Y - 10, NOTE_Y + 10,
                (float) left, (float) NOTE_Y);
        var last = constructor.newInstance(300, right - 10, right + 10, NOTE_Y - 10, NOTE_Y + 10,
                (float) right, (float) NOTE_Y);
        var prove = ink.getDeclaredMethod(method, byte[].class, byte[].class, int.class, int.class,
                head, head, float.class);
        prove.setAccessible(true);
        return (boolean) prove.invoke(null, original, raw, WIDTH, HEIGHT, first, last, GAP);
    }
}
