// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class MiniatureRailJointHeadTest {
    private static final int WIDTH = 220, HEIGHT = 230;
    private static final byte INK = 94, PAPER = (byte) 231;
    private final byte[] raw = new byte[WIDTH * HEIGHT], labels = new byte[raw.length];

    public MiniatureRailJointHeadTest() {
        Arrays.fill(raw, PAPER);
    }

    @Test
    public void miniatureMaskOnACompleteRailJointIsRefused() throws Exception {
        assertTrue(run(true, true, false));
    }

    @Test
    public void sourceRailOrSeparateStemCannotBeSuppliedByTheModelAlone() throws Exception {
        assertFalse(run(false, true, false));
        Arrays.fill(raw, PAPER);
        Arrays.fill(labels, (byte) 0);
        assertFalse(run(true, false, false));
    }

    @Test
    public void detachedCueBelowTheBeamRetainsItsHead() throws Exception {
        assertFalse(run(true, true, true));
    }

    @Test
    public void beamCapCanOwnALargeTerminalMask() throws Exception {
        assertTrue(terminal(false, false));
    }

    @Test
    public void continuationOrSeparateHeadAcrossTheSeamRetainsTheCandidate() throws Exception {
        assertFalse(terminal(true, false));
        Arrays.fill(raw, PAPER);
        Arrays.fill(labels, (byte) 0);
        assertFalse(terminal(false, true));
    }

    @Test
    public void doubleBeamCapCanOwnADownstemMask() throws Exception {
        assertTrue(downstemCap(false, false));
    }

    @Test
    public void downstemCapNeedsBothShaftsAndClosedRails() throws Exception {
        assertFalse(downstemCap(true, false));
        Arrays.fill(raw, PAPER);
        Arrays.fill(labels, (byte) 0);
        assertFalse(downstemCap(false, true));
    }

    private boolean downstemCap(boolean continues, boolean missingLeftShaft) throws Exception {
        for (int x = 62; x <= (continues ? 153 : 136); x++) {
            int first = Math.round(119f - .16f * (x - 122));
            int second = Math.round(133f - .12f * (x - 122));
            for (int y = -4; y <= 4; y++) {
                raw[(first + y) * WIDTH + x] = INK;
                raw[(second + y) * WIDTH + x] = INK;
            }
        }
        for (int y = 55; y <= 122; y++) {
            int at = y * WIDTH + 103;
            if (!missingLeftShaft) raw[at] = (byte) 150;
            labels[at] = OmrMeasurePostProcessor.STEM_OR_REST;
        }
        for (int y = 48; y <= 132; y++) {
            raw[y * WIDTH + 135] = INK;
            raw[y * WIDTH + 136] = INK;
        }
        drawFilledHead(112, 55);
        drawFilledHead(144, 48);
        int area = 0;
        for (int y = 127; y <= 137; y++) {
            for (int x = 124; x <= 137; x++) {
                int at = y * WIDTH + x;
                if (raw[at] != INK) continue;
                labels[at] = OmrMeasurePostProcessor.NOTEHEAD;
                area++;
            }
        }
        var candidate = shape("Component", area, 124, 137, 127, 137, 130f, 132f);
        var left = shape("Component", 235, 103, 121, 47, 63, 112f, 55f);
        var right = shape("Component", 235, 135, 153, 40, 56, 144f, 48f);
        var staff = shape("Staff", 116f, 180f, 16f);
        var slots = staff.getClass().getDeclaredField("count");
        slots.setAccessible(true);
        slots.setInt(staff, 2);
        var rule = OmrScoreInterpreter.class.getDeclaredMethod("downstemRailCapHead",
                byte[].class, byte[].class, byte[].class, int.class, int.class,
                candidate.getClass(), staff.getClass(), List.class);
        rule.setAccessible(true);
        return (boolean) rule.invoke(null, labels, raw.clone(), raw, WIDTH, HEIGHT, candidate, staff,
                List.of(candidate, left, right));
    }

    private void drawFilledHead(int centerX, int centerY) {
        for (int y = -8; y <= 8; y++)
            for (int x = -9; x <= 9; x++)
                if (x * x / 81f + y * y / 64f <= 1)
                    raw[(y + centerY) * WIDTH + x + centerX] = INK;
    }

    private boolean terminal(boolean continues, boolean separateBody) throws Exception {
        for (int x = 92; x <= (continues ? 159 : 144); x++) {
            int y = Math.round(89 - (x - 90) * .24f);
            for (int t = -4; t <= 4; t++) {
                raw[(y + t) * WIDTH + x] = INK;
                raw[(y + t + 13) * WIDTH + x] = INK;
            }
        }
        for (int y = 80; y <= 132; y++) {
            raw[y * WIDTH + 144] = y < 95 ? INK : (byte) 162;
            labels[y * WIDTH + 144] = OmrMeasurePostProcessor.STEM_OR_REST;
        }
        for (int y = 123; y <= 141; y++)
            for (int x = 127; x <= 145; x++)
                if ((x - 136) * (x - 136) + (y - 132) * (y - 132) <= 81)
                    raw[y * WIDTH + x] = INK;
        for (int y = 73; y <= 91; y++) {
            for (int x = 130; x <= 145; x++) {
                int i = y * WIDTH + x;
                if (separateBody && (x - 136) * (x - 136) + (y - 83) * (y - 83) <= 64)
                    raw[i] = INK;
                if (raw[i] == INK) labels[i] = OmrMeasurePostProcessor.NOTEHEAD;
            }
        }
        var candidate = shape("Component", 190, 130, 145, 73, 91, 138f, 79f);
        var owner = shape("Component", 240, 127, 145, 123, 141, 136f, 132f);
        var staff = shape("Staff", 78f, 142f, 16f);
        var slots = staff.getClass().getDeclaredField("count");
        slots.setAccessible(true);
        slots.setInt(staff, 2);
        var rule = OmrScoreInterpreter.class.getDeclaredMethod("terminalRailJointHead",
                byte[].class, byte[].class, byte[].class, int.class, int.class,
                candidate.getClass(), staff.getClass(), List.class);
        rule.setAccessible(true);
        return (boolean) rule.invoke(null, labels, raw.clone(), raw, WIDTH, HEIGHT, candidate, staff,
                List.of(candidate, owner));
    }

    private boolean run(boolean originalRail, boolean originalShaft, boolean detached) throws Exception {
        for (int x = 68; x <= 142; x++) {
            int y = Math.round(90f - (x - 80) * .22f);
            for (int t = -4; t <= 4; t++) {
                raw[(y + t) * WIDTH + x] = INK;
                raw[(y + t + 13) * WIDTH + x] = INK;
            }
        }
        for (int y = 99; y <= 182; y++) {
            raw[y * WIDTH + 99] = (byte) 162;
            labels[y * WIDTH + 99] = OmrMeasurePostProcessor.STEM_OR_REST;
        }
        for (int y = 172; y <= 188; y++)
            for (int x = 81; x <= 99; x++)
                if ((x - 90) * (x - 90) / 81f + (y - 180) * (y - 180) / 64f <= 1)
                    raw[y * WIDTH + x] = INK;
        int centerY = detached ? 105 : 98;
        for (int y = centerY - 3; y <= centerY + 3; y++) {
            for (int x = 97; x <= 105; x++) {
                int index = y * WIDTH + x;
                labels[index] = OmrMeasurePostProcessor.NOTEHEAD;
                if (detached) raw[index] = INK;
            }
        }
        var prepared = raw.clone();
        if (!originalRail)
            for (int y = 73; y < 98; y++) Arrays.fill(raw, y * WIDTH + 76, y * WIDTH + 93, PAPER);
        if (!originalShaft)
            for (int y = 109; y < 170; y++) raw[y * WIDTH + 99] = PAPER;
        var candidate = shape("Component", 63, 97, 105, centerY - 3, centerY + 3, 101f, (float) centerY);
        var owner = shape("Component", 222, 81, 99, 172, 188, 90f, 180f);
        var staff = shape("Staff", 87f, 151f, 16f);
        var slots = staff.getClass().getDeclaredField("count");
        slots.setAccessible(true);
        slots.setInt(staff, 2);
        var rule = OmrScoreInterpreter.class.getDeclaredMethod("miniatureRailJointHead",
                byte[].class, byte[].class, byte[].class, int.class, int.class,
                candidate.getClass(), staff.getClass(), List.class);
        rule.setAccessible(true);
        return (boolean) rule.invoke(null, labels, prepared, raw, WIDTH, HEIGHT, candidate, staff,
                List.of(candidate, owner));
    }

    private Object shape(String name, Object... args) throws Exception {
        var c = Class.forName(OmrScoreInterpreter.class.getName() + "$" + name).getDeclaredConstructors()[0];
        c.setAccessible(true);
        return c.newInstance(args);
    }
}
