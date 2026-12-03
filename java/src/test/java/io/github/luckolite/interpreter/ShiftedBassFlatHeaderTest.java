// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class ShiftedBassFlatHeaderTest {
    private static final int W = 360, H = 216, GAP = 16, TOP = 100;
    private final byte[] labels = new byte[W * H];
    private final byte[] gray = new byte[W * H];
    private final byte[] shadow = new byte[W * H];

    private void ink(int x, int y, int label) {
        gray[y * W + x] = 0;
        shadow[y * W + x] = 20;
        labels[y * W + x] = (byte) label;
    }

    private void dot(int x, int y) {
        for (int dy = -4; dy <= 4; dy++)
            for (int dx = -4; dx <= 4; dx++)
                if (dx * dx + dy * dy <= 16) ink(x + dx, y + dy, 3);
    }

    private void flat(int x, int center) {
        for (int y = center - 28; y <= center + 7; y++)
            for (int xx = x; xx <= x + 2; xx++) ink(xx, y, 3);
        for (int y = center - 7; y <= center + 7; y++)
            for (int xx = x + 2; xx <= x + 12; xx++) {
                double position = Math.pow((xx - x - 3) / 9., 2) + Math.pow((y - center) / 7., 2);
                if (position >= .35 && position <= 1) ink(xx, y, 3);
            }
    }

    private static Constructor<?> constructor(Class<?> type, Class<?>... arguments)
            throws ReflectiveOperationException {
        var result = type.getDeclaredConstructor(arguments);
        result.setAccessible(true);
        return result;
    }

    @SuppressWarnings("unchecked")
    private List<Integer> readKey(boolean lowerDot, int secondFlatOffset)
            throws ReflectiveOperationException {
        Arrays.fill(gray, (byte) 255);
        Arrays.fill(shadow, (byte) 154);
        for (int line = 0; line < 5; line++)
            for (int x = 11; x < W - 11; x++) {
                ink(x, TOP + line * GAP, 4);
                ink(x, TOP + line * GAP + 1, 4);
            }

        for (int y = TOP; y <= 152; y++) {
            int right = 75 - Math.max(0, y - 114) / 2;
            for (int x = right - 7; x <= right; x++) ink(x, y, 3);
        }
        dot(82, 108);
        if (lowerDot) dot(82, 124);
        flat(97, 148);
        flat(116, 124 + secondFlatOffset);
        flat(135, 156);

        String owner = OmrScoreInterpreter.class.getName();
        var component = Class.forName(owner + "$Component");
        var candidate = Class.forName(owner + "$AccidentalCandidate");
        var staff = Class.forName(owner + "$Staff");
        var budget = Class.forName(owner + "$RawCourtesyBudget");
        var glyph = constructor(component, int.class, int.class, int.class, int.class, int.class,
                float.class, float.class);
        var accidental = constructor(candidate, component, byte.class);
        var frame = constructor(staff, float.class, float.class, float.class);
        var headers = new ArrayList<>();
        headers.add(accidental.newInstance(glyph.newInstance(360, 49, 75, 100, 152, 63f, 125f),
                (byte) 3));
        int[] centers = {148, 124 + secondFlatOffset, 156};
        for (int i = 0; i < centers.length; i++) {
            int left = 97 + i * 19, center = centers[i];
            headers.add(accidental.newInstance(glyph.newInstance(190, left, left + 12, center - 28,
                    center + 7, left + 4f, center - 7f), (byte) 3));
        }
        var unavailable = budget.getDeclaredMethod("unavailable");
        unavailable.setAccessible(true);
        var read = OmrScoreInterpreter.class.getDeclaredMethod("detectKeyChangesWithHeaders",
                byte[].class, byte[].class, byte[].class, int.class, int.class, List.class,
                List.class, List.class, List.class, List.class, budget);
        read.setAccessible(true);
        var shiftedStaff = frame.newInstance(110f, 174f, 16f);
        var track = staff.getDeclaredField("pitchTrack");
        track.setAccessible(true);
        track.set(shiftedStaff, StaffPitchTrack.linear(W, TOP + 4 * GAP, GAP, 0));
        var keys = (List<ScoreKeyChange>) read.invoke(null, labels, gray, shadow, W, H,
                List.of(new MeasureRegion(180f / W, .96f, .3f, .85f)),
                List.of(shiftedStaff), headers, List.of(), new ArrayList<>(),
                unavailable.invoke(null));
        return keys.stream().map(ScoreKeyChange::fifths).toList();
    }

    @Test
    public void restoresThreeFlatsBeforeTheOpeningMeasure() throws Exception {
        assertEquals(List.of(-3), readKey(true, 0));
    }

    @Test
    public void rejectsMissingBassClefDotOrIncorrectFlatStep() throws Exception {
        assertEquals(List.of(), readKey(false, 0));
        assertEquals(List.of(), readKey(true, 8));
    }
}
