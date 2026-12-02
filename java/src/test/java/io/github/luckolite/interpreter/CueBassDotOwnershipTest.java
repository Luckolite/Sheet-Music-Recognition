// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class CueBassDotOwnershipTest {
    private static final int WIDTH = 320, HEIGHT = 220;

    @Test
    public void fullCueDotPairCanChangeTheClef() throws Exception {
        assertEquals(ScoreNoteEvent.CLEF_BASS, clefAfterCue(false));
    }

    @Test
    public void twoClippedNoteEdgesCannotChangeTheClef() throws Exception {
        assertEquals(ScoreNoteEvent.CLEF_TREBLE, clefAfterCue(true));
    }

    private int clefAfterCue(boolean clipped) throws Exception {
        byte[] labels = new byte[WIDTH * HEIGHT], gray = new byte[labels.length];
        Arrays.fill(gray, (byte) 255);
        for (int i = 0; i < 5; i++) paint(gray, labels, 15, 305, 100 + i * 20, 100 + i * 20, 4);
        paint(gray, labels, 100, 114, 107, 140, 3);
        paint(gray, labels, 102, 106, 141, 153, 0);
        paint(gray, labels, 125, clipped ? 159 : 129, 111, 115, clipped ? 2 : 3);
        paint(gray, labels, 125, clipped ? 159 : 129, 125, 129, clipped ? 2 : 3);
        paint(gray, labels, 236, 252, 151, 164, 2);
        var component = nested("Component");
        var staff = nested("Staff");
        var note = nested("DetectedNote");
        var header = construct(component, 850, 31, 60, 83, 190, 45f, 137f);
        var cue = construct(component, 250, 100, 114, 107, 140, 107f, 124f);
        var head = construct(component, 200, 236, 252, 151, 164, 244f, 157f);
        var event = new ScoreNoteEvent(0, .8f, 2, 0, 1, .71f, false, 0, 0, 0);
        var detected = construct(note, event, head, 20f);
        var frame = construct(staff, 100f, 180f, 20f);
        var apply = OmrScoreInterpreter.class.getDeclaredMethod("applyPrintedClefs",
                List.class, List.class, List.class, byte[].class, byte[].class, int.class, int.class);
        apply.setAccessible(true);
        var interpreted = (List<?>) apply.invoke(null, List.of(detected), List.of(frame),
                List.of(header, cue), labels, gray, WIDTH, HEIGHT);
        var value = note.getDeclaredMethod("event");
        value.setAccessible(true);
        return ((ScoreNoteEvent) value.invoke(interpreted.get(0))).clefBottomDiatonic();
    }

    private Class<?> nested(String name) throws ClassNotFoundException {
        return Class.forName(OmrScoreInterpreter.class.getName() + "$" + name);
    }

    private Object construct(Class<?> type, Object... args) throws Exception {
        var ctor = type.getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        return ctor.newInstance(args);
    }

    private void paint(byte[] gray, byte[] labels, int left, int right, int top, int bottom, int label) {
        for (int y = top; y <= bottom; y++) {
            Arrays.fill(gray, y * WIDTH + left, y * WIDTH + right + 1, (byte) 0);
            Arrays.fill(labels, y * WIDTH + left, y * WIDTH + right + 1, (byte) label);
        }
    }
}
