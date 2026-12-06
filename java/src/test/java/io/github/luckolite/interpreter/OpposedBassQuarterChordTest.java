// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class OpposedBassQuarterChordTest {
    private static final int WIDTH = 480, HEIGHT = 400;

    @Test
    public void oppositeShaftsAssignTwoInkedQuarterChordsToBass() throws Exception {
        var notes = recovered(false);
        var bass = notes.stream().filter(n -> n.measureIndex() == 0 && n.staffIndex() == 1).toList();
        assertEquals(List.of(14, 9, 13, 9), bass.stream().map(ScoreNoteEvent::staffStep).toList());
        for (var note : bass) {
            assertEquals(0, note.beamCount());
            assertEquals(1f, note.unbeamedDurationBeats(), 0);
        }
    }

    @Test
    public void brokenSourceShaftKeepsOriginalVoice() throws Exception {
        assertEquals(0, recovered(true).stream().filter(n -> n.measureIndex() == 0 && n.staffIndex() == 1).count());
    }

    private static List<ScoreNoteEvent> recovered(boolean eraseShaft) throws Exception {
        byte[] prepared = new byte[WIDTH * HEIGHT];
        Arrays.fill(prepared, (byte) 238);
        var notes = new ArrayList<ScoreNoteEvent>();
        var heads = new ArrayList<Object>();
        var component = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        Constructor<?> make = component.getDeclaredConstructors()[0];
        make.setAccessible(true);
        for (int x : new int[]{110, 190}) {
            for (int i = 0; i < 5; i++) {
                int y = new int[]{90, 109, 130, 151, 202}[i];
                int step = new int[]{9, 7, 4, x == 110 ? 2 : 1, -3}[i];
                int beams = x == 190 && i == 3 ? 1 : 0;
                notes.add(new ScoreNoteEvent(0, (x - 50) / 220f, step, 0, 2, y / (float) HEIGHT,
                        false, 0, beams, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, beams == 0 ? 1 : 0,
                        1, 0, 0, ScoreNoteEvent.CLEF_TREBLE)
                        .withStemDirection(i < 3 ? 1 : i == 3 && x == 190 ? 0 : -1));
                heads.add(make.newInstance(303, x - 9, x + 9, y - 9, y + 9, (float) x, (float) y));
                for (int dy = -11; dy <= 11; dy++)
                    for (int dx = -11; dx <= 11; dx++)
                        if (dx * dx / 110f + (dy + .4f * dx) * (dy + .4f * dx) / 63f <= 1) prepared[(y + dy) * WIDTH + x + dx] = 72;
            }
            vertical(prepared, x + 10, 46, 89);
            vertical(prepared, x - 10, 154, 197);
            vertical(prepared, x - 10, 203, 246);
        }
        var reference = new ScoreNoteEvent(1, .1f, 1, 1, 2, .58f, false, 0, 0,
                ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 1, 1, 0, 0, ScoreNoteEvent.CLEF_BASS);
        notes.add(reference);
        heads.add(make.newInstance(301, 285, 305, 252, 270, 295f, 261f));
        byte[] original = prepared.clone();
        if (eraseShaft) vertical(original, 180, 167, 191, 238);
        var bars = List.of(new MeasureRegion(50f / WIDTH, 270f / WIDTH, .08f, .9f),
                new MeasureRegion(270f / WIDTH, 435f / WIDTH, .08f, .9f));
        var rests = List.of(new ScoreRestEvent(0, .85f, .33f, .135f, 0, 2, 1),
                new ScoreRestEvent(0, .85f, .77f, .135f, 1, 2, 1));
        var method = OmrScoreInterpreter.class.getDeclaredMethod("restoreOpposedBassQuarterChords",
                List.class, List.class, List.class, List.class, List.class, byte[].class, byte[].class,
                int.class, int.class);
        method.setAccessible(true);
        @SuppressWarnings("unchecked") var output = (List<ScoreNoteEvent>) method.invoke(null,
                notes, heads, heads, rests, bars, prepared, original, WIDTH, HEIGHT);
        return output;
    }

    private static void vertical(byte[] image, int x, int first, int last) {
        vertical(image, x, first, last, 58);
    }

    private static void vertical(byte[] image, int x, int first, int last, int tone) {
        for (int y = first; y <= last; y++) image[y * WIDTH + x] = (byte) tone;
    }
}
