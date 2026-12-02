// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public final class MergedOpeningSharpsTest {
    private static final int WIDTH = 240, HEIGHT = 160;
    private static final float GAP = 16;

    @Test
    public void mergedSharpsCannotReplaceAnAdjacentOpeningBassClef() throws Exception {
        byte[] labels = new byte[WIDTH * HEIGHT], gray = new byte[labels.length];
        Arrays.fill(gray, (byte) 255);
        drawSharp(labels, gray, 106, 42);
        drawSharp(labels, gray, 123, 66);
        assertEquals(1, survivors(labels, gray, gray, 89, 190));
        assertEquals(2, survivors(labels, gray, gray, 65, 190));
        assertEquals(2, survivors(labels, gray, gray, 89, 121));
        byte[] missingOne = gray.clone();
        for (int y = 0; y < HEIGHT; y++)
            Arrays.fill(missingOne, y * WIDTH + 123, y * WIDTH + 140, (byte) 255);
        assertEquals(2, survivors(labels, gray, missingOne, 89, 190));
    }

    private static void drawSharp(byte[] labels, byte[] gray, int left, int top) {
        for (int dx = 0; dx < 17; dx++) for (int dy = 0; dy < 51; dy++) {
            boolean vertical = (dx >= 4 && dx <= 6 && dy >= 5)
                    || (dx >= 11 && dx <= 13 && dy < 46);
            int slope = dx / 4;
            boolean crossbars = (dy + slope >= 15 && dy + slope <= 20)
                    || (dy + slope >= 31 && dy + slope <= 36);
            if (!vertical && !crossbars) continue;
            int pixel = (top + dy) * WIDTH + left + dx;
            labels[pixel] = dx < 6 ? OmrMeasurePostProcessor.SYMBOL : OmrMeasurePostProcessor.CLEF_OR_KEY;
            gray[pixel] = 0;
        }
    }

    private static int survivors(byte[] labels, byte[] gray, byte[] source, float bassEnd,
            float firstNote) throws Exception {
        Class<?> owner = OmrScoreInterpreter.class;
        var clefType = Class.forName(owner.getName() + "$ClefGlyph");
        var clef = clefType.getDeclaredConstructor(float.class, int.class);
        clef.setAccessible(true);
        var componentType = Class.forName(owner.getName() + "$Component");
        var component = componentType.getDeclaredConstructor(int.class, int.class, int.class,
                int.class, int.class, float.class, float.class);
        component.setAccessible(true);
        var merged = component.newInstance(500, 106, 139, 42, 116, 122.5f, 79f);
        var clefs = new ArrayList<>(List.of(clef.newInstance(bassEnd, ScoreNoteEvent.CLEF_BASS),
                clef.newInstance(139f, ScoreNoteEvent.CLEF_TREBLE)));
        var check = owner.getDeclaredMethod("excludeMergedOpeningSharps", List.class, List.class,
                byte[].class, byte[].class, byte[].class, int.class, int.class, float.class, float.class);
        check.setAccessible(true);
        check.invoke(null, clefs, List.of(merged), labels, gray, source, WIDTH, HEIGHT, GAP, firstNote);
        return clefs.size();
    }
}
