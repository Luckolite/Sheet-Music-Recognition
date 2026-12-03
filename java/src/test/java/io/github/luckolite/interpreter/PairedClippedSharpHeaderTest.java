// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class PairedClippedSharpHeaderTest {
    private static final int W = 560, H = 365, GAP = 16;
    private final byte[] labels = new byte[W * H];
    private final byte[] gray = new byte[W * H];
    private final byte[] source = new byte[W * H];

    private void ink(int x, int y, int label, boolean sourceVisible) {
        labels[y * W + x] = (byte) label;
        gray[y * W + x] = 0;
        if (sourceVisible) source[y * W + x] = 0;
    }

    private void roundMark(int x, int y) {
        for (int dy = -3; dy <= 3; dy++)
            for (int dx = -3; dx <= 3; dx++)
                if (dx * dx + dy * dy <= 9) ink(x + dx, y + dy, 3, true);
    }

    private void sharp(int x, int y, boolean sourceVisible) {
        for (int shaft : new int[] {x - 5, x + 3})
            for (int dx = 0; dx < 2; dx++)
                for (int yy = y - 21; yy <= y + 19; yy++) ink(shaft + dx, yy, 0, sourceVisible);
        for (int bar : new int[] {y - 5, y + 6})
            for (int xx = x - 8; xx <= x + 7; xx++)
                for (int dy = 0; dy < 3; dy++) ink(xx, bar + dy - (xx - x + 8) / 4, 0, sourceVisible);
    }

    private void meter(int x, int top) {
        for (int y = 3; y <= 29; y++)
            for (int col = 0; col < 18; col++) {
                if (y < 9 || y > 22 || Math.abs(col - (18 - y * 3 / 4)) < 4)
                    ink(x + col, top + y, 0, true);
                if (col >= 11 || y < 17 && col < 6 || y >= 15 && y <= 20)
                    ink(x + col, top + GAP * 2 + y, 0, true);
            }
    }

    @SuppressWarnings("unchecked")
    private List<Integer> decode(boolean intactCopy, boolean pairedMeter) throws ReflectiveOperationException {
        Arrays.fill(gray, (byte) 255);
        Arrays.fill(source, (byte) 255);
        int[] tops = {100, 220};
        int[][] pitchSteps = {{8, 5, 9}, {6, 3, 7}};
        for (int lane = 0; lane < tops.length; lane++) {
            int top = tops[lane];
            for (int line = 0; line < 5; line++)
                for (int x = 30; x < W - 12; x++) ink(x, top + line * GAP, 4, true);
            for (int i = 0; i < 3; i++)
                sharp(87 + 16 * i + lane * 4, top + 4 * GAP - pitchSteps[lane][i] * GAP / 2,
                        intactCopy || lane != 1 || i != 1);
            if (pairedMeter || lane == 0) meter(134 + lane * 4, top);

        }
        for (int y = 220; y <= 269; y++) {
            int edge = 66 - Math.max(0, y - 236) / 3;
            for (int x = edge - 7; x <= edge; x++) ink(x, y, 3, true);
        }
        roundMark(74, 228);
        roundMark(74, 244);
        String owner = OmrScoreInterpreter.class.getName();
        var staff = Class.forName(owner + "$Staff");
        var component = Class.forName(owner + "$Component");
        var candidate = Class.forName(owner + "$AccidentalCandidate");
        var budget = Class.forName(owner + "$RawCourtesyBudget");
        var staffFactory = staff.getDeclaredConstructor(float.class, float.class, float.class);
        var glyphFactory = component.getDeclaredConstructor(int.class, int.class, int.class,
                int.class, int.class, float.class, float.class);
        var candidateFactory = candidate.getDeclaredConstructor(component, byte.class);
        var indexField = staff.getDeclaredField("index");
        var countField = staff.getDeclaredField("count");
        for (var member : List.of(staffFactory, glyphFactory, candidateFactory, indexField, countField))
            member.setAccessible(true);
        var staves = new ArrayList<>();
        for (int i = 0; i < tops.length; i++) {
            var lane = staffFactory.newInstance((float) tops[i], tops[i] + 4f * GAP, (float) GAP);
            countField.setInt(lane, 2);
            indexField.setInt(lane, i);
            staves.add(lane);
        }
        var headers = List.of(
                candidateFactory.newInstance(glyphFactory.newInstance(900, 34, 70, 72, 186, 51f, 132f),
                        (byte) 3),
                candidateFactory.newInstance(glyphFactory.newInstance(380, 41, 66, 220, 269, 59f, 242f),
                        (byte) 3));
        var unavailable = budget.getDeclaredMethod("unavailable");
        unavailable.setAccessible(true);
        var read = OmrScoreInterpreter.class.getDeclaredMethod("detectKeyChangesWithHeaders",
                byte[].class, byte[].class, byte[].class, int.class, int.class, List.class,
                List.class, List.class, List.class, List.class, budget);
        read.setAccessible(true);
        var keys = (List<ScoreKeyChange>) read.invoke(null, labels, gray, source, W, H,
                List.of(new MeasureRegion(405f / W, .96f, .22f, .84f)),
                staves, headers, List.of(), new ArrayList<>(), unavailable.invoke(null));
        return keys.stream().map(ScoreKeyChange::fifths).toList();
    }

    @Test
    public void restoresSharpsLeftOfThePlayableRectangle() throws Exception {
        assertEquals(List.of(3), decode(true, true));
    }

    @Test
    public void rejectsAnIncompleteOriginalCopy() throws Exception {
        assertEquals(List.of(), decode(false, true));
    }

    @Test
    public void rejectsAnUncorroboratedMeterBoundary() throws Exception {
        assertEquals(List.of(), decode(true, false));
    }
}
