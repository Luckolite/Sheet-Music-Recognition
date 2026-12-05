// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RepeatedPianoRestAliasesTest {
    private static final int WIDTH = 260, HEIGHT = 230, X = 100, Y = 106, GAP = 16;
    private static final MeasureRegion BAR = new MeasureRegion(.1f, .9f, .01f, .97f, 0);
    private static final List<SixteenthRestDetector.Staff> STAFFS = List.of(
            new SixteenthRestDetector.Staff(4, 68, GAP, 0, 2),
            new SixteenthRestDetector.Staff(133, 197, GAP, 1, 2));
    private static final ScoreRestEvent LEFT = rest(X, 0);
    private static final ScoreRestEvent RIGHT = rest(X + 22, 0);

    @Test
    public void twoPianoLettersOwnOnlyTheirMatchingRestCandidates() {
        byte[] page = page();
        var lower = rest(X + 22, 1);
        assertEquals(List.of(lower), remove(List.of(LEFT, lower, RIGHT), page, page.clone()));
        assertTrue(remove(List.of(RIGHT, LEFT), page, page.clone()).isEmpty());
    }

    @Test
    public void oneLetterOrAClosedBowlWithoutADescenderDoesNotOwnThePair() {
        byte[] page = page(), filled = page.clone(), tailless = page.clone();
        var rests = List.of(LEFT, RIGHT);
        for (int y = 95; y <= 104; y++) row(filled, X + 23, X + 28, y, 20);
        for (int y = 110; y <= 119; y++) row(tailless, X + 12, X + 28, y, 230);
        assertEquals(rests, remove(rests, page, filled));
        assertEquals(rests, remove(rests, tailless, page));
        assertEquals(List.of(LEFT), remove(List.of(LEFT), page, page));
    }

    private static List<ScoreRestEvent> remove(List<ScoreRestEvent> rests, byte[] prepared, byte[] source) {
        return RepeatedPianoRestAliases.remove(rests, List.of(BAR), STAFFS, prepared, source, WIDTH, HEIGHT);
    }

    private static ScoreRestEvent rest(int x, int staff) {
        return new ScoreRestEvent(0, (x / (float) WIDTH - BAR.left()) / (BAR.right() - BAR.left()),
                Y / (float) HEIGHT, 25f / HEIGHT, staff, 2, .5);
    }

    private static byte[] page() {
        byte[] paper = new byte[WIDTH * HEIGHT];
        Arrays.fill(paper, (byte) 230);
        for (int offset : new int[] {0, 22}) {
            int x = X + offset;
            for (int y = 93; y <= 105; y++) row(paper, x - 2, x + 9, y, 20);
            for (int y = 95; y <= 104; y++) row(paper, x + 1, x + 6, y, 230);
            for (int y = 104; y <= 119; y++) row(paper, x - 7, x - 2, y, 20);
        }
        return paper;
    }

    private static void row(byte[] page, int left, int right, int y, int value) {
        Arrays.fill(page, y * WIDTH + left, y * WIDTH + right, (byte) value);
    }
}
