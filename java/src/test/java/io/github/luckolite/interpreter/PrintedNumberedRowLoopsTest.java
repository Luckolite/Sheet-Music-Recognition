// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class PrintedNumberedRowLoopsTest {
    private static final int WIDTH = 750, HEIGHT = 640, GAP = 12, LEFT = 110, RIGHT = 630;
    private static final int ROWS = 3, BARS = 3;
    private record Fixture(List<PrintedRepeatGlyphs.Mark> repeats, List<PlayingTechniqueDetector.Word> words,
            List<PlayingTechniqueDetector.Staff> staffs, List<MeasureRegion> measures, byte[] raster) {}

    @Test
    public void completeNumberedRowsOwnSeparateTwoPassRepeats() {
        var score = fixture(ROWS, true);
        var directions = resolve(score, score.repeats(), score.words());
        assertEquals(List.of(0, 3, 3, 6, 6, 9),
                directions.stream().map(ScorePlaybackDirection::measureBoundary).toList());
        assertEquals(3, directions.stream().map(d -> d.details().repeatGroupId()).distinct().count());
        assertTrue(directions.stream().allMatch(d -> d.details().totalPlays() == 2));
        assertEquals(List.of("1.", "2.", "3."), directions.stream()
                .filter(d -> d.kind() == ScorePlaybackDirection.Kind.REPEAT_START)
                .map(d -> d.details().printedText()).toList());
    }

    @Test
    public void requiresEveryNumberAndBothPhysicalHooks() {
        var score = fixture(ROWS, true);
        var words = new ArrayList<>(score.words());
        var second = words.get(1);
        words.set(1, new PlayingTechniqueDetector.Word("3. arco",
                second.left(), second.top(), second.right(), second.bottom()));
        assertTrue(resolve(score, score.repeats(), words).isEmpty());
        var open = fixture(ROWS, false);
        assertTrue(resolve(open, open.repeats(), open.words()).isEmpty());
    }

    @Test
    public void standardRepeatAndEndingSelectorsStayWithTheConventionalPath() {
        var score = fixture(ROWS, true);
        var marks = new ArrayList<>(score.repeats());
        marks.set(0, new PrintedRepeatGlyphs.Mark(0, false, x(LEFT), 0, 1));
        assertTrue(resolve(score, marks, score.words()).isEmpty());
        var pair = fixture(2, true);
        assertTrue(resolve(pair, pair.repeats(), pair.words()).isEmpty());
        var ambiguous = new ArrayList<>(score.words());
        var first = ambiguous.get(0);
        ambiguous.set(0, new PlayingTechniqueDetector.Word("1, 2.",
                first.left(), first.top(), first.right(), first.bottom()));
        assertTrue(resolve(score, score.repeats(), ambiguous).isEmpty());
    }

    private static List<ScorePlaybackDirection> resolve(Fixture score, List<PrintedRepeatGlyphs.Mark> repeats,
            List<PlayingTechniqueDetector.Word> words) {
        return PrintedNumberedRowLoops.resolve(repeats, words, score.staffs(), score.measures(),
                score.raster(), WIDTH, HEIGHT, 1);
    }

    private static Fixture fixture(int rows, boolean closingHook) {
        var raster = new byte[WIDTH * HEIGHT];
        Arrays.fill(raster, (byte) 255);
        var repeats = new ArrayList<PrintedRepeatGlyphs.Mark>();
        var words = new ArrayList<PlayingTechniqueDetector.Word>();
        var staffs = new ArrayList<PlayingTechniqueDetector.Staff>();
        var measures = new ArrayList<MeasureRegion>();
        for (int row = 0; row < rows; row++) {
            int top = 140 + row * 150, roof = top - 45;
            staffs.add(new PlayingTechniqueDetector.Staff(top, top + 4 * GAP, GAP, 0, 1));
            for (int bar = 0; bar < BARS; bar++)
                measures.add(new MeasureRegion(x(LEFT + bar * 173), x(LEFT + (bar + 1) * 173 - 2),
                        y(top - 13), y(top + 4 * GAP + 15)));
            repeats.add(new PrintedRepeatGlyphs.Mark((row + 1) * BARS, true, x(RIGHT), 0, 1));
            String caption = row == 0 ? "1. pizz" : row + 1 + ".";
            words.add(new PlayingTechniqueDetector.Word(caption, x(LEFT + 5), y(roof + 4),
                    x(LEFT + 30), y(roof + 23)));
            ink(raster, LEFT, RIGHT, roof, roof + 1);
            ink(raster, LEFT, LEFT + 1, roof, roof + 24);
            if (closingHook) ink(raster, RIGHT, RIGHT, roof, roof + 24);
            ink(raster, LEFT + 9, LEFT + 14, roof + 7, roof + 20);
            ink(raster, LEFT + 18, LEFT + 20, roof + 18, roof + 20);
        }
        return new Fixture(repeats, words, staffs, measures, raster);
    }

    private static float x(int x) { return x / (float) WIDTH; }
    private static float y(int y) { return y / (float) HEIGHT; }

    private static void ink(byte[] raster, int left, int right, int top, int bottom) {
        for (int row = top; row <= bottom; row++)
            Arrays.fill(raster, row * WIDTH + left, row * WIDTH + right + 1, (byte) 0);
    }
}
