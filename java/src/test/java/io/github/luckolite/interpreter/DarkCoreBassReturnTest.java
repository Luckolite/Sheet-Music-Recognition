// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class DarkCoreBassReturnTest {
    private static final int WIDTH = 220, HEIGHT = 180, TOP = 60, GAP = 18;

    private static byte[] raster(boolean secondDot, int seam) {
        var image = new byte[WIDTH * HEIGHT];
        Arrays.fill(image, (byte) 255);
        for (int line = 0; line < 5; line++) {
            int at = (TOP + GAP * line) * WIDTH;
            Arrays.fill(image, at + 20, at + 200, (byte) 0);
        }
        for (int y = 61; y <= 109; y++) {
            int x = 126 - Math.max(0, y - 67) / 2 - (y > 102 ? 3 : 0);
            Arrays.fill(image, y * WIDTH + x - 4, y * WIDTH + x + 3, (byte) 0);
        }
        dot(image, 137, 69, 3);
        if (secondDot) dot(image, 137, 87, 3);
        for (int y = 82; y <= 90; y++) Arrays.fill(image, y * WIDTH + 145, y * WIDTH + 157, (byte) 0);
        for (int y = 86; y <= 88; y++) Arrays.fill(image, y * WIDTH + 140, y * WIDTH + 145, (byte) seam);
        return image;
    }

    private static void dot(byte[] image, int x, int y, int radius) {
        for (int row = y - radius; row <= y + radius; row++)
            for (int col = x - radius; col <= x + radius; col++)
                if ((row - y) * (row - y) + (col - x) * (col - x) <= radius * radius)
                    image[row * WIDTH + col] = 0;
    }

    @Test public void restJoinedToOneDotStillAllowsAPlayedBassReturn() throws Exception {
        assertEquals(2, count(raster(true, 135), raster(true, 135), true));
    }

    @Test public void aMissingDotOrMissingPriorMusicPreventsTheReturn() throws Exception {
        assertEquals(1, count(raster(false, 135), raster(true, 135), true));
        assertEquals(1, count(raster(true, 135), raster(true, 135), false));
    }

    @Test public void aRestJoinedInBothDarkMasksPreventsTheReturn() throws Exception {
        assertEquals(1, count(raster(true, 60), raster(true, 60), true));
    }

    private static int count(byte[] prepared, byte[] source, boolean played) throws Exception {
        var outer = OmrScoreInterpreter.class;
        var staffClass = Class.forName(outer.getName() + "$Staff");
        var component = Class.forName(outer.getName() + "$Component");
        var clef = Class.forName(outer.getName() + "$ClefGlyph");
        var note = Class.forName(outer.getName() + "$DetectedNote");
        var staffCtor = staffClass.getDeclaredConstructor(float.class, float.class, float.class);
        staffCtor.setAccessible(true);
        var staff = staffCtor.newInstance((float) TOP, TOP + 4f * GAP, (float) GAP);
        for (var entry : List.of("index", "count")) {
            var field = staffClass.getDeclaredField(entry);
            field.setAccessible(true);
            field.setInt(staff, entry.equals("index") ? 1 : 2);
        }
        var glyphCtor = component.getDeclaredConstructor(int.class, int.class, int.class,
                int.class, int.class, float.class, float.class);
        glyphCtor.setAccessible(true);
        var glyph = glyphCtor.newInstance(290, 100, 128, 61, 109, 119f, 85f);
        var cf = clef.getDeclaredConstructor(float.class, int.class);
        cf.setAccessible(true);
        var clefs = new ArrayList<>(List.of(cf.newInstance(36f, ScoreNoteEvent.CLEF_TREBLE)));
        var nc = note.getDeclaredConstructor(ScoreNoteEvent.class, component, float.class);
        nc.setAccessible(true);
        var notes = new ArrayList<>();
        var event = new ScoreNoteEvent(0, .5f, 0, 1, 2, .45f, false, 0, 0, 0, 1);
        for (int x : played ? new int[]{73, 167} : new int[]{167})
            notes.add(nc.newInstance(event, glyphCtor.newInstance(140, x - 4, x + 4,
                    87, 93, (float) x, 90f), (float) GAP));
        var staffOwners = Array.newInstance(staffClass, notes.size());
        for (int i = 0; i < notes.size(); i++) Array.set(staffOwners, i, staff);
        var test = outer.getDeclaredMethod("addDarkCoreBassReturns", List.class, List.class,
                List.class, staffOwners.getClass(), staffClass, byte[].class, byte[].class,
                int.class, int.class);
        test.setAccessible(true);
        test.invoke(null, clefs, List.of(glyph), notes, staffOwners, staff, prepared, source, WIDTH, HEIGHT);
        return clefs.size();
    }
}
