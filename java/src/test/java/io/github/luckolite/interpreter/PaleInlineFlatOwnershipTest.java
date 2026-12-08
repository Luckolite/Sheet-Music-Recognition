// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PaleInlineFlatOwnershipTest {
    private static final int WIDTH = 170, HEIGHT = 155;
    private static final float GAP = 20;

    private static byte[] rules() {
        byte[] plane = new byte[WIDTH * HEIGHT];
        Arrays.fill(plane, (byte) 232);
        draw(plane, 25, 38, 48, 118, 95);
        draw(plane, 68, 69, 30, 132, 130);
        draw(plane, 88, 89, 30, 132, 130);
        return plane;
    }

    private static byte[] flat() {
        var plane = rules();
        draw(plane, 50, 99, 77, 79, 154);
        draw(plane, 81, 84, 78, 88, 83);
        draw(plane, 83, 92, 86, 89, 86);
        draw(plane, 91, 95, 83, 87, 91);
        draw(plane, 94, 97, 78, 84, 92);
        return plane;
    }

    @Test
    public void paleSpineAndDarkBowlMustBothBePrinted() {
        assertTrue(proves(flat()));
        var noSpine = flat();
        draw(noSpine, 51, 72, 77, 79, 232);
        assertFalse(proves(noSpine));
        var noBowl = flat();
        draw(noBowl, 81, 95, 83, 89, 232);
        assertFalse(proves(noBowl));
    }

    @Test
    public void detachedBulbAndDiagonalDoNotBecomeAFlat() {
        assertFalse(proves(eighthRest()));
    }

    @Test
    public void sharedCallerAssignsOneFlatAndDropsOnlyItsCoincidentEighth() throws Exception {
        var prepared = flat();
        var r = recover(prepared, prepared.clone());
        assertEquals(1, r.owners().size());
        assertEquals(ScoreNoteEvent.ACCIDENTAL_FLAT, r.event().writtenAccidental());
        var own = new ScoreRestEvent(0, 82.5f / WIDTH, 87f / HEIGHT, 33f / HEIGHT, 0, 2, .5);
        var otherStaff = new ScoreRestEvent(0, 82.5f / WIDTH, 87f / HEIGHT, 33f / HEIGHT, 1, 2, .5);
        var otherColumn = new ScoreRestEvent(0, 100f / WIDTH, 87f / HEIGHT, 33f / HEIGHT, 0, 2, .5);
        assertTrue(r.owns(own));
        assertFalse(r.owns(otherStaff));
        assertFalse(r.owns(otherColumn));
        var ordinaryEighth = eighthRest();
        for (var rival : List.of(recover(ordinaryEighth, ordinaryEighth.clone()), recover(prepared, ordinaryEighth))) {
            assertEquals(ScoreNoteEvent.ACCIDENTAL_FROM_KEY, rival.event().writtenAccidental());
            assertFalse(rival.owns(own));
        }
    }

    private static byte[] eighthRest() {
        var rest = rules();
        draw(rest, 79, 85, 78, 84, 88);
        for (int y = 84; y <= 102; y++) {
            int x = 90 - (y - 84) / 2;
            draw(rest, y, y, x - 1, x + 1, 92);
        }
        return rest;
    }

    private static Recognition recover(byte[] prepared, byte[] source) throws Exception {
        var component = nested("Component");
        var noteClass = nested("DetectedNote");
        var ctor = noteClass.getDeclaredConstructor(ScoreNoteEvent.class, component, float.class);
        ctor.setAccessible(true);
        var notes = new ArrayList<>(List.of(
                ctor.newInstance(note(60), glyph(component, 225, 51, 70, 80, 92, 60, 86), GAP),
                ctor.newInstance(note(104), glyph(component, 225, 94, 114, 80, 92, 104, 86), GAP)));
        var accidental = glyph(component, 145, 77, 89, 80, 100, 82.5f, 87);
        var labels = new byte[WIDTH * HEIGHT];
        draw(labels, 50, 76, 77, 79, OmrMeasurePostProcessor.CLEF_OR_KEY);
        draw(labels, 80, 100, 77, 89, OmrMeasurePostProcessor.CLEF_OR_KEY);
        var method = OmrScoreInterpreter.class.getDeclaredMethod("recoverInlineSplitFlatBowls",
                List.class, List.class, Map.class, byte[].class, byte[].class, byte[].class, int.class, int.class);
        method.setAccessible(true);
        var owners = (Map<?, ?>) method.invoke(null, notes, List.of(accidental), Map.of(),
                labels, prepared, source, WIDTH, HEIGHT);
        var accessor = noteClass.getDeclaredMethod("event");
        accessor.setAccessible(true);
        return new Recognition(notes, owners, (ScoreNoteEvent) accessor.invoke(notes.get(1)));
    }

    private static ScoreNoteEvent note(float x) {
        return new ScoreNoteEvent(0, x / WIDTH, 0, 0, 2, 86f / HEIGHT,
                false, 0, 2, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0);
    }

    private static Class<?> nested(String name) throws Exception {
        return Class.forName(OmrScoreInterpreter.class.getName() + "$" + name);
    }

    private static Object glyph(Class<?> type, Object... values) throws Exception {
        var ctor = type.getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        return ctor.newInstance(values);
    }

    private record Recognition(List<?> notes, Map<?, ?> owners, ScoreNoteEvent event) {
        boolean owns(ScoreRestEvent rest) throws Exception {
            var method = OmrScoreInterpreter.class.getDeclaredMethod("inlineSplitFlatOwnsEighthRest",
                    ScoreRestEvent.class, List.class, List.class, Map.class, int.class, int.class);
            method.setAccessible(true);
            return (boolean) method.invoke(null, rest, List.of(new MeasureRegion(0, 1, 0, 1)),
                    notes, owners, WIDTH, HEIGHT);
        }
    }
    private static boolean proves(byte[] plane) {
        return PrintedFlatGlyph.matchesPaleInlineFlat(plane, WIDTH, HEIGHT, 72, 50, 93, 105, GAP);
    }

    private static void draw(byte[] plane, int top, int bottom, int left, int right, int shade) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(plane, y * WIDTH + left, y * WIDTH + right + 1, (byte) shade);
    }
}
