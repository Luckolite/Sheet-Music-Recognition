// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class FadedLowerLedgerAdmissionTest {
    private static final int WIDTH = 240, HEIGHT = 220, X = 124;
    private static final byte PAPER = (byte) 232, INK = 95;

    @Test
    public void secondLedgerAndTheSpaceBelowItAreDistinctPitches() throws Exception {
        assertEquals(-4, step(134, false, false, false));
        assertEquals(-5, step(144, false, false, false));
    }

    @Test
    public void originalLedgerCannotBeReplacedByThePreparedPlane() throws Exception {
        assertEquals(0, step(134, true, false, false));
    }

    @Test
    public void rightHandDividerDoesNotReplaceTheLeftStem() throws Exception {
        assertEquals(0, step(144, false, true, false));
    }

    @Test
    public void anAdditionalLedgerRefusesTheSecondLedgerPitch() throws Exception {
        assertEquals(0, step(134, false, false, true));
    }

    @Test
    public void twoRailsAndThreeCompleteShaftsCanOwnOneFadedAttachment() throws Exception {
        assertTrue(beam(false, false, false));
    }

    @Test
    public void aWhiteShaftGapOrMissingRailRefusesTheSixteenth() throws Exception {
        assertFalse(beam(true, false, false));
        assertFalse(beam(false, true, false));
    }

    @Test
    public void aThirdPrintedRailCannotBeReadAsADoubleBeam() throws Exception {
        assertFalse(beam(false, false, true));
    }

    private boolean beam(boolean detached, boolean missingRail, boolean thirdRail) throws Exception {
        var raw = new byte[WIDTH * HEIGHT];
        Arrays.fill(raw, PAPER);
        var labels = new byte[raw.length];
        int[] axes = {39, 76, 101, 124};
        int[] heads = {127, 138, 126, 140};
        for (int i = 0; i < axes.length; i++) {
            for (int y = heads[i] + 8; y <= 163; y++) {
                int at = y * WIDTH + axes[i];
                raw[at] = i == 1 ? (byte) 204 : (byte) 140;
                if (i != 1 || y < 150) labels[at] = OmrMeasurePostProcessor.STEM_OR_REST;
            }
        }
        for (int y = 159; y <= 167; y++) Arrays.fill(raw, y * WIDTH + 39, y * WIDTH + 125, INK);
        for (int y = 173; y <= 181; y++) Arrays.fill(raw, y * WIDTH + 39, y * WIDTH + 125, INK);
        if (thirdRail)
            for (int y = 187; y <= 195; y++) Arrays.fill(raw, y * WIDTH + 82, y * WIDTH + 108, INK);
        var prepared = raw.clone();
        if (detached)
            for (int y = 149; y <= 158; y++) raw[y * WIDTH + 76] = PAPER;
        if (missingRail)
            for (int y = 173; y <= 181; y++) Arrays.fill(prepared, y * WIDTH + 50, y * WIDTH + 107, PAPER);
        var owner = shape("Staff", 32f, 96f, 16f);
        var a = shape("Component", 230, axes[0], axes[0] + 16, heads[0] - 8, heads[0] + 8,
                axes[0] + 8f, (float) heads[0]);
        var b = shape("Component", 230, axes[1], axes[1] + 16, heads[1] - 8, heads[1] + 8,
                axes[1] + 8f, (float) heads[1]);
        var c = shape("Component", 230, axes[2], axes[2] + 16, heads[2] - 8, heads[2] + 8,
                axes[2] + 8f, (float) heads[2]);
        var d = shape("Component", 230, axes[3], axes[3] + 16, heads[3] - 8, heads[3] + 8,
                axes[3] + 8f, (float) heads[3]);
        var method = OmrScoreInterpreter.class.getDeclaredMethod("fadedLowerLedgerBeamInk",
                byte[].class, byte[].class, byte[].class, int.class, int.class, owner.getClass(),
                a.getClass(), a.getClass(), a.getClass(), a.getClass());
        method.setAccessible(true);
        return (boolean) method.invoke(null, labels, prepared, raw, WIDTH, HEIGHT, owner, a, b, c, d);
    }

    private int step(int centerY, boolean missingSource, boolean dividerOnly, boolean thirdRule)
            throws Exception {
        var raw = new byte[WIDTH * HEIGHT];
        Arrays.fill(raw, PAPER);
        var labels = new byte[raw.length];
        for (int y = centerY - 9; y <= centerY + 9; y++)
            for (int x = X - 9; x <= X + 9; x++)
                if ((x - X) * (x - X) + (y - centerY) * (y - centerY) <= 81)
                    raw[y * WIDTH + x] = INK;
        stripe(raw, 114);
        stripe(raw, 132);
        if (thirdRule) stripe(raw, 150);

        int shaft = dividerOnly ? X + 12 : X - 8;
        for (int y = centerY + 7; y <= centerY + 27; y++) {
            raw[y * WIDTH + shaft] = (byte) 155;
            labels[y * WIDTH + shaft] = OmrMeasurePostProcessor.STEM_OR_REST;
        }

        var prepared = raw.clone();
        if (missingSource)
            for (int y = 111; y <= 117; y++) Arrays.fill(raw, y * WIDTH + X - 15, y * WIDTH + X + 16, PAPER);

        var owner = shape("Staff", 32f, 96f, 16f);
        var count = owner.getClass().getDeclaredField("count");
        count.setAccessible(true);
        count.setInt(owner, 2);
        var note = shape("Component", 253, X - 9, X + 9, centerY - 9, centerY + 9,
                (float) X, (float) centerY);
        var method = OmrScoreInterpreter.class.getDeclaredMethod("fadedSecondLowerLedgerStep",
                byte[].class, byte[].class, byte[].class, int.class, int.class, note.getClass(),
                owner.getClass(), owner.getClass());
        method.setAccessible(true);
        return (int) method.invoke(null, labels, prepared, raw, WIDTH, HEIGHT, note, owner, owner);
    }

    private void stripe(byte[] ink, int centerY) {
        for (int row = centerY - 1; row <= centerY + 1; row++)
            Arrays.fill(ink, row * WIDTH + X - 12, row * WIDTH + X + 13, INK);
    }

    private Object shape(String name, Object... args) throws Exception {
        var type = Class.forName(OmrScoreInterpreter.class.getName() + "$" + name);
        var ctor = type.getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        return ctor.newInstance(args);
    }
}
