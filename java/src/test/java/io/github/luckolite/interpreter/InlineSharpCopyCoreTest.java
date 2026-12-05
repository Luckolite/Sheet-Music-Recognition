// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class InlineSharpCopyCoreTest {
    @Test public void matchingCoresStayMatchedDespiteDifferentOuterBarInk() {
        var a = new float[28 * 17];
        var b = new float[a.length];
        for (int row = 0; row < 28; row++) {
            a[row * 17] = 200;
            b[row * 17 + 16] = 200;
            for (int column : new int[]{6, 10}) {
                a[row * 17 + column] = 1;
                b[row * 17 + column] = 1;
            }
        }
        assertEquals(1, OmrScoreInterpreter.sharpCoreSimilarity(a, b), 0);
    }

    @Test public void aSharedOuterStrokeCannotCorroborateDifferentCores() {
        var a = new float[28 * 17];
        var b = new float[a.length];
        for (int row = 0; row < 28; row++) {
            a[row * 17] = 200;
            b[row * 17] = 200;
            a[row * 17 + 6] = 1;
            b[row * 17 + 9] = 1;
        }
        assertEquals(0, OmrScoreInterpreter.sharpCoreSimilarity(a, b), 0);
        assertTrue(OmrScoreInterpreter.sharpCoreSimilarity(a, new float[a.length]) < .86);
    }

    @Test
    public void alignedWinningHeaderClaimsOnlyItsExactColumns() throws Exception {
        var headers = new java.util.ArrayList<Object>();
        var literals = new java.util.ArrayList<Object>();
        var upper = inlineVote(0, 0, headers, literals);
        var lower = inlineVote(1, .2f, headers, literals);
        var select = OmrScoreInterpreter.class.getDeclaredMethod("retainAlignedInlineSharpOwners",
                java.util.List.class, int.class, java.util.List.class);
        select.setAccessible(true);
        var owned = new java.util.ArrayList<Object>();
        select.invoke(null, java.util.List.of(upper, lower), 4, owned);
        assertEquals(headers, owned);
        assertTrue(literals.stream().noneMatch(owned::contains));

        owned.clear();
        select.invoke(null, java.util.List.of(upper, lower), 3, owned);
        assertTrue(owned.isEmpty());
        var displaced = inlineVote(2, 8f, new java.util.ArrayList<>(), new java.util.ArrayList<>());
        select.invoke(null, java.util.List.of(upper, displaced), 4, owned);
        assertTrue(owned.isEmpty());
    }

    private static Object inlineVote(int lane, float shift, java.util.List<Object> headers,
            java.util.List<Object> literals) throws Exception {
        float y = 70 + 200 * lane;
        var staff = inner("Staff", y, y + 64, 16f);
        var count = staff.getClass().getDeclaredField("count");
        count.setAccessible(true);
        count.setInt(staff, 3);
        var index = staff.getClass().getDeclaredField("index");
        index.setAccessible(true);
        index.setInt(staff, lane);
        var run = new java.util.ArrayList<Object>();
        var owners = new java.util.LinkedHashMap<Object, Float>();
        for (int i = 0; i < 5; i++) {
            float x = 116 + 19 * i + shift;
            var glyph = inner("Component", 375, (int) x - 8, (int) x + 7,
                    (int) y - 20, (int) y + 23, x, y);
            owners.put(inner("AccidentalCandidate", glyph, (byte) 3), x);
            if (i < 4) {
                run.add(inner("SignatureGlyph", x, ScoreNoteEvent.ACCIDENTAL_SHARP));
                headers.add(glyph);
            } else literals.add(glyph);
        }
        return inner("InlineSharpVote", staff, 100f, 216f, run, owners);
    }

    private static Object inner(String name, Object... args) throws Exception {
        var type = Class.forName(OmrScoreInterpreter.class.getName() + "$" + name);
        for (var constructor : type.getDeclaredConstructors()) {
            if (constructor.getParameterCount() != args.length) continue;
            constructor.setAccessible(true);
            return constructor.newInstance(args);
        }
        throw new AssertionError(name);
    }
}
