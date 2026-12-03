// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Constructor;
import java.util.List;
import java.util.Map;
import org.junit.Test;

public class LoneHeaderSharpPitchTest {
    @Test
    public void flatBowlBelowTheFLineCannotReplaceAnEstablishedFlatKey() throws Exception {
        assertTrue(rejected(Map.of(candidate(51, 70), 60f)));
    }

    @Test
    public void incompleteGlyphCrossingTheFLineStillHasASharpReading() throws Exception {
        assertFalse(rejected(Map.of(candidate(27, 45), 60f)));
    }

    @Test
    public void competingOwnersKeepAReadingThatIntersectsTheFLine() throws Exception {
        assertFalse(rejected(Map.of(candidate(27, 45), 60f, candidate(51, 70), 60.1f)));
    }

    private static boolean rejected(Map<Object, Float> glyphs) throws Exception {
        var interpreter = OmrScoreInterpreter.class;
        var staff = nested("Staff");
        var frame = constructor(staff, float.class, float.class, float.class).newInstance(32f, 96f, 16f);
        var check = interpreter.getDeclaredMethod("offPitchLoneHeaderSharp", byte[].class, int.class,
                int.class, staff, float.class, Map.class, List.class, nested("Component"));
        check.setAccessible(true);
        return (boolean) check.invoke(null, new byte[100 * 120], 100, 120, frame, 60f, glyphs, List.of(), null);
    }

    private static Object candidate(int top, int bottom) throws Exception {
        Class<?> component = nested("Component");
        var shape = constructor(component, int.class, int.class, int.class, int.class, int.class,
                float.class, float.class).newInstance(120, 54, 67, top, bottom, 60f, (top + bottom) * .5f);
        return constructor(nested("AccidentalCandidate"), component, byte.class).newInstance(shape, (byte) 3);
    }

    private static Class<?> nested(String name) throws Exception {
        return Class.forName(OmrScoreInterpreter.class.getName() + "$" + name);
    }

    private static Constructor<?> constructor(Class<?> type, Class<?>... args) throws Exception {
        var ctor = type.getDeclaredConstructor(args);
        ctor.setAccessible(true);
        return ctor;
    }
}
