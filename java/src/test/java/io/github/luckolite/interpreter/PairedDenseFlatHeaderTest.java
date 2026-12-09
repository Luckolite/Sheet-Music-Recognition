// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class PairedDenseFlatHeaderTest {
    private static final int W = 420, H = 365, GAP = 16;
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

    private void flat(int x, int y, boolean sourceVisible) {
        for (int dy = -32; dy <= 8; dy++)
            for (int xx = x; xx <= x + 2; xx++) ink(xx, y + dy, 3, sourceVisible);
        for (int dy = -7; dy <= 7; dy++)
            for (int dx = 3; dx <= 13; dx++) {
                double distance = Math.pow((dx - 4) / 9., 2) + Math.pow(dy / 7., 2);
                if (distance >= .40 && distance <= 1) ink(x + dx, y + dy, 3, sourceVisible);
            }
    }

    @SuppressWarnings("unchecked")
    private List<Integer> decode(boolean intactCopy) throws ReflectiveOperationException {
        Arrays.fill(gray, (byte) 255);
        Arrays.fill(source, (byte) 255);
        int[] tops = {100, 220};
        int[][] pitchSteps = {{4, 7, 3, 6}, {2, 5, 1, 4}};
        for (int lane = 0; lane < tops.length; lane++) {
            int top = tops[lane];
            for (int line = 0; line < 5; line++)
                for (int x = 30; x < W - 12; x++) ink(x, top + line * GAP, 4, true);
            for (int i = 0; i < 4; i++)
                flat(90 + 10 * i, top + 4 * GAP - pitchSteps[lane][i] * GAP / 2,
                        intactCopy || lane != 1 || i != 1);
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
                candidateFactory.newInstance(glyphFactory.newInstance(380, 46, 66, 220, 269, 59f, 242f),
                        (byte) 3));
        var unavailable = budget.getDeclaredMethod("unavailable");
        unavailable.setAccessible(true);
        var read = OmrScoreInterpreter.class.getDeclaredMethod("detectKeyChangesWithHeaders",
                byte[].class, byte[].class, byte[].class, int.class, int.class, List.class,
                List.class, List.class, List.class, List.class, budget);
        read.setAccessible(true);
        var keys = (List<ScoreKeyChange>) read.invoke(null, labels, gray, source, W, H,
                List.of(new MeasureRegion(153f / W, .96f, .22f, .84f)),
                staves, headers, List.of(), new ArrayList<>(), unavailable.invoke(null));
        return keys.stream().map(ScoreKeyChange::fifths).toList();
    }

    @Test
    public void restoresFourCompactFlatColumnsCorroboratedAcrossTheGrandStaff() throws Exception {
        assertEquals(List.of(-4), decode(true));
    }

    @Test
    public void rejectsAnIncompleteOriginalCopy() throws Exception {
        assertEquals(List.of(), decode(false));
    }
    private int denseRun(int shift, int extraDisplacement, int sourceFlats, int ownedFlats)
            throws Exception {
        Arrays.fill(gray, (byte) 255);
        Arrays.fill(source, (byte) 255);
        int top = 100, bottom = top + 4 * GAP;
        for (int line = 0; line < 5; line++)
            for (int x = 35; x < W - 20; x++) ink(x, top + line * GAP, 4, true);
        String owner = OmrScoreInterpreter.class.getName();
        var staff = Class.forName(owner + "$Staff");
        var component = Class.forName(owner + "$Component");
        var candidate = Class.forName(owner + "$AccidentalCandidate");
        var staffFactory = staff.getDeclaredConstructor(float.class, float.class, float.class);
        var glyph = component.getDeclaredConstructor(int.class, int.class, int.class,
                int.class, int.class, float.class, float.class);
        var accidental = candidate.getDeclaredConstructor(component, byte.class);
        var index = staff.getDeclaredField("index");
        var count = staff.getDeclaredField("count");
        var scan = OmrScoreInterpreter.class.getDeclaredMethod("denseOpeningFlatMembers", byte[].class,
                byte[].class, byte[].class, int.class, int.class, staff, float.class,
                List.class, List.class, int.class, List.class);
        for (var item : List.of(staffFactory, glyph, accidental, index, count, scan)) item.setAccessible(true);
        var upper = staffFactory.newInstance((float) top, (float) bottom, (float) GAP);
        index.setInt(upper, 0);
        count.setInt(upper, 2);
        var candidates = new ArrayList<>();
        var reserved = new ArrayList<>();
        candidates.add(accidental.newInstance(glyph.newInstance(900, 65, 105, 72, 186, 82f, 132f), (byte) 3));
        var firstHead = glyph.newInstance(230, 239, 256, 94, 113, 248f, 103f);
        int[] steps = {4, 7, 3, 6, 2, 5};
        for (int i = 0; i < steps.length; i++) {
            int left = 121 + 15 * i, center = bottom - steps[i] * GAP / 2;
            center -= shift + (i == 3 ? extraDisplacement : 0);
            flat(left, center, i < sourceFlats);
            for (int y = center + 9; y <= center + 13; y++)
                for (int x = left; x <= left + 2; x++) ink(x, y, 3, i < sourceFlats);
            var symbol = glyph.newInstance(190, left, left + 13, center - 32, center + 13,
                    left + 4f, center - 5f);
            reserved.add(symbol);
            candidates.add(accidental.newInstance(symbol, (byte) 3));
        }
        return ((List<?>) scan.invoke(null, labels, gray, source, W, H, upper, 214f,
                candidates, List.of(firstHead), 6, reserved.subList(0, ownedFlats))).size();
    }

    @Test
    public void onlyACompleteReservedDenseRunCanCorroborateTheOtherStaff() throws Exception {
        assertEquals(6, denseRun(0, 0, 0, 6));
        assertEquals(0, denseRun(0, 0, 0, 5));
    }

    @Test
    public void fitsACommonSmallPhaseShiftOnlyWithMatchingSourceFlatInk() throws Exception {
        assertEquals(6, denseRun(5, 8, 6, 0));
        assertEquals(0, denseRun(5, 8, 2, 0));
        assertEquals(0, denseRun(5, 17, 6, 0));
    }

}
