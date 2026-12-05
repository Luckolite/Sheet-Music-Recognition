// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class TerminalCourtesyClefRestTest {
    private static final int WIDTH = 420, HEIGHT = 320, GAP = 18;
    private static final int TOP = 164, MIDDLE = TOP + 2 * GAP, WAIST = TOP + GAP;
    private static final int SPINE = 246;
    private final byte[] labels = new byte[WIDTH * HEIGHT];
    private final byte[] gray = new byte[WIDTH * HEIGHT];
    private final MeasureRegion before = region(60, 173);
    private final MeasureRegion terminal = region(175, 281);
    private final MeasureNumberReconciler.NumberToken two =
            new MeasureNumberReconciler.NumberToken(2, 204f / WIDTH, 126f / HEIGHT,
                    220f / WIDTH, 156f / HEIGHT);

    private static MeasureRegion region(int left, int right) {
        return new MeasureRegion(left / (float) WIDTH, right / (float) WIDTH,
                120f / HEIGHT, 272f / HEIGHT);
    }

    private void rect(int left, int right, int top, int bottom, int label) {
        for (int y = top; y <= bottom; y++)
            for (int x = left; x <= right; x++) {
                gray[y * WIDTH + x] = 0;
                labels[y * WIDTH + x] = (byte) label;
            }
    }

    private void reflectedBowls() {
        for (int sign : new int[] {-1, 1})
            for (int dy = 2; dy <= 29; dy++)
                for (int dx = 8; dx <= 35; dx++) {
                    float x = (dx / (float) GAP - 1.23f) / .68f;
                    float y = (dy / (float) GAP - .8f) / .77f;
                    float radius = x * x + y * y;
                    if (radius >= .48f && radius <= 1f)
                        rect(SPINE + dx, SPINE + dx, WAIST + sign * dy, WAIST + sign * dy, 3);
                }
        rect(SPINE + 10, SPINE + 27, WAIST - 4, WAIST + 4, 3);
        rect(SPINE + 11, SPINE + 15, WAIST - 24, WAIST - 18, 3);
        rect(SPINE + 11, SPINE + 15, WAIST + 18, WAIST + 24, 3);
    }

    private List<MeasureNumberReconciler.NumberToken> detect(boolean thinSpine, boolean writtenNote) {
        return detect(thinSpine, writtenNote, true);
    }

    private List<MeasureNumberReconciler.NumberToken> detect(
            boolean thinSpine, boolean writtenNote, boolean useOcr) {
        Arrays.fill(gray, (byte) 255);
        for (int i = 0; i < 5; i++) rect(55, 291, TOP + GAP * i, TOP + GAP * i + 1, 4);
        rect(174, 176, TOP, TOP + 4 * GAP, 1);
        rect(289, 291, TOP, TOP + 4 * GAP, 1);
        rect(192, 232, MIDDLE - 5, MIDDLE + 5, 5);
        rect(192, 194, MIDDLE - GAP, MIDDLE + GAP, 5);
        rect(230, 232, MIDDLE - GAP, MIDDLE + GAP, 5);
        rect(204, 220, 128, 130, 5);
        rect(218, 220, 131, 137, 5);
        for (int offset = 0; offset <= 15; offset++)
            rect(218 - offset, 220 - offset, 138 + offset, 138 + offset, 5);
        rect(204, 220, 153, 155, 5);
        reflectedBowls();
        rect(SPINE - 2, SPINE + 3, WAIST - 27, WAIST + 27, 3);
        if (thinSpine) rect(SPINE + 8, SPINE + 9, WAIST - 27, WAIST + 27, 3);
        if (!useOcr) {
            // A short cap-like connection at the clef can become the first scan window.
            rect(247, 277, 148, 152, 3);
            rect(247, 248, 145, 155, 3);
            rect(276, 277, 145, 155, 3);
        }
        for (int x = SPINE + 24; x <= SPINE + 33; x++)
            for (int y = WAIST - 19; y <= WAIST - 8; y++)
                if (labels[y * WIDTH + x] == 3) labels[y * WIDTH + x] = 2;
        if (writtenNote) rect(186, 199, 221, 227, 2);
        return MultiMeasureRestDetector.detect(
                labels, gray, WIDTH, HEIGHT, List.of(before, terminal), useOcr ? List.of(two) : List.of());
    }

    @Test
    public void completeCourtesyClefOwnsTheFalseHeadPastTheCountedRest() {
        assertEquals(List.of(two), detect(true, false));
    }

    @Test
    public void realAttackOrIncompleteClefRetainsTheNoteVeto() {
        assertEquals(List.of(), detect(false, false));
        assertEquals(List.of(), detect(true, true));
    }
    @Test
    public void readsThePrintedTwoOutsideTheNarrowCourtesyClefWindowWithoutOcr() {
        var detected = detect(true, false, false);
        assertEquals(1, detected.size());
        assertEquals(2, detected.get(0).value());
        assertEquals(List.of(), detect(false, false, false));
        assertEquals(List.of(), detect(true, true, false));
    }
}
