// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

/** Synthetic paired staff rasters distinguish an inline sharp from a short rest. */
public class InlineSharpRestOwnershipTest {
    private static final int WIDTH = 320;
    private static final int HEIGHT = 240;
    private static final int GAP = 20;
    private static final int SHARP_X = 112;
    private static final int SHARP_Y = 110;
    private static final int HEAD_X = 138;
    private static final float MEASURE_LEFT = 20f / WIDTH;
    private static final float MEASURE_RIGHT = 280f / WIDTH;
    private static final List<MeasureRegion> MEASURES =
            List.of(new MeasureRegion(MEASURE_LEFT, MEASURE_RIGHT, .25f, .75f));
    private static final ScoreRestEvent REST =
            new ScoreRestEvent(0, position(SHARP_X), SHARP_Y / (float) HEIGHT,
                    54f / HEIGHT, 0, 2, .25f, ScoreRestEvent.Kind.LITERAL);

    @Test
    public void completeSharpOwnsTheProposedRestWithAnIndependentFollowingHead() throws Exception {
        var prepared = sharp();
        var original = sharp();
        for (int i = 0; i < original.length; i++) {
            original[i] = original[i] == 0 ? (byte) 62 : (byte) 239;
        }
        assertTrue(owns(labels(prepared), prepared, original));
    }

    @Test
    public void missingCrossbarInEitherPlaneDoesNotEraseTheRest() throws Exception {
        var prepared = sharp();
        var original = sharp();
        byte[] labels = labels(prepared);
        byte[] erased = sharp();
        fill(erased, 99, 124, 94, 105, 255);
        assertFalse(owns(labels, erased, original));
        assertFalse(owns(labels, prepared, erased));
    }

    @Test
    public void independentRestSemanticInkVetoesSharpOwnership() throws Exception {
        var prepared = sharp();
        var original = sharp();
        byte[] labels = labels(prepared);
        fill(labels, 110, 113, 104, 110, OmrMeasurePostProcessor.STEM_OR_REST);
        assertFalse(owns(labels, prepared, original));
    }

    private static byte[] sharp() {
        return SharpStaffBandTest.draw(GAP, 23, 3, 1.5f, 1f, 4);
    }

    private static byte[] labels(byte[] image) {
        var labels = new byte[image.length];
        for (int y = SHARP_Y - 29; y <= SHARP_Y + 29; y++) {
            if ((y - 80) % GAP == 0) continue;
            for (int x = 100; x <= 122; x++) {
                int at = y * WIDTH + x;
                if (image[at] == 0) labels[at] = OmrMeasurePostProcessor.CLEF_OR_KEY;
            }
        }
        return labels;
    }

    private static boolean owns(byte[] labels, byte[] prepared, byte[] original) throws Exception {
        var interpreter = OmrScoreInterpreter.class;
        var component = Class.forName(interpreter.getName() + "$Component");
        var headConstructor = component.getDeclaredConstructor(
                int.class, int.class, int.class, int.class, int.class, float.class, float.class);
        headConstructor.setAccessible(true);
        var head = headConstructor.newInstance(
                130, HEAD_X - 8, HEAD_X + 8, SHARP_Y - 5, SHARP_Y + 5, (float) HEAD_X, (float) SHARP_Y);
        var detected = Class.forName(interpreter.getName() + "$DetectedNote")
                .getDeclaredConstructor(ScoreNoteEvent.class, component, float.class);
        detected.setAccessible(true);
        var note = new ScoreNoteEvent(0, position(HEAD_X), 4, 0, 2,
                SHARP_Y / (float) HEIGHT, false, 0, 1, ScoreNoteEvent.ACCIDENTAL_SHARP);
        var owns = interpreter.getDeclaredMethod("printedSharpOwnsSixteenthRest",
                ScoreRestEvent.class, List.class, List.class, byte[].class, byte[].class, byte[].class,
                int.class, int.class);
        owns.setAccessible(true);
        return (boolean) owns.invoke(null, REST, MEASURES, List.of(detected.newInstance(note, head, (float) GAP)),
                labels, prepared, original, WIDTH, HEIGHT);
    }

    private static float position(int center) {
        return (center / (float) WIDTH - MEASURE_LEFT) / (MEASURE_RIGHT - MEASURE_LEFT);
    }

    private static void fill(byte[] plane, int left, int right, int top, int bottom, int value) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(plane, y * WIDTH + left, y * WIDTH + right + 1, (byte) value);
    }
}
