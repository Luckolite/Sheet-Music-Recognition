// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class ClosedGraceTripleTest {
    private static final int W = 230, H = 178;
    private static final int[] X = {72, 90, 108, 137}, Y = {98, 105, 114, 107};

    private static void paint(byte[] gray, int x, int y) {
        gray[y * W + x] = 20;
    }

    private static int beamTop(int x) {
        return 58 + Math.round((x - 78) * .16f);
    }

    private List<Boolean> recognized(boolean sourceHasRail, boolean reducedTail) throws Exception {
        var gray = new byte[W * H];
        Arrays.fill(gray, (byte) 255);
        var component = Class.forName(OmrScoreInterpreter.class.getName() + "$Component")
                .getDeclaredConstructors()[0];
        var detected = Class.forName(OmrScoreInterpreter.class.getName() + "$DetectedNote")
                .getDeclaredConstructors()[0];
        component.setAccessible(true);
        detected.setAccessible(true);
        var notes = new ArrayList<>();
        var events = new ArrayList<ScoreNoteEvent>();
        for (int i = 0; i < X.length; i++) {
            int x = X[i], y = Y[i], rx = i == 3 || (i == 2 && !reducedTail) ? 10 : 6;
            int ry = i == 3 ? 8 : 5, size = 0;
            for (int yy = y - ry; yy <= y + ry; yy++)
                for (int xx = x - rx; xx <= x + rx; xx++)
                    if (Math.pow((xx - x) / (double) rx, 2) + Math.pow((yy - y) / (double) ry, 2) <= 1) {
                        paint(gray, xx, yy);
                        size++;
                    }
            int shaft = i == 3 ? x - rx + 1 : x + 6;
            for (int yy = i == 3 ? y : beamTop(shaft); yy <= (i == 3 ? 149 : y); yy++) {
                paint(gray, shaft, yy);
                paint(gray, shaft - 1, yy);
            }
            var event = new ScoreNoteEvent(0, x / (float) W, 6 - i, 0, 1, y / (float) H,
                    false, 0, i == 3 ? 0 : 2, 2, i == 3 ? 1 : 0);
            var head = component.newInstance(size, x - rx, x + rx, y - ry, y + ry, (float) x, (float) y);
            notes.add(detected.newInstance(event, head, 15f));
            events.add(event);
        }
        for (int x = 78; x <= 114; x++)
            for (int depth : new int[] {0, 8})
                for (int dy = 0; dy < 4; dy++) paint(gray, x, beamTop(x) + depth + dy);
        var source = gray.clone();
        if (!sourceHasRail)
            for (int x = 98; x <= 112; x++)
                for (int dy = 0; dy < 4; dy++) source[(beamTop(x) + 8 + dy) * W + x] = (byte) 255;
        var method = OmrScoreInterpreter.class.getDeclaredMethod("markClosedGraceTriples",
                byte[].class, byte[].class, byte[].class, int.class, int.class, List.class, List.class);
        method.setAccessible(true);
        method.invoke(null, null, gray, source, W, H, notes, events);
        return events.stream().map(event -> (event.articulations() & NoteOrnament.GRACE) != 0).toList();
    }

    @Test
    public void longerThirdStemStillOwnsTheTwoClosedGraceRails() throws Exception {
        assertEquals(List.of(true, true, true, false), recognized(true, true));
    }

    @Test
    public void normalizedOnlyRailAndFullSizeTailStillKeepTheirBeats() throws Exception {
        assertEquals(List.of(false, false, false, false), recognized(false, true));
        assertEquals(List.of(false, false, false, false), recognized(true, false));
    }
}
