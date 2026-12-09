// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class LongHeldOpeningTieTest {
    private static final int W = 800, H = 240;
    private static final float GAP = 20;

    @Test
    public void flatCrossBarTieNeedsBothInkPlanesAndTheSamePitch() throws Exception {
        var component = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var detection = Class.forName(OmrScoreInterpreter.class.getName() + "$DetectedNote");
        var head = component.getDeclaredConstructors()[0];
        var note = detection.getDeclaredConstructors()[0];
        head.setAccessible(true);
        note.setAccessible(true);
        var mark = OmrScoreInterpreter.class.getDeclaredMethod("markTieContinuations",
                byte[].class, byte[].class, int.class, int.class, List.class, List.class,
                byte[].class, byte[].class, Map.class);
        mark.setAccessible(true);

        int from = 84, to = 320, firstY = 156, lastY = 162;
        var held = note.newInstance(event(0, firstY, 5).withBeamAndStem(0, -1, 2),
                head.newInstance(320, from - 11, from + 11, firstY - 9, firstY + 9,
                        (float) from, (float) firstY), GAP);
        var samePitch = head.newInstance(320, to - 11, to + 11, lastY - 9, lastY + 9,
                (float) to, (float) lastY);
        var continuation = note.newInstance(event(1, lastY, 5), samePitch, GAP);
        var differentPitch = note.newInstance(event(1, lastY, 6), samePitch, GAP);
        byte[] labels = new byte[W * H], raw = arc(222, 143), prepared = arc(245, 78);
        byte[] brokenRaw = raw.clone(), brokenPrepared = prepared.clone();
        for (int y = 91; y < 131; y++) {
            Arrays.fill(brokenRaw, y * W + 185, y * W + 208, (byte) 222);
            Arrays.fill(brokenPrepared, y * W + 185, y * W + 208, (byte) 245);
        }

        var event = detection.getDeclaredMethod("event");
        event.setAccessible(true);
        var connected = List.of(held, continuation);
        assertTrue(tied(mark, event, labels, prepared, raw, connected));
        assertFalse(tied(mark, event, labels, prepared, brokenRaw, connected));
        assertFalse(tied(mark, event, labels, brokenPrepared, raw, connected));
        assertFalse(tied(mark, event, labels, prepared, raw, List.of(held, differentPitch)));
    }

    private static boolean tied(Method mark, Method event, byte[] labels, byte[] prepared,
            byte[] raw, List<?> notes) throws Exception {
        var joined = (List<?>) mark.invoke(null, labels, prepared, W, H, notes,
                List.of(), prepared, raw, Map.of());
        return ((ScoreNoteEvent) event.invoke(joined.get(1))).tiedFromPrevious();
    }

    private static ScoreNoteEvent event(int bar, int y, int step) {
        return new ScoreNoteEvent(bar, .16f, step, 0, 2, y / (float) H, false, 0, 2,
                ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0, 1, 0, 0, 30, false, 0, false, 0, 0, 1, -1,
                ScoreNoteEvent.Kind.PITCHED, ScoreNoteEvent.VisualSize.FULL);
    }

    private static byte[] arc(int paper, int ink) {
        byte[] image = new byte[W * H];
        Arrays.fill(image, (byte) paper);
        for (int x = 103; x <= 301; x++) {
            double target = (x - 103) / 198.0, low = 0, high = 1;
            for (int i = 0; i < 14; i++) {
                double u = (low + high) * .5, v = 1 - u;
                double t = .15 * v * v * u + 2.85 * v * u * u + u * u * u;
                if (t < target) low = u;
                else high = u;
            }
            double u = (low + high) * .5;
            int y = (int) Math.round(130 - 24 * 4 * u * (1 - u));
            for (int dy = -1; dy <= 1; dy++) image[(y + dy) * W + x] = (byte) ink;
        }
        return image;
    }
}
