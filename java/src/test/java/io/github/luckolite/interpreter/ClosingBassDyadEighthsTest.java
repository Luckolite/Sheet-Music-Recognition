// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ClosingBassDyadEighthsTest {
    private static final int W = 320, H = 270;

    @Test
    public void sharedClosingRailCorrectsOnlyTheExtraBeamWithOrWithoutAnOpeningEighth() throws Exception {
        Class<?> component = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        Class<?> detected = Class.forName(OmrScoreInterpreter.class.getName() + "$DetectedNote");
        var head = component.getDeclaredConstructors()[0];
        var detection = detected.getDeclaredConstructors()[0];
        head.setAccessible(true);
        detection.setAccessible(true);
        var recover = OmrScoreInterpreter.class.getDeclaredMethod("recoverClosingBassDyadEighths",
                List.class, List.class, byte[].class, byte[].class, int.class, int.class);
        recover.setAccessible(true);
        byte[] original = plane(228, 95), prepared = plane(246, 65);
        for (boolean withOpening : new boolean[]{false,true}) {
            var printed = new ArrayList<>();
            var notes = new ArrayList<ScoreNoteEvent>();
            if (withOpening) {
                var entrance = eighth(.08f, 244, -5, 1, 1);
                notes.add(entrance);
                printed.add(detection.newInstance(entrance, head.newInstance(350,22,42,233,255,32f,244f),20f));
            }
            for (int i = 0; i < 3; i++) {
                int x = 98 + 60 * i;
                for (int j = 0; j < 2; j++) {
                    int y = ordinate(i, j);
                    var note = eighth(.36f + i * .23f, y, j == 0 ? 9 : 5, i == 1 && j == 1 ? 2 : 1, -1);
                    notes.add(note);
                    printed.add(detection.newInstance(note, head.newInstance(350,x-10,x+10,y-11,y+11,
                            (float)x,(float)y),20f));
                }
            }
            int middle = (withOpening ? 1 : 0) + 3;
            var damaged = new ArrayList<>(notes);
            byte[] gap = original.clone();
            for (int y = 199; y < 227; y++) Arrays.fill(gap,y*W+112,y*W+137,(byte)228);
            assertTrue(((List<?>)recover.invoke(null, printed, damaged, prepared, gap, W,H)).isEmpty());
            assertEquals(2, damaged.get(middle).beamCount());

            assertEquals(1, ((List<?>)recover.invoke(null, printed, notes, prepared, original, W,H)).size());
            assertEquals(1, notes.get(middle).beamCount());
            if (withOpening) {
                assertEquals(1, notes.get(0).stemDirection());
                var firstUpper = notes.get(1).withBeamAndStem(0, -1, ScoreNoteEvent.DURATION_QUARTER);
                var quarter = new ArrayList<>(notes);
                quarter.set(1, firstUpper);

                byte[] fadedTail = original.clone();
                for (int y = 123; y < 145; y++)
                    Arrays.fill(fadedTail, y * W + 203, y * W + 214, (byte) 228);
                byte[] detachedFirst = prepared.clone();
                for (int y = 123; y < 145; y++)
                    Arrays.fill(detachedFirst, y * W + 83, y * W + 94, (byte) 246);
                assertTrue(((List<?>) recover.invoke(null, printed, quarter, detachedFirst, fadedTail, W, H)).isEmpty());
                assertEquals(firstUpper, quarter.get(1));

                assertEquals(1, ((List<?>) recover.invoke(null, printed, quarter, prepared, fadedTail, W, H)).size());
                var expected = new ArrayList<>(notes);
                expected.set(1, firstUpper.withBeamAndStem(1, -1, 0));
                assertEquals(expected, quarter);
            }
            // The first and last upper heads share the rail despite a faded shaft in the
            // already-beamed middle dyad. This proof also works when the opening was omitted.
            int first = withOpening ? 1 : 0, last = first + 4;
            var missing = new ArrayList<>(notes);
            missing.set(first, notes.get(first).withBeamAndStem(0, -1, ScoreNoteEvent.DURATION_QUARTER));
            missing.set(last, notes.get(last).withBeamAndStem(0, -1, ScoreNoteEvent.DURATION_QUARTER));
            byte[] fadedMiddle = original.clone();
            for (int y = 111; y < 133; y++)
                Arrays.fill(fadedMiddle, y * W + 143, y * W + 154, (byte) 228);
            byte[] detachedLast = prepared.clone();
            for (int y = 123; y < 145; y++)
                Arrays.fill(detachedLast, y * W + 203, y * W + 214, (byte) 246);
            assertTrue(((List<?>) recover.invoke(null, printed, missing, detachedLast, fadedMiddle, W, H)).isEmpty());
            assertEquals(0, missing.get(first).beamCount());
            assertEquals(0, missing.get(last).beamCount());
            assertEquals(2, ((List<?>) recover.invoke(null, printed, missing, prepared, fadedMiddle, W, H)).size());
            assertEquals(notes, missing);

        }
    }

    @Test
    public void pairedRailRepairsSplitValueWithClippedNeighborMask() throws Exception {
        Class<?> component = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        Class<?> detected = Class.forName(OmrScoreInterpreter.class.getName() + "$DetectedNote");
        var head = component.getDeclaredConstructors()[0];
        var detection = detected.getDeclaredConstructors()[0];
        head.setAccessible(true);
        detection.setAccessible(true);
        var recover = OmrScoreInterpreter.class.getDeclaredMethod("recoverClosingBassDyadEighths",
                List.class, List.class, byte[].class, byte[].class, int.class, int.class);
        recover.setAccessible(true);
        var printed = new ArrayList<>();
        var notes = new ArrayList<ScoreNoteEvent>();
        for (int group = 0; group < 3; group++) {
            int x = 98 + 60 * group;
            for (int row = 0; row < 2; row++) {
                int y = ordinate(group, row);
                var note = eighth(.36f + group * .23f, y, row == 0 ? 9 : 5, group == 0 && row == 1 ? 2 : 1, -1);
                if (group == 0 && row == 0)
                    note = note.withBeamAndStem(0, -1, ScoreNoteEvent.DURATION_QUARTER);
                int clipped = group == 1 && row == 1 ? 8 : 0;
                notes.add(note);
                printed.add(detection.newInstance(note, head.newInstance(350, x - 10 + clipped,
                        x + 10, y - 11, y + 11, (float) x, (float) y), 20f));
            }
        }
        byte[] original = plane(228, 95), prepared = plane(246, 65);
        byte[] detachedMiddle = original.clone();
        for (int y = 110; y < 136; y++) Arrays.fill(detachedMiddle, y * W + 145, y * W + 155, (byte) 228);
        var detached = new ArrayList<>(notes);
        assertTrue(((List<?>) recover.invoke(null, printed, detached, prepared, detachedMiddle, W, H)).isEmpty());
        assertEquals(notes, detached);

        var expected = new ArrayList<>(notes);
        for (int i = 0; i < 2; i++) expected.set(i, notes.get(i).withBeamAndStem(1, -1, 0));
        assertEquals(2, ((List<?>) recover.invoke(null, printed, notes, prepared, original, W, H)).size());
        assertEquals(expected, notes);
    }

    private static ScoreNoteEvent eighth(float position, int y, int step, int beams, int stem) {
        return new ScoreNoteEvent(0,position,step,1,2,y / (float)H,false,0,beams,
                ScoreNoteEvent.ACCIDENTAL_FROM_KEY,0,1,0,0,18,false,0,false,0,0,1,stem,
                ScoreNoteEvent.Kind.PITCHED,ScoreNoteEvent.VisualSize.FULL);
    }

    private static int ordinate(int group, int j) {
        return 110 - (group == 1 ? 13 : 0) + (j == 0 ? 0 : 44);
    }

    private static byte[] plane(int paper, int ink) {
        byte[] p = new byte[W*H];
        Arrays.fill(p, (byte) paper);
        for (int y=203;y<220;y++) Arrays.fill(p,y*W+87,y*W+210,(byte)ink);
        for (int group=0;group<3;group++) {
            int x=98+60*group;
            for (int y=ordinate(group,0);y<218;y++)
                Arrays.fill(p,y*W+x-10,y*W+x-7,(byte)ink);
            for (int j=0;j<2;j++) {
                int cy=ordinate(group,j);
                for (int y=-11;y<=11;y++) for (int dx=-10;dx<=10;dx++) {
                    double u=(dx+.22*y)/10.75, v=y/11.5;
                    if(u*u+v*v<=1) p[(cy+y)*W+x+dx]=(byte)ink;
                }
            }
        }
        return p;
    }
}
