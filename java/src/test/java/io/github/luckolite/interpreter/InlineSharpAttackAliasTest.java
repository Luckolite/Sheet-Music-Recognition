// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class InlineSharpAttackAliasTest {
    private static final int WIDTH = 400, HEIGHT = 360, GAP = 16, BOUNDARY = 120;
    private static final int UPPER = 90, LOWER = 212;
    private final byte[] labels = new byte[WIDTH * HEIGHT];
    private final byte[] prepared = new byte[labels.length];
    private final byte[] source = new byte[labels.length];

    @Test public void pairedHeaderOwnsOnlyTheSyntheticFirstSharpAttack() throws Exception {
        assertEquals(1, decode(true, false));
    }

    @Test public void lostOriginalSharpCannotOwnAnAttack() throws Exception {
        assertEquals(0, decode(false, false));
    }

    @Test public void supportedHeadKeepsItsOwnership() throws Exception {
        assertEquals(0, decode(true, true));
    }

    private int decode(boolean originalSharp, boolean realHead) throws Exception {
        Arrays.fill(prepared, (byte) 255);
        Arrays.fill(source, (byte) 255);
        for (int top : new int[]{UPPER, LOWER})
            for (int line = 0; line < 5; line++)
                for (int x = 30; x < WIDTH - 20; x++)
                    ink(x, top + line * GAP, OmrMeasurePostProcessor.STAFF, true);
        for (int y = UPPER; y <= LOWER + GAP * 4; y++)
            for (int x = 107; x <= 113; x++) ink(x, y, OmrMeasurePostProcessor.STEM_OR_REST, true);

        var upper = member("Staff", (float) UPPER, UPPER + GAP * 4f, (float) GAP);
        var lower = member("Staff", (float) LOWER, LOWER + GAP * 4f, (float) GAP);
        set(upper, "count", 2);
        set(lower, "count", 2);
        set(lower, "index", 1);
        var candidates = new ArrayList<>();
        int[] upperSteps = {8, 5, 9, 6, 3};
        for (int i = 0; i < upperSteps.length; i++) {
            int x = 122 + i * 16;
            int upperY = UPPER + GAP * 4 - upperSteps[i] * GAP / 2;
            int lowerY = LOWER + GAP * 4 - (upperSteps[i] - 2) * GAP / 2;
            sharp(x, upperY, i > 0, originalSharp || i > 0);
            sharp(x, lowerY, true, true);
            if (i > 0) candidates.add(semanticSharp(x, upperY));
            candidates.add(semanticSharp(x, lowerY));
        }
        var alias = member("Component", 15 * 11, 113, 127, UPPER + 2, UPPER + 12,
                120f, UPPER + 7f);
        if (realHead)
            for (int y = UPPER + 3; y <= UPPER + 10; y++)
                for (int x = 115; x <= 125; x++) ink(x, y, OmrMeasurePostProcessor.NOTEHEAD, true);
        var firstUpper = member("Component", 150, 238, 255, UPPER + 32, UPPER + 48, 246f, UPPER + 40f);
        var firstLower = member("Component", 150, 242, 260, LOWER + 32, LOWER + 48, 251f, LOWER + 40f);
        var heads = List.of(alias, firstUpper, firstLower);
        var regions = List.of(new MeasureRegion(.15f, .28f, .16f, .84f),
                new MeasureRegion((float) BOUNDARY / WIDTH, .90f, .16f, .84f));
        var budget = Class.forName(OmrScoreInterpreter.class.getName() + "$RawCourtesyBudget");
        var unavailable = budget.getDeclaredMethod("unavailable");
        unavailable.setAccessible(true);
        var detect = OmrScoreInterpreter.class.getDeclaredMethod("detectKeyChangesWithHeaders",
                byte[].class, byte[].class, byte[].class, int.class, int.class, List.class,
                List.class, List.class, List.class, List.class, budget, byte[].class, List.class, Map.class);
        detect.setAccessible(true);
        var owned = new ArrayList<>();
        var keys = (List<?>) detect.invoke(null, labels, prepared, source, WIDTH, HEIGHT, regions,
                List.of(upper, lower), candidates, heads, new ArrayList<>(), unavailable.invoke(null),
                source, owned, null);
        assertEquals(List.of(new ScoreKeyChange(1, 5)), keys);
        if (!owned.isEmpty()) assertEquals(List.of(alias), owned);
        return owned.size();
    }

    private Object semanticSharp(int x, int y) throws Exception {
        var component = member("Component", 170, x - 8, x + 7, y - 21, y + 19, (float) x, (float) y);
        return member("AccidentalCandidate", component, OmrMeasurePostProcessor.CLEF_OR_KEY);
    }

    private void sharp(int x, int y, boolean semantic, boolean original) {
        byte label = semantic ? OmrMeasurePostProcessor.CLEF_OR_KEY : 0;
        for (int shaft : new int[]{x - 5, x + 3})
            for (int dx = 0; dx < 2; dx++)
                for (int yy = y - 21; yy <= y + 19; yy++) ink(shaft + dx, yy, label, original);
        for (int bar : new int[]{y - 5, y + 6})
            for (int xx = x - 8; xx <= x + 7; xx++)
                for (int dy = 0; dy < 3; dy++) ink(xx, bar + dy - (xx - x + 8) / 4, label, original);
    }

    private void ink(int x, int y, byte label, boolean original) {
        labels[y * WIDTH + x] = label;
        prepared[y * WIDTH + x] = 0;
        if (original) source[y * WIDTH + x] = 0;
    }

    private static Object member(String name, Object... args) throws Exception {
        var type = Class.forName(OmrScoreInterpreter.class.getName() + "$" + name);
        for (var constructor : type.getDeclaredConstructors()) {
            if (constructor.getParameterCount() != args.length) continue;
            constructor.setAccessible(true);
            return constructor.newInstance(args);
        }
        throw new AssertionError(name);
    }

    private static void set(Object target, String name, int value) throws Exception {
        var field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.setInt(target, value);
    }
}
