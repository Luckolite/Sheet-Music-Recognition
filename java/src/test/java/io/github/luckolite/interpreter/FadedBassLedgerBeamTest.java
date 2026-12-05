// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

/** A faded bass ledger head needs two printed ledger rules and a connected double beam. */
public class FadedBassLedgerBeamTest {
    private static final int WIDTH = 300, HEIGHT = 380;
    private static final float GAP = 20f;
    private final byte[] raw = new byte[WIDTH * HEIGHT], labels = new byte[raw.length];

    public FadedBassLedgerBeamTest() {
        Arrays.fill(raw, (byte) 235);
    }

    @Test
    public void acceptsTwoRailsAndConnectedShafts() throws Exception {
        check(true, true, true, true);
    }

    @Test
    public void refusesSingleRail() throws Exception {
        check(false, true, true, false);
    }

    @Test
    public void refusesDetachedShaft() throws Exception {
        check(true, false, true, false);
    }

    @Test
    public void refusesOneLedgerRule() throws Exception {
        check(true, true, false, false);
    }

    @Test
    public void completeFourHeadBeamOwnsTheTwoEarlierShafts() throws Exception {
        var result = earlyBassHeads(true, true);
        assertEquals(2, result.size());
    }

    @Test
    public void brokenOriginalRailOrFaintUnlabelledStemDoesNotJoinEarlierHeads() throws Exception {
        assertEquals(0, earlyBassHeads(false, true).size());
        Arrays.fill(raw, (byte) 235);
        Arrays.fill(labels, (byte) 0);
        assertEquals(0, earlyBassHeads(true, false).size());
    }

    private List<?> earlyBassHeads(boolean continuousRail, boolean semanticStem) throws Exception {
        var first = oval(46, 242);
        var second = oval(80, 173);
        var prior = oval(110, 151);
        var head = oval(155, 82);
        shaft(37, 242, 295);
        shaft(71, 173, 279);
        shaft(101, 151, 263);
        shaft(146, 82, 243);
        if (!semanticStem)
            for (int y = 180; y < 270; y++) labels[y * WIDTH + 71] = 0;
        for (int x = 37; x <= 146; x++) {
            int beam = Math.round(243 + (146 - x) * .45f);
            for (int y = beam - 7; y <= beam + 7; y++) raw[y * WIDTH + x] = 95;
            if (continuousRail || x < 48 || x > 72)
                for (int y = beam + 14; y <= beam + 28; y++) raw[y * WIDTH + x] = 95;
        }
        var treble = staff(8f, 88f, 0);
        var bass = staff(132f, 212f, 1);
        var rule = OmrScoreInterpreter.class.getDeclaredMethod("fadedBassBeamStarts",
                byte[].class, byte[].class, byte[].class, int.class, int.class, head.getClass(),
                head.getClass(), bass.getClass(), bass.getClass(), List.class, List.class,
                MeasureRegion.class);
        rule.setAccessible(true);
        var result = (List<?>) rule.invoke(null, labels, raw.clone(), raw, WIDTH, HEIGHT, head, prior,
                bass, bass, List.of(treble, bass), List.of(head, prior, second, first),
                new MeasureRegion(0f, 1f, .1f, .8f));
        if (result.size() == 2) {
            assertSame(first, result.get(0));
            assertSame(second, result.get(1));
        }
        return result;
    }

    private void check(boolean secondRail, boolean connected, boolean innerLedger, boolean accept)
            throws Exception {
        var prior = oval(110, 151);
        var head = oval(155, 82);
        shaft(101, 151, 243);
        shaft(146, 82, connected ? 225 : 165);
        for (int x = 101; x <= 146; x++) {
            int beam = Math.round(243 - (x - 101) * .45f);
            for (int y = beam - 7; y <= beam + 7; y++) raw[y * WIDTH + x] = 95;
            if (secondRail)
                for (int y = beam + 14; y <= beam + 28; y++) raw[y * WIDTH + x] = 95;
        }
        ledger(92);
        if (innerLedger) ledger(110);
        var treble = staff(8f, 88f, 0);
        var bass = staff(132f, 212f, 1);
        var rule = OmrScoreInterpreter.class.getDeclaredMethod("fadedBassLedgerBeam",
                byte[].class, byte[].class, byte[].class, int.class, int.class, head.getClass(),
                bass.getClass(), bass.getClass(), List.class, List.class);
        rule.setAccessible(true);
        var result = rule.invoke(null, labels, raw.clone(), raw, WIDTH, HEIGHT, head,
                bass, bass, List.of(treble, bass), List.of(head, prior));
        if (accept) assertSame(prior, result);
        else assertNull(result);
    }

    private void shaft(int x, int top, int end) {
        for (int y = top + 8; y <= end; y++) {
            raw[y * WIDTH + x] = (byte) 174;
            labels[y * WIDTH + x] = OmrMeasurePostProcessor.STEM_OR_REST;
        }
    }

    private void ledger(int row) {
        for (int y = row - 1; y <= row + 1; y++)
            for (int x = 139; x <= 169; x++) raw[y * WIDTH + x] = 125;
    }

    private Object oval(int x, int y) throws Exception {
        for (int dy = -9; dy <= 9; dy++)
            for (int dx = -9; dx <= 9; dx++)
                if (dx * dx + dy * dy <= 81) raw[(y + dy) * WIDTH + x + dx] = 100;
        var ctor = nested("Component").getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        return ctor.newInstance(253, x - 9, x + 9, y - 9, y + 9, (float) x, (float) y);
    }

    private Object staff(float top, float bottom, int index) throws Exception {
        var type = nested("Staff");
        var ctor = type.getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        var staff = ctor.newInstance(top, bottom, GAP);
        var count = type.getDeclaredField("count");
        count.setAccessible(true);
        count.setInt(staff, 2);
        var slot = type.getDeclaredField("index");
        slot.setAccessible(true);
        slot.setInt(staff, index);
        return staff;
    }

    private Class<?> nested(String name) throws ClassNotFoundException {
        return Class.forName(OmrScoreInterpreter.class.getName() + "$" + name);
    }
}
