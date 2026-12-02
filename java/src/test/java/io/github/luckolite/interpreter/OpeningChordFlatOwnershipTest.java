// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

/** Synthetic accidental ink carried by three simultaneous heads. */
public final class OpeningChordFlatOwnershipTest {
    private static final int WIDTH = 190, HEIGHT = 220;
    private static final float GAP = 16;
    private static final byte GLYPH = OmrMeasurePostProcessor.CLEF_OR_KEY;

    private final byte[] labels = new byte[WIDTH * HEIGHT];
    private final byte[] prepared = new byte[WIDTH * HEIGHT];
    private final byte[] source = new byte[WIDTH * HEIGHT];

    public OpeningChordFlatOwnershipTest() {
        Arrays.fill(prepared, (byte) 255);
        Arrays.fill(source, (byte) 255);
    }

    @Test
    public void twoFlatsAndNaturalBelongToOneChord() throws Exception {
        assertEquals(2, detect(true, false));
    }

    @Test
    public void bothRastersMustKeepTheNatural() throws Exception {
        assertEquals(0, detect(false, false));
    }

    @Test
    public void aStaggeredNoteDoesNotCloseTheChord() throws Exception {
        assertEquals(0, detect(true, true));
    }

    private int detect(boolean sourceNatural, boolean staggered) throws Exception {
        Class<?> root = OmrScoreInterpreter.class;
        Class<?> component = nested(root, "Component");
        Class<?> staff = nested(root, "Staff");
        Class<?> candidate = nested(root, "AccidentalCandidate");
        Class<?> glyph = nested(root, "SignatureGlyph");
        var candidateCtor = cons(candidate, component, byte.class);
        var glyphCtor = cons(glyph, float.class, int.class, float.class, component);
        var staffObject = cons(staff, float.class, float.class, float.class)
                .newInstance(96f, 160f, GAP);

        var lowerFlat = flat(component, 66, 128);
        var upperFlat = flat(component, 83, 104);
        var natural = natural(component, 90, 160);
        if (!sourceNatural) {
            for (int y = 137; y <= 183; y++)
                for (int x = 84; x <= 96; x++) source[y * WIDTH + x] = (byte) 255;
        }
        var run = new ArrayList<>();
        var recognized = new LinkedHashMap<>();
        for (var flat : List.of(lowerFlat, upperFlat)) {
            float x = centerX(component, flat);
            run.add(glyphCtor.newInstance(x, ScoreNoteEvent.ACCIDENTAL_FLAT, Float.NaN, null));
            recognized.put(candidateCtor.newInstance(flat, GLYPH), x);
        }
        recognized.put(candidateCtor.newInstance(natural, GLYPH), centerX(component, natural));
        var upperHead = head(component, 100, 104);
        var middleHead = head(component, 100, 128);
        var lowerHead = head(component, staggered ? 114 : 100, 160);
        var owners = new IdentityHashMap<>();
        var method = root.getDeclaredMethod("openingChordOwnsFlatPair",
                byte[].class, byte[].class, byte[].class, int.class, int.class, List.class,
                List.class, staff, float.class, List.class, Map.class, Map.class);
        method.setAccessible(true);
        boolean close = (Boolean) method.invoke(null, labels, prepared, source, WIDTH, HEIGHT,
                List.of(upperHead, middleHead, lowerHead), List.of(staffObject), staffObject, 100f,
                run, recognized, owners);
        assertEquals(close, !owners.isEmpty());
        if (close) {
            assertSame(upperFlat, owners.get(upperHead));
            assertSame(lowerFlat, owners.get(middleHead));
            assertFalse(owners.containsKey(lowerHead));
        }
        return owners.size();
    }

    private Object flat(Class<?> component, int x, int pitch) throws Exception {
        fill(x, x + 2, pitch - 28, pitch + 7);
        for (int y = pitch - 7; y <= pitch + 7; y++)
            for (int xx = x + 2; xx <= x + 12; xx++) {
                double radius = Math.pow((xx - x - 3) / 9d, 2) + Math.pow((y - pitch) / 7d, 2);
                if (radius <= 1 && radius >= .35) fill(xx, xx, y, y);
            }
        return body(component, x, x + 12, pitch - 28, pitch + 7);
    }

    private Object natural(Class<?> component, int x, int pitch) throws Exception {
        fill(x - 5, x - 4, pitch - 22, pitch + 9);
        fill(x + 4, x + 5, pitch - 9, pitch + 22);
        fill(x - 4, x + 4, pitch - 9, pitch - 7);
        fill(x - 4, x + 4, pitch + 7, pitch + 9);
        return body(component, x - 5, x + 5, pitch - 22, pitch + 22);
    }

    private void fill(int left, int right, int top, int bottom) {
        for (int y = top; y <= bottom; y++)
            for (int x = left; x <= right; x++) {
                int at = y * WIDTH + x;
                labels[at] = GLYPH;
                prepared[at] = 0;
                source[at] = 0;
            }
    }

    private Object body(Class<?> component, int left, int right, int top, int bottom) throws Exception {
        int count = 0, sx = 0, sy = 0;
        int minX = right, minY = bottom, maxX = left, maxY = top;
        for (int y = top; y <= bottom; y++)
            for (int x = left; x <= right; x++) {
                if (labels[y * WIDTH + x] != GLYPH) continue;
                count++;
                sx += x;
                sy += y;
                minX = Math.min(minX, x);
                minY = Math.min(minY, y);
                maxX = Math.max(maxX, x);
                maxY = Math.max(maxY, y);
            }
        return component(component, count, minX, maxX, minY, maxY, sx / (float) count, sy / (float) count);
    }

    private static Object head(Class<?> component, int left, int y) throws Exception {
        return component(component, 260, left, left + 19, y - 8, y + 8, left + 9.5f, y);
    }

    private static Object component(Class<?> type, int count, int left, int right, int top, int bottom,
            float x, float y) throws Exception {
        return cons(type, int.class, int.class, int.class, int.class, int.class, float.class, float.class)
                .newInstance(count, left, right, top, bottom, x, y);
    }

    private static float centerX(Class<?> component, Object glyph) throws Exception {
        var method = component.getDeclaredMethod("centerX");
        method.setAccessible(true);
        return (Float) method.invoke(glyph);
    }

    private static Class<?> nested(Class<?> root, String name) throws Exception {
        return Class.forName(root.getName() + "$" + name);
    }

    private static Constructor<?> cons(Class<?> type, Class<?>... args) throws Exception {
        var constructor = type.getDeclaredConstructor(args);
        constructor.setAccessible(true);
        return constructor;
    }
}
